// Ungated checks of the gateway build inputs: the report-viewer patch, the Nginx
// configuration and the build-context/provenance input lists. No ITB stack needed.
import {test, expect} from '@playwright/test';
import {cpSync, existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync} from 'node:fs';
import {stripTypeScriptTypes} from 'node:module';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {fileURLToPath} from 'node:url';
import {patchCdaViewer} from '../cda-viewer.mjs';

const here = fileURLToPath(new URL('..', import.meta.url));
const read = name => readFileSync(join(here, name), 'utf8');
const upstream = JSON.parse(read('upstream.json'));
// Verbatim any-content-view files from ISAITB/gitb (EUPL) at the commit in upstream.json.
const fixture = join(here, 'tests/fixtures', `itb-${upstream.version}`);
const viewer = 'src/app/components/diagram/report/any-content-view';
// ITB 1.30.4 HeaderFilter.scala policy.
const itbPolicy = "default-src 'none'; font-src 'self'; script-src 'self'; connect-src 'self'; style-src 'unsafe-inline' 'self'; img-src * data:; base-uri 'self'; frame-ancestors 'none';";

function patchedCopy() {
  const root = mkdtempSync(join(tmpdir(), 'itb-ui-apply-'));
  cpSync(fixture, root, {recursive: true});
  return root;
}

