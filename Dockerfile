FROM gcc:12-bookworm AS build
WORKDIR /src
COPY Makefile ./
RUN apt-get update && apt-get install --no-install-recommends --yes curl unzip ca-certificates libcurl4-openssl-dev
COPY cpp/fetch_duckdb.sh cpp/
RUN make build/duckdb/libduckdb.so
COPY cpp/ cpp/
COPY third_party/ third_party/
RUN make -j2 all

FROM debian:bookworm-slim
RUN apt-get update \
    && apt-get install --no-install-recommends --yes ca-certificates curl libcurl4 libstdc++6 unzip \
    && rm -rf /var/lib/apt/lists/*
COPY --from=build /src/build/tradeswift-api /usr/local/bin/tradeswift-api
COPY --from=build /src/build/duckdb/libduckdb.so /usr/local/bin/duckdb/libduckdb.so
WORKDIR /app
COPY data/processors/funds/ /app/data/processors/funds/
COPY data/processors/ibov/ticker_overrides.csv /app/data/processors/ibov/ticker_overrides.csv
COPY third_party/scipy-LICENSE /usr/share/licenses/tradeswift/scipy-LICENSE
COPY third_party/numpy-random-LICENSE /usr/share/licenses/tradeswift/numpy-random-LICENSE
COPY third_party/duckdb-LICENSE /usr/share/licenses/tradeswift/duckdb-LICENSE
RUN mkdir -p data_lake/ckan && chown -R 65532:65532 data_lake
USER 65532:65532
EXPOSE 8001
ENV PORT=8001
ENTRYPOINT ["/usr/local/bin/tradeswift-api"]
