# Prism gateway image: builds the jar with Maven, then runs it on a slim JRE.
# Used by docker-compose.demo.yml (local one-command demo, GitHub Codespaces, DigitalOcean).

# ---- build ----
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
# Resolve dependencies first so code changes don't re-download them.
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src src
# Tests need a live PostgreSQL; they run in CI/locally with `./mvnw test`, not in the image build.
RUN mvn -q -B -DskipTests package

# ---- run ----
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system --uid 10001 prism
COPY --from=build /src/target/prism-gateway-*.jar app.jar
COPY data data
ENV PRISM_DATA_DIR=/app/data \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
USER prism
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
