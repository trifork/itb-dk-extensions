import {test, expect} from '@playwright/test';
import {execFileSync} from 'node:child_process';
import {fileURLToPath} from 'node:url';

const root = fileURLToPath(new URL('../../', import.meta.url));
const base = process.env.ITB_PREVIEW_TEST_URL;
// These tests sign in as the provisioned test user and create, run and stop sessions,
// which stay in that ITB's history. A URL alone must not run them against a developer's
// stack: they need the disposable CI stack (GitHub Actions sets CI=true) or explicit opt-in.
const interactive = Boolean(base) && (process.env.CI === 'true' || process.env.ITB_INTERACTION_TESTS === '1');
const optIn = 'Set ITB_PREVIEW_TEST_URL and ITB_INTERACTION_TESTS=1 to run against a disposable synthetic ITB stack; these tests add sessions to its history';
function state(path) {
  // Parse saved shell quoting as data, without sourcing secrets into a shell.
  return JSON.parse(execFileSync('python3', ['-c', `import json,shlex,sys
from pathlib import Path
print(json.dumps({k:' '.join(shlex.split(v)) for line in Path(sys.argv[1]).read_text().splitlines() if '=' in line for k,v in [line.split('=',1)]}))`, path]));
}

for (const stamkort of [false, true]) {
  test(`guided ${stamkort ? 'Stamkort' : 'DDS'} search keeps controls visible and submits the selected values`, async ({page, request}) => {
    test.skip(!interactive, optIn);
    test.setTimeout(stamkort ? 180000 : 270000);
    const saved = state(process.env.ITB_STATE_FILE || root + 'get-up-and-running/.itb-bootstrap.env');
    const users = state(process.env.ITB_USER_STATE_FILE || root + 'get-up-and-running/.itb-users.env');
    const headers = {ITB_API_KEY: saved.ITB_ORGANISATION_API_KEY};
    const started = await request.post(`${base}/api/rest/tests/start`, {headers, data: {
      system: saved.ITB_SYSTEM_API_KEY, actor: saved.ITB_ACTOR_API_KEY,
      testCase: [saved.ITB_INTERACTIVE_TEST_CASE_API_KEY], waitForCompletion: false,
    }});
    expect(started.ok()).toBeTruthy();
    const session = (await started.json()).createdSessions[0].session;
    try {
      await page.goto(`${base}/app#/login`);
      await page.locator('#username').fill(users.ITB_TEST_USERNAME);
      await page.locator('#password').fill(users.ITB_TEST_PASSWORD);
      await page.getByRole('button', {name: /Log in/}).click();
      // ITB renders a placeholder /tests/-1 link until the organisation id has loaded.
      const sessionsLink = page.locator('a[href*="/organisation/tests/"]:not([href$="/-1"])').first();
      await expect(sessionsLink).toBeAttached();
      const path = await sessionsLink.getAttribute('href');
      await page.goto(`${base}/app${path}?session=${session}`);
      const dialog = page.getByRole('dialog');
      async function openPending(title) {
        await expect(async () => {
          await page.reload();
          await page.getByRole('button', {name: /View pending interaction/}).click({timeout: 2000});
        }).toPass({timeout: 30000, intervals: [1000]});
        await expect(dialog.locator('.modal-title')).toHaveText(title);
      }
      async function submit() {
        const response = page.waitForResponse(res => /\/provide(admin)?$/.test(new URL(res.url()).pathname));
        await dialog.getByRole('button', {name: /Submit/}).click();
        const sent = await response;
        expect(sent.ok()).toBeTruthy();
        await expect(dialog).toHaveCount(0);
      }
      await openPending('Document source');
      await dialog.getByLabel('Document source').selectOption({label: 'IHE XDS (DDS) retrieval'});
      await submit();
      await openPending('Choose XDS registry');
      await dialog.getByLabel('Registry', {exact: false}).selectOption({label: stamkort ? 'Synthetic Stamkort' : 'Synthetic registry One'});
      await submit();
      await openPending(stamkort ? 'Find Stamkort in SFSK' : 'Find in XDS');
      // Covers the large first search form at the default 720px test viewport.
      const geometry = await dialog.evaluate(element => ({
        titleTop: element.querySelector('.modal-title').getBoundingClientRect().top,
        footerBottom: element.querySelector('.modal-footer').getBoundingClientRect().bottom,
        viewport: window.innerHeight,
        windowScroll: window.scrollY,
        outerScroll: element.scrollTop,
      }));
      expect(geometry.titleTop).toBeGreaterThanOrEqual(0);
      expect(geometry.footerBottom).toBeLessThanOrEqual(geometry.viewport);
      expect(geometry.outerScroll).toBe(0);
      const patientField = dialog.getByLabel('Test CPR (10 digits)', {exact: false});
      await patientField.fill('2512489996');
      if (stamkort) {
        await expect(dialog.locator('input,select')).toHaveCount(3);
        await expect(dialog.getByLabel('Signing identity', {exact: false}).locator('option:checked')).toContainText('System fixture');
        await expect(dialog.getByLabel('Stamkort version (optional)').locator('option:checked')).toHaveText('Any');
      } else {
        const identity = dialog.getByLabel('Signing identity', {exact: false});
        await expect(identity.locator('option:checked')).toContainText('Synthetic test professional');
        const entryField = dialog.getByLabel('Document entry type (multiple allowed)', {exact: false});
        await expect(entryField.locator('option:checked')).toHaveCount(2);
        await dialog.getByLabel('Type code (multiple allowed)').selectOption({label: 'Any'});
        await dialog.getByLabel('Format code (multiple allowed)').selectOption({label: 'Any'});
      }
      const submitted = page.waitForRequest(req => /\/provide(admin)?$/.test(new URL(req.url()).pathname));
      await submit();
      const input = JSON.parse(new URLSearchParams((await submitted).postData()).get('inputs'));
      expect(input[0].value).toBe('2512489996');
      if (!stamkort) expect(input[2].value).toBe('Stable (stored document),On-demand (generated on retrieval)');
      await openPending('XDS documents');
      const actions = dialog.getByLabel('Next step', {exact: false});
      await actions.selectOption({label: (await actions.locator('option').allTextContents()).find(value => value.startsWith('View documents and choose one'))});
      await submit();
      await openPending('Select XDS document');
      const documents = dialog.getByLabel('Document', {exact: false});
      await documents.selectOption({label: (await documents.locator('option').allTextContents()).find(value => value.includes('phmr-2.1.0'))});
      await submit();
      await openPending('PHMR-DK 2.1.0 validation completed');
      const finalised = page.waitForResponse(res => /\/provide(admin)?$/.test(new URL(res.url()).pathname));
      await dialog.getByRole('button', {name: /Close/}).click();
      expect((await finalised).ok()).toBeTruthy();
      await expect.poll(async () => {
        const response = await request.post(`${base}/api/rest/tests/status`, {headers, data: {session: [session], withLogs: false, withReports: false}});
        return (await response.json()).sessions[0].result;
      }, {timeout: 60000}).toBe('SUCCESS');
      if (!stamkort) await test.step('View CDA in the validation step report renders the sandboxed preview', async () => {
        // The CDA validator's step report carries the validated XML as a context item, which
        // the patched any-content-view offers as View CDA. This uses ITB's real report UI.
        // ITB 1.30.4 sequence-diagram-message: clickable .with-report wrapper, step text in .title-text.
        const validation = page.locator('.with-report').filter({
          has: page.locator('.title-text', {hasText: /^\s*Validate PHMR-DK 2\.1\.0\s*$/}),
        });
        const stepReport = page.getByRole('dialog').filter({has: page.locator('.modal-title', {hasText: 'Step report'})});
        await expect(async () => {
          await page.reload();
          await validation.first().click({timeout: 2000});
          await expect(stepReport).toBeVisible({timeout: 5000});
        }).toPass({timeout: 30000, intervals: [1000]});
        const viewCda = stepReport.getByRole('button', {name: 'View CDA', exact: true});
        await expect(viewCda.first()).toBeVisible();
        const sent = page.waitForRequest(req => new URL(req.url()).pathname === '/cda-preview');
        const answered = page.waitForResponse(res => new URL(res.url()).pathname === '/cda-preview');
        await viewCda.first().click();
        const previewRequest = await sent;
        expect(previewRequest.method()).toBe('POST');
        // Chromium does not always expose Blob request bodies to Playwright (postDataBuffer() is
        // then null). The renderer rejects anything but a CDA ClinicalDocument with 400, so the
        // 200 text/html response asserted below proves the original XML was sent.
        const body = previewRequest.postDataBuffer();
        if (body) expect(body.toString('utf8')).toContain('ClinicalDocument');
        // credentials: 'omit' keeps ITB's session cookie and token away from the renderer.
        expect(await previewRequest.headerValue('cookie')).toBeNull();
        expect(await previewRequest.headerValue('authorization')).toBeNull();
        const previewResponse = await answered;
        expect(previewResponse.status()).toBe(200);
        expect(previewResponse.headers()['content-type']).toMatch(/^text\/html/);
        const preview = page.getByRole('dialog', {name: 'CDA document preview'});
        const frame = preview.locator('iframe');
        await expect(frame).toBeVisible({timeout: 60000});
        await expect(frame).toHaveAttribute('sandbox', '');
        await expect(frame).toHaveAttribute('referrerpolicy', 'no-referrer');
        await expect(preview.frameLocator('iframe').locator('body')).toContainText(/\S/);
        await preview.getByRole('button', {name: 'Close preview'}).click();
        await expect(preview).toHaveCount(0);
        await expect(stepReport).toBeVisible();
      });
    } finally {
      const auth = await request.post(`${base}/api/oauth/access_token`, {form: {email: users.ITB_ADMIN_USERNAME, password: users.ITB_ADMIN_PASSWORD}});
      const token = (await auth.json()).access_token;
      await request.post(`${base}/api/tests/${session}/stop`, {headers: {Authorization: `Bearer ${token}`}, form: {}});
    }
  });
}

