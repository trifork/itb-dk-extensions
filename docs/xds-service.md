# XDS architecture and compatibility

The independent [xds-service project](../xds-service/README.md) runs on Java 25.
One Spring Boot application exposes the search/retrieval REST API and GITB SOAP processing
service. Compose builds one `xds-api` container; the CDA plugin stays independent.
See [XDS setup](xds.md) for credentials, TEST1 endpoints and repository labels.

The service owns its source, Maven build, Dockerfile, configuration and test
support under `xds-service/`. Runtime defaults are in `application.properties`;
ignored `local/` holds overrides and signing material. Compose mounts these
read-only, and `.dockerignore` keeps them out of images. Production packages are
under `com.trifork.ihexdsapi`. The former API repository is no longer a build or
deployment dependency; its imported implementation and license remain here.

## Shared services

GITB calls `XdsOperations` in process. Its implementation uses the same credential,
code, DGWS, ITI-18 and ITI-43 services as the REST controllers. It neither calls the
REST controllers nor serialises requests over HTTP. IPF supplies query/response
models, transformers, `ErrorCode`/`ErrorInfo`, and CXF clients. SEAL and the DOM-based
`HsuidHeaderBuilder` retain the Danish authentication implementation.

ITI-41 submission, upload-metadata generation and submission-repository discovery
were removed from the REST API and OpenAPI schema, and stay removed. The in-process
`XdsOperations` now offers `submit` (ITI-41) and `deprecate` (ITI-57) for the GITB
upload test only: `DocumentMetadata` reads the CDA header, `Submissions` builds the IPF
payloads, and a registry offers them only when it has an `iti41-endpoint` or
`iti57-endpoint`. Local file uploads in ITB still go directly to CDA validation.
The credential API remains: search and retrieval require signing identities and STS.

