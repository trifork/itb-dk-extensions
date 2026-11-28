#!/usr/bin/env python3
"""Run the SonarLint analysis engine and the Sonar Java analyzers locally over one Maven project, with its compiled
test classpath.

Prerequisite: run.sh (or its two Maven steps), which compiles the project, resolves the engine and analyzers from Maven
Central at the versions in xds-service/scripts/sonar/pom.xml, and writes the classpath files in <project>/target/sonar.
Exit status 1 when there is any finding.
"""
import argparse
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[3]
DRIVER = Path(__file__).resolve().parent / 'SonarLocal.java'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--project', type=Path, default=Path('xds-service'),
                        help='Maven project to analyze, relative to the repository root (default xds-service)')
    parser.add_argument('--java-home', type=Path, help='JDK (25+) that runs the analyzer')
    parser.add_argument('--java-source', default='25', help='Java language level of the analyzed code')
    args = parser.parse_args()
    project = (ROOT / args.project).resolve()
    sonar = project / 'target/sonar'
    engine_file, plugins_file, classpath_file = (sonar / name for name in
                                                 ('engine-classpath.txt', 'plugins.txt', 'classpath.txt'))
    for artifact in (engine_file, plugins_file, classpath_file):
        if not artifact.is_file():
            parser.error(f'Missing {artifact}: run xds-service/scripts/sonar/run.sh first')
    engine = engine_file.read_text().strip()

    classpath = [str(project / suffix) for suffix in ('target/classes', 'target/test-classes')
                 if (project / suffix).is_dir()]
    classpath.extend(p for p in classpath_file.read_text().strip().split(os.pathsep) if p)
    classpath = list(dict.fromkeys(classpath))
    if any(not Path(p).exists() for p in classpath):
        parser.error('Compiled classpath is stale; rerun xds-service/scripts/sonar/run.sh')

    java_home = args.java_home or (Path(os.environ['SONAR_JAVA_HOME']) if 'SONAR_JAVA_HOME' in os.environ else None)
    if java_home is None and sys.platform == 'darwin':
        java_home = Path(subprocess.check_output(['/usr/libexec/java_home', '-v', '25'], text=True).strip())
    java = str(java_home / 'bin/java') if java_home else shutil.which('java')
    javac = str(java_home / 'bin/javac') if java_home else shutil.which('javac')
    if not java or not javac:
        parser.error('Provide a Java 25+ JDK with --java-home')
    output = project / 'target/reports/sonar-java.json'
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix=f'{project.name}-sonar-') as directory:
        work = Path(directory)
        cp_file = work / 'classpath.txt'
        cp_file.write_text(','.join(classpath))
        subprocess.run([javac, '-cp', engine, '-d', str(work), str(DRIVER)], check=True)
        subprocess.run([java, '-cp', os.pathsep.join((str(work), engine)), 'SonarLocal', str(project),
                        str(plugins_file), str(output), str(cp_file), str(work / 'analysis'), str(java_home or ''),
                        args.java_source], check=True)
    report = json.loads(output.read_text())
    print(f"Sonar Java: {report['files']} files, {report['rules']} active rules, {len(report['issues'])} findings")
    for issue in report['issues']:
        print(f"{issue.get('file')}:{issue.get('line', '')} {issue['rule']} {issue['message']}")
    print(f'Report: {output}')
    return 1 if report['issues'] else 0


if __name__ == '__main__':
    sys.exit(main())
