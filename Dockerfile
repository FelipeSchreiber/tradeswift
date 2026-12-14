FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml ./
COPY src/main/ src/main/
RUN --mount=type=cache,target=/root/.m2 mvn -B -ntp -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /src/target/quarkus-app/ ./
COPY third_party/scipy-LICENSE /usr/share/licenses/tradeswift/scipy-LICENSE
COPY third_party/numpy-random-LICENSE /usr/share/licenses/tradeswift/numpy-random-LICENSE
COPY third_party/duckdb-LICENSE /usr/share/licenses/tradeswift/duckdb-LICENSE
COPY third_party/xgboost-LICENSE /usr/share/licenses/tradeswift/xgboost-LICENSE
COPY data/processors/funds/ /app/data/processors/funds/
COPY data/processors/ibov/ticker_overrides.csv /app/data/processors/ibov/ticker_overrides.csv
RUN mkdir -p data_lake/ckan && chown -R 1001:0 data_lake
USER 1001
EXPOSE 8001
ENTRYPOINT ["java", "-jar", "quarkus-run.jar"]
