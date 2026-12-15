# syntax=docker/dockerfile:1
# Base images are pinned by multi-platform index digest; update tag and digest together.
FROM --platform=$BUILDPLATFORM maven:3.9.11-eclipse-temurin-25@sha256:407c4423cec0cf2981055bc2c6c0dc211d9605b6669279b95997f2d1c7e91e2c AS build
WORKDIR /build
COPY pom.xml ./
COPY src ./src
COPY scripts/sonar ./scripts/sonar
# Tests and the coverage gate run by default. CI sets this to true only after the same commit passed
# them in the quality and packaging jobs; compilation, PMD, CPD and formatting are still checked.
ARG XDS_SKIP_TESTS=false
# Maven Resolver waits up to 30 minutes for a stalled download by default (a CI build once sat for
# the whole job limit). Fail a stalled request after two minutes and retry it instead.
ENV MAVEN_ARGS="-Daether.connector.connectTimeout=30000 -Daether.connector.requestTimeout=120000 -Daether.connector.http.retryHandler.count=5"
RUN --mount=type=cache,target=/root/.m2,sharing=locked mvn --batch-mode --no-transfer-progress -DskipTests="$XDS_SKIP_TESTS" -Plint clean verify

# Test-only image runs the actual GITB adapter with synthetic in-process services.
FROM build AS fixture-build
RUN --mount=type=cache,target=/root/.m2,sharing=locked mvn --batch-mode --no-transfer-progress dependency:copy-dependencies -DincludeScope=test -DoutputDirectory=target/fixture-lib
FROM gcr.io/distroless/java25-debian13:nonroot@sha256:4618e7a1a1f5177222985347e1ffd503076f6be5837b89c8fd02800bd8551bde AS fixture
WORKDIR /app
COPY LICENSE /app/LICENSE
COPY --from=fixture-build /build/target/classes /app/classes
COPY --from=fixture-build /build/target/test-classes /app/test-classes
COPY --from=fixture-build /build/target/fixture-lib /app/lib
COPY --from=fixture-build /build/target/classes/com/trifork/ihexdsapi/gitb/ReadinessProbe.class /app/probe/com/trifork/ihexdsapi/gitb/ReadinessProbe.class
USER nonroot:nonroot
ENTRYPOINT ["java", "-cp", "/app/classes:/app/test-classes:/app/lib/*", "com.trifork.ihexdsapi.gitb.FixtureApplication"]

FROM gcr.io/distroless/java25-debian13:nonroot@sha256:4618e7a1a1f5177222985347e1ffd503076f6be5837b89c8fd02800bd8551bde AS runtime

LABEL org.opencontainers.image.source="https://github.com/trifork/itb-dk-extensions"
WORKDIR /app
COPY LICENSE /app/LICENSE
COPY --from=build --chown=nonroot:nonroot /build/target/xds-service-exec.jar /app/xds-service.jar
COPY --from=build --chown=nonroot:nonroot /build/target/classes/com/trifork/ihexdsapi/gitb/ReadinessProbe.class /app/probe/com/trifork/ihexdsapi/gitb/ReadinessProbe.class
ENV TZ=UTC CORRELATION_ID=x-request-id SERVICE_ID=itb-xds
EXPOSE 8080
USER nonroot:nonroot
ENTRYPOINT ["java", "-jar", "/app/xds-service.jar"]
