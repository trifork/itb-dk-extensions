# syntax=docker/dockerfile:1
# The pinned upstream image is supplied by Compose (or explicitly for CI candidates).
ARG CDA_VALIDATOR_IMAGE
# Multi-platform index digest of the tag (docker buildx imagetools inspect); update both together.
FROM --platform=$BUILDPLATFORM maven:3.9.11-eclipse-temurin-25@sha256:407c4423cec0cf2981055bc2c6c0dc211d9605b6669279b95997f2d1c7e91e2c AS build
WORKDIR /build/cda-validator
COPY pom.xml ./
COPY src ./src
COPY domain ./domain
# Unit tests run by default. CI sets this to true only after the same commit passed them in the
# build job; compilation, formatting and packaging are still checked.
ARG CDA_SKIP_TESTS=false
RUN --mount=type=cache,id=cda-validator-maven,target=/root/.m2,sharing=locked mvn --batch-mode --no-transfer-progress -DskipTests="$CDA_SKIP_TESTS" clean verify

FROM ${CDA_VALIDATOR_IMAGE} AS runtime
COPY domain/cda-dk /validator/resources/cda-dk
COPY --from=build /build/cda-validator/target/validator-plugin-cda-dk.jar /validator/resources/cda-dk/plugins/validator-plugin-cda-dk.jar
COPY --from=build /build/cda-validator/target/validator-plugin-cda-dk-preview.jar /validator/extensions/cda-preview.jar
ENV validator.resourceRoot=/validator/resources
# Load only the thin preview extension alongside the upstream application. The
# shaded Gazelle plugin remains isolated in the domain's plugin class loader.
ENTRYPOINT ["java", "-XX:+ExitOnOutOfMemoryError", "-Djava.security.egd=file:/dev/./urandom", "-Dloader.path=/validator/extensions", "-cp", "/validator/validator.jar", "org.springframework.boot.loader.launch.PropertiesLauncher"]
