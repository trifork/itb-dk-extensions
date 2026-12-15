'use strict';
(function () {
  const $ = (id) => document.getElementById(id);
  const base = 'api/';
  let lastQuery = null;

  function status(text, error) {
    const el = $('status');
    el.textContent = text || '';
    el.className = error ? 'error' : '';
  }

  async function call(path, body) {
    const response = await fetch(base + path, body === undefined ? {} : {
      method: 'POST',
      headers: {'Content-Type': 'application/json'},
      body: JSON.stringify(body),
      credentials: 'same-origin'
    });
    let data = null;
    try { data = await response.json(); } catch (e) { /* not JSON */ }
    if (!response.ok) throw new Error((data && data.error) || 'The request failed (' + response.status + ').');
    return data;
  }

  function option(select, value, text) {
    const o = document.createElement('option');
    o.value = value;
    o.textContent = text;
    select.appendChild(o);
  }

  function identityLabel(i) {
    const expiry = i.validUntil ? ' — expires ' + i.validUntil.slice(0, 10) : '';
    return (i.kind || i.type) + ' — ' + i.name + expiry;
  }

  function toInstant(value) {
    return value ? new Date(value).toISOString() : '';
  }

  function local(iso) {
    const d = new Date(iso);
    return isNaN(d) ? iso : d.toLocaleString();
  }

  function current() {
    return {
      registryId: $('registry').value,
      credentialId: $('identity').value,
      writerCredentialId: $('writer').value,
      patientId: $('patient').value.trim(),
      from: toInstant($('from').value),
      to: toInstant($('to').value)
    };
  }

  function boxes() { return Array.from(document.querySelectorAll('#rows input[data-uuid]')); }
  function chosen() { return boxes().filter((b) => b.checked && !b.disabled); }

  function refresh() {
    const n = chosen().length;
    $('deprecate').disabled = n === 0;
    $('deprecate').textContent = n ? 'Deprecate ' + n + ' selected' : 'Deprecate selected';
  }

  function cell(row, text, cls) {
    const td = document.createElement('td');
    if (cls) td.className = cls;
    td.textContent = text;
    row.appendChild(td);
    return td;
  }

  function render(found) {
    const rows = $('rows');
    rows.replaceChildren();
    for (const doc of found.documents) {
      const tr = document.createElement('tr');
      const approved = doc.status === 'APPROVED';
      if (!approved) tr.className = 'deprecated';
      const box = document.createElement('td');
      const input = document.createElement('input');
      input.type = 'checkbox';
      input.dataset.uuid = doc.entryUuid;
      input.disabled = !approved;
      input.setAttribute('aria-label', 'Select ' + (doc.uniqueId || doc.entryUuid));
      input.addEventListener('change', refresh);
      box.appendChild(input);
      tr.appendChild(box);
      cell(tr, doc.uploadedAt ? local(doc.uploadedAt) : 'unknown');
      cell(tr, [doc.type, doc.title].filter(Boolean).join(' — ') || '(no title)');
      cell(tr, doc.uniqueId, 'mono');
      cell(tr, doc.status.charAt(0) + doc.status.slice(1).toLowerCase());
      rows.appendChild(tr);
    }
    $('summary').textContent = found.documents.length + ' ITB upload(s)' +
      (found.truncated ? ' — more exist; narrow the time span' : '');
    $('results').hidden = false;
    refresh();
  }

  async function find(keepOutcome) {
    $('results').hidden = true;
    if (!keepOutcome) $('outcome').hidden = true;
    status('Asking the registry…');
    $('find').disabled = true;
    try {
      lastQuery = current();
      render(await call('find', lastQuery));
      status('');
    } catch (e) {
      status(e.message, true);
    } finally {
      $('find').disabled = false;
    }
  }

  async function deprecate() {
    const picked = chosen().map((b) => b.dataset.uuid);
    if (!picked.length || !lastQuery) return;
    const text = 'Deprecate ' + picked.length + ' document(s) for patient ' + lastQuery.patientId +
      '?\n\nThey stay in the registry but are no longer returned by a normal search.';
    if (!window.confirm(text)) return;
    $('deprecate').disabled = true;
    status('Deprecating ' + picked.length + ' document(s)…');
    try {
      const outcomes = await call('deprecate', Object.assign({}, lastQuery, {entryUuids: picked}));
      const list = $('outcome-list');
      list.replaceChildren();
      for (const o of outcomes) {
        const li = document.createElement('li');
        li.className = o.ok ? 'ok' : 'fail';
        li.textContent = (o.ok ? 'Deprecated ' : 'Not deprecated ') + (o.uniqueId || o.entryUuid) +
          (o.message ? ' — ' + o.message : '') +
          (o.warnings && o.warnings.length ? ' (warnings: ' + o.warnings.join(' | ') + ')' : '');
        list.appendChild(li);
      }
      $('outcome').hidden = false;
      await find(true);
    } catch (e) {
      status(e.message, true);
      refresh();
    }
  }

  function preset(hours) {
    const pad = (n) => String(n).padStart(2, '0');
    const fmt = (d) => d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate()) +
      'T' + pad(d.getHours()) + ':' + pad(d.getMinutes());
    if (!hours) { $('from').value = ''; $('to').value = ''; return; }
    const now = new Date();
    $('from').value = fmt(new Date(now.getTime() - hours * 3600 * 1000));
    $('to').value = '';
  }

  async function start() {
    try {
      const options = await call('options');
      for (const r of options.registries) option($('registry'), r.id, r.name);
      // Lookups need a current employee identity (DDS refuses a system one for searches); DROS
      // writes need the whitelisted system identity. Offer each list only what can work.
      const now = new Date().toISOString();
      const live = options.identities.filter((i) => !i.validUntil || i.validUntil > now);
      const employees = live.filter((i) => i.type === 'HEALTHCAREPROFESSIONAL');
      const systems = live.filter((i) => i.type === 'SYSTEM');
      for (const i of employees) option($('identity'), i.id, identityLabel(i));
      for (const i of systems.concat(employees)) option($('writer'), i.id, identityLabel(i));
      if (!employees.length)
        status('No current employee identity (MOCES) is configured, so nothing can be looked up.', true);
      if (!options.registries.length)
        status('No registry has an ITI-57 endpoint configured, so there is nothing to manage.', true);
    } catch (e) {
      status(e.message, true);
    }
    preset(24);
  }

  $('query').addEventListener('submit', (e) => { e.preventDefault(); find(false); });
  $('deprecate').addEventListener('click', deprecate);
  $('select-all').addEventListener('click', () => { boxes().forEach((b) => { if (!b.disabled) b.checked = true; }); refresh(); });
  $('select-none').addEventListener('click', () => { boxes().forEach((b) => { b.checked = false; }); refresh(); });
  document.querySelectorAll('.presets button').forEach((b) =>
    b.addEventListener('click', () => preset(Number(b.dataset.hours))));
  start();
})();
