FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --chown=1001:0 target/quarkus-app/ ./
COPY third_party/numpy-random-LICENSE /usr/share/licenses/tradeswift/numpy-random-LICENSE
COPY data/processors/funds/cdi_quant_feeder_funds.csv /app/data/processors/funds/cdi_quant_feeder_funds.csv
COPY data/processors/funds/cdi_data.csv data/processors/funds/top_funds_quant.csv /app/data/processors/funds/
USER 1001
EXPOSE 8001
ENTRYPOINT ["java", "-jar", "quarkus-run.jar"]
