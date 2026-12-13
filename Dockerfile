# Prism gateway image: builds the jar with Maven, then runs it on a slim JRE.
# Used by docker-compose.demo.yml (local one-command demo, GitHub Codespaces).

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
LABEL org.opencontainers.image.title="Prism LLM Gateway" \
      org.opencontainers.image.description="OpenAI-compatible LLM gateway with virtual keys, budgets, failover, smart routing and a semantic cache" \
      org.opencontainers.image.source="https://github.com/Rachit3021/prism-llm-gatewa"
USER prism
EXPOSE 8080
# /healthz: 200 when the gateway is up and its database answers.
HEALTHCHECK --interval=10s --timeout=3s --start-period=30s --retries=5 \
  CMD curl -fsS -o /dev/null http://localhost:8080/healthz || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
