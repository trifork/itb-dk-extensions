#!/usr/bin/env python3
"""Check both deployment modes against the same release catalogue and validator."""
import json
import os
import re
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT/'get-up-and-running'))
from session_catalogue import upload_sessions
NS = {'t': 'http://www.gitb.com/tdl/v1/', 'c': 'http://www.gitb.com/core/v1/'}

class Packaging(unittest.TestCase):
    def test_published_search_catalogue_preserves_codes_and_schemes(self):
        # Runtime defaults deliberately stay outside the Docker build context.
        # Check their catalogue here; Java tests exercise binding and query mapping.
        properties = dict(line.split('=', 1) for line in
                          (ROOT/'xds-service/application.properties').read_text().splitlines()
                          if '=' in line and not line.startswith('#'))
        types = properties['type.code.codes'].split(';')
        formats = properties['format.code.codes'].split(';')
        self.assertEqual(18, len(set(types)))
        self.assertEqual(32, len(set(formats)))
        self.assertEqual(len(types), len(set(types)))
        self.assertEqual(len(formats), len(set(formats)))
        for kind in ('type', 'format'):
            self.assertEqual(len(properties[f'{kind}.code.codes'].split(';')),
                             len(properties[f'{kind}.code.names'].split(';')))
        # DDS registers the referral form as PRF and does not recognise MedCom's value-set spelling PFR.
        self.assertNotIn('PFR', types)
        for code in ('CMR', 'PDC', 'MADC', 'PRF', 'PSCR', 'PMR'):
            with self.subTest(code=code):
                self.assertIn(code, types)
                self.assertEqual('1.2.208.184.100.1', properties[f'type.code.scheme-overrides[{code}]'])
        for code in ('53576-5', '74468-0', '74465-6', '11502-2', '56446-8',
                     '39289-4', '39290-2', '103140-0', '11450-4', '81215-6',
                     '57059-8', '28615-3'):
            with self.subTest(code=code):
                self.assertIn(code, types)
                self.assertEqual('2.16.840.1.113883.6.1',
                                 properties.get(f'type.code.scheme-overrides[{code}]', properties['type.code.scheme']))
        self.assertEqual('1.2.208.184.100.10', properties['format.code.scheme'])
        for code in ('pdc-v2.0', 'pdc-v3.0', 'apd-v2.0.1', 'cpd-v1.0.1',
                     'cpd-v2.0', 'phad-v1.0', 'pmr-v1.0', 'prf-v1.0',
                     'pscr-v1.0', 'pmr-v2.0', 'prf-v3.0', 'pscr-v2.0', 'phmr', 'phmr-v2.1', 'qfdd-v1.2', 'qrd-v1.3'):
            with self.subTest(code=code):
                self.assertIn(f'urn:ad:dk:medcom:{code}:full', formats)

    def test_default_routes_keep_dds_and_sfsk_endpoints_paired(self):
        properties = dict(line.split('=', 1) for line in
                          (ROOT/'xds-service/application.properties').read_text().splitlines()
                          if '=' in line and not line.startswith('#'))
        ids = [properties[f'xds.registries[{i}].id'] for i in range(4)]
        self.assertEqual(['test1', 'test2', 'sfsk-test1', 'sfsk-test2'], ids)
        for index, environment in ((2, 'test1'), (3, 'test2')):
            for transaction in ('iti18', 'iti43'):
                self.assertIn(f'https://{environment}-cnsp.ekstern-test.nspop.dk:8443/sfsk/{transaction}',
                              properties[f'xds.registries[{index}].{transaction}-endpoint'])
        self.assertEqual(properties['xds.registries[0].sts-endpoint'], properties['xds.registries[2].sts-endpoint'])
        self.assertEqual(properties['xds.registries[1].sts-endpoint'], properties['xds.registries[3].sts-endpoint'])

    def package(self, enabled, kind='upload'):
        with tempfile.TemporaryDirectory() as directory:
            archive = Path(directory)/'suite.zip'
            subprocess.run([str(ROOT/'get-up-and-running/package-test-suite.sh'), str(archive), kind], env={**os.environ, 'ITB_ENABLE_XDS': str(enabled).lower()}, check=True, capture_output=True)
            with zipfile.ZipFile(archive) as zipped:
                return {n: ET.fromstring(zipped.read(n)) for n in zipped.namelist() if n.endswith('.xml') and not n.startswith('resources/')}

    def test_both_modes_preserve_ids_and_exact_validator_targets(self):
        upload, xds = self.package(False), self.package(True)
        self.assertEqual(set(upload), set(xds))
        cases = [key for key in upload if key.startswith('testCases/')]
        self.assertEqual(len(json.loads((ROOT / "cda-validator/domain/cda-dk/rulesets.json").read_text())["rulesets"]), len(cases))
        for key in cases:
            with self.subTest(case=key):
                self.assertEqual(upload[key].get('id'), xds[key].get('id'))
                for root in (upload[key], xds[key]):
                    self.assertTrue(root.find('t:metadata/c:name', NS).text.startswith('Validate '))
                    verify = root.findall('.//t:verify', NS)
                    self.assertEqual(1, len(verify))
                    self.assertEqual('$DOMAIN{cdaValidator}', verify[0].get('handler'))
                    self.assertIsNotNone(root.find('.//t:request[@inputType="UPLOAD"]', NS))
                self.assertEqual(upload[key].find('.//t:input[@name="type"]', NS).text, xds[key].find('.//t:input[@name="type"]', NS).text)
                self.assertIsNone(upload[key].find('.//t:bptxn', NS))
                self.assertEqual('$DOMAIN{xdsConnector}', xds[key].find('.//t:bptxn', NS).get('handler'))
                source = xds[key].find('.//t:request[@name="source"]', NS)
                self.assertEqual('Local file upload,IHE XDS (DDS) retrieval', source.get('options'))
                self.assertEqual(source.get('options'), source.get('optionLabels'))
                self.assertEqual(['choices', 'queryChoices', 'search', 'filter', 'retrieve'], [e.text for e in xds[key].findall('.//t:operation', NS)])
                for name in ('entryTypes', 'typeCode', 'formatCode'):
                    self.assertEqual('SELECT_MULTIPLE', xds[key].find('.//t:interact[@id="xdsQuery"]/t:request[@name="' + name + '"]', NS).get('inputType'))
                for name in ('registry', 'professional', 'entryTypes', 'typeCode', 'formatCode', 'document', 'action', 'repositoryMode', 'repositories'):
                    request = xds[key].find('.//t:request[@name="' + name + '"]', NS)
                    self.assertEqual(request.get('optionLabels'), request.get('options'), name)
                entry_type = xds[key].find('.//t:request[@name="entryTypes"]', NS)
                self.assertEqual('true', entry_type.get('required'))
                self.assertEqual('$xdsChoices{defaultEntryTypes}', entry_type.get('default'))
                for form_id in ('xdsQuery', 'xdsStamkortQuery'):
                    identity = xds[key].find('.//t:interact[@id="' + form_id + '"]/t:request[@name="professional"]', NS)
                    self.assertEqual('$xdsQueryChoices{defaultProfessional}', identity.get('default'))
                self.assertEqual('$search_entryTypes', xds[key].find('.//t:input[@name="entryTypes"]', NS).text)
                self.assertEqual('$document', xds[key].find('.//t:input[@name="xml"]', NS).text)
                self.assertEqual('false', xds[key].find('t:metadata/c:update', NS).get('resetTestHistory'))

    def test_each_release_search_preselects_its_own_type_and_format_code(self):
        xds = self.package(True)
        cases = [key for key in xds if key.startswith('testCases/')]
        for key in cases:
            with self.subTest(case=key):
                release = xds[key].find('.//t:verify/t:input[@name="type"]', NS).text.strip('"')
                choices = {i.get('name'): i.text for i in xds[key].findall('.//t:process[@id="xdsQueryChoices"]/t:input', NS)}
                self.assertEqual('"' + release + '"', choices['release'])
                form = xds[key].find('.//t:interact[@id="xdsQuery"]', NS)
                self.assertEqual('$xdsQueryChoices{defaultTypeLabels}', form.find('t:request[@name="typeCode"]', NS).get('default'))
                self.assertEqual('$xdsQueryChoices{defaultFormatLabels}', form.find('t:request[@name="formatCode"]', NS).get('default'))
                stamkort = xds[key].find('.//t:interact[@id="xdsStamkortQuery"]/t:request[@name="formatCode"]', NS)
                self.assertEqual('$xdsQueryChoices{defaultStamkortFormat}', stamkort.get('default'))
        # Every catalogued release needs its codes in the connector, or its search starts unfiltered.
        source = (ROOT / 'xds-service/src/main/java/com/trifork/ihexdsapi/gitb/ReleaseSearchDefaults.java').read_text()
        known = set(re.findall(r'entry\("([a-z0-9.]+)",', source))
        catalogue = {r['id'] for r in json.loads((ROOT / 'cda-validator/domain/cda-dk/rulesets.json').read_text())['rulesets']}
        self.assertEqual(catalogue, known)
        # A preselected format code must be one the connector offers, or the form silently preselects nothing.
        offered = next(line.split('=', 1)[1] for line in (ROOT/'xds-service/application.properties').read_text().splitlines()
                       if line.startswith('format.code.codes=')).split(';')
        for code in re.findall(r'entry\("[a-z0-9.]+", "[^"]+", "([^"]+)"\)', source):
            self.assertIn(code, offered)
        # The general-purpose lookup has no release, so it preselects nothing.
        lookup = self.package(True, 'xds-lookup')['testCases/lookup-cda-in-xds.xml']
        self.assertNotIn('defaultTypeLabels', ET.tostring(lookup, encoding='unicode'))

    def test_lookup_suite_is_a_search_shorthand_with_guards(self):
        suite = self.package(True, 'xds-lookup')
        self.assertEqual({'testSuite.xml', 'testCases/lookup-cda-in-xds.xml'}, set(suite))
        root = suite['testCases/lookup-cda-in-xds.xml']
        self.assertEqual('$DOMAIN{xdsConnector}', root.find('.//t:bptxn', NS).get('handler'))
        self.assertEqual(['choices', 'queryChoices', 'search', 'retrieve'],
                         [e.text for e in root.findall('.//t:operation', NS)])
        self.assertEqual([], root.findall('.//t:verify', NS), 'lookup must not select a CDA release')
        form = root.find('.//t:interact[@id="xdsLookup"]', NS)
        requests = {r.get('name'): r for r in form.findall('t:request', NS)}
        self.assertEqual(['patientId', 'uniqueId', 'registry'], list(requests))
        self.assertEqual('true', requests['patientId'].get('required'))
        self.assertEqual('true', requests['uniqueId'].get('required'))
        self.assertNotEqual('true', requests['registry'].get('required'))
        self.assertEqual('DDS TEST2', requests['registry'].get('default'))
        self.assertEqual(requests['registry'].get('options'), requests['registry'].get('optionLabels'))
        search = {i.get('name'): i.text for i in root.findall('.//t:process[@id="xdsResults"]/t:input', NS)}
        self.assertEqual('$xdsLookup{uniqueId}', search['uniqueId'])
        self.assertEqual('$xdsQueryChoices{defaultProfessional}', search['professional'])
        # A GITB list passed straight to a process input arrives without a value, so retrieval
        # must receive the single handle as a string (found by a real ITB run).
        self.assertEqual('$xdsResults{documents}{0}', root.find('.//t:assign[@to="documentHandle"]', NS).text)
        self.assertEqual('$documentHandle', root.find('.//t:process[@id="xdsDocument"]/t:input', NS).text)
        conditions = ''.join(c.text for c in root.findall('.//t:cond', NS))
        for guard in ('$xdsQueryChoices{stamkort}', "$xdsResults{count}) = 0", "$xdsResults{count}) > 1"):
            self.assertIn(guard, conditions)

    def test_lookup_final_step_reports_the_retrieved_cda_for_preview(self):
        root = self.package(True, 'xds-lookup')['testCases/lookup-cda-in-xds.xml']
        self.assertEqual('$xdsDocument{document}', root.find('.//t:assign[@to="document"]', NS).text)
        cda = root.find('.//t:interact[@id="finalize"]/t:instruct[@name="retrieved-cda.xml"]', NS)
        self.assertEqual('$document', cda.text)
        # The ITB UI extension shows View CDA for reported XML attachments (itb-ui/cda-preview.ts).
        self.assertEqual('application/xml', cda.get('mimeType'))
        self.assertEqual('true', cda.get('report'))
        # Any document can be looked up: a non-CDA gets its own final step, without the CDA viewer.
        retrieve = {i.get('name'): i.text for i in root.findall('.//t:process[@id="xdsDocument"]/t:input', NS)}
        self.assertEqual('"true"', retrieve['anyDocument'])
        other = root.find('.//t:interact[@id="finalizeDocument"]/t:instruct[@name="retrieved-document"]', NS)
        self.assertEqual('$document', other.text)
        self.assertNotEqual('application/xml', other.get('mimeType'))
        self.assertNotIn('CDA', root.find('t:metadata/c:name', NS).text)

    def test_upload_suite_runs_upload_screenshot_and_optional_deprecation_in_order(self):
        suite = self.package(True, 'xds-upload')
        typed = {f'testCases/{s["case"]}.xml' for s in upload_sessions()}
        self.assertEqual({'testSuite.xml', 'testCases/upload-cda-to-xds.xml'} | typed, set(suite))
        root = suite['testCases/upload-cda-to-xds.xml']
        self.assertEqual('$DOMAIN{xdsConnector}', root.find('.//t:bptxn', NS).get('handler'))
        self.assertEqual([], root.findall('.//t:verify', NS), 'upload must not select a CDA release')
        self.assertEqual(['choices', 'queryChoices', 'prepareUpload', 'describeUpload', 'submit', 'deprecate'],
                         [e.text for e in root.findall('.//t:operation', NS)])
        steps = [e.get('id') for e in root.find('t:steps', NS) if e.tag.endswith('interact')]
        self.assertEqual(['uploadSource', 'uploadConfirm', 'uploadScreenshot', 'uploadDeprecate', 'finalize'], steps)
        source = {r.get('name'): r for r in root.find('.//t:interact[@id="uploadSource"]', NS).findall('t:request', NS)}
        self.assertEqual(['registry', 'document', 'documentText'], list(source))
        self.assertEqual('DDS TEST2', source['registry'].get('default'))
        self.assertEqual(source['registry'].get('options'), source['registry'].get('optionLabels'))
        self.assertEqual('UPLOAD', source['document'].get('inputType'))
        self.assertEqual('MULTILINE_TEXT', source['documentText'].get('inputType'))
        for name in ('document', 'documentText'):
            self.assertNotEqual('true', source[name].get('required'), 'either one may be used')
        # ITB collapses line breaks inside one instruction, so each field is its own instruction.
        shown = [i.text for i in root.findall('.//t:interact[@id="uploadConfirm"]/t:instruct', NS)[1:]]
        self.assertEqual(['$uploadPatient', '$uploadId', '$uploadType', '$uploadTitle', '$uploadCreated',
                          '$uploadAuthor', '$uploadMime', '$uploadSize'], shown[:-1])
        # Each upload may get its own document ID: on by default, with a fresh random UUID suggested.
        self.assertIn('random UUID', shown[-1])
        confirm = {r.get('name'): r for r in root.findall('.//t:interact[@id="uploadConfirm"]/t:request', NS)}
        self.assertEqual('replace', confirm['scrambleId'].get('default'))
        self.assertEqual(['replace', 'keep'], confirm['scrambleId'].get('options').split(','))
        self.assertEqual('$xdsPrepare{uploadSuggestedId}', confirm['newDocumentId'].get('default'))
        self.assertIn('UUID', confirm['newDocumentId'].get('desc'))
        # A file that is not a CDA is described by the uploader before the common confirm step.
        describe = root.find('.//t:interact[@id="uploadDescribe"]', NS)
        self.assertEqual(['patientId', 'title', 'author', 'mimeType', 'typeCode'],
                         [r.get('name') for r in describe.findall('t:request', NS)])
        self.assertEqual('$xdsPrepare{uploadMimeDetected}', describe.find('t:request[@name="mimeType"]', NS).get('default'))
        gate = [i for i in root.findall('.//t:if', NS) if i.find('t:cond', NS) is not None
                and "uploadIsCda} = 'false'" in i.find('t:cond', NS).text]
        self.assertEqual(1, len(gate))
        self.assertIsNotNone(gate[0].find('.//t:interact[@id="uploadDescribe"]', NS))
        identity = root.find('.//t:interact[@id="uploadConfirm"]/t:request[@name="professional"]', NS)
        self.assertEqual('$xdsQueryChoices{defaultWriter}', identity.get('default'))
        self.assertEqual(identity.get('options'), identity.get('optionLabels'))
        confirm = root.find('.//t:interact[@id="uploadConfirm"]/t:request[@name="formatCode"]', NS)
        self.assertEqual('$uploadFormatDefault', confirm.get('default'))
        self.assertEqual(confirm.get('options'), confirm.get('optionLabels'))
        screenshot = root.find('.//t:interact[@id="uploadScreenshot"]/t:request[@name="screenshot"]', NS)
        self.assertEqual('UPLOAD', screenshot.get('inputType'))
        self.assertEqual('true', screenshot.get('required'))
        self.assertTrue(all(t.startswith('image/') for t in screenshot.get('accept').split(',')))
        optional = root.find('.//t:interact[@id="uploadDeprecate"]/t:request[@name="choice"]', NS)
        self.assertEqual(optional.get('options'), optional.get('optionLabels'))
        self.assertEqual(2, len(optional.get('options').split(',')), 'labels must not contain commas')
        self.assertEqual(optional.get('options').split(',')[0], optional.get('default'))
        # Deprecation sits inside the choice, so declining the step runs no ITI-57.
        guard = [i for i in root.findall('.//t:if', NS) if i.find('.//t:operation', NS) is not None
                 and i.find('.//t:operation', NS).text == 'deprecate'][0]
        self.assertIn(optional.get('default'), guard.find('t:cond', NS).text)

    def test_every_release_has_a_typed_upload_test_that_validates_before_uploading(self):
        suite = self.package(True, 'xds-upload')
        generic = suite['testCases/upload-cda-to-xds.xml']
        listed = [c.get('id') for c in suite['testSuite.xml'].findall('t:testcase', NS)]
        slots = upload_sessions()
        # Slot 0 stays the generic test; typed tests follow in release order, as the deployment indexes them.
        self.assertEqual(['upload-cda-to-xds'] + [s['case'] for s in slots], listed)
        self.assertEqual({r['id'] for r in json.loads((ROOT/'cda-validator/domain/cda-dk/rulesets.json').read_text())['rulesets']},
                         {s['target'] for s in slots})
        self.assertEqual(len(slots), len({s['variable'] for s in slots}))
        for slot in slots:
            with self.subTest(release=slot['target']):
                root = suite[f'testCases/{slot["case"]}.xml']
                self.assertEqual(slot['case'], root.get('id'))
                verify = root.findall('.//t:verify', NS)
                self.assertEqual(1, len(verify))
                self.assertEqual('$DOMAIN{cdaValidator}', verify[0].get('handler'))
                self.assertEqual({'xml': '$uploadSource{document}', 'type': f'"{slot["target"]}"'},
                                 {i.get('name'): i.text for i in verify[0].findall('t:input', NS)})
                # Validation sits between choosing the document and every step that prepares or sends it.
                order = [e.get('id') or e.tag.split('}')[1] for e in root.find('t:steps', NS)]
                self.assertLess(order.index('uploadSource'), order.index('validateSubmission'))
                for later in ('xdsQueryChoices', 'xdsPrepare', 'uploadConfirm', 'xdsSubmit'):
                    self.assertLess(order.index('validateSubmission'), order.index(later))
                gate = root.find('t:steps', NS)[order.index('validateSubmission') + 1]
                self.assertEqual("$STEP_STATUS{validateSubmission} = 'ERROR'", gate.find('t:cond', NS).text)
                self.assertEqual('false', gate.find('t:then/t:exit', NS).get('success'))
                # The same bytes are validated and uploaded, and only CDA XML is accepted.
                self.assertEqual('$uploadSource{document}', root.find('.//t:process[@id="xdsPrepare"]/t:input[@name="document"]', NS).text)
                source = {r.get('name'): r for r in root.find('.//t:interact[@id="uploadSource"]', NS).findall('t:request', NS)}
                self.assertEqual(['registry', 'document'], list(source))
                self.assertEqual('true', source['document'].get('required'))
                self.assertEqual('application/xml,text/xml', source['document'].get('accept'))
                self.assertEqual(f'"{slot["target"]}"', root.find('.//t:process[@id="xdsQueryChoices"]/t:input[@name="release"]', NS).text)
                self.assertEqual([], root.findall('.//t:interact[@id="uploadDescribe"]', NS))
                self.assertNotIn('documentText', ET.tostring(root, encoding='unicode'))
                # Everything after validation is the generic flow: screenshot, optional deprecation, finish.
                for step in ('uploadConfirm', 'uploadScreenshot', 'uploadDeprecate', 'finalize'):
                    self.assertIsNotNone(root.find(f'.//t:interact[@id="{step}"]', NS))
                self.assertEqual(['choices', 'queryChoices', 'prepareUpload', 'submit', 'deprecate'],
                                 [e.text for e in root.findall('.//t:operation', NS)])
        # The generic test is untouched: any file, no validation.
        self.assertEqual([], generic.findall('.//t:verify', NS))
        self.assertIsNotNone(generic.find('.//t:request[@name="documentText"]', NS))

    def test_typed_upload_tests_are_only_deployed_with_the_upload_suite(self):
        for enabled in (False, True):
            self.assertFalse(any('-to-xds' in key for key in self.package(enabled)))
            self.assertFalse(any('-to-xds' in key for key in self.package(enabled, 'xds-lookup')))

    def test_upload_suite_sends_only_what_the_user_chose(self):
        root = self.package(True, 'xds-upload')['testCases/upload-cda-to-xds.xml']
        inputs = lambda pid: {i.get('name'): i.text for i in root.findall(f'.//t:process[@id="{pid}"]/t:input', NS)}
        self.assertEqual({'document': '$uploadSource{document}', 'documentText': '$uploadSource{documentText}'},
                         inputs('xdsPrepare'))
        self.assertEqual({'registry': '$selectedRegistry', 'professional': '$uploadConfirm{professional}',
                          'formatCode': '$uploadConfirm{formatCode}', 'scrambleId': '$uploadConfirm{scrambleId}',
                          'newDocumentId': '$uploadConfirm{newDocumentId}'}, inputs('xdsSubmit'))
        self.assertEqual({}, inputs('xdsDeprecate'), 'deprecation targets the session\'s own upload, never a typed ID')
        conditions = ''.join(c.text for c in root.findall('.//t:cond', NS))
        self.assertIn('$xdsQueryChoices{stamkort}', conditions)
        for step in ('xdsChoices', 'xdsQueryChoices', 'xdsPrepare', 'xdsSubmit', 'xdsDeprecate'):
            self.assertIn(f"$STEP_STATUS{{{step}}} = 'ERROR'", conditions)

    def test_upload_suite_is_not_part_of_the_release_suite(self):
        for enabled in (False, True):
            self.assertFalse(any('upload-cda' in key for key in self.package(enabled)))

    def test_default_dds_routes_enable_writes_and_stamkort_routes_never_do(self):
        properties = dict(line.split('=', 1) for line in
                          (ROOT/'xds-service/application.properties').read_text().splitlines()
                          if '=' in line and not line.startswith('#'))
        for index in (0, 1):
            self.assertIn('iti41-endpoint', ''.join(k for k in properties if k.startswith(f'xds.registries[{index}].')))
            self.assertIn('iti57-endpoint', ''.join(k for k in properties if k.startswith(f'xds.registries[{index}].')))
        for index in (2, 3):
            self.assertFalse([k for k in properties if k.startswith(f'xds.registries[{index}].iti41') or k.startswith(f'xds.registries[{index}].iti57')])

    def test_lookup_suite_is_not_part_of_the_release_suite(self):
        for enabled in (False, True):
            self.assertFalse(any('lookup' in key for key in self.package(enabled)))

    def test_stamkort_form_only_exposes_applicable_fields(self):
        root = self.package(True)['testCases/validate-phmr_v2_1_0-manual.xml']
        form = root.find('.//t:interact[@id="xdsStamkortQuery"]', NS)
        self.assertEqual(['patientId', 'professional', 'formatCode'],
                         [item.get('name') for item in form.findall('t:request', NS)])
        self.assertEqual('SELECT_SINGLE', form.find('t:request[@name="formatCode"]', NS).get('inputType'))
        self.assertEqual('$xdsQueryChoices{defaultProfessional}', form.find('t:request[@name="professional"]', NS).get('default'))

    def test_date_filters_declare_utc_picker_metadata(self):
        root = self.package(True)['testCases/validate-phmr_v2_1_0-manual.xml']
        form = root.find('.//t:interact[@id="xdsQuery"]', NS)
        dates = {'startFromDate', 'startToDate', 'endFromDate', 'endToDate'}
        for request in form.findall('t:request', NS):
            if request.get('name') in dates:
                self.assertEqual('TEXT', request.get('inputType'))
                self.assertEqual('text/plain;format=date-time;timezone=UTC', request.get('mimeType'))
                self.assertNotEqual('true', request.get('required'))
            else:
                self.assertIsNone(request.get('mimeType'))

    def test_registry_selection_is_conditional_and_passed_to_search(self):
        root = self.package(True)['testCases/validate-phmr_v2_1_0-manual.xml']
        conditional = root.find('.//t:if[@desc="Choose a configured registry"]', NS)
        self.assertEqual('number($xdsChoices{registryCount}) > 1', conditional.find('t:cond', NS).text)
        self.assertIsNotNone(conditional.find('t:then/t:interact[@id="xdsRegistry"]', NS))
        picker = conditional.find('t:then/t:interact[@id="xdsRegistry"]/t:request[@name="registry"]', NS)
        self.assertEqual('DDS TEST2', picker.get('default'))
        self.assertEqual('$xdsChoices{defaultRegistry}', root.find('.//t:assign[@to="selectedRegistry"]', NS).text)
        self.assertEqual('$selectedRegistry', root.find('.//t:process[@id="xdsResults"]/t:input[@name="registry"]', NS).text)
        self.assertIsNone(root.find('.//t:process[@id="xdsDocument"]/t:input[@name="registry"]', NS))

    def test_xds_errors_are_logged_before_exit(self):
        root = self.package(True)['testCases/validate-phmr_v2_1_0-manual.xml']
        for parent in root.iter():
            steps = list(parent)
            for index, step in enumerate(steps):
                if step.tag == '{' + NS['t'] + '}process':
                    self.assertEqual('false', step.get('stopOnError'))
                    guard_index = index + 1
                    if step.get('id') == 'xdsDocument':
                        preview_log = steps[guard_index]
                        self.assertEqual('{' + NS['t'] + '}log', preview_log.tag)
                        self.assertEqual('INFO', preview_log.get('level'))
                        self.assertEqual('$xdsDocument{retrievedDocumentLog}', preview_log.text)
                        guard_index += 1
                    guard = steps[guard_index]
                    self.assertIn('$STEP_STATUS{' + step.get('id') + '}', guard.find('t:cond', NS).text)
                    log = guard.find('t:then/t:log', NS)
                    self.assertEqual('ERROR', log.get('level'))
                    self.assertIn('{errorCode}', log.text)
                    self.assertIn('{errorMessage}', log.text)
                    self.assertNotIn('patientId', log.text)
                    self.assertEqual('false', guard.find('t:then/t:exit', NS).get('success'))
        self.assertEqual(1, len(root.findall('.//t:eptxn', NS)))

    def test_pending_session_must_survive_engine_restart(self):
        import importlib.util
        spec = importlib.util.spec_from_file_location('session_restart', ROOT/'get-up-and-running/session-survived-restart.py')
        module = importlib.util.module_from_spec(spec); spec.loader.exec_module(module)
        boot = '2026-09-14T14:06:16.123456789Z'
        self.assertFalse(module.survived({'startTime': '2026-09-14T13:58:49Z'}, boot))
        self.assertTrue(module.survived({'startTime': '2026-09-14T14:06:17Z'}, boot))
        self.assertTrue(module.survived({'startTime': '2026-09-14T16:06:17+02:00'}, boot))
        self.assertFalse(module.survived({}, boot))

    def test_setup_check_never_depends_on_xds(self):
        for root in self.package(True, 'setup-check').values():
            self.assertIsNone(root.find('.//t:bptxn', NS))

    def test_pending_session_restart_cli_accepts_itb_1302_dates(self):
        # The status API's default date format is UTC without an explicit offset.
        # Exercise the real stdin/exit-code interface called by setup-itb.sh.
        boot = '2026-10-26T14:45:13.123456789Z'
        for start, expected in (
                ('26/10/2026 14:45:12', 1),
                ('26/10/2026 14:45:13', 0),
                ('26/10/2026 14:45:14', 0),
                ('2026-10-26T15:45:13+01:00', 0),
                ('2026-10-26T14:45:12Z', 1),
                ('invalid', 1),
                (None, 1)):
            with self.subTest(start=start):
                result = subprocess.run(
                    ['python3', str(ROOT/'get-up-and-running/session-survived-restart.py'), boot],
                    input=json.dumps({'sessions': [{'startTime': start}]}),
                    env={**os.environ, 'TZ': 'Europe/Copenhagen'},
                    capture_output=True, text=True)
                self.assertEqual(expected, result.returncode, result.stderr)
                self.assertEqual('', result.stderr)

if __name__ == '__main__':
    unittest.main()
