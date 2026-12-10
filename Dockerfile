FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml .
COPY src/ src/
RUN mvn -B package

FROM eclipse-temurin:17-jre-jammy
WORKDIR /app
RUN apt-get update && apt-get install -y --no-install-recommends python3-venv && rm -rf /var/lib/apt/lists/*
COPY analisador/requirements.txt analisador/
RUN python3 -m venv /opt/venv && /opt/venv/bin/pip install --no-cache-dir -r analisador/requirements.txt
ENV PATH="/opt/venv/bin:${PATH}"
COPY --from=build /app/target/pcv-bb.jar target/
COPY analisador/analisar analisador/
COPY --chmod=755 run_all.sh .
ENTRYPOINT ["./run_all.sh"]
CMD ["iniciar"]
