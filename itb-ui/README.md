# CDA preview in ITB reports

**View CDA** beside an XML attachment renders its header, narrative and structured
entries through `/cda-preview`. Preview preserves original bytes and validation
findings.

**Annotated CDA** beside **View CDA** appears for an XML attachment whose step report has an error or
warning. It sends the attachment's original bytes and the step report's findings, unchanged, to
`/cda-annotate` and saves the CDA the validator service returns, with each finding added as an XML comment
before the element it concerns. The original attachment and report are not changed, and nothing is
validated again. See the [validator's annotation service](../cda-validator/README.md#annotated-cda).

Validation reports show **Click an error or warning for more details** above
selectable findings when errors or warnings are visible.

Findings with the same severity, assertion ID, description and test are shown as
one card with an occurrence count. **Show N locations** lists each location, and
selecting a line opens the original XML there, as for an ungrouped finding. A
finding that occurs once looks as before. Summary counts remain per finding, and
the severity toggles still apply. Only the display is grouped; reports and the
validator output are unchanged.

Interaction dialogs keep their title and action buttons inside the viewport while
long forms scroll internally. Opening and closing an interaction has no slide/fade
animation, and initial text-field focus does not scroll the dialog. This applies to
both running tests and pending interactions opened from session history.

DDS service start/stop filters offer Year, Month, Day, Hour, Minute and Second
precision, using calendar/time controls where supported by the browser. Year uses
a four-digit field; hour precision requires minutes `00`. Changing precision clears
the value to avoid silently changing a boundary. TDL text requests opt in with
`mimeType="text/plain;format=date-time;timezone=UTC"`. Clock values are UTC without
browser timezone conversion. Submission retains partial dates, adds `Z` to full
second timestamps, preserves empty bounds and checks native validity. Other text
fields keep their normal behaviour.

Batch execution keeps a failed or stopped test visible, including its session ID,
log and reports. **Start next test** explicitly prepares and starts the next
selected test. **Continue automatically** applies only after success; disabling
it also pauses between successful tests. This prevents a failed search from
immediately disappearing behind a new test's document-source form.

## Build and load

The gateway downloads the checksum-pinned ITB release source in `upstream.json`,
adds the preview control to the Angular component and template, then runs `npm ci`
and the upstream production build. The TypeScript extension is compiled together
with ITB. Stock ITB images remain unchanged.

Compose passes its `gitb-ui` image pin to the build using a YAML anchor. The build
rejects a mismatch with the reviewed source/image pair in `upstream.json`.
Update both pins together when upgrading ITB. The reviewed pair currently uses
ITB 1.30.4, which keeps the 1.30.2 fixes for multi-select interactions.

`get-up-and-running/start.sh` pulls the published gateway from Docker Hub.
Use `ITB_BUILD_FROM_SOURCE=true` to build the checkout instead. To build and update
only the gateway during development:

```bash
docker compose --env-file get-up-and-running/.itb.env up -d --build --no-deps gitb-ui-gateway
```

Reload the browser after deployment. No host asset preparation is needed.
The gateway serves `/assets/build/`, preserves ITB APIs and WebSockets, and
forwards `/cda-preview` and `/cda-annotate` to the CDA service on the same origin. ITB API keys,
cookies and authorization headers are stripped from those requests.
Each of the two is capped per client address at 2 requests/s (burst 10) and 4
concurrent requests; excess requests get the service's text/plain 429 busy
message. `/cda-annotate` takes bodies up to 24 MiB (a 10 MiB document in Base64). Behind Caddy all requests share Caddy's address, so the caps apply
gateway-wide. ITB routes are not limited. The gateway adds `frame-src 'self'` to
ITB's Content-Security-Policy only when ITB sets no `frame-src`. The image
health check requests the gateway's own `/gateway-health` (204), so it does not
depend on ITB or the renderer being up.
The optional HTTPS Compose overlay terminates TLS in Caddy; the gateway preserves
its HTTPS forwarding header for ITB while retaining WebSocket upgrades. Its HTTP
host port is loopback-only in that configuration. See the root README for setup.

## Provenance and verification

The image records the upstream source/image pins, npm lockfile hash, extension
input hashes and served asset hashes at `/itb-extension/provenance.json`.
Upstream licence notices are copied from the verified source archive, and Angular
includes third-party notices with its compiled assets.
The frontend is part of [ISAITB/gitb](https://github.com/ISAITB/gitb), licensed EUPL.
The Nginx runtime runs as UID 101. It is built on the official `nginx` image with the same
unprivileged changes as `nginxinc/nginx-unprivileged` (`gateway-base` stage in the Dockerfile),
because that image trails new nginx releases by days. Move back to it once it publishes the
nginx release pinned here; follow [nginx.org](https://nginx.org/) for security releases.
Its tag accompanies the immutable digest so Docker DX identifies the correct image variant;
Sonar S8431 prefers only one.

```bash
cd itb-ui
npm ci
npx playwright install chromium
ITB_PREVIEW_TEST_URL=http://localhost:9000 \
CDA_PREVIEW_TEST_URL=http://localhost:8091/cda-dk/preview npm test
```

Docker provides Node for the frontend build; host Node 24+ (`engines` in
`package.json`) is only needed for browser tests. Without environment variables,
`npm test` runs the self-contained tests: the preview module, and
`tests/gateway.spec.js`, which applies the **View CDA** patch to a verbatim copy
of the pinned upstream report viewer (`tests/fixtures/itb-<version>/`; refresh it
when upgrading ITB), evaluates the Nginx CSP map and checks that `.dockerignore`
and the `manifest.mjs` provenance inputs list the same files. The URLs enable
tests of provenance, served assets, startup, CSP and the deployed renderer.
`tests/interactions.spec.js` additionally signs in with the provisioned test user
and creates, runs and stops its own synthetic sessions, which remain in that ITB's
history. It therefore also requires `ITB_INTERACTION_TESTS=1`, or `CI=true` as set
by GitHub Actions; never enable it against an ITB whose history matters. It verifies
DDS/SFSK identity defaults and form submission through retrieval and validation,
then opens the real validation step report and clicks the patched **View CDA**
button to check the sandboxed preview. It uses `ITB_STATE_FILE` and
`ITB_USER_STATE_FILE` when set, otherwise the ignored bootstrap/user state files.
The batch regression also exercises the live execution page: invalid CPR fails
locally, the failed session remains visible, and only **Start next test** creates
the next session. Run the complete file against the isolated fixture stack, not
a live NSP backend. Date-picker regressions verify all six precisions, UTC submission, invalid years,
clearing and reset in Copenhagen and New York browser timezones; they reject the
CPR locally before any NSP query. Review the source extension and verify real report
attachments when upgrading ITB.

Successful default-branch XDS integration publishes
`docker.io/trifork/itb-dk-extensions-itb-ui:sha-<full-commit-SHA>` for amd64/arm64,
with build provenance and SBOM attestations. `latest` advances only for the
current default-branch head. The publisher reads the UI pin from Compose too.

To remove the extension, stop/remove the gateway and restore port `9000:9000` on
`gitb-ui`, then recreate that service. Preserve all data volumes.
