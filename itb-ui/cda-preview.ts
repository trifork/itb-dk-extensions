/** CDA report preview. Original report bytes and validation findings are never changed. */
const MAX_BYTES = 10 * 1024 * 1024;
const PREVIEW_URL = '__CDA_PREVIEW_URL__';
const ANNOTATE_URL = '__CDA_ANNOTATE_URL__';

export function isXmlAttachment(mimeType?: string, name?: string): boolean {
  const mime = (mimeType ?? '').split(';')[0].trim().toLowerCase();
  return mime === 'application/xml' || mime === 'text/xml' || mime.endsWith('+xml')
    || (name ?? '').toLowerCase() === 'xml' || (name ?? '').toLowerCase().endsWith('.xml');
}

export async function showCdaPreview(load: () => Promise<Blob>): Promise<void> {
  const dialog = document.createElement('dialog');
  dialog.setAttribute('aria-label', 'CDA document preview');
  dialog.style.cssText = 'width:min(1200px,95vw);max-width:95vw;height:90vh;border:1px solid #aaa;border-radius:8px;padding:20px;';
  const heading = document.createElement('div');
  heading.style.cssText = 'display:flex;justify-content:space-between;align-items:center;margin-bottom:12px';
  const title = document.createElement('h2');
  title.textContent = 'CDA document preview';
  title.style.margin = '0';
  const close = document.createElement('button');
  close.type = 'button';
  close.className = 'btn btn-secondary';
  close.textContent = 'Close preview';
  heading.append(title, close);
  const description = document.createElement('p');
  description.textContent = 'Shows the CDA header, narrative and a list of its structured entries. This preview does not establish conformance or change the validation result.';
  const status = document.createElement('p');
  status.setAttribute('role', 'status');
  status.textContent = 'Preparing preview…';
  const frame = document.createElement('iframe');
  frame.title = 'Rendered CDA document';
  frame.setAttribute('sandbox', '');
  frame.referrerPolicy = 'no-referrer';
  frame.style.cssText = 'width:100%;height:calc(100% - 120px);border:1px solid #ddd;background:white';
  frame.hidden = true;
  dialog.append(heading, description, status, frame);
  const abort = new AbortController();
  const timeout = setTimeout(() => abort.abort(), 60000);
  const dismiss = () => dialog.close();
  close.addEventListener('click', dismiss);
  dialog.addEventListener('close', () => {
    abort.abort();
    clearTimeout(timeout);
    frame.removeAttribute('srcdoc');
    dialog.remove();
  }, {once: true});
  document.body.append(dialog);
  dialog.showModal();
  try {
    const xml = await load();
    if (abort.signal.aborted) return;
    if (xml.size > MAX_BYTES) throw new Error('Preview supports CDA documents up to 10 MiB.');
    // The shared renderer checks well-formedness, CDA namespace/root and DOCTYPE restrictions.
    // Send original bytes, retaining declared XML encodings such as ISO-8859-1 and UTF-16.
    const response = await fetch(PREVIEW_URL, {
      method: 'POST', headers: {'Content-Type': 'application/xml'},
      body: xml, credentials: 'omit', cache: 'no-store', signal: abort.signal,
      redirect: 'error', referrerPolicy: 'no-referrer'
    });
    const contentType = response.headers.get('Content-Type') ?? '';
    if (!response.ok) throw new Error(await failureMessage(response, 'The CDA preview service could not render this document.'));
    if (!contentType.startsWith('text/html')) throw new Error('The preview service returned an unexpected response.');
    const html = await response.text();
    if (!dialog.isConnected) return;
    frame.srcdoc = html;
    frame.hidden = false;
    status.hidden = true;
  } catch (error) {
    if (dialog.isConnected) {
      status.className = 'alert alert-warning';
      status.textContent = error instanceof Error && error.name !== 'TypeError' && error.name !== 'AbortError'
        ? error.message : 'The preview service is unavailable or timed out. You can still view or download the XML.';
    }
  } finally {
    clearTimeout(timeout);
  }
}

/** A validation finding in the form the annotation service reads. */
export interface CdaFinding {
  level: string;
  description?: string;
  location?: string;
  assertionId?: string;
  test?: string;
}

interface ReportedFinding {
  type?: string;
  value?: {assertionID?: string; test?: string; location?: string; description?: string};
}

/** The service's plain-text explanation of a refusal, or the fallback when it sent none. */
async function failureMessage(response: Response, fallback: string): Promise<string> {
  const text = (response.headers.get('Content-Type') ?? '').startsWith('text/plain') ? await response.text() : '';
  return text || fallback;
}

/** The step report's own findings, unchanged: the service places them, this only renames fields. */
export function cdaFindings(reports?: ReadonlyArray<ReportedFinding>): CdaFinding[] {
  return (reports ?? []).map(report => ({
    level: report.type ?? 'info', description: report.value?.description, location: report.value?.location,
    assertionId: report.value?.assertionID, test: report.value?.test
  }));
}

/**
 * Asks the validator service for a copy of the CDA with the findings added as XML comments.
 * The original bytes go as they are, so declared encodings such as ISO-8859-1 are honoured;
 * nothing is validated again and the original attachment is not changed.
 */
export async function annotateCda(xml: Blob, findings: CdaFinding[], fileName?: string): Promise<{blob: Blob; fileName: string}> {
  if (xml.size > MAX_BYTES) throw new Error('Annotation supports CDA documents up to 10 MiB.');
  const bytes = new Uint8Array(await xml.arrayBuffer());
  let binary = '';
  for (let offset = 0; offset < bytes.length; offset += 0x8000) {
    binary += String.fromCharCode(...bytes.subarray(offset, offset + 0x8000));
  }
  const response = await fetch(ANNOTATE_URL, {
    method: 'POST', headers: {'Content-Type': 'application/json'},
    body: JSON.stringify({xml: btoa(binary), findings, fileName}), credentials: 'omit', cache: 'no-store',
    redirect: 'error', referrerPolicy: 'no-referrer', signal: AbortSignal.timeout(60000)
  });
  const contentType = response.headers.get('Content-Type') ?? '';
  if (!response.ok) throw new Error(await failureMessage(response, 'The annotation service could not process this document.'));
  if (!contentType.startsWith('application/xml')) throw new Error('The annotation service returned an unexpected response.');
  const name = /filename="([^"]+)"/.exec(response.headers.get('Content-Disposition') ?? '')?.[1] ?? 'cda-annotated.xml';
  return {blob: new Blob([await response.arrayBuffer()], {type: 'application/xml'}), fileName: name};
}
