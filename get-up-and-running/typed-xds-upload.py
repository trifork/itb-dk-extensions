#!/usr/bin/env python3
"""Add one release-specific DDS upload test per CDA release to the staged xds-upload suite.

Each typed test is the generic upload test with the document fixed to one exact release and
validated against it (the same `cdaValidator` call as the release tests) before anything is sent
to DDS. The generic test stays as it is, in slot 0 of the suite.
"""
import copy
import sys
from pathlib import Path
import xml.etree.ElementTree as ET

sys.path.insert(0, str(Path(__file__).resolve().parent))
from session_catalogue import upload_sessions

TDL = 'http://www.gitb.com/tdl/v1/'
CORE = 'http://www.gitb.com/core/v1/'
ET.register_namespace('', TDL)
ET.register_namespace('gitb', CORE)
ns = {'t': TDL, 'c': CORE}


def tag(name):
    return f'{{{TDL}}}{name}'


def one(parent, path):
    found = parent.findall(path, ns)
    assert len(found) == 1, (path, len(found))
    return found[0]


def child(parent, element, text=None, **attributes):
    node = ET.SubElement(parent, tag(element), attributes)
    node.text = text
    return node


def typed(generic, slot):
    root = copy.deepcopy(generic)
    label, release = slot['label'], slot['target']
    root.set('id', slot['case'])
    one(root, 't:metadata/c:name').text = f'Upload a {label} document to DDS, validated first'
    one(root, 't:metadata/c:version').text = '1.1.0'
    one(root, 't:metadata/c:description').text = (
        f'Provide a {label} CDA. It is validated against {release} first and uploaded to DDS (ITI-41) only if '
        'it passes; a document that fails validation is never sent. You then upload a screenshot showing that '
        'your system found and displayed the document. A final optional step marks it as deprecated (ITI-57). '
        'Current conformance coverage is partial; see the validation report.')
    steps = one(root, 't:steps')

    # Only a CDA XML file is accepted: no pasted text, no other file types.
    source = one(steps, "t:interact[@id='uploadSource']")
    source.remove(one(source, "t:request[@name='documentText']"))
    document = one(source, "t:request[@name='document']")
    document.set('required', 'true')
    document.set('desc', f'{label} document')
    source.find('t:instruct', ns).text = (
        f'"Upload your {label} CDA XML document. It is first validated against {release}; only if it passes is it '
        'uploaded to the chosen DDS test environment, where it stays until it is deprecated, so use a document '
        'built for testing. The CDA supplies its own metadata, including the test patient (recordTarget CPR) and '
        'its document ID. The registry defaults to DDS TEST2. By default the document gets a new random ID for the '
        'upload (you see and can change it in step 2; the validation above ran on the document as you provided '
        'it), so the same document can be uploaded again."')

    prepare = one(steps, "t:process[@id='xdsPrepare']")
    prepare.remove(one(prepare, "t:input[@name='documentText']"))

    # Validate before anything else touches DDS. A failing report stops the test with nothing uploaded.
    verify = ET.Element(tag('verify'), id='validateSubmission', actor='cda-producer',
                        handler='$DOMAIN{cdaValidator}', desc=f'Validate {label} before uploading')
    child(verify, 'input', '$uploadSource{document}', name='xml')
    child(verify, 'input', f'"{release}"', name='type')
    gate = ET.Element(tag('if'), hidden='true')
    child(gate, 'cond', "$STEP_STATUS{validateSubmission} = 'ERROR'")
    failed = child(gate, 'then')
    child(failed, 'log',
          f'"VALIDATION: the document does not pass {release}. Nothing was uploaded. '
          'Open the validation report for the findings."', level='ERROR')
    child(failed, 'exit', success='false', desc='Stopped: the document failed validation, nothing was uploaded')
    position = list(steps).index(source) + 1
    steps.insert(position, verify)
    steps.insert(position + 1, gate)

    # The release decides the format code offered for the upload.
    child(one(steps, "t:process[@id='xdsQueryChoices']"), 'input', f'"{release}"', name='release')

    # A validated document is a CDA, so the generic "describe a non-CDA file" branch cannot apply.
    describe = [i for i in steps.findall('t:if', ns)
                if i.find('t:cond', ns) is not None and "uploadIsCda} = 'false'" in i.find('t:cond', ns).text]
    assert len(describe) == 1
    index = list(steps).index(describe[0])
    steps.remove(describe[0])
    guard = ET.Element(tag('if'), hidden='true')
    child(guard, 'cond', "$xdsPrepare{uploadIsCda} = 'false'")
    rejected = child(guard, 'then')
    child(rejected, 'log', '"XDS-INPUT: the document is not a CDA. Nothing was uploaded."', level='ERROR')
    child(rejected, 'exit', success='false', desc='Stopped: the document is not a CDA')
    steps.insert(index, guard)
    preset = ET.Element(tag('if'), hidden='true')
    child(preset, 'cond', 'string-length(normalize-space($xdsQueryChoices{defaultFormatLabels})) > 0')
    child(child(preset, 'then'), 'assign', '$xdsQueryChoices{defaultFormatLabels}', to='uploadFormatDefault', type='string')
    steps.insert(index + 1, preset)

    one(root, 't:output/t:success/t:default').text = (
        f'"The document passed the implemented checks for {label}, was uploaded to DDS, and its retrieval in the '
        "producer's system was evidenced by a screenshot. See the report for coverage details.\"")
    one(root, 't:output/t:failure/t:default').text = (
        f'"The upload test failed. Open the failed step to distinguish {label} validation findings (nothing was '
        'uploaded), an unreadable document or a DDS rejection."')
    return root


def main(staged):
    suite_path = staged / 'testSuite.xml'
    suite = ET.parse(suite_path)
    generic = ET.parse(staged / 'testCases/upload-cda-to-xds.xml').getroot()
    for slot in upload_sessions():
        tree = ET.ElementTree(typed(generic, slot))
        ET.indent(tree, space='    ')
        tree.write(staged / 'testCases' / (slot['case'] + '.xml'), encoding='UTF-8', xml_declaration=True)
        child(suite.getroot(), 'testcase', id=slot['case'])
    one(suite.getroot(), 't:metadata/c:version').text = '1.1.0'
    one(suite.getroot(), 't:metadata/c:description').text = (
        'Upload a document to DDS, confirm in your own system that it can be found, and optionally deprecate it '
        'again: one generic test for any file, and one test per CDA release that validates the document against '
        'that release before uploading it. Deployed only when XDS is enabled.')
    ET.indent(suite, space='    ')
    suite.write(suite_path, encoding='UTF-8', xml_declaration=True)


if __name__ == '__main__':
    main(Path(sys.argv[1]))