test('failed batch search stays visible until Start next test is chosen', async ({page, request}) => {
  test.skip(!interactive, optIn);
  test.setTimeout(90000);
  const saved = state(process.env.ITB_STATE_FILE || root + 'get-up-and-running/.itb-bootstrap.env');
  const users = state(process.env.ITB_USER_STATE_FILE || root + 'get-up-and-running/.itb-users.env');
  const sessions = [];
  const initiated = response => response.request().method() === 'POST' && /\/initiate$/.test(new URL(response.url()).pathname);
  page.on('response', async response => {
    if (initiated(response)) sessions.push((await response.json()).value);
  });
  // Recorded when sent, so a pending initiation counts before its response arrives.
  let initiations = 0;
  page.on('request', request => {
    if (request.method() === 'POST' && /\/initiate$/.test(new URL(request.url()).pathname)) initiations++;
  });
  // Time flows normally until runFor below fires the page's timers on demand.
  await page.clock.install();
  try {
    await page.goto(`${base}/app#/login`);
    await page.locator('#username').fill(users.ITB_TEST_USERNAME);
    await page.locator('#password').fill(users.ITB_TEST_PASSWORD);
    await page.getByRole('button', {name: /Log in/}).click();
    const statements = page.locator('a[href*="/organisation/conformance/"]');
    await expect(statements).toBeAttached();
    await statements.click();
    const statement = page.locator('a[href*="/actor/"]');
    await expect(statement).toBeAttached();
    await page.goto(`${base}/app${await statement.getAttribute('href')}`);
    await page.locator('.testSuiteControls button.btn-primary').click();
    await expect(page.getByRole('button', {name: /Start$/})).toBeEnabled();
    await page.getByRole('button', {name: /Start$/}).click();
    const dialog = page.getByRole('dialog');
    await expect(dialog.locator('.modal-title')).toHaveText('Document source');
    await dialog.getByLabel('Document source').selectOption({label: 'IHE XDS (DDS) retrieval'});
    await dialog.getByRole('button', {name: /Submit/}).click();
    await expect(dialog.locator('.modal-title')).toHaveText('Choose XDS registry');
    const registry = dialog.getByLabel('Registry', {exact: false});
    const label = (await registry.locator('option').allTextContents()).find(value => value.includes('Stamkort'));
    await registry.selectOption({label});
    await dialog.getByRole('button', {name: /Submit/}).click();
    await expect(dialog.locator('.modal-title')).toHaveText('Find Stamkort in SFSK');
    // This fails local input validation before any call to NSP, even on a live bench.
    await dialog.getByLabel('Test CPR (10 digits)', {exact: false}).fill('invalid');
    await dialog.getByRole('button', {name: /Submit/}).click();
    await expect(page.getByRole('button', {name: /Start next test/})).toBeVisible();
    await expect(dialog).toHaveCount(0);
    await expect(page.locator('.test-case-container').first()).toBeVisible();
    const headers = {ITB_API_KEY: saved.ITB_ORGANISATION_API_KEY};
    await expect.poll(async () => {
      const response = await request.post(`${base}/api/rest/tests/status`, {headers, data: {session: [sessions[0]], withLogs: false, withReports: false}});
      return (await response.json()).sessions[0].result;
    }).toBe('FAILURE');
    // Upstream used a one-second timer to prepare/start the next test and hide this failure.
    // Fire every page timer due in the next 10 s instead of waiting in real time: a timer
    // that advances the batch replaces Start next test as soon as it runs.
    await page.clock.runFor(10000);
    await expect(page.getByRole('button', {name: /Start next test/})).toBeVisible();
    await expect(page.locator('.test-case-container').first()).toBeVisible();
    expect(initiations).toBe(1);
    expect(sessions).toHaveLength(1);
    await page.getByRole('button', {name: /Start next test/}).click();
    await expect(dialog.locator('.modal-title')).toHaveText('Document source');
    expect(sessions).toHaveLength(2);
    expect(sessions[1]).not.toBe(sessions[0]);
  } finally {
    const auth = await request.post(`${base}/api/oauth/access_token`, {form: {email: users.ITB_ADMIN_USERNAME, password: users.ITB_ADMIN_PASSWORD}});
    const token = (await auth.json()).access_token;
    for (const session of sessions) {
      await request.post(`${base}/api/tests/${session}/stop`, {headers: {Authorization: `Bearer ${token}`}, form: {}});
    }
  }
});

