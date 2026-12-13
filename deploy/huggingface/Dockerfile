# All-in-one Prism image for Hugging Face Spaces (one container): gateway + PostgreSQL/pgvector +
# both mock providers, started by entrypoint.sh. Listens on 7860 (the Spaces default) and runs as
# uid 1000, as Spaces require. Data lives inside the container and resets on restart; the demo keys
# are re-seeded automatically.
#
# Built by GitHub Actions as ghcr.io/<owner>/<repo>:space  (build context: repository root)
#   docker build -f deploy/huggingface/Dockerfile -t prism-space .

# ---- build the gateway jar ----
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src src
RUN mvn -q -B -DskipTests package

# ---- runtime: PostgreSQL 16 + pgvector, Java 21, Python 3 ----
FROM pgvector/pgvector:pg16
RUN apt-get update \
    && apt-get install -y --no-install-recommends python3 curl \
    && rm -rf /var/lib/apt/lists/*
COPY --from=eclipse-temurin:21-jre /opt/java/openjdk /opt/java/openjdk
ENV JAVA_HOME=/opt/java/openjdk \
    PATH="/opt/java/openjdk/bin:/usr/lib/postgresql/16/bin:${PATH}"

RUN useradd --create-home --uid 1000 user
WORKDIR /app
COPY --from=build /src/target/prism-gateway-*.jar app.jar
COPY data data
COPY scripts/mock_provider.py scripts/mock_provider.py
COPY deploy/huggingface/entrypoint.sh entrypoint.sh
RUN chmod +x entrypoint.sh && chown -R user:user /app

USER user
ENV HOME=/home/user \
    PORT=7860 \
    PRISM_DATA_DIR=/app/data \
    PRISM_FRAME_ANCESTORS="'self' https://huggingface.co"
EXPOSE 7860
# Override the base image's postgres entrypoint.
ENTRYPOINT []
CMD ["/app/entrypoint.sh"]
