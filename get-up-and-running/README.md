# Local ITB bootstrap

Scripts and test definitions that stand up the Interoperability Test Bed (ITB) locally with the CDA validator wired in. The normal entry point is `./get-up-and-running/start.sh` from the repository root. See the root `README.md` for prerequisites, addresses and everyday use, and `docs/xds.md` for the XDS variant.

## Scripts

| File | What it does | Used by |
| --- | --- | --- |
| `start.sh` | Generates the ITB automation master key on first run, pulls published Docker Hub images and starts Compose, waits for readiness, then runs the two setup scripts below. `ITB_ENABLE_XDS=true` adds XDS; `ITB_BUILD_FROM_SOURCE=true` builds local images; `ITB_HTTPS_HOST` adds HTTPS and reports the public UI URL, and passes the ITB admin sign-in from the ignored `.itb-users.env` to the proxy for the uploads page. | Users, root `README.md`, `tests/test_startup.py` |
| `compose.published.yml` | Replaces local service images with published Docker Hub images and removes build definitions; supports per-service tag/digest overrides while retaining stock ITB pins and volumes. | `start.sh` by default |
| `compose.https.yml` | Adds pinned Caddy, persistent certificates, public HTTPS ports and URLs, forwarded-header support for CDA, loopback-only HTTP bootstrap ports, the uploads page's allowed host, and the Caddy entrypoint with the admin sign-in. | `start.sh` when `ITB_HTTPS_HOST` is set |
| `Caddyfile` | Routes HTTPS to the UI gateway on 9000, callbacks on 8080, and the validator on 8080 via public port 8443; automatically obtains and renews certificates, sets one-year HSTS on both HTTPS endpoints (also on errors Caddy raises itself) and preserves application CSP headers. Also routes `/xds-uploads/` to `xds-api:8082` behind basic authentication, without the sign-in or ITB cookies. | `compose.https.yml` |
| `https-proxy-entrypoint.sh` | Starts Caddy: hashes the ITB admin password with Caddy's bcrypt, writes only the hash to the sign-in snippet the Caddyfile imports, and keeps the uploads page closed (random password) when no usable sign-in was passed. | `compose.https.yml`, `tests/test_https_proxy.py` |
| `setup-itb.sh` | Configures ITB through its REST API: domain, community, specification, actor, the `cdaValidator` service and optionally `xdsConnector`, packages and deploys the release test suite (plus the `xds-lookup` suite when XDS is enabled), runs the temporary connection check, and creates or reuses one pending session per release and one for the XDS lookup. Saves API keys and session IDs to `.itb-bootstrap.env`. | `start.sh`, `xds-integration.yml` |
| `setup-test-user.sh` | Logs in as the ITB admin, creates the `cda-test@itb` user and its organisation, replaces the one-time password and verifies the release sessions are visible to that user. Saves credentials to `.itb-users.env`. | `start.sh`, `xds-integration.yml` |
| `reset.sh` | Removes containers, volumes, test history and all generated `.itb*.env` files, then runs `start.sh`. Destructive by design. | Developers only |
| `package-test-suite.sh` | Zips `test-suite/`, `setup-check/`, `xds-lookup/` or `xds-upload/` into an ITB test suite archive. With `ITB_ENABLE_XDS=true` it calls `enable-xds.py` on the upload suite first; for `xds-upload/` it always calls `typed-xds-upload.py`. | `setup-itb.sh`, `tests/test_xds_packaging.py` |
| `enable-xds.py` | Inserts the shared flow from `xds-flow.xml` into every staged release test so the user can choose between local upload and XDS retrieval, and passes the release ID so the search preselects that release's type and format code. Preserves test case IDs. | `package-test-suite.sh` |
| `session_catalogue.py` | Maps each release in `rulesets.json` to its deployed test case index and a durable session variable name such as `ITB_PHMR_1_3_SESSION_ID`. `--uploads` lists the typed DDS upload slots instead (index from 1, variables such as `ITB_XDS_UPLOAD_PHMR_1_3_SESSION_ID`, test case IDs such as `upload-phmr_v1_3-to-xds`). |
| `typed-xds-upload.py` | Generates one `upload-<release>-to-xds` test per release from the generic upload test when `xds-upload/` is packaged: the document is a required CDA upload, validated against that exact release through `$DOMAIN{cdaValidator}` before any DDS preparation or ITI-41, and a failing report stops the test; the release preselects the format code; the generic test's new-document-ID option carries over. Appends the tests to the suite after the generic one. | `setup-itb.sh`, `setup-test-user.sh`, `tests/test_session_catalogue.py` |
| `session-survived-restart.py` | Decides whether a pending session predates the current engine start; accepts ISO timestamps and ITB 1.30.2's default UTC display format, with second-precision comparison and rejection of missing/invalid timestamps. | `setup-itb.sh`, `tests/test_xds_packaging.py` |