test.describe('report viewer patch', () => {
  test('fixture matches the pinned upstream release', () => {
    // Upgrading ITB must refresh the fixture from the new source archive.
    expect(existsSync(join(fixture, viewer, 'any-content-view.component.html'))).toBe(true);
  });

  test('injects the View CDA button and its handler into the upstream component', () => {
    const root = patchedCopy();
    try {
      patchCdaViewer(root);
      const html = readFileSync(join(root, viewer, 'any-content-view.component.html'), 'utf8');
      const ts = readFileSync(join(root, viewer, 'any-content-view.component.ts'), 'utf8');
      const button = /@if \(canPreviewCda\(\)\) \{\s*<button ([^>]*)>View CDA<\/button>\s*\}/.exec(html);
      expect(button, 'View CDA button markup').not.toBeNull();
      expect(button[1]).toContain('type="button"');
      expect(button[1]).toContain('(click)="previewCda()"');
      expect(button[1]).toContain('[disabled]="previewPending"');
      expect(button[1]).toContain('aria-label="View CDA"');
      // Only in the attachment controls, first in their toolbar.
      expect(html.split('canPreviewCda()')).toHaveLength(2);
      expect(html.indexOf('@if (withValue && showControls)')).toBeLessThan(html.indexOf('canPreviewCda()'));
      expect(html).toMatch(/<div class="btn-toolbar">\s*@if \(canPreviewCda\(\)\)/);

      expect(ts).toMatch(/^import \{firstValueFrom\} from 'rxjs';\nimport \{annotateCda, cdaFindings, isXmlAttachment, showCdaPreview\} from '\.\/cda-preview';/m);
      expect(ts).toContain('  previewPending = false\n  annotatePending = false\n  downloadPending = false');
      expect(ts).toContain('  canPreviewCda(): boolean {\n    return !this.withItems && isXmlAttachment(this.context.mimeType, this.context.name);');
      // One loader serves both buttons: file-reference attachments are downloaded unchanged,
      // embedded ones use the report bytes.
      const loader = /\n  private async loadCdaXml\(\): Promise<Blob> \{([\s\S]*?)\n  \}\n\n  async previewCda/.exec(ts);
      expect(loader, 'loadCdaXml before previewCda').not.toBeNull();
      expect(loader[1]).toContain('this.downloadFileReference(this.sessionId, this.context, false)');
      expect(loader[1]).toContain("return this.toBlob('application/xml');");
      const handler = /\n  async previewCda\(\): Promise<void> \{([\s\S]*?)\n  \}\n\n  async downloadAnnotatedCda/.exec(ts);
      expect(handler, 'previewCda handler').not.toBeNull();
      expect(handler[1]).toContain('showCdaPreview(() => this.loadCdaXml())');
      expect(handler[1]).toMatch(/finally \{\s*this\.previewPending = false;/);

      // "Annotated CDA": only for an XML attachment whose step report has an error or warning.
      expect(ts).toContain("return this.canPreviewCda() && (this.report?.reports?.assertionReports ?? []).some(report => (report.type ?? 'info') !== 'info');");
      const annotate = /\n  async downloadAnnotatedCda\(\): Promise<void> \{([\s\S]*?)\n  \}\n\n  private toBlob/.exec(ts);
      expect(annotate, 'downloadAnnotatedCda before toBlob').not.toBeNull();
      expect(annotate[1]).toContain('annotateCda(await this.loadCdaXml(), cdaFindings(this.report?.reports?.assertionReports), this.fileNameDownload)');
      expect(annotate[1]).toContain('saveAs(annotated.blob, annotated.fileName);');
      expect(annotate[1]).toContain('this.popupService.warning(');
      expect(annotate[1]).toMatch(/finally \{\s*this\.annotatePending = false;/);
      const annotated = /@if \(canAnnotateCda\(\)\) \{\s*<button ([^>]*)>Annotated CDA<\/button>\s*\}/.exec(html);
      expect(annotated, 'Annotated CDA button markup').not.toBeNull();
      expect(annotated[1]).toContain('type="button"');
      expect(annotated[1]).toContain('(click)="downloadAnnotatedCda()"');
      expect(annotated[1]).toContain('[disabled]="annotatePending"');
      expect(annotated[1]).toContain('aria-label="Download annotated CDA"');
      expect(html.split('canAnnotateCda()')).toHaveLength(2);
      expect(html.indexOf('canPreviewCda()')).toBeLessThan(html.indexOf('canAnnotateCda()'));

      const preview = readFileSync(join(root, viewer, 'cda-preview.ts'), 'utf8');
      expect(preview).toBe(read('cda-preview.ts').replace("'__CDA_PREVIEW_URL__'", "'/cda-preview'")
        .replace("'__CDA_ANNOTATE_URL__'", "'/cda-annotate'"));
      expect(preview).not.toContain('__CDA_');
      expect(() => stripTypeScriptTypes(preview)).not.toThrow();
    } finally {
      rmSync(root, {recursive: true, force: true});
    }
  });

  test('rejects an upstream viewer without the expected toolbar', () => {
    const root = patchedCopy();
    try {
      const html = join(root, viewer, 'any-content-view.component.html');
      writeFileSync(html, readFileSync(html, 'utf8').replace('<div class="btn-toolbar">', '<div class="toolbar">'));
      expect(() => patchCdaViewer(root)).toThrow('Unsupported upstream report viewer');
    } finally {
      rmSync(root, {recursive: true, force: true});
    }
  });
});

// Evaluates the $itb_preview_policy map as Nginx does: exact keys, then regexes in order, then default.
function previewPolicy(upstreamPolicy) {
  const block = /map \$upstream_http_content_security_policy \$itb_preview_policy \{\n([\s\S]*?)\n\}/.exec(read('nginx.conf'))[1];
  const entries = block.split('\n').map(line => line.trim()).filter(Boolean).map(line => {
    const entry = /^(default|"(?:[^"\\]|\\.)*")\s+("(?:[^"\\]|\\.)*"|\$\w+);$/.exec(line);
    if (!entry) throw new Error(`Unexpected map entry: ${line}`);
    const unquote = value => value.startsWith('"') ? value.slice(1, -1) : value;
    return {key: entry[1] === 'default' ? null : unquote(entry[1]), value: unquote(entry[2])};
  });
  const exact = entries.find(({key}) => key !== null && !key.startsWith('~') && key === upstreamPolicy);
  const regex = entries.find(({key}) => key?.startsWith('~')
    && new RegExp(key.replace(/^~\*?/, ''), key.startsWith('~*') ? 'i' : '').test(upstreamPolicy));
  const chosen = exact ?? regex ?? entries.find(({key}) => key === null);
  return chosen.value.replaceAll('$upstream_http_content_security_policy', upstreamPolicy);
}
const directives = policy => policy.split(';').map(value => value.trim()).filter(Boolean);
const frameSrc = policy => directives(policy).filter(value => /^frame-src(\s|$)/i.test(value));

test.describe('gateway Nginx configuration', () => {
  for (const [label, input, expected] of [
    ['ITB policy without frame-src', itbPolicy, `${itbPolicy} frame-src 'self';`],
    ['policy without a trailing semicolon', "default-src 'none'", "default-src 'none'; frame-src 'self';"],
    ['policy with its own frame-src', "default-src 'none'; frame-src 'none'; img-src *", "default-src 'none'; frame-src 'none'; img-src *"],
    ['policy with an upper-case final frame-src', "default-src 'none';FRAME-SRC https://example.test", "default-src 'none';FRAME-SRC https://example.test"],
    ['no policy', '', ''],
  ]) {
    test(`content security policy has at most one frame-src: ${label}`, () => {
      const policy = previewPolicy(input);
      expect(policy).toBe(expected);
      if (input) expect(frameSrc(policy)).toHaveLength(1);
      expect(directives(policy).slice(0, directives(input).length)).toEqual(directives(input));
    });
  }

  for (const [label, policy] of [
    ['gateway policy', previewPolicy(itbPolicy)],
    ["upstream frame-src 'none'", previewPolicy(itbPolicy.replace("frame-ancestors", "frame-src 'none'; frame-ancestors"))],
  ]) {
    test(`sandboxed srcdoc preview renders under the ${label}`, async ({page}) => {
      expect(frameSrc(policy)).toHaveLength(1);
      const extension = stripTypeScriptTypes(read('cda-preview.ts')).replace("'__CDA_PREVIEW_URL__'", "'/render'");
      const violations = [];
      page.on('console', message => { if (/Content.Security.Policy/i.test(message.text())) violations.push(message.text()); });
      await page.route('http://itb.test/', route => route.fulfill({contentType: 'text/html', headers: {'Content-Security-Policy': policy},
        body: '<body><script type="module" src="/start.js"></script></body>'}));
      await page.route('http://itb.test/extension.js', route => route.fulfill({contentType: 'text/javascript', body: extension}));
      await page.route('http://itb.test/start.js', route => route.fulfill({contentType: 'text/javascript',
        body: "import {showCdaPreview} from '/extension.js'; void showCdaPreview(async () => new Blob(['<ClinicalDocument xmlns=\"urn:hl7-org:v3\"/>']));"}));
      await page.route('http://itb.test/render', route => route.fulfill({contentType: 'text/html', body: '<h1>Rendered narrative</h1>'}));
      await page.goto('http://itb.test/');
      await expect(page.frameLocator('iframe').getByRole('heading', {name: 'Rendered narrative'})).toBeVisible();
      await expect(page.locator('iframe')).toHaveAttribute('sandbox', '');
      expect(violations).toEqual([]);
    });
  }

  test('rate and concurrency caps apply to /cda-preview and /cda-annotate only and answer 429', () => {
    const conf = read('nginx.conf');
    const location = /location = \/cda-preview \{([\s\S]*?)\n {4}\}/.exec(conf)[1];
    expect(location).toMatch(/limit_req zone=cda_preview_rate burst=\d+ nodelay;/);
    expect(location).toMatch(/limit_conn cda_preview_conn \d+;/);
    expect(location).toContain('limit_req_status 429;');
    expect(location).toContain('limit_conn_status 429;');
    expect(location).toContain('client_body_buffer_size 1m;');
    expect(conf.match(/^\s*limit_(req|conn) /gm)).toHaveLength(4);
    const busy = /location @cda_preview_busy \{([\s\S]*?)\n {4}\}/.exec(conf)[1];
    expect(busy).toContain('default_type text/plain;');
    // Same message as the renderer, which the preview dialog shows for text/plain errors.
    expect(busy).toContain('return 429 "Preview is busy. Please try again shortly.";');
    expect(conf).toMatch(/client_max_body_size 0;/);
  });

  test('annotation is proxied like the preview: POST only, same origin, no credentials, own caps', () => {
    const conf = read('nginx.conf');
    const location = /location = \/cda-annotate \{([\s\S]*?)\n {4}\}/.exec(conf)[1];
    expect(location).toContain('limit_except POST { deny all; }');
    expect(location).toContain('proxy_pass $renderer/cda-dk/annotate;');
    // A 10 MiB document is about 14 MiB of Base64 in the JSON body.
    expect(location).toContain('client_max_body_size 24m;');
    expect(location).toMatch(/limit_req zone=cda_annotate_rate burst=\d+ nodelay;/);
    expect(location).toMatch(/limit_conn cda_annotate_conn \d+;/);
    for (const header of ['Cookie', 'Authorization', 'ITB_API_KEY', 'Origin', 'Referer']) {
      expect(location).toContain(`proxy_set_header ${header} "";`);
    }
    const busy = /location @cda_annotate_busy \{([\s\S]*?)\n {4}\}/.exec(conf)[1];
    expect(busy).toContain('return 429 "Annotation is busy. Please try again shortly.";');
  });

  test('health check probes the local gateway endpoint', () => {
    const dockerfile = read('Dockerfile');
    expect(dockerfile).toMatch(/^EXPOSE 9000$/m);
    const probe = /^HEALTHCHECK [^\n]*\\\n\s+CMD wget -q -O \/dev\/null http:\/\/127\.0\.0\.1:9000(\/[\w-]+) /m.exec(dockerfile);
    expect(probe).not.toBeNull();
    expect(read('nginx.conf')).toMatch(new RegExp(`location = ${probe[1]} \\{\\s*access_log off;\\s*return 204;`));
  });
});

test('build context whitelist and provenance inputs list the same files', () => {
  const whitelist = read('.dockerignore').split('\n').map(line => line.trim())
    .filter(line => line.startsWith('!')).map(line => line.slice(1)).sort();
  const listed = /const inputNames = (\[[^\]]*\]);/.exec(read('manifest.mjs'));
  expect(listed, 'inputNames in manifest.mjs').not.toBeNull();
  const inputs = JSON.parse(listed[1].replaceAll("'", '"')).sort();
  expect(read('.dockerignore')).toMatch(/^\*\*$/m);
  expect(inputs).toEqual(whitelist);
  for (const name of inputs) expect(existsSync(join(here, name)), name).toBe(true);
  // Every local module the build imports must be in the build context.
  // (cda-viewer.mjs is skipped: its Angular template text contains an import line.)
  for (const name of ['apply.mjs', 'fetch-source.mjs', 'manifest.mjs']) {
    for (const [, imported] of read(name).matchAll(/^import .* from '\.\/([^']+)';$/gm)) expect(inputs, `${name} imports ${imported}`).toContain(imported);
  }
  expect(read('apply.mjs')).toContain("from './cda-viewer.mjs'");
});
