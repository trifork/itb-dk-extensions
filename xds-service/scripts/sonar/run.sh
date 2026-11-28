#!/usr/bin/env bash
# Full zero-finding gate for one Maven project (default xds-service; --project cda-validator for CDA): compile,
# resolve the pinned engine and analyzers, collect the compiled test classpath, scan. Other arguments go to
# sonar-java.py.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/../../.."
project=xds-service
args=()
while (($#)); do
    case $1 in
        --project) project=$2; shift 2 ;;
        --project=*) project=${1#--project=}; shift ;;
        *) args+=("$1"); shift ;;
    esac
done
mvn=(mvn --batch-mode --no-transfer-progress --quiet)
"${mvn[@]}" -f xds-service/scripts/sonar/pom.xml generate-resources "-Dsonar.output=$PWD/$project/target/sonar"
"${mvn[@]}" -f "$project/pom.xml" test-compile dependency:build-classpath \
    -Dmdep.includeScope=test "-Dmdep.outputFile=$PWD/$project/target/sonar/classpath.txt"
python3 xds-service/scripts/sonar/sonar-java.py --project "$project" ${args[@]+"${args[@]}"}