## Test definitions

| Path | Contents |
| --- | --- |
| `test-suite/testSuite.xml` | Deployed GITB TDL suite (`cda-dk-validator-example`) listing one manual upload test per registered release; `tests/check-rulesets.py` enforces the one-to-one mapping. |
| `test-suite/testCases/validate-apd_v2_0_1-manual.xml` | Manual upload test validating against release `apd.v2.0.1`. |
| `test-suite/testCases/validate-cpd_v2_0_0-manual.xml` | Manual upload test validating against release `cpd.v2.0.0`. |
| `test-suite/testCases/validate-pdc_v2_0-manual.xml` | Manual upload test validating against release `pdc.v2.0`. |
| `test-suite/testCases/validate-pdc_v3_0_0-manual.xml` | Manual upload test validating against release `pdc.v3.0.0`. |
| `test-suite/testCases/validate-phad_v1_0_1-manual.xml` | Manual upload test validating against release `phad.v1.0.1`. |
| `test-suite/testCases/validate-phmr_v1_3-manual.xml` | Manual upload test validating against release `phmr.v1.3`. |
| `test-suite/testCases/validate-phmr_v2_1_0-manual.xml` | Manual upload test validating against release `phmr.v2.1.0`. |
| `test-suite/testCases/validate-pmr_v2_0_0-manual.xml` | Manual upload test validating against release `pmr.v2.0.0`. |
| `test-suite/testCases/validate-prf_v3_0_0-manual.xml` | Manual upload test validating against release `prf.v3.0.0`. |
| `test-suite/testCases/validate-pscr_v2_0_0-manual.xml` | Manual upload test validating against release `pscr.v2.0.0`. |
| `test-suite/testCases/validate-qfdd_v1_2-manual.xml` | Manual upload test validating against release `qfdd.v1.2`. |
| `test-suite/testCases/validate-qrd_v1_3_2-manual.xml` | Manual upload test validating against release `qrd.v1.3.2`. |
| `setup-check/testSuite.xml` | Temporary automated suite proving ITB can reach the validator; deployed, run and removed during setup. |
| `setup-check/testCases/check-cda-validator-connection.xml` | Validates a bundled PHMR sample against `phmr.v2.1.0` through `$DOMAIN{cdaValidator}`. |
| `xds-lookup/testSuite.xml` | Suite deployed only with `ITB_ENABLE_XDS=true`; kept outside `test-suite/` because `enable-xds.py` and `session_catalogue.py` assume one upload test per release. Session ID saved as `ITB_XDS_LOOKUP_SESSION_ID`. |
| `xds-lookup/testCases/lookup-cda-in-xds.xml` | Takes a test CPR, document unique ID and optional registry, searches DDS and retrieves the document without validation; a CDA is attached as XML for **View CDA**, other files as they are. |
| `xds-upload/testSuite.xml` | Suite deployed only with `ITB_ENABLE_XDS=true`. Lists the generic test only; packaging adds one validated-first test per release (see `typed-xds-upload.py`). Generic session ID saved as `ITB_XDS_UPLOAD_SESSION_ID`, its test case key as `ITB_XDS_UPLOAD_TEST_CASE_API_KEY`; typed session IDs as `ITB_XDS_UPLOAD_<PROFILE>_<VERSION>_SESSION_ID`. |
| `xds-upload/testCases/upload-cda-to-xds.xml` | The generic test, which does no validation and is the template for the typed tests. Uploads a document or pasted contents to DDS (ITI-41) with metadata from a CDA or the uploader, asks for a screenshot showing the producer system found it, then optionally deprecates it (ITI-57). The confirm step offers, on by default, a new random document ID for a CDA (root kept, extension a UUID suggested per upload and editable). Writes to the chosen DDS test environment. |
| `xds-flow.xml` | The TDL steps spliced into each release test when XDS is enabled: source choice, registry selection, route-specific form preparation, valid MOCES defaults for DDS and FOCES defaults for the short SFSK form with optional PDC version, general DDS filters with UTC year-to-second picker metadata and partial-date guidance and entry-type multi-select, and search/retrieval error guards. |

## Generated state

`.itb.env`, `.itb-bootstrap.env`, `.itb-users.env` and `build/` are created by the scripts, hold credentials and session IDs, and are git-ignored. Delete them only through `reset.sh`.
