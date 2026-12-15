#!/usr/bin/env python3
"""Map deployed testcase order to durable, release-specific session slots."""
import json
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
TDL = '{http://www.gitb.com/tdl/v1/}'


def _suffix(rule):
    return re.sub(r'[^A-Z0-9]', '_', (rule['profile'] + '_' + rule['profileVersion']).upper())


def upload_case_id(target):
    """Test case ID of the typed DDS upload test for one exact release ID."""
    return 'upload-' + re.sub(r'[^a-z0-9]+', '_', target.lower()) + '-to-xds'


def upload_sessions(root=ROOT):
    """One typed DDS upload slot per release, in release suite order.

    Slot 0 of the deployed ``xds-upload`` suite is the generic upload test, so typed tests start at 1.
    """
    rulesets = {r['id']: r for r in json.loads((root/'cda-validator/domain/cda-dk/rulesets.json').read_text())['rulesets']}
    return [dict(index=index, target=s['target'], case=upload_case_id(s['target']), label=s['label'],
                 variable=f"ITB_XDS_UPLOAD_{_suffix(rulesets[s['target']])}_SESSION_ID")
            for index, s in enumerate(sessions(root), start=1)]


def sessions(root=ROOT):
    rulesets = {r['id']: r for r in json.loads((root/'cda-validator/domain/cda-dk/rulesets.json').read_text())['rulesets']}
    suite_dir = root/'get-up-and-running/test-suite'
    suite = ET.parse(suite_dir/'testSuite.xml')
    result = []
    for index, entry in enumerate(suite.findall(TDL + 'testcase')):
        testcase = ET.parse(suite_dir/'testCases'/(entry.attrib['id'] + '.xml'))
        targets = testcase.findall(f'.//{TDL}input[@name="type"]')
        if len(targets) != 1:
            raise ValueError(f'Expected one release target in {entry.attrib["id"]}')
        target = targets[0].text.strip().strip('"')
        rule = rulesets[target]
        suffix = _suffix(rule)
        # Keep existing saved sessions and the PHMR default used by API smoke tests.
        variable = 'ITB_ACTIVE_SESSION_ID' if target == 'phmr.v2.1.0' else f'ITB_{suffix}_SESSION_ID'
        result.append(dict(index=index, target=target, label=rule['label'], variable=variable))
    if len(result) != len(rulesets) or {s['target'] for s in result} != set(rulesets):
        raise ValueError('Expected exactly one session slot for every registered release')
    if len({s['variable'] for s in result}) != len(result):
        raise ValueError('Release session variable names collide')
    return result


if __name__ == '__main__':
    listing = upload_sessions if sys.argv[1:] == ['--uploads'] else sessions
    for session in listing():
        print(session['index'], session['variable'], session['label'], sep='\t')
