# Local ITB bootstrap

Scripts and test definitions that stand up the Interoperability Test Bed (ITB) locally with the CDA validator wired in. The normal entry point is `./get-up-and-running/start.sh` from the repository root. See the root `README.md` for prerequisites, addresses and everyday use, and `docs/xds.md` for the XDS variant.

## Scripts

| File | What it does | Used by |
| --- | --- | --- |
| `start.sh` | Generates the ITB automation master key on first run, pulls published Docker Hub images and starts Compose, waits for readiness, then runs the two setup scripts below. `ITB_ENABLE_XDS=true` adds XDS; `ITB_BUILD_FROM_SOURCE=true` builds local images; `ITB_HTTPS_HOST` adds HTTPS and reports the public UI URL. | Users, root `README.md`, `tests/test_startup.py` |
| `compose.published.yml` | Replaces local service images with published Docker Hub images and removes build definitions; supports per-service tag/digest overrides while retaining stock ITB pins and volumes. | `start.sh` by default |
| `compose.https.yml` | Adds pinned Caddy, persistent certificates, public HTTPS ports and URLs, forwarded-header support for CDA, and loopback-only HTTP bootstrap ports. | `start.sh` when `ITB_HTTPS_HOST` is set |
| `Caddyfile` | Routes HTTPS to the UI gateway on 9000, callbacks on 8080, and the validator on 8080 via public port 8443; automatically obtains and renews certificates, sets one-year HSTS on both HTTPS endpoints and preserves application CSP headers. | `compose.https.yml` |
| `setup-itb.sh` | Configures ITB through its REST API: domain, community, specification, actor, the `cdaValidator` service and optionally `xdsConnector`, packages and deploys the release test suite (plus the `xds-lookup` suite when XDS is enabled), runs the temporary connection check, and creates or reuses one pending session per release and one for the XDS lookup. Saves API keys and session IDs to `.itb-bootstrap.env`. | `start.sh`, `xds-integration.yml` |
| `setup-test-user.sh` | Logs in as the ITB admin, creates the `cda-test@itb` user and its organisation, replaces the one-time password and verifies the release sessions are visible to that user. Saves credentials to `.itb-users.env`. | `start.sh`, `xds-integration.yml` |
| `reset.sh` | Removes containers, volumes, test history and all generated `.itb*.env` files, then runs `start.sh`. Destructive by design. | Developers only |
| `package-test-suite.sh` | Zips `test-suite/`, `setup-check/`, `xds-lookup/` or `xds-upload/` into an ITB test suite archive. With `ITB_ENABLE_XDS=true` it calls `enable-xds.py` on the upload suite first. | `setup-itb.sh`, `tests/test_xds_packaging.py` |
| `enable-xds.py` | Inserts the shared flow from `xds-flow.xml` into every staged release test so the user can choose between local upload and XDS retrieval, and passes the release ID so the search preselects that release's type and format code. Preserves test case IDs. | `package-test-suite.sh` |
| `session_catalogue.py` | Maps each release in `rulesets.json` to its deployed test case index and a durable session variable name such as `ITB_PHMR_1_3_SESSION_ID`. | `setup-itb.sh`, `setup-test-user.sh`, `tests/test_session_catalogue.py` |
| `session-survived-restart.py` | Decides whether a pending session predates the current engine start; accepts ISO timestamps and ITB 1.30.2's default UTC display format, with second-precision comparison and rejection of missing/invalid timestamps. | `setup-itb.sh`, `tests/test_xds_packaging.py` |

## Test definitions

| Path | Contents |
| --- | --- |
| `test-suite/` | The deployed GITB Test Description Language (TDL) suite: one manual upload test per registered release. `tests/check-rulesets.py` enforces the one-to-one mapping. |
| `setup-check/` | A temporary automated suite that validates a bundled PHMR sample to prove ITB can reach the validator. Deployed, run and removed during setup. |
| `xds-lookup/` | Separate suite deployed only with `ITB_ENABLE_XDS=true`: one test that takes a test CPR, a document unique ID and an optional registry, searches DDS, and retrieves the document (a CDA or any other file) without release selection or validation. For a CDA its last step attaches the XML so the UI extension's **View CDA** renders it with the stylesheet; any other file is attached as it is. Kept outside `test-suite/` because `enable-xds.py` and `session_catalogue.py` assume one upload test per release. Its session ID is saved as `ITB_XDS_LOOKUP_SESSION_ID`. |
| `xds-upload/` | Separate suite deployed only with `ITB_ENABLE_XDS=true`: one test that uploads a document (a CDA, or any other file or pasted contents) to DDS (ITI-41), with metadata read from a CDA or given by the uploader, asks for a screenshot showing the producer's system found it, then optionally deprecates the document (ITI-57). Writes to the chosen DDS test environment. Its session ID is saved as `ITB_XDS_UPLOAD_SESSION_ID` and its test case key as `ITB_XDS_UPLOAD_TEST_CASE_API_KEY`. |
| `xds-flow.xml` | The TDL steps spliced into each release test when XDS is enabled: source choice, registry selection, route-specific form preparation, valid MOCES defaults for DDS and FOCES defaults for the short SFSK form with optional PDC version, general DDS filters with UTC year-to-second picker metadata and partial-date guidance and entry-type multi-select, and search/retrieval error guards. |

## Generated state

`.itb.env`, `.itb-bootstrap.env`, `.itb-users.env` and `build/` are created by the scripts, hold credentials and session IDs, and are git-ignored. Delete them only through `reset.sh`.
