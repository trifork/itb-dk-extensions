# Find CDA documents in DDS from ITB

Enable the optional XDS integration with:

```bash
ITB_ENABLE_XDS=true ./get-up-and-running/start.sh
```

This pulls the published combined Java 25 service from Docker Hub and deploys all
registered release tests. The `xds-api` container serves both REST and GITB SOAP;
the GITB adapter calls the shared XDS Java services directly. It uses process-local
storage and needs no Redis. ITB's own Redis service remains required.
Set `ITB_BUILD_FROM_SOURCE=true` to build the services from the checkout instead.
The CDA plugin and XDS service are independent Maven projects with separate POMs.
Each test offers **Local file upload** or **IHE XDS (DDS) retrieval**. These labels
also appear in the document-source step report. Both sources feed the same
exact release selector and XSD → Schematron → Gazelle validation chain.
The release in the test title remains authoritative: XDS metadata does not select
or prove a CDA profile release. All releases still have partial conformance coverage.

The default command without `ITB_ENABLE_XDS=true` deploys upload-only tests.
Switching modes creates replacement pending sessions for every registered profile/version. Previous sessions and results remain available with
their original definitions. Subsequent setup in the same mode reuses pending
sessions. For the local Docker engine, setup replaces sessions created before its
last restart: their saved dialogs can remain visible even though the in-memory
execution is gone. After restarting Docker/ITB, rerun the startup command and open
the new pending session. Remote installations can set `ITB_ENGINE_STARTED_AT` to
the engine's UTC startup timestamp. No ITB UI fork or browser extension is required.

## Multiple registries

Each named registry bundles an ITI-18 search endpoint, an ITI-43 retrieval gateway
and its own STS endpoint. The maintained `xds-service/application.properties`
offers **DDS TEST1**, **DDS TEST2**, **SFSK TEST1 (Stamkort)** and
**SFSK TEST2 (Stamkort)**. Choose an SFSK route for Stamkort; choose DDS for other
CDA document categories. The registry choice in the release tests is preselected
as **DDS TEST2**. TEST1 references the existing `STSURL`,
`xdsIti18Endpoint` and `xdsIti43Endpoint` settings, preserving their local overrides;
TEST2 has separate `XDS_TEST2_STS_URL`, `XDS_TEST2_REGISTRY_URL` and
`XDS_TEST2_REPOSITORY_URL` placeholders with published HTTPS defaults.
SFSK routes set `stamkort=true` and share the corresponding environment's STS setting and have separate
`XDS_SFSK_TEST1_REGISTRY_URL`, `XDS_SFSK_TEST1_REPOSITORY_URL`,
`XDS_SFSK_TEST2_REGISTRY_URL` and `XDS_SFSK_TEST2_REPOSITORY_URL` overrides.

To replace this list (including reducing it to one registry), put complete entries
in the ignored `xds-service/local/application.properties`, which Compose mounts
at `/local/application.properties`. Spring configuration lists are replaced as a
whole by a higher-priority list; include every registry you want to offer. For example:

```properties
xds.registries[0].id=test1
xds.registries[0].name=DDS TEST1
xds.registries[0].iti18-endpoint=https://test1-cnsp.ekstern-test.nspop.dk:8443/ddsregistry
xds.registries[0].iti43-endpoint=https://test1-cnsp.ekstern-test.nspop.dk:8443/ddsrepository
xds.registries[0].sts-endpoint=https://test1.ekstern-test.nspop.dk:8443/sts/services/NewSecurityTokenService
xds.registries[1].id=test2
xds.registries[1].name=DDS TEST2
xds.registries[1].iti18-endpoint=https://test2-cnsp.ekstern-test.nspop.dk:8443/ddsregistry
xds.registries[1].iti43-endpoint=https://test2-cnsp.ekstern-test.nspop.dk:8443/ddsrepository
xds.registries[1].sts-endpoint=https://test2.ekstern-test.nspop.dk:8443/sts/services/NewSecurityTokenService
```

