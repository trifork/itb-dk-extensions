import {readFileSync, writeFileSync} from 'node:fs';
import {join} from 'node:path';

export function replaceOnce(path, before, after) {
  const text = readFileSync(path, 'utf8');
  if (text.split(before).length !== 2) throw new Error(`Unsupported upstream report viewer: ${path}`);
  writeFileSync(path, text.replace(before, () => after));
}

// Adds "View CDA" beside an XML attachment in ITB's report viewer (any-content-view)
// and installs the preview module next to it. Kept separate from apply.mjs so
// tests/apply.spec.js can patch a verbatim upstream copy of that component.
export function patchCdaViewer(root) {
  const directory = join(root, 'src/app/components/diagram/report/any-content-view');
  const component = join(directory, 'any-content-view.component.ts');
  const template = join(directory, 'any-content-view.component.html');
  replaceOnce(component, 'import {Component, Input, OnInit}', `import {firstValueFrom} from 'rxjs';
import {annotateCda, cdaFindings, isXmlAttachment, showCdaPreview} from './cda-preview';

import {Component, Input, OnInit}`);
  replaceOnce(component, '  downloadPending = false', '  previewPending = false\n  annotatePending = false\n  downloadPending = false');
  replaceOnce(component, '  private toBlob(mimeType: string) {', `  canPreviewCda(): boolean {
    return !this.withItems && isXmlAttachment(this.context.mimeType, this.context.name);
  }

  canAnnotateCda(): boolean {
    return this.canPreviewCda() && (this.report?.reports?.assertionReports ?? []).some(report => (report.type ?? 'info') !== 'info');
  }

  private async loadCdaXml(): Promise<Blob> {
    if (this.isFileReference(this.context) && this.sessionId) {
      const data = await firstValueFrom(this.downloadFileReference(this.sessionId, this.context, false));
      if (!data.dataAsBytes) throw new Error('The original XML could not be loaded from this report.');
      return new Blob([data.dataAsBytes], {type: 'application/xml'});
    }
    return this.toBlob('application/xml');
  }

  async previewCda(): Promise<void> {
    this.previewPending = true;
    try {
      await showCdaPreview(() => this.loadCdaXml());
    } finally {
      this.previewPending = false;
    }
  }

  async downloadAnnotatedCda(): Promise<void> {
    this.annotatePending = true;
    try {
      const annotated = await annotateCda(await this.loadCdaXml(), cdaFindings(this.report?.reports?.assertionReports), this.fileNameDownload);
      saveAs(annotated.blob, annotated.fileName);
    } catch (error) {
      this.popupService.warning(error instanceof Error && !['TypeError', 'AbortError', 'TimeoutError'].includes(error.name)
        ? error.message : 'The annotation service is unavailable or timed out.');
    } finally {
      this.annotatePending = false;
    }
  }

  private toBlob(mimeType: string) {`);
  replaceOnce(template, '<div class="btn-toolbar">', `<div class="btn-toolbar">
                                @if (canPreviewCda()) {
                                    <button class="btn btn-secondary me-1" type="button" (click)="previewCda()"
                                            [disabled]="previewPending" aria-label="View CDA"
                                            title="Render the CDA header and narrative">View CDA</button>
                                }
                                @if (canAnnotateCda()) {
                                    <button class="btn btn-secondary me-1" type="button" (click)="downloadAnnotatedCda()"
                                            [disabled]="annotatePending" aria-label="Download annotated CDA"
                                            title="Download the CDA with the validation findings added as XML comments">Annotated CDA</button>
                                }`);
  const source = readFileSync(new URL('./cda-preview.ts', import.meta.url), 'utf8')
    .replace("'__CDA_PREVIEW_URL__'", "'/cda-preview'")
    .replace("'__CDA_ANNOTATE_URL__'", "'/cda-annotate'");
  writeFileSync(join(directory, 'cda-preview.ts'), source);
}