for (const timezoneId of ['Europe/Copenhagen', 'America/New_York']) {
  test.describe(`UTC date pickers in ${timezoneId}`, () => {
    test.use({timezoneId});
    for (const scenario of [
      {name: 'seconds', precision: ['second', 'second', 'second', 'second'],
       values: ['2026-03-29T02:30', '2026-03-29T03:30:45', '', '2026-10-25T02:30'],
       expected: ['2026-03-29T02:30:00Z', '2026-03-29T03:30:45Z', '', '2026-10-25T02:30:00Z']},
      {name: 'year, month, day and hour', precision: ['year', 'month', 'day', 'hour'],
       values: ['2026', '2026-10', '2028-02-29', '2028-03-26T02:00'],
       expected: ['2026', '2026-10', '2028-02-29', '2028-03-26T02']},
      {name: 'minute and open bounds', precision: ['minute', 'year', 'month', 'day'],
       values: ['2026-03-29T02:30', '', '', ''],
       expected: ['2026-03-29T02:30', '', '', '']},
    ]) {
      test(`DDS date filters submit UTC values: ${scenario.name}`, async ({page, request}) => {
        test.skip(!interactive, optIn);
        test.setTimeout(90000);
        const saved = state(process.env.ITB_STATE_FILE || root + 'get-up-and-running/.itb-bootstrap.env');
        const users = state(process.env.ITB_USER_STATE_FILE || root + 'get-up-and-running/.itb-users.env');
        const started = await request.post(`${base}/api/rest/tests/start`, {
          headers: {ITB_API_KEY: saved.ITB_ORGANISATION_API_KEY},
          data: {system: saved.ITB_SYSTEM_API_KEY, actor: saved.ITB_ACTOR_API_KEY,
            testCase: [saved.ITB_INTERACTIVE_TEST_CASE_API_KEY], waitForCompletion: false},
        });
        expect(started.ok()).toBeTruthy();
        const session = (await started.json()).createdSessions[0].session;
        try {
          await page.goto(`${base}/app#/login`);
          await page.locator('#username').fill(users.ITB_TEST_USERNAME);
          await page.locator('#password').fill(users.ITB_TEST_PASSWORD);
          await page.getByRole('button', {name: /Log in/}).click();
          // ITB renders a placeholder /tests/-1 link until the organisation id has loaded.
          const sessionsLink = page.locator('a[href*="/organisation/tests/"]:not([href$="/-1"])').first();
          await expect(sessionsLink).toBeAttached();
          await page.goto(`${base}/app${await sessionsLink.getAttribute('href')}?session=${session}`);
          const dialog = page.getByRole('dialog');
          async function openPending(title) {
            await expect(async () => {
              await page.reload();
              await page.getByRole('button', {name: /View pending interaction/}).click({timeout: 2000});
            }).toPass({timeout: 30000, intervals: [1000]});
            await expect(dialog.locator('.modal-title')).toHaveText(title);
          }
          async function submit() {
            const response = page.waitForResponse(res => /\/provide(admin)?$/.test(new URL(res.url()).pathname));
            await dialog.getByRole('button', {name: /Submit/}).click();
            const sent = await response;
            expect(sent.ok()).toBeTruthy();
            await expect(dialog).toHaveCount(0);
            return JSON.parse(new URLSearchParams(sent.request().postData()).get('inputs'));
          }
          await openPending('Document source');
          await dialog.getByLabel('Document source').selectOption({label: 'IHE XDS (DDS) retrieval'});
          await submit();
          await openPending('Choose XDS registry');
          const registry = dialog.getByLabel('Registry', {exact: false});
          await registry.selectOption({label: (await registry.locator('option').allTextContents()).find(label => label.trim() && !label.includes('Stamkort'))});
          await submit();
          await openPending('Find in XDS');
          await expect(dialog.locator('input[type="datetime-local"]')).toHaveCount(4);
          const dates = ['Service start from', 'Service start to', 'Service stop from', 'Service stop to']
            .map(label => dialog.getByLabel(label, {exact: false}).and(dialog.locator('input')));
          await dates[0].fill('2028-02-29T12:00');
          await dialog.getByRole('button', {name: /Reset/}).click();
          for (const date of dates) await expect(date).toHaveValue('');
          const patient = dialog.getByLabel('Test CPR (10 digits)', {exact: false});
          await expect(patient).toHaveAttribute('type', 'text');
          // Reject locally after submission; this test never sends a query to NSP.
          await patient.fill('invalid');
          const identity = dialog.getByLabel('Signing identity', {exact: false});
          await identity.selectOption({label: (await identity.locator('option').allTextContents()).find(label => label.trim())});
          await dialog.getByLabel('Document entry type', {exact: false}).selectOption({label: 'Stable (stored document)'});
          // Copenhagen's missing spring hour and repeated autumn hour must remain
          // the UTC values chosen by the user, independent of the browser timezone.
          const precisions = dialog.locator('select[aria-label$=" — precision"]');
          for (let i = 0; i < 4; i++) {
            await precisions.nth(i).selectOption(scenario.precision[i]);
            await dates[i].fill(scenario.values[i]);
          }
          if (scenario.precision[0] === 'year') {
            await dates[0].fill('20');
            await dialog.getByRole('button', {name: /Submit/}).click();
            await expect(dialog.locator('.modal-title')).toHaveText('Find in XDS');
            expect(await dates[0].evaluate(input => input.validity.patternMismatch)).toBe(true);
            await dates[0].fill(scenario.values[0]);
          }
          const inputs = await submit();
          expect(inputs.slice(6, 10).map(input => input.value ?? '')).toEqual(scenario.expected);
        } finally {
          const auth = await request.post(`${base}/api/oauth/access_token`, {form: {email: users.ITB_ADMIN_USERNAME, password: users.ITB_ADMIN_PASSWORD}});
          const token = (await auth.json()).access_token;
          await request.post(`${base}/api/tests/${session}/stop`, {headers: {Authorization: `Bearer ${token}`}, form: {}});
        }
      });
    }
  });
}
