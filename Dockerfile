FROM gcc:12-bookworm AS build
WORKDIR /src
COPY cpp/ cpp/
COPY third_party/ third_party/
RUN g++ -std=c++17 -O2 -Wall -Wextra -Wpedantic -pthread \
    cpp/main.cpp cpp/evaluation.cpp cpp/cvm_funds.cpp cpp/cvm_financial_utils.cpp cpp/hedge_funds.cpp cpp/data_catalog.cpp cpp/strategy_portfolio.cpp cpp/daily_returns.cpp cpp/surface_api.cpp cpp/portfolio_api.cpp cpp/portfolio_optimizer.cpp cpp/strategy_simulation.cpp cpp/black_scholes.cpp cpp/volatility_models.cpp \
    cpp/local_vol_surface.cpp cpp/log_spot_simulation.cpp cpp/numpy_random.cpp \
    cpp/market_surface.cpp cpp/smile_interpolation.cpp -o /tradeswift-api

FROM debian:bookworm-slim
RUN apt-get update \
    && apt-get install --no-install-recommends --yes ca-certificates curl libstdc++6 \
    && rm -rf /var/lib/apt/lists/*
COPY --from=build /tradeswift-api /usr/local/bin/tradeswift-api
WORKDIR /app
COPY data/processors/funds/cdi_quant_feeder_funds.csv /app/data/processors/funds/cdi_quant_feeder_funds.csv
COPY third_party/numpy-random-LICENSE /usr/share/licenses/tradeswift/numpy-random-LICENSE
USER 65532:65532
EXPOSE 8001
ENV PORT=8001
ENTRYPOINT ["/usr/local/bin/tradeswift-api"]
