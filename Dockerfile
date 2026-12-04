# syntax=docker/dockerfile:1
#
# Targets
#   (default)      runtime image: `docker run IMAGE` evaluates sample/; `docker run -p 8080:8080 IMAGE serve` starts the API
#   --target test  runs the full `mvn verify` suite (unit + Spring integration tests) during the build
#
# Image tags are pinned; Maven dependency versions are pinned by the Spring Boot parent in pom.xml.

# ---------- build: compile once, dependencies cached in their own layer ----------
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src src
COPY tests tests
COPY sample sample
# Tests are compiled here (so a broken test fails the image build) but executed only in the `test` target.
RUN mvn -B -q package -DskipTests

# ---------- test: `docker build --target test .` ----------
FROM build AS test
RUN mvn -B verify

# ---------- runtime: JRE only, non-root ----------
FROM eclipse-temurin:21-jre AS runtime
RUN groupadd --system app && useradd --system --gid app --home-dir /app --shell /usr/sbin/nologin app
WORKDIR /app
COPY --from=build /src/target/bond-engine.jar app.jar
COPY sample sample
RUN mkdir out && chown app:app out
USER app
EXPOSE 8080
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
CMD ["evaluate"]
