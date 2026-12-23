# --- build: produce the Spring Boot fat jar (frontend bundle is committed) ---
FROM eclipse-temurin:21-jdk AS build

WORKDIR /src

COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
RUN chmod +x gradlew

COPY src src

RUN ./gradlew --no-daemon bootJar

# --- runtime: JRE only, unprivileged user, read-only friendly ---
FROM eclipse-temurin:21-jre

WORKDIR /app

# Run as uid/gid 1000 to match the pod securityContext.
RUN (getent group 1000 >/dev/null || groupadd --gid 1000 app) \
    && (getent passwd 1000 >/dev/null || useradd --uid 1000 --gid 1000 --no-create-home --shell /usr/sbin/nologin app)

COPY --from=build /src/build/libs/kaspa-pulse-*.jar /app/app.jar

# 8080 serves the globe + API; 9090 serves health + Prometheus metrics (internal only).
EXPOSE 8080 9090

USER 1000:1000

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=65.0", "-XX:+ExitOnOutOfMemoryError", "-Djava.io.tmpdir=/tmp", "-jar", "/app/app.jar"]
