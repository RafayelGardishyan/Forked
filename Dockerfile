# SPDX-License-Identifier: MIT
# Copyright (c) 2026 Rafayel Gardishyan
#
# Licensed under the MIT License. See LICENSE in the project root for details.

FROM --platform=$BUILDPLATFORM eclipse-temurin:21-jdk AS build
WORKDIR /workspace

COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle ./gradle
RUN chmod +x ./gradlew && ./gradlew --no-daemon dependencies > /dev/null 2>&1 || true

COPY src ./src
COPY docs/agent-guide.md ./docs/agent-guide.md
RUN ./gradlew --no-daemon installDist -x test

FROM eclipse-temurin:21-jre-alpine
LABEL org.opencontainers.image.title="Forked" \
      org.opencontainers.image.description="Self-hosted personal recipe book" \
      org.opencontainers.image.source="https://github.com/RafayelGardishyan/Forked" \
      org.opencontainers.image.licenses="MIT"
RUN addgroup -S app && adduser -S app -G app
WORKDIR /app

COPY --from=build /workspace/build/install/forked ./

ENV PORT=8080

USER app
EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=15s --retries=3 \
  CMD wget -qO- http://127.0.0.1:8080/api/v1/health || exit 1

ENTRYPOINT ["/app/bin/forked"]
