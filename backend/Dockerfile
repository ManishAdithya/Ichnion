# syntax=docker/dockerfile:1
# One build, two images:  docker build --target api|worker backend
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml ./
COPY common/pom.xml common/
COPY api/pom.xml api/
COPY worker/pom.xml worker/
COPY common/src common/src
COPY api/src api/src
COPY worker/src worker/src
RUN --mount=type=cache,target=/root/.m2 mvn -q -B package -DskipTests
RUN for m in api worker; do java -Djarmode=tools -jar $m/target/ichnion-$m.jar extract --destination /out/$m; done
# Playwright unpacks its driver (a Node binary and a package) from two jars on every launch. Unpack it once instead,
# for this platform only, and drop the jar that carries binaries for all of them.
RUN set -eu; cd /tmp; \
    jar xf "$(ls /out/worker/lib/driver-1*.jar)"; jar xf "$(ls /out/worker/lib/driver-bundle-*.jar)"; \
    case "$(uname -m)" in aarch64) d=linux-arm64 ;; *) d=linux ;; esac; \
    mkdir /out/playwright-driver; mv driver/package "driver/$d/node" /out/playwright-driver/; \
    chmod +x /out/playwright-driver/node; rm /out/worker/lib/driver-bundle-*.jar

FROM eclipse-temurin:21-jre-noble AS base
RUN useradd --system --uid 10001 --create-home ichnion && install -d -o ichnion -m 700 /data
WORKDIR /app
COPY --chmod=755 docker-healthcheck.sh /usr/local/bin/healthcheck
ENV JAVA_OPTS="-XX:MaxRAMPercentage=65 -XX:+ExitOnOutOfMemoryError"
HEALTHCHECK --interval=10s --timeout=5s --start-period=60s --retries=6 CMD ["healthcheck"]

FROM base AS worker
ENV PLAYWRIGHT_BROWSERS_PATH=/opt/browsers JAVA_OPTS="-XX:MaxRAMPercentage=40 -XX:+ExitOnOutOfMemoryError"
COPY --from=build /out/playwright-driver /opt/playwright-driver
RUN apt-get update && apt-get install -y --no-install-recommends libatomic1 \
    && /opt/playwright-driver/node /opt/playwright-driver/package/cli.js install --with-deps --only-shell chromium \
    && rm -rf /var/lib/apt/lists/*
COPY --from=build /out/worker ./
USER ichnion
CMD ["sh", "-c", "exec java $JAVA_OPTS -Dplaywright.cli.dir=/opt/playwright-driver -jar ichnion-worker.jar"]

FROM base AS api
COPY --from=build /out/api ./
USER ichnion
EXPOSE 8080
CMD ["sh", "-c", "exec java $JAVA_OPTS -jar ichnion-api.jar"]
