# Maven dependency review — 28 November 2026

This reviews both POMs, their resolved direct dependency versions and build plugins
(including XDS's `lint` profile). Resolved versions come from `mvn dependency:list`
and `help:effective-pom`; available versions were checked against Maven Central or
the configured NSP/IHE repository metadata on 28 November 2026. Pre-releases were
excluded. This review does not replace a full transitive vulnerability scan.

Current baseline: both projects use JDK 25 and JUnit Jupiter 6.1.3 without Vintage.
XDS runs on Spring Boot 4.1.1 with IPF 6.0.0, whose BOM manages CXF 4.2.4. Its
OpenAPI generator uses `useSpringBoot4` and `useJspecify`; Spring MVC uses Jackson 3,
while the GITB adapter keeps Jackson 2 (`jackson-datatype-jsr310` 2.21.5). CDA uses
`ph-schematron-isosch` 10.0.2 (stylesheets only) and Saxon-HE 13.0, and provided
Spring 7.0.9 / Servlet 6.1.0 / jsoup 1.23.2 compatible with the pinned validator runtime.

## Recommended order

1. Low-risk updates within current majors: XDS Commons Lang 3.20.0 → 3.22.0 and
   JaCoCo 0.8.14 → 0.8.16; Spotless 3.10.1 → 3.12.0 in both projects.
2. Align XDS build plugins with CDA: Surefire/Failsafe 3.5.4 → 3.5.6 (3.6.1 is
   the next minor), compiler 3.15.0 (Boot-managed) → 3.16.0, dependency-plugin 3.11.0.
   Consider CDA Shade 3.6.2 and jar-plugin 3.5.1.
3. Evaluate Boot 4.2.0 together with IPF 6.1.0; follow IPF's Boot compatibility
   table rather than upgrading Boot alone.
4. Evaluate GITB types 1.30.5 in both projects; verify the deployed ITB SOAP
   contract first. Also consider CDA Guava 33.8.0-jre and Saxon-HE 13.1.

For XDS changes, run Java 25 `mvn -f xds-service/pom.xml -Plint clean verify`,
the self-contained Sonar analysis and synthetic ITB interactions. For CDA changes,
run Java 25 Maven verification and the isolated Docker integration runner.
Keep existing negative-sample expectations and finding locations unchanged unless
there is a justified validation behavior change.

## Updates that need migration work

- CDA's Gazelle classes use `javax.xml.bind`. Replacing JAXB 2.3.9 with 4.0.9
  changes the API family to `jakarta.xml.bind`; it is not a compatible version bump.
- CDA SLF4J API/simple 1.7.36 should be reviewed together before moving to 2.0.20;
  account for Gazelle's logging dependencies and the isolated plugin classloader.
- CDA's provided Spring, Servlet and jsoup versions must match the pinned validator
  runtime; do not bump them independently (Spring 7.1.0 and jsoup 1.24.1 exist).
- `ph-schematron-isosch` 11.0.0 is a new major; only its stylesheets are used and
  transitive Java engine dependencies are excluded. See the
  [migration guide](https://github.com/phax/ph-schematron/wiki/Migrations).
- Keep logstash-logback-encoder 8.1 while the GITB adapter uses Jackson 2:
  [version 9 requires Jackson 3](https://github.com/logfellow/logstash-logback-encoder/releases).
  Jackson 2 artifacts have 2.23.0 available.
- swagger-annotations 3.0.0 is a new major; check generated OpenAPI sources.
- The Git commit plugin has moved from `pl.project13.maven:git-commit-id-plugin`
  4.9.10 to `io.github.git-commit-id:git-commit-id-maven-plugin` (10.0.1 available).
  Review configuration and generated `git.properties` when migrating. See the
  [upstream project](https://github.com/git-commit-id/git-commit-id-maven-plugin).

## Gazelle repository availability

Rechecked 19 September 2026.

The [IHE Nexus Maven repository](https://nexus.ihe-catalyst.net/repository/maven-public/)
is accessible again from the development machine without credentials. All 12
artifact metadata requests and all 31 pinned artifact downloads returned HTTP 200.
The 12 JARs and 19 POMs matched the previously vendored copies byte-for-byte
and by SHA-256 before those copies were removed from the repository.
The earlier 17 September check received HTTP 403 with an IP-allowlist requirement;
the restored access was verified locally, not from GitHub Actions.

The updated project POM passed Java 25 `mvn clean verify` with an empty temporary
Maven cache and empty user settings: 1,135 tests passed, with formatting checks
successful. All 31 Gazelle graph artifacts resolved from Nexus and matched the
removed snapshot's SHA-256 values. The self-contained Sonar Java scan checked
24 files with 599 rules and reported zero findings or failed files. The source-built
Docker image passed all 265 HTTP integration tests; all 111 catalogued sample
cases executed, with none missing. Reports remain under `test-results/` and
`cda-validator/target/`.

Both direct dependencies already use their latest published releases:
`net.ihe.gazelle.cdabasic.validator:cdabasicapp-validator-jar:1.0.0` and
`net.ihe.gazelle:ccdav21-validator-jar:0.0.2` (metadata linked in the inventory below).
The transitive graph has newer releases at these coordinates:

| Transitive artifact | Current JAR | Latest release |
| --- | --- | --- |
| `net.ihe.gazelle:cdabasic-validator-jar` | 0.3 | [1.1.3](https://nexus.ihe-catalyst.net/repository/maven-public/net/ihe/gazelle/cdabasic-validator-jar/maven-metadata.xml) |
| `net.ihe.gazelle.cda:cda-code-jar` | 1.7 | [1.10](https://nexus.ihe-catalyst.net/repository/maven-public/net/ihe/gazelle/cda/cda-code-jar/maven-metadata.xml) |
| `net.ihe.gazelle.common.code:common-code-jar` | 1.8 | [2.0.3](https://nexus.ihe-catalyst.net/repository/maven-public/net/ihe/gazelle/common/code/common-code-jar/maven-metadata.xml) |
| `net.ihe.gazelle.common.code:common-operations-jar` | 0.9 | [1.1.0](https://nexus.ihe-catalyst.net/repository/maven-public/net/ihe/gazelle/common/code/common-operations-jar/maven-metadata.xml) |
| `net.ihe.gazelle.datatypes:datatypes-code-jar` | 1.9 | [1.10](https://nexus.ihe-catalyst.net/repository/maven-public/net/ihe/gazelle/datatypes/datatypes-code-jar/maven-metadata.xml) |
| `net.ihe.gazelle:ihe-xmltools-jar` | 0.2 | [1.0.4](https://nexus.ihe-catalyst.net/repository/maven-public/net/ihe/gazelle/ihe-xmltools-jar/maven-metadata.xml) |
| `net.ihe.gazelle.voc:voc-code-jar` | 1.0 | [1.1](https://nexus.ihe-catalyst.net/repository/maven-public/net/ihe/gazelle/voc/voc-code-jar/maven-metadata.xml) |

`infr-code-jar:1.0`, `nblock-code-jar:1.1` and `tudresden-ocl-types:3.0.0`
also match their latest published releases. Maven also resolves POM-only versions
while mediating the graph; they are not additional runtime JARs.

These transitive releases are candidates for a coordinated compatibility review,
not automatic overrides of the two direct validators' dependency graphs. In
particular, the [CDA basic 1.1.3 POM](https://nexus.ihe-catalyst.net/repository/maven-public/net/ihe/gazelle/cdabasic-validator-jar/1.1.3/cdabasic-validator-jar-1.1.3.pom)
requires newer CDA, datatype, vocabulary and common model libraries and adds
UCUM dependencies. `cdabasic-validator-jar` is distinct from the direct
`cdabasicapp-validator-jar`. No dependency versions or validation behavior were
changed by this recheck; adopting candidates requires Java 25 verification,
Sonar analysis and actual container integration tests.

The project resolves these pinned dependencies from HTTPS IHE Nexus through
[Trifork's Maven proxy](https://nexus3.trifork.com/repository/maven-ihe-proxy/)
(switched on 22 September 2026 after repeated connection timeouts from GitHub runners);
the checked-in Maven artifacts and their Docker/CI inventory checks were removed.
Maven Central is listed first for standard libraries. The Nexus entry uses
`irisa-sumo`, matching the upstream POM repository ID to replace its legacy HTTP
URL. Release checksum verification remains mandatory, snapshots are disabled,
and CI still uses a fresh Maven cache. Host Maven and Docker source builds use the
same POM repository URL and require no Nexus credentials. The proxy's anonymous
role grants read/browse only for `maven-ihe-proxy`. Clean builds require access to
Trifork Nexus and Central; uncached IHE artifacts also require the proxy to reach
IHE Nexus. Retain cached release artifacts and configure their cache age to avoid
unnecessary upstream revalidation during outages. Upstream POMs and JARs retain their original licence declarations
and notices; they are not relicensed as this repository's code.


## Version inventory

“Available” is the latest release at the same coordinates on Maven Central (Gazelle
and SEAL from IHE/NSP Nexus). Inherited default plugins are listed for visibility,
not as a recommendation to override every parent-managed version.

### CDA validator

| Kind | Artifact | Resolved | Available |
| --- | --- | --- | --- |
| dependency | `org.springframework:spring-web` / `spring-context` (provided) | 7.0.9 | 7.1.0 |
| dependency | `jakarta.servlet:jakarta.servlet-api` (provided) | 6.1.0 | 6.1.0 |
| dependency | `org.jsoup:jsoup` (provided) | 1.23.2 | 1.24.1 |
| dependency | `com.fasterxml.jackson.core:jackson-databind` (test) | 2.21.7 | 2.23.0 |
| dependency | `com.helger.schematron:ph-schematron-isosch` | 10.0.2 | 11.0.0 |
| dependency | `org.junit.jupiter:junit-jupiter` (test) | 6.1.3 | 6.1.3 |
| dependency | `eu.europa.ec.itb:gitb-types` | 1.25.1 | 1.30.5 |
| dependency | `net.ihe.gazelle.cdabasic.validator:cdabasicapp-validator-jar` | 1.0.0 | 1.0.0 |
| dependency | `net.ihe.gazelle:ccdav21-validator-jar` | 0.0.2 | 0.0.2 |
| dependency | `commons-httpclient:commons-httpclient` | 3.1 | 3.1 |
| dependency | `net.sf.saxon:Saxon-HE` | 13.0 | 13.1 |
| dependency | `com.google.guava:guava` | 33.7.1-jre | 33.8.0-jre |
| dependency | `xerces:xercesImpl` | 2.12.2 | 2.12.2 |
| dependency | `javax.xml.bind:jaxb-api` | 2.3.1 | 2.3.1 |
| dependency | `com.sun.xml.bind:jaxb-impl` | 2.3.9 | 4.0.9 |
| dependency | `org.slf4j:slf4j-api` / `slf4j-simple` | 1.7.36 | 2.0.20 |
| plugin | `com.diffplug.spotless:spotless-maven-plugin` | 3.10.1 | 3.12.0 |
| plugin | `maven-compiler-plugin` | 3.16.0 | 3.16.0 |
| plugin | `maven-surefire-plugin` / `maven-failsafe-plugin` (`container-it`) | 3.5.6 | 3.6.1 |
| plugin | `maven-shade-plugin` | 3.6.0 | 3.6.2 |
| plugin | `maven-jar-plugin` | 3.5.0 | 3.5.1 |
| plugin | `maven-clean-plugin` / `maven-resources-plugin` | 3.5.0 | 3.5.0 |
| plugin | `maven-install-plugin` / `maven-deploy-plugin` | 3.2.0 | 3.2.0 |
| plugin | `maven-site-plugin` | 3.22.0 | 3.22.0 |

The standalone HTTP client `cda-validator/tests/pom.xml` uses the same JUnit
(6.1.3), Jackson (2.21.7), jsoup (1.23.2), compiler and Surefire/Failsafe versions.

### XDS service

| Kind | Artifact | Resolved | Available |
| --- | --- | --- | --- |
| parent | `org.springframework.boot:spring-boot-starter-parent` | 4.1.1 | 4.2.0 |
| BOM | `org.openehealth.ipf:ipf-dependencies` | 6.0.0 | 6.1.0 |
| BOM | `org.junit:junit-bom` (Jupiter; Vintage removed) | 6.1.3 | 6.1.3 |
| dependency | `org.springframework.boot:spring-boot-starter-web` / `-validation` / `-actuator` / `-test` | 4.1.1 | 4.2.0 |
| dependency | `org.openehealth.ipf.commons:ipf-commons-ihe-xds` | 6.0.0 | 6.1.0 |
| dependency | `org.apache.cxf:cxf-rt-frontend-jaxws` / `-features-logging` / `-transports-http` / `-transports-http-jetty` (test) | 4.2.4 | 4.2.4 |
| dependency | `eu.europa.ec.itb:gitb-types-jakarta` | 1.25.1 | 1.30.5 |
| dependency | `org.apache.commons:commons-lang3` | 3.20.0 | 3.22.0 |
| dependency | `io.micrometer:micrometer-registry-prometheus` | 1.17.1 | 1.18.0 |
| dependency | `dk.sosi.seal:seal` | 3.0.0 | [3.0.0](https://nexus.nspop.dk/nexus/content/groups/public/dk/sosi/seal/seal/maven-metadata.xml) |
| dependency | `org.glassfish.jaxb:jaxb-runtime` | 4.0.9 | 4.0.9 |
| dependency | `org.openapitools:jackson-databind-nullable` | 0.2.11 | 0.2.13 |
| dependency | `com.fasterxml.jackson.datatype:jackson-datatype-jsr310` | 2.21.5 | 2.23.0 |
| dependency | `io.swagger.core.v3:swagger-annotations` | 2.2.55 | 3.0.0 |
| dependency | `net.logstash.logback:logstash-logback-encoder` | 8.1 | 9.0 |
| plugin | `org.springframework.boot:spring-boot-maven-plugin` | 4.1.1 | 4.2.0 |
| plugin | `org.openapitools:openapi-generator-maven-plugin` | 7.25.0 | 7.28.0 |
| plugin | `com.diffplug.spotless:spotless-maven-plugin` | 3.10.1 | 3.12.0 |
| plugin | `org.jacoco:jacoco-maven-plugin` | 0.8.14 | 0.8.16 |
| plugin | `pl.project13.maven:git-commit-id-plugin` | 4.9.10 | 4.9.10 (relocated) |
| plugin | `maven-compiler-plugin` (Boot-managed) | 3.15.0 | 3.16.0 |
| plugin | `maven-surefire-plugin` / `maven-failsafe-plugin` | 3.5.4 | 3.6.1 |
| plugin | `maven-dependency-plugin` (Boot-managed) | 3.10.0 | 3.11.0 |
| plugin | `maven-pmd-plugin` (`lint`) | 3.28.0 | 3.28.0 |
| plugin | `maven-jar-plugin` | 3.5.1 | 3.5.1 |
| plugin | `maven-clean-plugin` / `maven-resources-plugin` | 3.5.0 | 3.5.0 |
| plugin | `maven-install-plugin` / `maven-deploy-plugin` | 3.1.4 | 3.2.0 |
| plugin | `maven-site-plugin` | 3.22.0 | 3.22.0 |
