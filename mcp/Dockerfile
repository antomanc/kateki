# Multi-stage build for the self-hosted Kateki MCP & Sync server (:mcp).
# Build from the repository root (requires no Android SDK):
#   docker build -f mcp/Dockerfile -t kateki-mcp .

FROM eclipse-temurin:21-jdk AS builder
WORKDIR /src
COPY gradlew gradlew.bat build.gradle.kts gradle.properties ./
COPY gradle ./gradle
COPY build-logic ./build-logic
COPY config ./config
COPY core/model ./core/model
COPY core/nutrition ./core/nutrition
COPY core/sync ./core/sync
COPY mcp ./mcp
# Build only the pure-JVM modules needed by :mcp (avoids requiring Android SDK / :app).
RUN --mount=type=cache,target=/root/.gradle,sharing=locked printf '%s\n' \
    'enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")' \
    'pluginManagement {' \
    '    includeBuild("build-logic")' \
    '    repositories { google(); mavenCentral(); gradlePluginPortal() }' \
    '}' \
    'dependencyResolutionManagement {' \
    '    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)' \
    '    repositories { google(); mavenCentral() }' \
    '}' \
    'rootProject.name = "kateki"' \
    'include(":core:model", ":core:nutrition", ":core:sync", ":mcp")' \
    > settings.gradle.kts \
    && ./gradlew :mcp:installDist --no-daemon

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=builder /src/mcp/build/install/mcp ./
COPY core/data/src/main/assets/nutrition_core.db /data/nutrition_core.db

ENV KATEKI_BIND_HOST=0.0.0.0
ENV KATEKI_PORT=8787
ENV KATEKI_NUTRITION_DB=/data/nutrition_core.db
ENV KATEKI_STATE_DB=/state/kateki_mcp_state.db

VOLUME ["/state"]
EXPOSE 8787

ENTRYPOINT ["/app/bin/mcp"]