`ItbUploads` (also in-process) lists the uploads carrying ITB's entry marker and deprecates them for the self-contained
"ITB uploads" page in `com.trifork.ihexdsapi.uploads`. That page is not part of the REST API or its
OpenAPI contract and is served only on its own port, so it adds no write operation to `/v1`; see
[finding and deprecating what ITB uploaded](xds.md#finding-and-deprecating-what-itb-uploaded).

`RegistryRouting` holds immutable per-registry bundles of DGWS/STS, ITI-18 and
ITI-43 clients. Both REST and GITB select from this operator-owned catalogue;
request input never changes client endpoint addresses. GITB saves the registry ID
with search context and uses it for retrieval, including after repository filtering.
Unknown IDs are rejected before authentication. An explicit per-route `stamkort`
capability permits the certificate's system or employee ID-card path; other routes
retain employee authentication. `DgwsClientInfo` records which kind of ID card was
issued so ITI-18 and ITI-43 add HSUID only for employee calls. The legacy configuration remains
available when no named bundles exist. See [registry configuration](xds.md#multiple-registries).

ITI-18 returns IPF `QueryResponse`. ITI-43 returns `RetrievedBytes`, with original
bytes and typed IPF findings. `RestXdsResponses` translates these to the existing
REST metadata, flattened error and Base64/formatting contracts at the REST boundary.
GITB uses typed errors directly; readable explanations are keyed by IPF enums.
Unknown standard codes retain their opcode. Registry-error prose remains withheld.
SOAP failures append bounded fault code/reason and, when available, response
timestamp and DGWS/WS-Addressing correlation IDs. The worker extracts only these
fields from the request-scoped response before clearing its context; XML parsing
rejects DOCTYPE/external resources, and missing diagnostics preserve the original
failure. Both the GITB error output and TAR assertion contain the same details.

The GITB QName remains `ProcessingServiceService` and the endpoint remains
`/processing?wsdl`. Transactions preserve opaque handles, label lookup maps,
repository filtering, bounded previews and original-byte report attachments.
ITI-18 metadata and ITI-43 requests preserve optional `homeCommunityId` from the
registry. GITB retains it server-side with the selected document; raw interaction
input cannot replace the retrieval community or other document identifiers.
The guided query maps readable entry-type selections to `STABLE` / `ON-DEMAND`,
with both as the default for older definitions without the field.
After registry selection, GITB `queryChoices` supplies the route's form defaults.
SFSK forms expose CPR, signing identity and PDC format only; search fixes on-demand
PDC metadata and omits general DDS filters. Both adapters derive authentication
from trusted configuration and certificate metadata, never a user-supplied mode.
REST retains original bytes in `responseBase64`, default formatted `response`,
and `includeFormattedResponse=false`. Formatting rejects DOCTYPE and external
DTD/stylesheet access. GITB receives unformatted bytes directly.

REST errors keep the `BasicError` body. Validation, authentication (`DgwsSecurityException`),
registry findings and the `internal_error_minlog` unknown-patient mapping stay 400 with their
messages. STS HTTP errors, SOAP faults/transport errors, documents over 10 MiB and retrieved
content that cannot be formatted as XML are 502 with fixed messages; other failures are 500 with a
fixed message. STS HTTP errors keep only the status code; STS/SOAP bodies and library exception
messages are never returned, and the log records only exception types and the request path.
`/v1/request/{id}` and `/v1/response/{id}` return 404 for unknown or expired SOAP records instead of
an empty 200 payload. `/v1/codes/classCode` returns the configured `class.code.*` list (empty by
default) instead of an empty body.

ITI-18 time filters use IPF's native `Timestamp` and `Precision` support. REST's
existing epoch-millisecond bounds remain supported; optional `*Dtm` string bounds
retain year/month/day/hour/minute/second specificity through IPF's SOAP transformer.
The GITB adapter converts readable ISO partial dates to DTM without inventing finer
precision. Invalid dates, conflicting epoch/DTM fields and reversed ranges at their
common precision are rejected. Partial-date matching is performed by the registry
under ITI-18 §3.18.4.1.2.3.3.2, not reimplemented in the consumer.

## Isolation and bounds

DGWS context is thread-local and cleared in `finally`. GITB serialises operations
within each session; independent sessions may run concurrently. Upstream work uses
a bounded eight-worker executor and a 32-request queue. Each operation has a deadline
(`XDS_TIMEOUT_SECONDS`, default 45, range 1–300); expiry cancels its future. STS and
CXF connection/read timeouts are also bounded. Request attributes propagate to the
worker for scoped diagnostic IDs and are cleared after every operation.

Cancellation interrupts work but does not guarantee an immediate stop in every
transport library; transport timeouts and the bounded queue limit lingering work.
The application rejects overload with a sanitised `XDS-BUSY` result. Retrieved
content is capped at 10 MiB. Search sessions expire after 30 minutes and are limited
to 256 sessions and 500 results each.

Credentials and SOAP records use bounded process-local stores. Named identities
reload from configured files; uploaded credentials and diagnostic references expire
and do not survive restart. Downloadable REST diagnostics contain complete SOAP
and must be treated as sensitive. The ITB Compose configuration suppresses process
logs; full SOAP envelopes and security tokens are never included in GITB errors.

`/health/ready` checks local identities, code lists and the published SOAP endpoint.
It does not authenticate against STS or query DDS, and permits an empty credential
list so CI can check startup without live keys.

Standard Spring Boot Actuator and Micrometer expose `/actuator/health`,
`/actuator/info` (Git metadata) and `/actuator/prometheus` on container port 8081.
Compose does not publish that port; endpoint exposure is configured explicitly.
The former custom `application_information` metric is replaced by standard metrics.
Request logs retain `correlation-id`, using `X-REQUEST-ID` (or the `correlation_id`
configured header) when it contains 1–128 letters, digits or `._:-`; otherwise a
UUID is generated. Request context is restored even when processing fails.

## Contracts and verification

Run `mvn -f xds-service/pom.xml -Plint verify` on Java 25. Surefire runs unit and
REST/SOAP fixture tests; Failsafe boots full applications. Both contribute to JaCoCo.
Spotless, PMD and CPD are checked in the same build. JaCoCo fails verification
below 80% line or 60% branch coverage across handwritten production classes;
generated OpenAPI classes are excluded.

The reusable [quality workflow](../.github/workflows/xds-quality.yml) also runs
self-contained Sonar Java and symbolic-execution analysis. It requires zero findings
and zero failed analysis files, scans production and test sources, and excludes
generated sources. The SonarLint analysis engine and the Sonar Java analyzers are
resolved from Maven Central at the versions pinned in
[`scripts/sonar/pom.xml`](../xds-service/scripts/sonar/pom.xml). This is a local
Sonar engine gate, without a hosted SonarQube server or dashboard; it runs the rules
active by default, so a SonarQube/SonarCloud profile can differ.

Both pull-request integration and image publication depend on the same quality
workflow. Tests, lint, coverage and Sonar reports are uploaded even on failure.
Configure the resulting quality check as required in GitHub branch protection if
merges must also be blocked; workflow dependencies already block image publication.

- `XdsRestContractTest` protects REST filters, metadata, inline/MTOM original bytes,
  registry findings, faults and authentication errors through real IPF/CXF transport.
- Registry configuration, REST and GITB tests cover independent endpoint bundles,
  unknown-ID rejection, selection persistence and registry names in reports.
  `RegistryConfigurationTest` sends real CXF requests to distinct loopback paths.
- `GitbApplicationIT` exercises HTTP GITB → shared Java services → IPF/CXF → local
  SOAP fixtures, including typed registry errors and concurrent patient isolation.
- GITB tests cover selection/filtering, byte preservation, expired/cross-session
  handles, safe errors, cancellation and worker context cleanup.
- `ApplicationIT` checks service configuration, credentials and the retained REST endpoints.
- Credential and signature tests cover named configuration, key matching, public
  metadata, certificate classification and STS signing/trust verification.
- [XDS CI](../.github/workflows/xds-integration.yml) builds the production image,
  checks startup without live credentials and runs the real ITB interactions using
  a separate image with synthetic in-process operations from test sources.

Java tests are in `src/test/java/`; Compose overrides and readiness/bootstrap
scripts are in `tests/`, relative to `xds-service/`. The opt-in `itb-it` Failsafe
profile runs `ItbFlowIT` against that stack. Root `tests/` retains shared ITB suite
packaging and session-catalogue checks. Surefire/Failsafe reports are in the
project's `target/`; stack diagnostics are in repository-root `test-results/xds/`.

The fixture application and Java test classes are absent from the production
jar/image. Tests do not establish live TEST1 availability or complete DDS-01.
The [XDS operations guide](xds.md) records the 2026-10-26 live SFSK TEST1/TEST2
FOCES retrieval results, query settings, published test patients and MOCES
failures. Those diagnostic results are separate from automated fixture coverage;
the guided query flow now exposes that system-ID-card path for SFSK. Fixture
checks cover the short form, saved identity/route, and absence of employee HSUID
on system searches and retrievals. Browser tests cover the large DDS form, fixed
modal actions, submitted multi-select values and the short Stamkort workflow.