The example combines the [NSP external test hosts and HTTPS port](https://www.nspop.dk/spaces/Web3/pages/4839407/Endpoints%2Bfor%2Beksterne%2Btestmilj%C3%B8er)
with the [DDS service paths](https://www.nspop.dk/spaces/web/pages/102375271/DDS%2B-%2BGuide%2Btil%2Banvendere)
and the existing DGWS STS path. It is configuration guidance, not verification of
live access to either environment. The [2019 STS component page](https://www.nspop.dk/pages/viewpage.action?pageId=98466670)
contains internal deployment hosts rather than the external client addresses.
Check certificate trust and authorisation for each environment. Signing identities,
role/authorisation and metadata code lists remain shared; each selected STS
performs its own authentication. Current STS support uses the SOSI test federation.

Restart `xds-api` after changing configuration and start a new XDS session.
For a custom SFSK entry, set `xds.registries[N].stamkort=true`. This operator-owned flag enables the short Stamkort form and system-ID-card authentication; the service does not infer capabilities from registry names or URLs. Unset entries retain the DDS employee flow.

Registry IDs must be unique and stable (1–64 letters, digits, `_` or `-`); names
are user-facing. Invalid or incomplete entries fail startup. Endpoint URLs are
operator configuration and cannot be supplied through a user selection.

With no `xds.registries` entries, the existing `STSURL`, `xdsIti18Endpoint` and
`xdsIti43Endpoint` settings remain in use. A configured list replaces these for
search and retrieval. The REST API has no write endpoints. ITI-41 upload and ITI-57
deprecation exist only for the ITB upload test (see
[Upload a document to DDS](#upload-a-document-to-dds-and-deprecate-it)) and only for registries
with an explicit `iti41-endpoint` / `iti57-endpoint`; SFSK (Stamkort) routes reject them
at startup.
The REST endpoint `GET /v1/registries` returns IDs, names and the `stamkort` capability, without endpoint URLs. Supply the same
optional top-level `registryId` to `POST /v1/iti18`, `/v1/iti18/uniqueID` and
`/v1/iti43`. Omission selects the first configured entry for REST compatibility;
unknown IDs are rejected. ITB requires an explicit choice when multiple entries
exist and holds that choice server-side with the results. Repository filtering
never changes it. **Search again** permits another registry and invalidates old
document selections. Existing saved test sessions retain their original TDL;
use newly deployed definitions for the registry selector.

When running several tests from a conformance statement, each selected release
has its own session and starts with **Document source**. A failed or stopped test
now stays visible until **Start next test** is pressed; **Continue automatically**
only advances after success. To validate Stamkort against one release, run that
specific PDC test instead of **Run all**. A new document-source form for a
different release is a different test, not a retry of the previous DDS search.

## Preselected search codes in the release tests

Each release test starts its **Find in XDS** form with its own **Type code** and **Format code** selected
(for example PHMR-DK 2.1.0 starts with type `53576-5` and format `urn:ad:dk:medcom:phmr-v2.1:full`). They are
ordinary selections: clear or change them to widen the search. The table is `ReleaseSearchDefaults.java`,
keyed by release ID and checked against `rulesets.json` by `tests/test_xds_packaging.py`, so a new release
needs its codes added there. Format codes follow MedCom's current [format code system](https://build.fhir.org/ig/medcomdk/dk-medcom-xds-metadata/branches/2.0/CodeSystem-MedCom-xds-formatcode-CS.html): PMR-DK 2.0.0 uses `pmr-v2.0`, PSCR-DK 2.0.0 `pscr-v2.0` and PRF-DK 3.0.0 `prf-v3.0`. The `pmr-v1.0`, `pscr-v1.0` and `prf-v1.0` codes are deprecated there since 2025-12-01 but stay in the offered list, so documents registered with them can still be found by selecting them; whether DDS itself accepts the current codes has not been verified against a live registry. Type codes are the ones documents are registered with in DDS. The referral
form (PRF-DK 3.0.0) is `PRF`, as in its CDA header and profile name; MedCom's XDS metadata value set lists it
as `PFR`, which is not in the type list, and a DDS type-code search for `PFR` fails with "Ingen aktive
registries" (checked on TEST1 and TEST2 against the known test patients; reported to MedCom at
[dk-medcom-xds-metadata#12](https://github.com/medcomdk/dk-medcom-xds-metadata/issues/12)). A code the connector does not offer is simply not
preselected, and the general-purpose lookup test preselects nothing. The Stamkort form preselects the
release's PDC version when it has one.

## Quick lookup by CPR and document ID

The separate **Look up a document in XDS by CPR and document ID** test is a shorthand for the search below.
Enter a ten-digit test CPR and the document unique ID; optionally choose a registry (it defaults to
**DDS TEST2**; if that is not configured, an empty choice uses the first configured registry). It runs the same search as the release tests with the default MOCES
identity, stable and on-demand documents and consent override disabled, keeps the document whose unique
ID matches exactly, and retrieves its original bytes, whether it is a CDA or another file (such as one uploaded by the upload test). It selects no CDA release and runs no validation:
use a release test for that. It stops with a distinct error when no document matches, when more than one
matches, or when the chosen registry is a Stamkort (SFSK) route, where document IDs do not apply.
For a CDA the last step's report attaches the retrieved XML: open **Review the retrieved CDA** in the session diagram and choose **View CDA** to see it rendered with the HL7 CDA stylesheet. Any other file is attached as it is, without a viewer, in **Review the retrieved document**. The release tests still require CDA XML.
It is deployed with the XDS option, in its own `cda-dk-xds-lookup` suite, and has its own pending session.

## Upload a document to DDS and deprecate it

There are two forms of this test in the `cda-dk-xds-upload` suite, each with its own pending session:
the generic **Upload a document to DDS and check it appears in your system** (any file, no
validation, described below) and, for every registered release, **Upload a <release> document to DDS,
validated first** (`upload-<release>-to-xds`, for example `upload-phmr_v2_1_0-to-xds`). The typed
tests are generated from the generic one by `get-up-and-running/typed-xds-upload.py`, so the two
cannot drift. A typed test accepts only a CDA XML file (no pasted text, no other file types) and
**validates it against its exact release through the CDA validator before anything is prepared or
sent**: a document that fails stops the test with "nothing was uploaded", and the validation report
is the evidence. Only a document that passes continues to the confirm step, with the release's
format code preselected, then ITI-41, the screenshot and the optional ITI-57. Validation coverage is
partial (see [CDA conformance](cda-conformance.md)), so passing does not establish full compliance.

The separate **Upload a document to DDS and check it appears in your system** test is deployed
with the XDS option, in its own `cda-dk-xds-upload` suite and with its own pending session. It
**writes to the chosen DDS environment**, so use test patients and documents built for testing.

1. **Provide the document.** Upload any file or paste its contents, and choose the registry (default
   **DDS TEST2**). A CDA (or XML clearly meant to be one) supplies its own metadata. Any other file (text, JSON, FHIR;
   binary files such as PDF or images are rejected by DROS Sandbox, see below) is stored as it is: you give the test CPR, an optional title, the media type
   (detected from the first bytes, and editable) and the document type code, and it gets a newly generated
   document ID, so it can be uploaded repeatedly. For a CDA the service reads the document ID, the patient's CPR
   (`recordTarget/patientRole/id`, root `1.2.208.176.1.2`), type code, title, creation time,
   language, confidentiality and author from the CDA header. A CDA with no CPR or no document
   ID stops the test before anything is sent.

   **Binary files.** DROS Sandbox reads the document as text (the OpenXDS repository it is built on
   stores it as a Java `String`), so any byte above 0x7F is counted wrongly and the upload fails
   with "Size attribute … does not match supplied document". Sending the same bytes as a raw MTOM
   attachment, as inline base64 or with a base64 transfer encoding was rejected each time
   (a 10,488-byte test file counted as 20,736 inline and 13,984 with base64 encoding), so this cannot be
   fixed on our side.
2. **Confirm.** The values that will be uploaded are shown. Choose the XDS format code (preselected
   for QFDD, QRD and PHMR types). The upload then runs as the default MOCES identity, with consent
   override disabled, as ITI-41 (Provide and Register Document Set-b) with the CDA as an MTOM
   attachment. **Document ID.** A CDA's `ClinicalDocument/id` becomes the entry's unique ID
   (`root^extension`), and DDS refuses different content under an ID it already holds. The confirm
   step therefore offers, by default, to **replace the ID for this upload**: the root stays and the
   extension becomes a random UUID, suggested fresh for every upload (editable, lower-case UUID only;
   a blank field gets a fresh one). That is the form MedCom's own samples use (root `1.2.208.184`,
   extension a UUID), and DROS TEST1 accepted it without warnings. Only that one `id` tag changes; every other
   byte stays, and a typed test validates the document as provided, before the replacement. Choosing
   "Keep the file's own ID" uploads the bytes untouched. A file that is not a CDA always gets a
   generated `2.25.<number>` ID. The step report lists the new ID and the one it replaced, and a later
   deprecation uses the new one. A test case without the option (an older session) keeps the file's own ID.
3. **Screenshot.** Upload an image that shows your own system found and displayed the document.
   The test stores it as evidence and does not inspect it.
4. **Deprecate (optional).** Choose whether to mark the document as deprecated. The service sends
   ITI-57 (Update Document Set, availability status Approved to Deprecated) from what it recorded
   at upload: the entry UUID it assigned to the document, the patient and the type code. No search
   is needed. It never accepts a typed ID, so it can only deprecate that one upload.

Writing is opt-in per registry. `application.properties` enables it for DDS TEST1 and TEST2:
`iti41-endpoint` and `iti57-endpoint` default to NSP's **DROS Sandbox**
(`https://<env>-cnsp.ekstern-test.nspop.dk:8443/dros_sandbox/iti41` and `/iti57`; TEST1 is assumed to
mirror TEST2), with overrides `XDS_SUBMISSION_URL`, `XDS_UPDATE_URL`, `XDS_TEST2_SUBMISSION_URL` and
`XDS_TEST2_UPDATE_URL`. Clear a value to switch writing off for that route. NSP serves writes from DROS,
one instance per repository. On TEST2 the NSP page lists DROS Graviditetsmappen (`/dros_gm/…`, types
PRF, PSCR, PMR), DROS Sandbox (`/dros_sandbox/…`, any CDA) and KIH (ITI-41 at
`https://kih.test.xdsrepositoryb.medcom.dk/kih-iti41/iti41`, ITI-57 at `/dros/iti57`, types 53576-5,
74465-6 and 74468-0). A deprecation must go to the DROS that owns the document, so the two endpoints
of a route must name the same repository. The class,
healthcare-facility and practice-setting codes a CDA cannot supply, and the submission source ID,
come from `xds.submission.*` (`XDS_SUBMISSION_SOURCE_ID`, `XDS_SUBMISSION_FACILITY_TYPE_CODE`,
`XDS_SUBMISSION_PRACTICE_SETTING_CODE`, form `code^display name^scheme OID`). The class code is its own
value set, not the type code: `xds.submission.class-code` (`XDS_SUBMISSION_CLASS_CODE`, default
`001^Klinisk rapport^1.2.208.184.100.9`, at most three characters). The author institution is a SOR code
that DROS looks up (type SI or OE): a CDA's own `author/assignedAuthor/representedOrganization` SOR id
is used when present, otherwise `xds.submission.author-institution` (`XDS_SUBMISSION_AUTHOR_INSTITUTION`,
default MedCom - Testbrug). Source patient info is built from the CDA's patient name (none for a non-CDA
file) with birth date and sex derived from the CPR. `xds.submission.home-community-ids.<registry ID>`
sets the community ID on the document entry and submission set (`urn:oid:1.2.208.176.43210.8.10` for TEST1,
`.8.20` for TEST2, from NSP's OID overview); DROS's own allowed value is unconfirmed.

DROS returns metadata findings as **warnings**: the request is carried out and the document is registered
and searchable by patient, but the session log lists them. A file that is not a CDA is stored as `text/plain`
or similar, which DROS Sandbox's configured media types may not include, so it can keep a
`XDSRegistryMetadataError ... mime-type` warning that no field here can remove.

When DDS rejects an upload or deprecation, the session log appends the registry's own wording
(`Registry detail: …`, flattened and cut at 300 characters, at most five findings), because it names
the rejected field. Search and retrieval errors still withhold it, as it can echo patient context.

**First live run (TEST2, DROS Sandbox, 2026-12-15).** ITI-41 and ITI-57 were accepted from the
current FOCES system identity (the one the upload test prefers). The employee MOCES identity got
HTTP 500 from the TEST2 STS (upload and search alike), so DDS searches on TEST2 could not be run from
here. Earlier, an ITI-41 sent to `/ddsrepository` was refused because writes belong to DROS. DROS
returned **warnings** (the document was registered) that the CDA header and the document entry
differ in author person, service start and stop time, confidentiality code, event codes and source
patient name; the entry was built from fewer header fields than DROS compares.

**Header fields repeated in the entry (DROS TEST1, 2026-12-15).** The entry now also carries what
DROS compares with the CDA header: `documentationOf/serviceEvent` start and stop time and code (as
service start/stop time and event codes), further given names of the author and the patient (as
"second and further given names"), and the confidentiality code's display name taken from the CDA
(none is invented when the CDA gives none, because DROS compares it; other coded values still fall
back to their code). Each change was tried against DROS with small CDA variants: a prefix on the
author is ignored in the CDA but refused in the entry, so it is not copied. **Still warned:** an
author with three or more given names (two work); the author person is reported as differing
however the names are split (all in the given name, or first given plus second and further).
The NSP guide "XDS Validation - Guide til anvendere" (the library behind these checks) lists the
rule areas but the field-level comparison was found by experiment, not from its text.
Access rules (whitelisting, ID card type) and the facility, practice-setting and source-ID
defaults remain placeholders, not MedCom-published values.

**Duplicate unique IDs (same run).** A second upload with the same `uniqueId` and identical bytes
was accepted and its new entry UUID could be deprecated, which suggests the registry holds two
entries with one unique ID (it did not return `XDSDuplicateUniqueIdInRegistry`). The same `uniqueId`
with different content was refused by the repository (`XDSRepositoryError`: document unique id
already exist in repository). So the repository guards against conflicting content, not against an
identical resubmission. ITB uses a CDA's own `ClinicalDocument/id` as the unique ID, so re-uploading
a sample can create a duplicate entry; deprecate by entry UUID, not by unique ID.

## Finding and deprecating what ITB uploaded

The DDS registry answers only FindDocuments, GetDocuments and FindDocumentsByReferenceId (checked
live on TEST1; it refuses FindSubmissionSets and GetSubmissionSets with an unsupported-query fault).
FindDocuments does return each entry's `comments` and reference IDs, so ITB stamps every upload on
the **document entry** (`Submissions.provide`, `ItbMarker`): a reference ID `itb-upload` of type
`urn:ihe:iti:xds:2013:order` whose authority is `xds.submission.source-id`, and the comment
`ITB upload <upload time>`. The document bytes are untouched. The marker says where an upload came
from; it is not proof, since anyone can write the same fields. Uploads made before the marker existed
carry none and are not found. The source ID doubles as the marker's namespace: keep it unique to ITB.

- **Search label.** A search labels entries carrying the marker `ITB upload`, and the report adds
  `Uploaded via ITB: N of M`. No extra request is made.
- **ITB uploads page** (`http://localhost:8092/xds-uploads/`, profile `xds`). A self-contained page
  served by `xds-api` on its own port (`xds.uploads.port`, default 8082 in the container, published
  on loopback as `XDS_UPLOADS_HOST_PORT`, default 8092; 0 switches it off). ITB's status dialog for
  the `xdsConnector` service prints this address (`XDS_UPLOADS_PUBLIC_URL`, set by the HTTPS overlay
  to `https://<host>/xds-uploads/`). Choose a registry with an
  ITI-57 endpoint, a signing identity and a test CPR, optionally an upload-time range, then list the
  patient's Approved documents that carry the marker (FindDocuments, filtered here) and deprecate
  chosen ones (ITI-57, the same call as the upload test). A lookup is always for one CPR. A
  deprecation re-reads the registry and refuses any entry that is not an Approved, marked document
  for that patient and range, so the browser's UUIDs are never trusted. At most 500 documents are
  returned (the page says when more exist). FindDocumentsByReferenceId is not used: some of the
  registries behind DDS answer it with `XDSUnknownStoredQuery`, so it can miss documents.
- **Identities.** Lookups need an employee identity (MOCES); a system identity (FOCES) is refused
  ("Access was denied"). On TEST2 the STS answered HTTP 500 for the MOCES identity on 2026-12-15, so
  lookups work on TEST1 only until that is resolved. Uploads and deprecations accept the FOCES
  system identity, which the upload test prefers.
- **Isolation.** The uploads port serves only `/xds-uploads/**` and the main port never does, so
  publishing it does not expose the REST API or the GITB service. The port also requires an allowed
  `Host` (`xds.uploads.allowed-hosts`, default loopback names; against DNS rebinding), a matching
  `Origin` when one is sent, and `application/json` for writes. The page has no sign-in of its own
  and can deprecate with the server's signing identities, so it is reachable beyond loopback only
  through the HTTPS overlay: Caddy serves `https://<ITB_HTTPS_HOST>/xds-uploads/` behind basic
  authentication with the ITB admin from the ignored `.itb-users.env` (`start.sh` passes it; the
  password is hashed in the proxy, and the page stays closed when no sign-in is available), strips the
  `Authorization` and `Cookie` headers, and the overlay adds the public name to
  `xds.uploads.allowed-hosts`. The application's global CORS mapping (`CORS_ALLOWED_ORIGINS`) would
  refuse the page's POSTs behind TLS termination (403 "Invalid CORS request": `Origin` is https while
  the app sees http), so the uploads paths honour `X-Forwarded-Proto` and `X-Forwarded-Host`. On the first start the admin state does not exist yet when Caddy
  starts, so the page opens at the next `start.sh`.
- **Unique IDs.** XDS requires a document entry's `uniqueId` to be unique in the registry. ITB uses a
  CDA's own `ClinicalDocument/id` (`root^extension`) as that ID, so uploading the same CDA again
  reuses it. On TEST2 an identical resubmission was accepted (a second entry), and different content
  under the same ID was refused by the repository; see the first live run above. A non-CDA file gets
  a fresh ID each time.

## Searching and selecting

The **Load XDS identities and search codes** step report lists the available
signing identities, certificate types and validity dates, configured role/authorisation, and type/format codes with their
coding schemes. It also shows the search defaults and distinguishes loading local
configuration from the STS authentication and DDS access attempted by a search.

1. Choose **IHE XDS (DDS) retrieval**. If multiple registries are configured, choose
   the **Registry** first. With one registry this step is skipped. Then enter a ten-digit **test CPR** and select a configured
   **Signing identity**. The selector includes employee and system certificates,
   prefixed with **MOCES**, **FOCES**, or **VOCES**, followed by their expiry date
   in UTC. Expired certificates show **EXPIRED**; future certificates show
   **NOT YET VALID**. Unclassified legacy system certificates use **SYSTEM**.
   DDS requires a current employee identity and defaults to the first locally valid
   **MOCES** identity when available. SFSK also accepts current system
   identities and defaults to the first locally valid **FOCES** identity when available,
   otherwise the first locally valid system identity. All identities remain selectable;
   without a current system identity there is no automatic selection.
   This does not establish NSP authorisation. Expired identities remain inspectable
   but are rejected before searching. Credentials come from the backend; ITB receives
   no keys.
2. On an **SFSK** route, the form asks only for **Test CPR**, **Signing identity**
   and optional **Stamkort version**. Select **Any** for the endpoint's default
   version, or a listed PDC format. Entry type is fixed to **On-demand**, type code
   to **PDC**, and status to **Approved**. General DDS type choices, stable entry
   types, service dates and local Unique ID filtering are omitted. The selected
   validation release is still the one in the test title; select a matching PDC
   version when validating a specific release.

   On a **DDS** route, optionally filter by one or more type codes, one or more format codes, exact document Unique ID, and
   service start/stop ranges. Each UTC boundary has a **Precision** selector:
   **Year**, **Month**, **Day**, **Hour**, **Minute** or **Second**. Choose the
   precision before entering the value; changing it clears that boundary. Year
   accepts four digits (1000–9999), Month and Day use calendar controls, and the
   time controls use the selected precision. For Hour, keep minutes at `00`.
   No browser timezone conversion is applied. Empty fields omit that bound.
   Partial values retain their precision in ITI-18 rather than becoming midnight
   timestamps. Legacy ISO timestamps with a timezone remain accepted. Search requests use **Approved** and `consentOverride=false`. The required
   **Document entry type** multi-select offers **Stable (stored document)** and
   **On-demand (generated on retrieval)**; both are selected by default. Keep
   On-demand selected for Stamkort (PDC). These are entry types, distinct from the
   clinical **Type code** and version-specific **Format code** filters. Unique ID filters the returned results locally.
   Multiple codes within one field use **OR**; type, format and date filters use
   **AND**. Leave a code selection empty for **Any**, or select **Any** on its own.
   Combining **Any** with specific codes is rejected to avoid silently broadening
   a search. Each filter accepts up to 50 selected codes.
   At matching precision, **From** is inclusive and **To** exclusive. ITI-18
   specifies additional rules when query bounds and document metadata have
   different precision: for example, a year-only To can include finer dates
   within that year. See [ITI-18 §3.18.4.1.2.3.3.2](https://profiles.ihe.net/ITI/TF/Volume2/ITI-18.html#3.18.4.1.2.3.3.2).
   Either bound can be omitted. For a complete UTC day, use midnight on that day as From and midnight
   on the next day as To. These filter service start/stop metadata; they are not
   document creation dates. The standard also supports creation-time filters,
   which this form does not currently expose.
3. Review the fetched/visible document count and current repository filter in
   **Search results**. Choose **View documents and choose one (N available)** to
   browse the results before selecting a document to validate. The count in this
   option reflects the current filter. This opens the **Select XDS document** form
   with a required **Document** selector, even when
   there is only one result. **Filter repositories** and **Search again** bypass
   document selection. Choose **Back to results** in the document selector to
   return without retrieving anything. Short labels show a
   stable result number, shortened Unique ID, repository name/environment (or
   unknown OID), document type and UTC start time, in that order. Search and filter reports contain
   counts, the selected registry and repository-filter summaries. The **Retrieve selected CDA document**
   report records the full ID, repository OID and both service dates of the selected
   document, including if retrieval fails. Unselected documents are not listed in
   report data.
   Choose **Filter repositories** to show **All repositories**, **Only selected
   repositories**, or **Exclude selected repositories**. Select multiple repositories
   if needed; the choices show document counts. An empty selection shows all results.
   The results summary names the included and excluded repositories for an active filter.
   Filtering uses the saved search results without another DDS request. It filters
   repositories identified by each document's `repositoryID`, not registry endpoints.
   If all documents are hidden, change the filter, choose **Show all repositories**,
   or **Search again**. Filtering and searching again require no document selection.
   A new search resets the repository filter. Stop the ITB session to cancel.
4. ITI-43 retrieves the selected document using the same patient/professional
   context and the retrieval gateway/STS belonging to the searched registry. The
   registry name appears in the session log and search/filter/retrieval reports.
   The session log shows a text preview between **BEGIN RETRIEVED DOCUMENT**
   and **END RETRIEVED DOCUMENT**, before any CDA-content failure is logged. The
   **Retrieve selected CDA document** step report includes **retrieved-document**
   with the complete original bytes for viewing/downloading. Text previews are capped
   at 64 KiB; XML encodings are respected where recognised and invalid XML control
   characters are escaped for display. These diagnostics remain available for
   malformed XML and non-CDA content. Original bytes go to the validator only after
   the CDA-content check passes. Review the usual validation report,
   including findings on the original document's line locations.

Search state expires after 30 minutes of inactivity and when retrieval finishes.
A search can fail with `XDS-NO-ACTIVE-REGISTRIES` when DDS returns
“Ingen aktive registries”. This means DDS reports no active registries for that
search; it does not establish a certificate problem or a CDA validation failure.
Start a new session and try **Type code: Any**, or check DDS availability for the
selected document type. The connector recognises this exact fault and displays a
fixed explanation; other backend error bodies remain hidden.

Stamkort (PDC) is an on-demand document: restricting a query to stable documents
excludes it, including when type/format filters are **Any**. The guided search
therefore defaults to both document entry types and allows either or both to be
selected. Empty or unknown selections are rejected before contacting DDS. Older
saved test definitions that omit this new field retain the both-types default. See the
[NSP Stamkort implementation guide](https://www.nspop.dk/spaces/ESP/pages/102370146/Teknisk%2BImplementeringsvejledning%2BF%C3%A6lles%2BStamkort)
and [SFSK consumer guide, section 5.1](https://www.nspop.dk/display/public/web/SFSK%2B-%2BGuide%2Btil%2BAnvendere).
REST callers retain explicit control through `documentType`: use
`["STABLE", "ON-DEMAND"]` to include both, or `["ON-DEMAND"]` for on-demand only.

The current SFSK consumer guide directs Stamkort search/retrieval to `/sfsk/iti18`
and `/sfsk/iti43`, rather than the general DDS endpoints. Both SFSK routes are included in the
default configuration. If a local override replaces the registry list, include
the following entries along with the DDS entries above at indices 0 and 1. The selected route is used for both search and retrieval; selecting PDC
does not silently change endpoints.

```properties
xds.registries[2].stamkort=true
xds.registries[2].id=sfsk-test1
xds.registries[2].name=SFSK TEST1 (Stamkort)
xds.registries[2].iti18-endpoint=https://test1-cnsp.ekstern-test.nspop.dk:8443/sfsk/iti18
xds.registries[2].iti43-endpoint=https://test1-cnsp.ekstern-test.nspop.dk:8443/sfsk/iti43
xds.registries[2].sts-endpoint=https://test1.ekstern-test.nspop.dk:8443/sts/services/NewSecurityTokenService
xds.registries[3].stamkort=true
xds.registries[3].id=sfsk-test2
xds.registries[3].name=SFSK TEST2 (Stamkort)
xds.registries[3].iti18-endpoint=https://test2-cnsp.ekstern-test.nspop.dk:8443/sfsk/iti18
xds.registries[3].iti43-endpoint=https://test2-cnsp.ekstern-test.nspop.dk:8443/sfsk/iti43
xds.registries[3].sts-endpoint=https://test2.ekstern-test.nspop.dk:8443/sts/services/NewSecurityTokenService
```

The SFSK guide's section 5 requires caller whitelisting through NSP support and
describes SOAP faults for authentication/whitelisting failures. On 2026-10-26,
read-only checks with the configured employee test identity reached SFSK but
returned whitelisting faults on both TEST1 and TEST2 for three published test
CPRs. A separate public NSP SEAL MOCES test certificate authenticated at STS but
also failed at ITI-18 on both environments; its fault was not classified as a
whitelisting failure. Neither employee identity retrieved a Stamkort document.
Changing patients does not resolve an employee whitelisting failure.

An isolated diagnostic using the locally available **NSP Test Service Consumer**
FOCES certificate with a system ID card successfully searched and retrieved
Stamkort CDA documents on both environments on 2026-10-26:

| Environment | Published test CPR | ITI-18 | ITI-43 |
| --- | --- | --- | --- |
| SFSK TEST1 | `2708599967` | One entry, no registry errors | 9,080 bytes, CDA root verified |
| SFSK TEST2 | `2512489996` | One entry, no registry errors | 39,732 bytes, CDA root verified |

The diagnostic used these settings for both environments:

- Authenticate the FOCES credential with the selected environment's STS using
  `DgwsService.getSystemClientInfo`; send the system ID card without the
  employee HSUID header.
- Search the selected SFSK `/sfsk/iti18` endpoint for the test CPR, status
  `Approved`, document entry type `ON-DEMAND`, and type code `PDC` with coding
  scheme `1.2.208.184.100.1`. No format-code filter was supplied.
- Retrieve from the same environment's `/sfsk/iti43` endpoint using the returned
  `repositoryUniqueId`, `uniqueId` and `homeCommunityId` together.
- Check STS authentication, absence of search/retrieval errors, a nonempty
  result and nonempty retrieved XML with root
  `{urn:hl7-org:v3}ClinicalDocument`. Keep credentials, tokens and document bodies
  out of diagnostic output.

These are dated live observations, not fixed CI expectations. Document counts,
byte lengths and test-patient availability may change. A future opt-in live test
should use operator-supplied credentials and environment/patient settings, assert
the checks above rather than exact byte lengths, and report STS, search and
retrieval failures separately. The current automated fixtures do not prove that
an identity is authorised by live SFSK.

TEST1 returned an entry for `2512489996` but retrieval failed with
`XDSRepositoryError`. The successful alternative patient comes from the NSP
Stamkort implementation guide linked above. These checks established live
search/retrieval access, not CDA conformance. The guided flow now supports this
system-ID-card path for explicitly configured SFSK routes. System searches omit
employee HSUID; employee searches retain it. Search and retrieval use the same
saved route and signing identity, including after repository filtering.

The updated guided flow was also exercised through the browser on 2026-10-26
using that FOCES identity, the patients above, the **PDC-DK 3.0.0** test and
the **PDC 3.0** format. Both environments returned one selectable document;
ITI-18 and ITI-43 succeeded, and the flow reached the validation review and
finalised after **Close**. Both sessions ended with **FAILURE** from two CDA
validation findings: `PDC-DK-CDAauthor` and `PDC-DK-CDAcustodian` require an
identifier with root `1.2.208.176` and extension `NI`. These were document
validation findings, with no `XDS-BACKEND` failure. The TEST2 patient returned
no matching documents when requesting the PDC 2.0 format. These observations
do not establish full CDA conformance or guarantee future test-data availability.

The SFSK form contains only CPR, signing identity and optional Stamkort version.
Browser regression tests cover both this short form and the full DDS form,
including visible submission controls, search, retrieval and closing the final
validation review. Those CI tests use synthetic documents; live access was
checked separately as described above.

The documented PDC test patient `2512489996` appears in both
the [FSK registry test guide](https://www.nspop.dk/pages/releaseview.action?pageId=82948624)
and [MedCom's PDC 2.0 examples](https://svn.medcom.dk/svn/releases/Standarder/HL7/PDC/Eksempler/2.0/PDC-DK_2_0_Testprotokol_v1.1.2/);
these examples do not establish its current availability in a live environment.

Search results retain the returned `homeCommunityId` alongside document and
repository IDs. Retrieval copies these from the saved selection, including after
repository filtering; interaction input cannot override them. REST search results
expose optional `homeCommunityId`, which callers should copy into the ITI-43 query
when present. Registries that omit it remain supported without an empty SOAP element.

`XDS-REGISTRY` means DDS returned registry/repository errors, possibly alongside
documents. The session log and step report identify the operation (ITI-18 search
or ITI-43 retrieval), recognised XDS codes, fixed
explanations and suggested next steps. Search failures include the returned
document count when available, because results may be incomplete. Any non-warning
error stops processing; a consent-filter warning alone does not stop a search.

The adapter uses IPF `ErrorCode` enums and adds readable explanations for these codes from
[IHE ITI TF-3, Table 4.2.4.1-2](https://profiles.ihe.net/ITI/TF/Volume3/ch-4.2.html#4.2.4.1):

| Codes | Diagnostic / next step |
| --- | --- |
| `XDSUnavailableCommunity` | Required gateway unavailable; retry or contact the DDS operator. |
| `XDSUnknownCommunity`, `XDSUnknownRepositoryId` | Unrecognised community/repository; check routing and configuration. |
| `XDSMissingHomeCommunityId` | Required community ID missing; check the request. |
| `XDSDocumentUniqueIdError` | Document unavailable or access not authorised; check availability and access. |
| `XDSRegistryBusy`, `XDSRepositoryBusy` | Service busy; retry later. |
| `XDSRegistryOutOfResources`, `XDSRepositoryOutOfResources` | Service lacks resources; retry later. |
| `XDSRegistryNotAvailable` | Repository cannot access the registry; retry or contact the operator. |
| `XDSRegistryError`, `XDSRepositoryError` | Service reports an internal error; contact the operator if it persists. |
| `XDSRegistryMetadataError`, `XDSRepositoryMetadataError` | Invalid metadata; ask the operator to investigate. |
| `XDSResultNotSinglePatient` | Results span patients; processing stops. Check patient matching. |
| `XDSUnknownPatientId` | Patient unrecognised; check test CPR and registration. |
| `XDSUnknownStoredQuery`, `XDSStoredQueryMissingParam`, `XDSStoredQueryParamNumber` | Query contract problem; check the request/backend configuration. |
| `XDSTooManyResults` | Request/response too broad; narrow type, format or date filters. |

For example, a failed retrieval can now log:

```text
XDS-REGISTRY: DDS document retrieval (ITI-43) failed. DDS reported 1 registry error(s): XDSUnavailableCommunity: A required community or repository gateway is unavailable. Document retrieval stopped. Retry later; if the problem persists, contact the DDS operator. Selected repository: 1.2.208.176.43210.8.1.30 (KIH Repository, TEST1 / PRODTEST). CDA validation has not run.
```

The adapter receives typed IPF `ErrorInfo` values directly. It uses the enum's
opcode rather than parsing flattened REST errors or maintaining duplicate code
identifiers. Other standard IPF codes retain their opcode with a generic explanation.
Registry-error prose and arbitrary exception messages are not echoed. SOAP faults
include bounded `faultcode` and `faultstring` text in the user-facing error.
When the captured response is available, it also includes `responseTimestamp`,
DGWS `FlowID`, `MessageID`, `InResponseToMessageID`, and WS-Addressing `MessageID`
and `RelatesTo`. These details appear in both the session log and failed-step
assertion, retaining the existing assertion ID. For example, `internal_error_minlog`
and the response correlation IDs can be passed to NSP support. Missing fields are
omitted; failed diagnostic extraction never replaces the original error. Full SOAP
envelopes, security tokens, arbitrary fault-detail XML and HTTP headers are excluded. The
observed DDS extraction-error context retains its fixed explanation. Unknown
transport failures use `XDS-BACKEND`; authentication failures use `XDS-ACCESS`.
These describe DDS findings, not CDA validation findings. Existing REST error
representations remain compatible for REST clients.

Retrieval request failures also include **Selected repository**, taken from the
saved search result used for that request. This identifies the attempted target;
it does not imply that an access denial or every other retrieval error is an
outage. The diagnostic includes a bounded, syntactically valid numeric OID and,
for exact known matches, a repository name and documented environment. Unknown
OIDs remain visible with `name/environment unknown`; non-OID or oversized values
are withheld. The original identifier sent to the backend is unchanged.

The display-only catalogue in `XdsRepositories.java` uses MedCom's
[Kom godt igang med dokumentdeling v1.4, pp. 27–30](https://medcom.dk/wp-content/uploads/2023/01/Kom-godt-igang-med-dokumentdeling-1.4-interactive-1.pdf#page=27),
NSP's [repository OID directory, section 3.1](https://www.nspop.dk/pages/releaseview.action?pageId=102380360)
(updated 3 June 2026), and the pinned OpenXDS installation example below:

| Repository OID | Name | Documented environment | Source |
| --- | --- | --- | --- |
| `1.2.208.176.43210.8.10.11` | Aftale DRS | TEST1 | 27 |
| `1.2.208.176.43210.8.20.11` | Aftale DRS | TEST2 | 28 |
| `1.2.208.176.43210.8.1.29` | KIH Repository | TEST2 | 28 |
| `1.2.208.176.43210.8.30.11` | Aftale DRS | PRODTEST | 29 |
| `1.2.208.176.43210.8.1.30` | KIH Repository | TEST1 / PRODTEST | NSP directory §3.1; MedCom p. 29 for PRODTEST |
| `1.2.208.176.43210.8.40.11` | Aftale DRS | UDDANNELSE | 30 |
| `1.2.208.176.43210.8.1.31` | KIH Repository | UDDANNELSE | 30 |
| `1.2.208.176.43210.8.10.999` | Sandbox DROS | TEST1 | NSP directory §3.1 |
| `1.2.208.176.43210.8.20.999` | Sandbox DROS | TEST2 | NSP directory §3.1 |
| `1.2.208.176.43210.8.30.999` | Sandbox DROS | PRODTEST | NSP directory §3.1 |
| `1.2.208.176.43210.8.40.999` | Sandbox DROS | UDDANNELSE | NSP directory §3.1 |
| `1.3.6.1.4.1.21367.2010.1.2.1125` | OpenXDS / OpenText PoC | unknown | OpenXDS installation example |

These are reference labels, not a live routing/availability inventory. The older
MedCom guide lists KIH as unavailable in TEST1, but NSP's newer directory explicitly
lists the same KIH OID in both TEST1 and PRODTEST. The shared OID alone cannot identify
which environment served a result or establish the cause of a retrieval failure.
Names never select endpoints or change access or retrieval.
The catalogue deliberately excludes `homeCommunityId` values and inferred OID
families. Add mappings only with an explicit repository source; retain unknown
environments and qualify example/proof-of-concept identities.

The [DROS request configuration at `4fd67b9316d`](https://git.nspop.dk/projects/NT/repos/drg-data/browse/dros/valideringslibrary-test/dros.val.iti41.request.json?at=4fd67b9316da91f7ae78d301052821f7b00da11a)
labels `1.2.208.176.43210.8.10.999` and `…8.20.999` as TEST1/TEST2 sandbox
prefixes and links to the NSP directory, which explicitly confirms their role as
repository IDs and supplies the PRODTEST/UDDANNELSE entries. Prefix options alone
are not treated as proof of repository identity.

The [OpenXDS installation instructions at `e6df3fb88a2`](https://git.nspop.dk/projects/COM/repos/openxds/browse/compose/Installation%20af%20openxds-server.txt?at=e6df3fb88a2b7a6f59a3c4255dc1a25927335002)
give `1.3.6.1.4.1.21367.2010.1.2.1125` as an example of
`OPENXDS_UNIQUE_REPOSITORY_OID`, reusing the existing OpenText repository OID for
an OpenXDS proof of concept. The display label therefore includes both names and
the PoC qualification, without asserting a current implementation or environment.

NSP's [DDS driftsvejledning](https://www.nspop.dk/pages/releaseview.action?pageId=191500056)
contains `1.3.6.1.4.1.21367.2010.1.2.1125` as both a repository ID and a community ID
in sample audit logs, without establishing a repository name or environment. Its
catalogue label comes from the separate installation source above. The other OIDs on that page describe coding
schemes/identifier systems. Its linked DKS documentation describes service routing,
not a repository OID directory. The guide also documents `repositoryUniqueId` in
DDS's outgoing-retrieval SLA logs, which can help the operator trace a failed call.

Rebuild/restart the XDS service to apply diagnostic changes, then start a new test
session. Historical reports and logs retain their original messages.

A restarted XDS service also invalidates pending searches; start a new test session.
Search results are limited to 500 and retrieved documents to 10 MiB. Narrow the
filters when the limit is reached. Malformed XML and non-CDA content stop at the
retrieval step, before conformance validation.

## Verified DDS date-precision baseline

On 2026-10-26, the published [Else test patient](https://hl7.dk/fhir/core/Patient-else.html)
(**0201919990**) returned **35 documents** from **DDS TEST2**, using **MOCES — Jacob
Bonde**, **Stable (stored document)**, type **Questionnaire Response Document
(74465-6; LOINC 2.16.840.1.113883.6.1)**, and format **Any**. Else returned no PHMR
documents in that check. Use this QRD search to reproduce date-filter tests;
select an appropriate QRD validation release separately if retrieving a document.

The actual ITB browser flow was exercised at every precision. Each search returned
35 documents without registry errors:

| Precision | Service start From (UTC) | Service start To (UTC) | Documents |
| --- | --- | --- | --- |
| Second | `2000-01-01T00:00:00` | `2030-12-31T23:59:59` | 35 |
| Minute | `2000-01-01T00:00` | `2030-12-31T23:59` | 35 |
| Hour | `2000-01-01T00` | `2030-12-31T23` | 35 |
| Day | `2000-01-01` | `2030-12-31` | 35 |
| Month | `2000-01` | `2030-12` | 35 |
| Year | `2000` | `2030` | 35 |
| No dates | empty | empty | 35 |

These are live search results, not CDA conformance results or a guarantee that
NSP test data remains unchanged. Automated tests use fixtures. The temporary local
SFSK setup initially omitted the saved `XDS_AUTHORIZATION_CODE`; restoring the
saved MOCES role/authorisation settings removed its `XDS-ACCESS` failures. Both
settings must be carried into a local override when enabling employee identities.
The failed authentication runs did not establish registry support for partial dates;
the successful matrix above did.

## TEST1 access and configuration

The default endpoints are TEST1 STS, DDS registry and DDS repository. Live access
requires a current employee certificate and successful TEST1 search/retrieval.
The image contains no configured signing identities. Mock tests and successful
startup do not establish live access or complete DDS-01 coverage.

Place certificates, private keys and password files in ignored **`xds-service/local/`**,
mounted read-only as `/local`. Configure named entries in
`xds-service/local/application.properties`, for example:

```properties
xds.credentials.employee.pkcs12=/local/employee.p12
xds.credentials.employee.password-file=/local/certificate-password
xds.credentials.service.certificate=/local/service-cert.pem
xds.credentials.service.private-key=/local/service-key.pem
```

PEM and PKCS#12 identities can coexist. Add as many named entries as needed; there
are no numbered slots. Display names normally come from the certificate, with an
optional `display-name` override. The API supplies certificate type and validity
dates. These do not prove STS trust or DDS authorisation.

Set `XDS_VAULT_PASSWORD` in the process environment or ignored
`get-up-and-running/.itb.env`, or set `xds.vault.password` in
`xds-service/local/application.properties`. This password protects the in-memory
credential vault and is separate from a PKCS#12 bundle's password file. There is
no default: loading signing identities rejects a missing or blank vault password.
The service can start without it when no identities are configured.

Keep private keys and password files mode `0600`. In ignored
`get-up-and-running/.itb.env`, set `XDS_LOCAL_USER` to their owner's UID:GID when
necessary (for example `501:20` on macOS). The default runtime UID:GID is
`65532:65532`. Also configure the role and authorisation code for your test identity:

```bash
XDS_LOCAL_USER=501:20
ITB_ENABLE_XDS=true
XDS_ROLE=Læge
XDS_AUTHORIZATION_CODE=your-test-authorisation-code
```

Configure the healthcare organisation separately from the certificate CVR. Set
`XDS_HSUID_ORGANISATION_IDENTIFIER` to the actual SOR code, SHAK code or ydernummer
and `XDS_HSUID_ORGANISATION_SCHEME` to `sor`, `skskode` or `ynumber`, respectively.
Alternatively set `xds.hsuid.organisation.identifier` and
`xds.hsuid.organisation.scheme` in ignored `xds-service/local/application.properties`.
The test-bench defaults are scheme `sor` and identifier `325431000016004`,
**MedCom - Testbrug** (SI), owned by MedCom (SOR `325421000016001`, CVR `26919991`).
These were verified against the [official daily SOR extract](https://sor-filer.sundhedsdata.dk/sor2_produktion/V1_00/data/SorEntity_daily.csv)
on 2026-10-26. Compose uses the same default; environment or local properties can
override it for another healthcare organisation. This is an explicit test default,
not a mapping from the selected signing certificate's CVR. The setting applies
to the configured signing identities in both registries and the legacy route;
use identities acting for this healthcare organisation. STS still receives the
certificate CVR as the care-provider identifier. It is never substituted for the
HSUID organisation identifier.

A CVR may identify multiple SOR units or none; it does not select the healthcare
unit for a session. The [SOR Browser](https://sorbrowser.sundhedsdatastyrelsen.dk/)
and [official SOR data files](https://sundhedsdatastyrelsen.dk/data-og-registre/nationale-sundhedsregistre/sundhedsvaesenets-organisationsregister/brug-sor-data)
can help find candidate units by CVR. Public production data does not prove a unit
exists in TEST1/TEST2. No automatic CVR lookup or arbitrary unit selection is made.

The HSUID calling-system attributes `SystemOwnerName`, `SystemName`, `SystemVersion` and
`OrgResponsibleName` default to the historical test-bench values `Test`, `Test`, `1.0` and
`TestOrg`. Override them with the `xds.hsuid.system.*` properties in ignored
`xds-service/local/application.properties`; blank values keep the defaults. The service also reads
`XDS_HSUID_SYSTEM_OWNER_NAME`, `XDS_HSUID_SYSTEM_NAME`, `XDS_HSUID_SYSTEM_VERSION` and
`XDS_HSUID_RESPONSIBLE_ORGANISATION`, but Compose does not forward them. They are sent only in
employee HSUID headers.

An explicitly blank organisation identifier in local properties stops real searches and retrievals before STS
and reports `XDS-CONFIG` in ITB; readiness and identity inspection remain available.
Malformed identifiers or unsupported schemes fail startup. Local format checks do
not establish that an organisation exists or that the identity may act for it.
After changing environment values, recreate `xds-api`; after changing the mounted
properties, restart it and start a new XDS session.

This implements NSP's [DDS Registry interface, section 4.1.2](https://www.nspop.dk/pages/viewpage.action?pageId=102375298)
and [HSUID organisation attribute](https://www.nspop.dk/display/web/HSUID%2B-%2BGuide%2Btil%2Banvendere).
DDS can validate SOR identifiers against Sores via
`sor.organization.validation.enabled`; acceptance by an environment with that
check disabled does not establish that the identifier is correct.
See the [DDS operations guide](https://www.nspop.dk/pages/releaseview.action?pageId=191500056).

Endpoint variables are `XDS_STS_URL`, `XDS_REGISTRY_URL` and `XDS_REPOSITORY_URL`.
The maintained defaults and code lists are in `xds-service/application.properties`;
`xds-service/local/application.properties` can override them. The shared
TEST1/TEST2 lists include the document types and formats published in
[MedCom XDS metadata 1.0.1](https://medcomfhir.dk/ig/xdsmetadata/artifacts.html),
including PDC (Stamkort) and its 2.0/3.0 formats. Legacy PHMR and `phmr-v2.1`
observed in TEST1 remain available. Labels and codes describe search metadata;
XDS format codes are not CDA validation releases, and an offered code does not
establish that documents are available in a registry.

`type.code.codes` and `type.code.names` are matching semicolon-separated lists.
`type.code.scheme` remains the default scheme (LOINC). Individual types can use
another scheme with, for example,
`type.code.scheme-overrides[PDC]=1.2.208.184.100.1`. The same override mechanism
covers the other MedCom document types. Existing single-scheme configurations
remain supported; unused overrides do not add options to a configured list.
The format list uses `format.code.codes`, `format.code.names` and the common
`format.code.scheme`. Preserve the published metadata code versions when editing
these lists; do not derive them from the validator release catalogue.

For an unlisted type or format, leave **both** code fields empty or select **Any**
in each field, then choose the desired document from the results. Restart
`xds-api` and start a new search session after changing the lists.

The service runs on Java 25 with IPF 6.0, Spring Boot 4.1 and SEAL 3. TEST1 still returns
RSA-SHA1-signed DGWS cards, so Compose enables `ALLOW_TEST1_LEGACY_SHA1`, retaining
signature and trust verification. Set `XDS_ALLOW_TEST1_LEGACY_SHA1=false` when the
STS uses modern signatures. The service's default outside this setup is strict.

XDS services publish no host ports. The connector exposes credential/code reads,
ITI-18 and ITI-43; registration, arbitrary retrieval IDs and consent override are
not exposed. Errors are sanitised, while the retrieved test document is included
in the session diagnostics. ITB stores test inputs and reports; use test data and
control access. Restarting the backend clears uploaded credentials and SOAP log
references; named credentials reload from their configured files.

## Build and upgrades

`xds-service/` owns the complete service, including the imported REST implementation,
GITB adapter, tests, Maven build and Dockerfile. It builds without a sibling
`ihe-xds-api` checkout or a published backend image. Successful default-branch
XDS integration runs publish `docker.io/trifork/itb-dk-extensions-xds` for amd64 and
arm64 with commit and current-head `latest` tags; bootstrap pulls published images.
The existing manual/`xds-v*` release workflow remains available. See
[container publishing](../README.md#published-container-images) for details.
See [service architecture](xds-service.md) and [build instructions](../xds-service/README.md).

When migrating an existing setup, remove legacy `COMPOSE_FILE` overrides from
`.itb.env` that select the retired separate backend jar or image; retain credential
and UID settings. Apply the combined service without restarting ITB:

```bash
docker compose --env-file get-up-and-running/.itb.env --profile xds up -d --build --no-deps --wait xds-api
ITB_ENABLE_XDS=true ITB_RUN_EXAMPLE=false ITB_FORCE_NEW_SESSION=true ./get-up-and-running/setup-itb.sh
```

Remove the old standalone `xds-connector` container after the new service is healthy.
The combined container retains that DNS alias for older definitions; newly registered
services use `http://xds-api:8080/processing?wsdl`. Restarting clears in-memory
searches, so use the new pending sessions. Previous sessions and reports are retained.

## Implementation and provenance

The REST API supports optional REST query arrays
`typeCodes` and `formatCodes`, each containing `{ "code": "...", "codeScheme": "..." }`
objects. The single-code `typeCode` and `formatCode` objects are also supported. When
both forms are supplied, their values are combined using OR and duplicates are
removed. Empty arrays add no restriction; malformed array entries are rejected.
The connector sends a single code using the original field and multiple codes
using the corresponding array. IPF encodes each array in one stored-query slot.

REST retains the epoch-millisecond fields `startFromDate`, `startToDate`,
`endFromDate` and `endToDate`. Optional string alternatives `startFromDtm`,
`startToDtm`, `endFromDtm` and `endToDtm` accept UTC XDS DTM
`YYYY[MM[DD[hh[mm[ss]]]]]`, for example `202610`. Supply only one representation
per boundary; invalid calendar dates and conflicting representations are rejected.
The GITB form accepts ISO partial dates such as `2026-10` and passes their DTM
precision into IPF's native `Timestamp` parser and query transformer. Registry
matching remains the registry's responsibility; no local expansion or filtering
approximates partial dates. Existing numeric REST callers retain second precision.

ITB's native interaction forms do not support live dependencies between fields.
The action and document selectors therefore use separate `interact` steps with a
TDL `if` branch; the document request is mandatory only in the validation branch.
The **Back to results** choice is handled by the flow and never sent for retrieval.

The code and repository selection controls use ITB's native `SELECT_MULTIPLE` input, whose result
is a comma-separated list of the displayed labels. Identity, code, repository, document and
action selections use matching values and labels so ITB's interaction reports
retain the actual choices, including on failure. Code labels include the code and
scheme; identity labels include certificate type and expiry. Commas within labels
are replaced by semicolons for ITB's list encoding, and duplicate labels receive
numbered suffixes. The connector resolves labels through its transaction's saved
choices to the original credential IDs, code objects, repository IDs and document handles; it does
not parse backend identifiers from submitted labels. Legacy ID inputs remain
supported for older test definitions. Existing sessions and reports retain their
original forms; redeploy the suite and start new sessions after changing the flow.

- The shared ITI-43 service returns original bytes and typed IPF errors. GITB attaches
  those bytes directly, preserving encoding, declarations, whitespace and locations.
  REST retains `responseBase64`, optional `includeFormattedResponse=false`, and the
  default formatted `response` field.
- `xds-service/src/main/java/com/trifork/ihexdsapi/gitb/` implements GITB
  `choices`, `search`, `filter`, `retrieve` in a processing transaction. Server-side
  opaque handles bind retrieval to the current search and its visible subset.
  Hidden document handles are rejected until the filter restores them.
- `get-up-and-running/xds-flow.xml` is inserted at packaging time by `enable-xds.py`.
  All registered testcase IDs and their validation targets are preserved.
- `get-up-and-running/setup-itb.sh` registers `$DOMAIN{xdsConnector}` as a SOAP
  processing service at `http://xds-api:8080/processing?wsdl`.

Sources: [MedCom XDS portal guide](https://svn.medcom.dk/svn/releases/Standarder/IHE/XDS-portal/XDS-portal_guide.pdf),
[service API specification](../xds-service/src/main/openapi/ihe-xds-api.yaml),
[MedCom metadata profile](https://svn.medcom.dk/svn/releases/Standarder/IHE/DK_profil_metadata/XDS%20Metadata%20for%20Document%20Sharing.%20Danish%20profile%20v.1.0.0.pdf),
[GITB processing service contract](https://www.itb.ec.europa.eu/docs/services/latest/processing/index.html),
[GITB interaction steps](https://www.itb.ec.europa.eu/docs/tdl/latest/constructs/index.html#interact).

## Verification

```bash
mvn --batch-mode --no-transfer-progress -f xds-service/pom.xml -Plint verify
python3 tests/test_xds_packaging.py
```

`xds-service/tests/compose.mock.yml` runs the actual GITB adapter with deterministic in-process
services from test sources. The fixture is absent from the production image.
The CI workflow starts a full ITB, deploys the actual XDS suite and submits real
interactions through the Java `ItbFlowIT` Failsafe suite. It exercises uploads, zero/one/multiple results, search-again,
Unique ID filtering, repository inclusion/exclusion and empty-filter recovery,
entry-type defaults and on-demand selection, saved home-community retrieval,
missing document selection, wrong-release rejection, access/registry failures and non-CDA
retrieval. Backend REST/SOAP contract tests verify original ITI-43 bytes, JSON
Base64 encoding and date/status mapping. Java connector tests additionally cover
SOAP interoperability, exact bytes including non-UTF-8 XML, date/code mapping, timeouts and invalid/expired/cross-session handles.

To avoid building the CDA dependency in XDS CI, set the repository Actions variable
`CDA_RUNTIME_IMAGE` (or workflow input `cda_runtime_image`) to a published complete
CDA service image, preferably a digest. The workflow pulls it, records the image
ID in `test-results/xds/cda-image.txt`, and builds only XDS and its fixture. A pull
failure fails the job. If no image is configured, CDA is built from the checkout.

To run against a local ITB, temporarily switch the optional backend:

```bash
docker compose -f docker-compose.yml -f xds-service/tests/compose.mock.yml --profile xds build xds-api
docker compose --env-file get-up-and-running/.itb.env -f docker-compose.yml -f xds-service/tests/compose.mock.yml --profile xds up -d --no-deps --wait xds-api
ITB_ENABLE_XDS=true ./get-up-and-running/setup-itb.sh
./get-up-and-running/setup-test-user.sh
mvn --batch-mode --no-transfer-progress -f xds-service/pom.xml -Pitb-it -Dit.test=ItbFlowIT verify
# Restore the real TEST1 backend after testing:
docker compose --env-file get-up-and-running/.itb.env --profile xds up -d --build --no-deps --wait xds-api
```

The `itb-it` profile explicitly enables these external-stack tests; ordinary
`mvn verify` does not contact ITB. `ItbFlowIT` creates separate test sessions and
preserves existing history. The setup commands update suite definitions and may
replace saved pending session slots; existing session reports remain available. Do not use
`down --volumes` on an existing installation. CI reports are in
`xds-service/target/surefire-reports/`, `xds-service/target/failsafe-reports/` and `test-results/xds/`.

`xds-service/tests/check_backend.py` checks local readiness without calling TEST1.
`check_bootstrap.py` exercises session reuse while switching upload/XDS modes;
CI runs it against its disposable ITB. Render saved test results with
`python3 xds-service/tests/report_summary.py`. The separate
[quality workflow](../.github/workflows/xds-quality.yml) enforces Spotless, compiler
warning checks, PMD, CPD, coverage and self-contained Sonar Java analysis before
integration or publication; see the [build guide](../xds-service/README.md).
