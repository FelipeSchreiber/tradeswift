.DEFAULT_GOAL := all
CXX ?= g++
CXXFLAGS ?= -std=c++17 -O2 -Wall -Wextra -Wpedantic -pthread
# Match NumPy's separate rounding of products and sums in ill-conditioned prices.
CXXFLAGS += -ffp-contract=off
BUILD_DIR ?= build
SERVER := $(BUILD_DIR)/tradeswift-api
DUCKDB_DIR := $(BUILD_DIR)/duckdb
DUCKDB_LINK := -L$(DUCKDB_DIR) -Wl,-rpath,'$$ORIGIN/duckdb' -lduckdb

$(DUCKDB_DIR)/duckdb.h $(DUCKDB_DIR)/libduckdb.so &: cpp/fetch_duckdb.sh
	bash $< $(DUCKDB_DIR)

$(BUILD_DIR)/server/parquet.o: $(DUCKDB_DIR)/duckdb.h $(DUCKDB_DIR)/libduckdb.so
$(BUILD_DIR)/server/parquet.o: CXXFLAGS += -I$(DUCKDB_DIR)

PRICING_TEST := $(BUILD_DIR)/black-scholes-test
VOLATILITY_TEST := $(BUILD_DIR)/volatility-models-test
LOCAL_VOL_TEST := $(BUILD_DIR)/local-vol-surface-test
SIMULATION_TEST := $(BUILD_DIR)/log-spot-simulation-test
RANDOM_TEST := $(BUILD_DIR)/numpy-random-test
MARKET_TEST := $(BUILD_DIR)/market-surface-test
INTERPOLATION_TEST := $(BUILD_DIR)/smile-interpolation-test
STRATEGY_TEST := $(BUILD_DIR)/strategy-simulation-test
PORTFOLIO_OPT_TEST := $(BUILD_DIR)/portfolio-optimizer-test
BACKTEST_TEST := $(BUILD_DIR)/backtest-engine-test
BACKTEST_CSV_TEST := $(BUILD_DIR)/backtest-csv-files-test
BACKTEST_CSV_CLI := $(BUILD_DIR)/backtest-csv
EWMA_TEST := $(BUILD_DIR)/ewma-volatility-test
TECH_INDICATORS_TEST := $(BUILD_DIR)/technical-indicators-test
STRATEGY_PORTFOLIO_TEST := $(BUILD_DIR)/strategy-portfolio-test
STRATEGY_OBJECT_TEST := $(BUILD_DIR)/strategy-object-test
CKAN_SCHEMA_TEST := $(BUILD_DIR)/ckan-schema-test
CKAN_PIPE_TEST := $(BUILD_DIR)/ckan-pipe-test
DATA_LAKE_TEST := $(BUILD_DIR)/data-lake-test
CORRELATION_DETERMINANT_TEST := $(BUILD_DIR)/correlation-determinant-files-test
MACD_FILE_TEST := $(BUILD_DIR)/macd-file-workflow-test
RSI_FILE_TEST := $(BUILD_DIR)/rsi-file-workflow-test
BOLLINGER_FILE_TEST := $(BUILD_DIR)/bollinger-file-workflow-test
STOCHASTIC_FILE_TEST := $(BUILD_DIR)/stochastic-file-workflow-test
CCI_FILE_TEST := $(BUILD_DIR)/cci-file-workflow-test
MOVING_AVERAGE_FILE_TEST := $(BUILD_DIR)/moving-average-file-workflow-test
ADX_FILE_TEST := $(BUILD_DIR)/adx-file-workflow-test
PSAR_FILE_TEST := $(BUILD_DIR)/psar-file-workflow-test
ICHIMOKU_FILE_TEST := $(BUILD_DIR)/ichimoku-file-workflow-test
CARRY_RATIO_FILE_TEST := $(BUILD_DIR)/carry-ratio-file-workflow-test
EWMA_CORRELATION_FILE_TEST := $(BUILD_DIR)/ewma-correlation-file-workflow-test
STRATEGY_METRICS_TEST := $(BUILD_DIR)/strategy-metrics-test
DAILY_RETURNS_TEST := $(BUILD_DIR)/daily-returns-test
FORECAST_SIDE := $(BUILD_DIR)/forecast-side
XGB_DIR := $(BUILD_DIR)/xgboost
FORECAST_CONSENSUS_TEST := $(BUILD_DIR)/forecast-consensus-test
FORECAST_ANOMALIES_TEST := $(BUILD_DIR)/forecast-anomalies-test
SIGNAL_DATA_GATHERER_TEST := $(BUILD_DIR)/signal-data-gatherer-test
STRATEGY_ALLOCATION_TEST := $(BUILD_DIR)/strategy-allocation-test
FINANCIAL_UTILS_TEST := $(BUILD_DIR)/cvm-financial-utils-test
FUND_BACKFILL_TEST := $(BUILD_DIR)/fund-type-backfill-test
FUND_ROLES_TEST := $(BUILD_DIR)/fund-roles-test
FUND_TYPE_SERIES_TEST := $(BUILD_DIR)/fund-type-series-test
FUND_AUM_TEST := $(BUILD_DIR)/fund-aum-category-test
FUND_INDEX_TEST := $(BUILD_DIR)/fund-index-utils-test
FUND_SERIES_TEST := $(BUILD_DIR)/fund-series-performance-test
FUND_DATE_TEST := $(BUILD_DIR)/fund-date-utils-test
FUND_BENCHMARK_TEST := $(BUILD_DIR)/fund-benchmark-utils-test
FUND_INDUSTRY_TEST := $(BUILD_DIR)/fund-industry-time-series-test
FUND_INDUSTRY_CLI := $(BUILD_DIR)/fund-industry-time-series
BALANCE_SHEET_TEST := $(BUILD_DIR)/balance-sheet-processor-test
INCOME_STATEMENT_TEST := $(BUILD_DIR)/income-statement-processor-test
CVM_STATEMENT_FILES_TEST := $(BUILD_DIR)/cvm-statement-files-test
CVM_STATEMENT_PROCESSOR_CLI := $(BUILD_DIR)/cvm-statement-processor
CVM_CDA_COLLECTOR_TEST := $(BUILD_DIR)/cvm-cda-collector-test
CVM_FUND_REGISTRY_TEST := $(BUILD_DIR)/cvm-fund-registry-test
CVM_FCA_COLLECTOR_TEST := $(BUILD_DIR)/cvm-fca-collector-test
CVM_OPEN_FUNDS_TEST := $(BUILD_DIR)/cvm-open-funds-collector-test
CVM_OPEN_FUND_FILES_TEST := $(BUILD_DIR)/cvm-open-fund-data-files-test
CVM_BALANCE_PLAN_TEST := $(BUILD_DIR)/cvm-balance-collector-plan-test
CVM_BALANCE_ARCHIVE_TEST := $(BUILD_DIR)/cvm-balance-collector-archive-test
CVM_BALANCE_COLLECTOR_TEST := $(BUILD_DIR)/cvm-balance-collector-test
CVM_BALANCE_COLLECTOR_CLI := $(BUILD_DIR)/cvm-balance-collector
CVM_DAILY_INFORME_TEST := $(BUILD_DIR)/cvm-daily-informe-test
IBOV_TICKER_MAP_CLI := $(BUILD_DIR)/ibov-ticker-map
MATH_SOURCES := cpp/black_scholes.cpp cpp/volatility_models.cpp cpp/local_vol_surface.cpp cpp/log_spot_simulation.cpp cpp/numpy_random.cpp cpp/market_surface.cpp cpp/smile_interpolation.cpp cpp/backtest_engine.cpp cpp/ewma_volatility.cpp
MATH_HEADERS := cpp/black_scholes.hpp cpp/volatility_models.hpp cpp/local_vol_surface.hpp cpp/log_spot_simulation.hpp cpp/numpy_random.hpp cpp/numpy_exponential_tables.hpp cpp/market_surface.hpp cpp/smile_interpolation.hpp cpp/backtest_engine.hpp cpp/ewma_volatility.hpp

.PHONY: all test clean ibov-ticker-map

DAILY_OHLC_CLI := $(BUILD_DIR)/daily-ohlc

.PHONY: daily-ohlc
daily-ohlc: $(DAILY_OHLC_CLI)

.PHONY: hedge-fund-index
hedge-fund-index: $(BUILD_DIR)/hedge-fund-index

$(BUILD_DIR)/hedge-fund-index: cpp/hedge_fund_index_cli.cpp cpp/hedge_fund_index_files.cpp cpp/hedge_fund_index_files.hpp cpp/hedge_fund_index.cpp cpp/hedge_fund_index.hpp cpp/csv.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) cpp/hedge_fund_index_cli.cpp cpp/hedge_fund_index_files.cpp cpp/hedge_fund_index.cpp -o $@

.PHONY: hedge-fund-index-signal
hedge-fund-index-signal: $(BUILD_DIR)/hedge-fund-index-signal

$(BUILD_DIR)/hedge-fund-index-signal: cpp/hedge_fund_index_signal_cli.cpp cpp/hedge_fund_index_signal_files.cpp cpp/hedge_fund_index_signal_files.hpp cpp/technical_indicators.cpp cpp/technical_indicators.hpp cpp/ewma_volatility.cpp cpp/ewma_volatility.hpp cpp/csv.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) cpp/hedge_fund_index_signal_cli.cpp cpp/hedge_fund_index_signal_files.cpp cpp/technical_indicators.cpp cpp/ewma_volatility.cpp -o $@

.PHONY: quant-aum
quant-aum: $(BUILD_DIR)/quant-aum

$(BUILD_DIR)/quant-aum: cpp/quant_aum_cli.cpp cpp/quant_aum_files.cpp cpp/quant_aum_files.hpp cpp/csv_reader.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) cpp/quant_aum_cli.cpp cpp/quant_aum_files.cpp -o $@

.PHONY: quant-hedge-fund-index
quant-hedge-fund-index: $(BUILD_DIR)/quant-hedge-fund-index

$(BUILD_DIR)/quant-hedge-fund-index: cpp/quant_hedge_fund_index_cli.cpp cpp/quant_hedge_fund_index_files.cpp cpp/quant_hedge_fund_index_files.hpp cpp/hedge_fund_index.cpp cpp/hedge_fund_index.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) cpp/quant_hedge_fund_index_cli.cpp cpp/quant_hedge_fund_index_files.cpp cpp/hedge_fund_index.cpp -o $@

.PHONY: mock-ohlcv
mock-ohlcv: $(BUILD_DIR)/mock-ohlcv

$(BUILD_DIR)/mock-ohlcv: cpp/mock_ohlcv_cli.cpp cpp/mock_ohlcv.cpp cpp/mock_ohlcv.hpp cpp/numpy_random.cpp cpp/numpy_random.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) cpp/mock_ohlcv_cli.cpp cpp/mock_ohlcv.cpp cpp/numpy_random.cpp -o $@

.PHONY: cvm-daily-informe
cvm-daily-informe: $(BUILD_DIR)/cvm-daily-informe

$(BUILD_DIR)/cvm-daily-informe: cpp/cvm_daily_informe_cli.cpp cpp/cvm_daily_informe.cpp cpp/cvm_daily_informe.hpp cpp/cvm_fund_registry_collector.cpp cpp/cvm_fund_registry_collector.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) cpp/cvm_daily_informe_cli.cpp cpp/cvm_daily_informe.cpp cpp/cvm_fund_registry_collector.cpp -o $@

.PHONY: ewma-volatility
ewma-volatility: $(BUILD_DIR)/ewma-volatility

$(BUILD_DIR)/ewma-volatility: cpp/ewma_volatility_cli.cpp cpp/ewma_volatility_files.cpp cpp/ewma_volatility_files.hpp cpp/ewma_volatility.cpp cpp/ewma_volatility.hpp cpp/csv.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) cpp/ewma_volatility_cli.cpp cpp/ewma_volatility_files.cpp cpp/ewma_volatility.cpp -o $@

.PHONY: simulated-prices
simulated-prices: $(BUILD_DIR)/simulated-prices

$(BUILD_DIR)/simulated-prices: cpp/simulated_price_cli.cpp cpp/simulated_price_files.cpp cpp/simulated_price_files.hpp cpp/legacy_numpy_random.cpp cpp/legacy_numpy_random.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) cpp/simulated_price_cli.cpp cpp/simulated_price_files.cpp cpp/legacy_numpy_random.cpp -o $@

$(DAILY_OHLC_CLI): cpp/daily_ohlc_cli.cpp cpp/daily_ohlc_files.cpp cpp/daily_ohlc_files.hpp cpp/daily_returns.cpp cpp/daily_returns.hpp cpp/csv.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) cpp/daily_ohlc_cli.cpp cpp/daily_ohlc_files.cpp cpp/daily_returns.cpp -o $@

all: $(SERVER)

ibov-ticker-map: $(IBOV_TICKER_MAP_CLI)

$(IBOV_TICKER_MAP_CLI): cpp/ibov_ticker_map_cli.cpp cpp/ibov_ticker_map.cpp cpp/ibov_ticker_map.hpp cpp/csv.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) cpp/ibov_ticker_map_cli.cpp cpp/ibov_ticker_map.cpp -o $@

SERVER_SOURCES := cpp/main.cpp cpp/openbb_history.cpp cpp/evaluation.cpp cpp/valuation_credit.cpp \
    cpp/sector_aum.cpp cpp/ibov_composition.cpp cpp/ibov_analytics.cpp \
    cpp/other_data.cpp cpp/cvm_balance_collector.cpp cpp/cvm_balance_collector_archive.cpp \
    cpp/cvm_balance_collector_plan.cpp cpp/cvm_fca_collector.cpp cpp/cvm_statement_files.cpp \
    cpp/balance_sheet_processor.cpp cpp/income_statement_processor.cpp cpp/ibov_ticker_map.cpp \
    cpp/binance_options.cpp cpp/binance_surface.cpp cpp/binance_fit.cpp \
    cpp/binance_localvol.cpp cpp/cvm_funds.cpp cpp/cvm_financial_utils.cpp \
    cpp/hedge_funds.cpp cpp/hedge_fund_index.cpp cpp/data_catalog.cpp cpp/parquet.cpp \
    cpp/strategy_portfolio.cpp cpp/strategy_object.cpp cpp/daily_returns.cpp \
    cpp/surface_api.cpp cpp/options_api.cpp cpp/portfolio_api.cpp \
    cpp/portfolio_optimizer.cpp cpp/differential_evolution.cpp cpp/legacy_numpy_random.cpp cpp/strategy_simulation.cpp $(MATH_SOURCES)
SERVER_OBJECTS := $(patsubst cpp/%.cpp,$(BUILD_DIR)/server/%.o,$(SERVER_SOURCES))

$(BUILD_DIR)/server/%.o: cpp/%.cpp
	mkdir -p $(@D)
	$(CXX) $(CXXFLAGS) -MMD -MP -c $< -o $@

-include $(SERVER_OBJECTS:.o=.d)

$(SERVER): $(SERVER_OBJECTS)
	$(CXX) $(CXXFLAGS) $^ $(DUCKDB_LINK) -lcurl -o $@

$(PRICING_TEST): tests/black_scholes_test.cpp tests/fixtures/black-scholes-grid.json cpp/black_scholes.cpp cpp/black_scholes.hpp third_party/nlohmann/json.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/black_scholes_test.cpp cpp/black_scholes.cpp -o $@

$(VOLATILITY_TEST): tests/volatility_models_test.cpp cpp/volatility_models.cpp cpp/volatility_models.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/volatility_models_test.cpp cpp/volatility_models.cpp -o $@

$(LOCAL_VOL_TEST): tests/local_vol_surface_test.cpp $(MATH_SOURCES) $(MATH_HEADERS)
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/local_vol_surface_test.cpp $(MATH_SOURCES) -o $@

$(SIMULATION_TEST): tests/log_spot_simulation_test.cpp $(MATH_SOURCES) $(MATH_HEADERS)
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/log_spot_simulation_test.cpp $(MATH_SOURCES) -o $@

$(RANDOM_TEST): tests/numpy_random_test.cpp cpp/numpy_random.cpp cpp/numpy_random.hpp cpp/numpy_exponential_tables.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/numpy_random_test.cpp cpp/numpy_random.cpp -o $@

$(MARKET_TEST): tests/market_surface_test.cpp $(MATH_SOURCES) $(MATH_HEADERS)
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/market_surface_test.cpp $(MATH_SOURCES) -o $@

$(INTERPOLATION_TEST): tests/smile_interpolation_test.cpp tests/fixtures/interpolation-reference.json cpp/smile_interpolation.cpp cpp/smile_interpolation.hpp third_party/nlohmann/json.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/smile_interpolation_test.cpp cpp/smile_interpolation.cpp -o $@

$(STRATEGY_TEST): tests/strategy_simulation_test.cpp tests/fixtures/strategies-generated.json cpp/strategy_simulation.cpp cpp/strategy_simulation.hpp cpp/strategy_object.cpp cpp/strategy_object.hpp cpp/numpy_random.cpp cpp/numpy_random.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/strategy_simulation_test.cpp cpp/strategy_simulation.cpp cpp/strategy_object.cpp cpp/numpy_random.cpp -o $@

$(PORTFOLIO_OPT_TEST): tests/portfolio_optimizer_test.cpp cpp/portfolio_optimizer.cpp cpp/differential_evolution.cpp cpp/legacy_numpy_random.cpp cpp/portfolio_optimizer.hpp cpp/differential_evolution.hpp cpp/sobol_directions.hpp cpp/legacy_numpy_random.hpp cpp/numpy_random.cpp cpp/numpy_random.hpp cpp/numpy_exponential_tables.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/portfolio_optimizer_test.cpp cpp/portfolio_optimizer.cpp cpp/differential_evolution.cpp cpp/legacy_numpy_random.cpp cpp/numpy_random.cpp -o $@

$(BACKTEST_TEST): tests/backtest_engine_test.cpp tests/fixtures/backtest-chart-reference.json cpp/backtest_engine.cpp cpp/backtest_engine.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/backtest_engine_test.cpp cpp/backtest_engine.cpp -o $@

$(BACKTEST_CSV_TEST): tests/backtest_csv_files_test.cpp cpp/backtest_csv_files.cpp cpp/backtest_csv_files.hpp cpp/backtest_engine.cpp cpp/backtest_engine.hpp cpp/csv.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/backtest_csv_files_test.cpp cpp/backtest_csv_files.cpp cpp/backtest_engine.cpp -o $@

$(BACKTEST_CSV_CLI): cpp/backtest_csv_cli.cpp cpp/backtest_csv_files.cpp cpp/backtest_csv_files.hpp cpp/backtest_engine.cpp cpp/backtest_engine.hpp cpp/csv.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) cpp/backtest_csv_cli.cpp cpp/backtest_csv_files.cpp cpp/backtest_engine.cpp -o $@

$(EWMA_TEST): tests/ewma_volatility_test.cpp cpp/ewma_volatility.cpp cpp/ewma_volatility.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/ewma_volatility_test.cpp cpp/ewma_volatility.cpp -o $@

$(TECH_INDICATORS_TEST): tests/technical_indicators_test.cpp cpp/technical_indicators.cpp cpp/technical_indicators.hpp cpp/ewma_volatility.cpp cpp/ewma_volatility.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/technical_indicators_test.cpp cpp/technical_indicators.cpp cpp/ewma_volatility.cpp -o $@

$(STRATEGY_PORTFOLIO_TEST): tests/strategy_portfolio_test.cpp cpp/strategy_portfolio.cpp cpp/strategy_portfolio.hpp third_party/nlohmann/json.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/strategy_portfolio_test.cpp cpp/strategy_portfolio.cpp -o $@

$(STRATEGY_OBJECT_TEST): tests/strategy_object_test.cpp cpp/strategy_object.cpp cpp/strategy_object.hpp third_party/nlohmann/json.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/strategy_object_test.cpp cpp/strategy_object.cpp -o $@

$(CKAN_SCHEMA_TEST): tests/ckan_schema_test.cpp cpp/ckan_schema.hpp third_party/nlohmann/json.hpp tests/fixtures/ckan-schema-reference.json
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) $< -o $@

$(CKAN_PIPE_TEST): tests/ckan_pipe_test.cpp cpp/ckan_pipe.hpp cpp/ckan_encoding.hpp cpp/parquet.hpp $(BUILD_DIR)/server/parquet.o cpp/ckan_schema.hpp cpp/data_lake.hpp cpp/sha256.hpp cpp/csv.hpp third_party/nlohmann/json.hpp tests/fixtures/ckan-csv/reference.csv tests/fixtures/ckan-csv/reference.json tests/fixtures/ckan-csv/latin1-reference.csv tests/fixtures/ckan-csv/unicode-reference.json tests/fixtures/ckan-csv/precision-reference.json
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) $< $(BUILD_DIR)/server/parquet.o $(DUCKDB_LINK) -o $@

$(DATA_LAKE_TEST): tests/data_lake_test.cpp cpp/data_lake.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) $< -o $@

$(CORRELATION_DETERMINANT_TEST): tests/correlation_determinant_files_test.cpp cpp/correlation_determinant_files.cpp cpp/correlation_determinant_files.hpp cpp/anomaly_measures.cpp cpp/anomaly_measures.hpp cpp/csv.hpp tests/fixtures/determinant-workflow/di_ibov_ewma_corr.csv tests/fixtures/determinant-workflow/di_usdbrl_ewma_corr.csv tests/fixtures/determinant-workflow/ibov_usdbrl_ewma_corr.csv tests/fixtures/determinant-workflow/rolling_determinant-reference.csv
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/correlation_determinant_files_test.cpp cpp/correlation_determinant_files.cpp cpp/anomaly_measures.cpp -o $@

$(MACD_FILE_TEST): tests/macd_file_workflow_test.cpp cpp/macd_file_workflow.cpp cpp/macd_file_workflow.hpp cpp/technical_indicators.cpp cpp/technical_indicators.hpp cpp/ewma_volatility.cpp cpp/ewma_volatility.hpp cpp/csv.hpp tests/fixtures/macd-workflow/prices.csv tests/fixtures/macd-workflow/signals-reference.csv
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/macd_file_workflow_test.cpp cpp/macd_file_workflow.cpp cpp/technical_indicators.cpp cpp/ewma_volatility.cpp -o $@

$(RSI_FILE_TEST): tests/rsi_file_workflow_test.cpp cpp/rsi_file_workflow.cpp cpp/rsi_file_workflow.hpp cpp/technical_indicators.cpp cpp/technical_indicators.hpp cpp/ewma_volatility.cpp cpp/ewma_volatility.hpp cpp/csv.hpp tests/fixtures/rsi-workflow/prices.csv tests/fixtures/rsi-workflow/signals-reference.csv
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/rsi_file_workflow_test.cpp cpp/rsi_file_workflow.cpp cpp/technical_indicators.cpp cpp/ewma_volatility.cpp -o $@

$(BOLLINGER_FILE_TEST): tests/bollinger_file_workflow_test.cpp cpp/bollinger_file_workflow.cpp cpp/bollinger_file_workflow.hpp cpp/technical_indicators.cpp cpp/technical_indicators.hpp cpp/ewma_volatility.cpp cpp/ewma_volatility.hpp cpp/csv.hpp tests/fixtures/bollinger-workflow/prices.csv tests/fixtures/bollinger-workflow/signals-reference.csv
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/bollinger_file_workflow_test.cpp cpp/bollinger_file_workflow.cpp cpp/technical_indicators.cpp cpp/ewma_volatility.cpp -o $@

$(STOCHASTIC_FILE_TEST): tests/stochastic_file_workflow_test.cpp cpp/stochastic_file_workflow.cpp cpp/stochastic_file_workflow.hpp cpp/technical_indicators.cpp cpp/technical_indicators.hpp cpp/ewma_volatility.cpp cpp/ewma_volatility.hpp cpp/csv.hpp tests/fixtures/stochastic-workflow/prices.csv tests/fixtures/stochastic-workflow/signals-reference.csv
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/stochastic_file_workflow_test.cpp cpp/stochastic_file_workflow.cpp cpp/technical_indicators.cpp cpp/ewma_volatility.cpp -o $@

$(CCI_FILE_TEST): tests/cci_file_workflow_test.cpp cpp/cci_file_workflow.cpp cpp/cci_file_workflow.hpp cpp/technical_indicators.cpp cpp/technical_indicators.hpp cpp/ewma_volatility.cpp cpp/ewma_volatility.hpp cpp/csv.hpp tests/fixtures/cci-workflow/prices.csv tests/fixtures/cci-workflow/signals-reference.csv
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/cci_file_workflow_test.cpp cpp/cci_file_workflow.cpp cpp/technical_indicators.cpp cpp/ewma_volatility.cpp -o $@

$(MOVING_AVERAGE_FILE_TEST): tests/moving_average_file_workflow_test.cpp cpp/moving_average_file_workflow.cpp cpp/moving_average_file_workflow.hpp cpp/technical_indicators.cpp cpp/technical_indicators.hpp cpp/ewma_volatility.cpp cpp/ewma_volatility.hpp cpp/csv.hpp tests/fixtures/moving-average-workflow/prices.csv tests/fixtures/moving-average-workflow/signals-reference.csv
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/moving_average_file_workflow_test.cpp cpp/moving_average_file_workflow.cpp cpp/technical_indicators.cpp cpp/ewma_volatility.cpp -o $@

$(ADX_FILE_TEST): tests/adx_file_workflow_test.cpp cpp/adx_file_workflow.cpp cpp/adx_file_workflow.hpp cpp/technical_indicators.cpp cpp/technical_indicators.hpp cpp/ewma_volatility.cpp cpp/ewma_volatility.hpp cpp/csv.hpp tests/fixtures/adx-workflow/prices.csv tests/fixtures/adx-workflow/signals-reference.csv
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/adx_file_workflow_test.cpp cpp/adx_file_workflow.cpp cpp/technical_indicators.cpp cpp/ewma_volatility.cpp -o $@

$(PSAR_FILE_TEST): tests/psar_file_workflow_test.cpp cpp/psar_file_workflow.cpp cpp/psar_file_workflow.hpp cpp/technical_indicators.cpp cpp/technical_indicators.hpp cpp/ewma_volatility.cpp cpp/ewma_volatility.hpp cpp/csv.hpp tests/fixtures/psar-workflow/prices.csv tests/fixtures/psar-workflow/signals-reference.csv
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/psar_file_workflow_test.cpp cpp/psar_file_workflow.cpp cpp/technical_indicators.cpp cpp/ewma_volatility.cpp -o $@

$(ICHIMOKU_FILE_TEST): tests/ichimoku_file_workflow_test.cpp cpp/ichimoku_file_workflow.cpp cpp/ichimoku_file_workflow.hpp cpp/technical_indicators.cpp cpp/technical_indicators.hpp cpp/ewma_volatility.cpp cpp/ewma_volatility.hpp cpp/csv.hpp tests/fixtures/ichimoku-workflow/prices.csv tests/fixtures/ichimoku-workflow/signals-reference.csv
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/ichimoku_file_workflow_test.cpp cpp/ichimoku_file_workflow.cpp cpp/technical_indicators.cpp cpp/ewma_volatility.cpp -o $@

$(CARRY_RATIO_FILE_TEST): tests/carry_ratio_file_workflow_test.cpp cpp/carry_ratio_file_workflow.cpp cpp/carry_ratio_file_workflow.hpp cpp/technical_indicators.cpp cpp/technical_indicators.hpp cpp/ewma_volatility.cpp cpp/ewma_volatility.hpp cpp/csv.hpp tests/fixtures/carry-ratio/cdi.csv tests/fixtures/carry-ratio/volatility.csv tests/fixtures/carry-ratio/reference.csv
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/carry_ratio_file_workflow_test.cpp cpp/carry_ratio_file_workflow.cpp cpp/technical_indicators.cpp cpp/ewma_volatility.cpp -o $@

$(EWMA_CORRELATION_FILE_TEST): tests/ewma_correlation_file_workflow_test.cpp cpp/ewma_correlation_file_workflow.cpp cpp/ewma_correlation_file_workflow.hpp cpp/technical_indicators.cpp cpp/technical_indicators.hpp cpp/ewma_volatility.cpp cpp/ewma_volatility.hpp cpp/csv.hpp tests/fixtures/ewma-correlation-workflow/left.csv tests/fixtures/ewma-correlation-workflow/right.csv tests/fixtures/ewma-correlation-workflow/reference.csv
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/ewma_correlation_file_workflow_test.cpp cpp/ewma_correlation_file_workflow.cpp cpp/technical_indicators.cpp cpp/ewma_volatility.cpp -o $@

$(STRATEGY_METRICS_TEST): tests/strategy_metrics_test.cpp cpp/evaluation.cpp cpp/evaluation.hpp cpp/strategy_object.cpp cpp/strategy_object.hpp third_party/nlohmann/json.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/strategy_metrics_test.cpp cpp/evaluation.cpp cpp/strategy_object.cpp -o $@

$(DAILY_RETURNS_TEST): tests/daily_returns_test.cpp cpp/daily_returns.cpp cpp/daily_returns.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/daily_returns_test.cpp cpp/daily_returns.cpp -o $@

$(BUILD_DIR)/daily-returns: cpp/daily_returns_cli.cpp cpp/daily_returns.cpp cpp/daily_returns.hpp cpp/csv.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) cpp/daily_returns_cli.cpp cpp/daily_returns.cpp -o $@

INDICATOR_SOURCES := $(addprefix cpp/,$(addsuffix _file_workflow.cpp,macd rsi bollinger stochastic cci moving_average adx psar ichimoku)) \
                     cpp/technical_indicators.cpp cpp/ewma_volatility.cpp cpp/indicator_strategies.cpp cpp/strategy_portfolio.cpp
.PHONY: indicator-signals
indicator-signals: $(BUILD_DIR)/indicator-signals

$(BUILD_DIR)/indicator-signals: cpp/indicator_signals_cli.cpp $(INDICATOR_SOURCES) $(INDICATOR_SOURCES:.cpp=.hpp) cpp/csv.hpp cpp/csv_reader.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) $< $(INDICATOR_SOURCES) -o $@

.PHONY: forecast-side
forecast-side: $(FORECAST_SIDE)

$(XGB_DIR)/c_api.h $(XGB_DIR)/libxgboost4j.so &: cpp/fetch_xgboost.sh
	bash $< $(XGB_DIR)

$(FORECAST_SIDE): cpp/forecast_selection.hpp cpp/forecast_side_cli.cpp cpp/forecast_selection.cpp cpp/forecast_side.cpp cpp/forecast_side.hpp cpp/csv_reader.hpp cpp/legacy_numpy_random.cpp cpp/legacy_numpy_random.hpp third_party/nlohmann/json.hpp $(XGB_DIR)/c_api.h $(XGB_DIR)/libxgboost4j.so
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) -I$(XGB_DIR) cpp/forecast_side_cli.cpp cpp/forecast_selection.cpp cpp/forecast_side.cpp cpp/legacy_numpy_random.cpp -L$(XGB_DIR) -Wl,-rpath,'$$ORIGIN/xgboost' -lxgboost4j -o $@

$(FORECAST_CONSENSUS_TEST): tests/forecast_consensus_test.cpp cpp/forecast_consensus.cpp cpp/forecast_consensus.hpp cpp/csv.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/forecast_consensus_test.cpp cpp/forecast_consensus.cpp -o $@

$(BUILD_DIR)/forecast-consensus: cpp/forecast_consensus_cli.cpp cpp/forecast_consensus.cpp cpp/forecast_consensus.hpp cpp/csv.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) cpp/forecast_consensus_cli.cpp cpp/forecast_consensus.cpp -o $@

$(FORECAST_ANOMALIES_TEST): tests/forecast_anomalies_test.cpp cpp/forecast_anomalies.cpp cpp/forecast_anomalies.hpp cpp/forecast_consensus.cpp cpp/forecast_consensus.hpp cpp/csv.hpp third_party/nlohmann/json.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/forecast_anomalies_test.cpp cpp/forecast_anomalies.cpp cpp/forecast_consensus.cpp -o $@

$(BUILD_DIR)/forecast-anomalies: cpp/forecast_anomalies_cli.cpp cpp/forecast_anomalies.cpp cpp/forecast_anomalies.hpp cpp/forecast_consensus.cpp cpp/forecast_consensus.hpp cpp/csv.hpp third_party/nlohmann/json.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) cpp/forecast_anomalies_cli.cpp cpp/forecast_anomalies.cpp cpp/forecast_consensus.cpp -o $@

$(SIGNAL_DATA_GATHERER_TEST): tests/signal_data_gatherer_test.cpp cpp/signal_data_gatherer.cpp cpp/signal_data_gatherer.hpp cpp/csv.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/signal_data_gatherer_test.cpp cpp/signal_data_gatherer.cpp -o $@

$(BUILD_DIR)/signal-data-gather: cpp/signal_data_gatherer_cli.cpp cpp/signal_data_gatherer.cpp cpp/signal_data_gatherer.hpp cpp/csv.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) cpp/signal_data_gatherer_cli.cpp cpp/signal_data_gatherer.cpp -o $@

$(STRATEGY_ALLOCATION_TEST): tests/strategy_allocation_test.cpp cpp/strategy_allocation.cpp cpp/strategy_allocation.hpp cpp/strategy_portfolio.cpp cpp/strategy_portfolio.hpp cpp/portfolio_optimizer.cpp cpp/differential_evolution.cpp cpp/legacy_numpy_random.cpp cpp/portfolio_optimizer.hpp cpp/differential_evolution.hpp cpp/sobol_directions.hpp cpp/legacy_numpy_random.hpp cpp/numpy_random.cpp cpp/numpy_random.hpp cpp/numpy_exponential_tables.hpp third_party/nlohmann/json.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/strategy_allocation_test.cpp cpp/strategy_allocation.cpp cpp/strategy_portfolio.cpp cpp/portfolio_optimizer.cpp cpp/differential_evolution.cpp cpp/legacy_numpy_random.cpp cpp/numpy_random.cpp -o $@

$(FINANCIAL_UTILS_TEST): tests/cvm_financial_utils_test.cpp cpp/cvm_financial_utils.cpp cpp/cvm_financial_utils.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/cvm_financial_utils_test.cpp cpp/cvm_financial_utils.cpp -o $@

$(FUND_BACKFILL_TEST): tests/tp_fundo_backfill_test.cpp cpp/tp_fundo_backfill.cpp cpp/tp_fundo_backfill.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/tp_fundo_backfill_test.cpp cpp/tp_fundo_backfill.cpp -o $@

.PHONY: fund-reports
fund-reports: $(BUILD_DIR)/fund-reports

FUND_REPORT_SOURCES := cpp/fund_reports.cpp cpp/fund_role_files.cpp cpp/fund_roles.cpp cpp/fund_aum_by_category.cpp cpp/fund_type_time_series.cpp
$(BUILD_DIR)/fund-reports: $(FUND_REPORT_SOURCES) cpp/fund_roles.hpp cpp/fund_aum_by_category.hpp cpp/fund_type_time_series.hpp cpp/csv_reader.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) $(FUND_REPORT_SOURCES) -o $@

.PHONY: fund-roles
fund-roles: $(BUILD_DIR)/fund-roles

$(BUILD_DIR)/fund-roles: cpp/fund_roles_cli.cpp cpp/fund_role_files.cpp cpp/fund_roles.cpp cpp/fund_roles.hpp cpp/csv_reader.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) cpp/fund_roles_cli.cpp cpp/fund_role_files.cpp cpp/fund_roles.cpp -o $@

$(FUND_ROLES_TEST): tests/fund_roles_test.cpp cpp/fund_roles.cpp cpp/fund_roles.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/fund_roles_test.cpp cpp/fund_roles.cpp -o $@

$(FUND_TYPE_SERIES_TEST): tests/fund_type_time_series_test.cpp cpp/fund_type_time_series.cpp cpp/fund_type_time_series.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/fund_type_time_series_test.cpp cpp/fund_type_time_series.cpp -o $@

$(FUND_AUM_TEST): tests/fund_aum_by_category_test.cpp cpp/fund_aum_by_category.cpp cpp/fund_aum_by_category.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/fund_aum_by_category_test.cpp cpp/fund_aum_by_category.cpp -o $@

$(FUND_INDEX_TEST): tests/fund_index_utils_test.cpp cpp/fund_index_utils.cpp cpp/fund_index_utils.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/fund_index_utils_test.cpp cpp/fund_index_utils.cpp -o $@

$(FUND_SERIES_TEST): tests/fund_series_performance_test.cpp cpp/fund_series_performance.cpp cpp/fund_series_performance.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/fund_series_performance_test.cpp cpp/fund_series_performance.cpp -o $@

$(FUND_DATE_TEST): tests/fund_date_utils_test.cpp cpp/fund_date_utils.cpp cpp/fund_date_utils.hpp cpp/fund_index_utils.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/fund_date_utils_test.cpp cpp/fund_date_utils.cpp -o $@

$(FUND_BENCHMARK_TEST): tests/fund_benchmark_utils_test.cpp cpp/fund_benchmark_utils.cpp cpp/fund_benchmark_utils.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/fund_benchmark_utils_test.cpp cpp/fund_benchmark_utils.cpp -o $@

$(FUND_INDUSTRY_TEST): tests/fund_industry_time_series_test.cpp cpp/fund_industry_time_series.cpp cpp/fund_industry_time_series.hpp cpp/csv.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/fund_industry_time_series_test.cpp cpp/fund_industry_time_series.cpp -o $@

$(FUND_INDUSTRY_CLI): cpp/fund_industry_time_series_cli.cpp cpp/fund_industry_time_series.cpp cpp/fund_industry_time_series.hpp cpp/csv.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) cpp/fund_industry_time_series_cli.cpp cpp/fund_industry_time_series.cpp -o $@

$(BALANCE_SHEET_TEST): tests/balance_sheet_processor_test.cpp cpp/balance_sheet_processor.cpp cpp/balance_sheet_processor.hpp cpp/cvm_financial_utils.cpp cpp/cvm_financial_utils.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/balance_sheet_processor_test.cpp cpp/balance_sheet_processor.cpp cpp/cvm_financial_utils.cpp -o $@

$(INCOME_STATEMENT_TEST): tests/income_statement_processor_test.cpp cpp/income_statement_processor.cpp cpp/income_statement_processor.hpp cpp/cvm_financial_utils.cpp cpp/cvm_financial_utils.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/income_statement_processor_test.cpp cpp/income_statement_processor.cpp cpp/cvm_financial_utils.cpp -o $@

$(CVM_STATEMENT_FILES_TEST): tests/cvm_statement_files_test.cpp cpp/cvm_statement_files.cpp cpp/cvm_statement_files.hpp cpp/balance_sheet_processor.cpp cpp/balance_sheet_processor.hpp cpp/income_statement_processor.cpp cpp/income_statement_processor.hpp cpp/cvm_financial_utils.cpp cpp/cvm_financial_utils.hpp cpp/csv.hpp $(CVM_STATEMENT_PROCESSOR_CLI)
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/cvm_statement_files_test.cpp cpp/cvm_statement_files.cpp cpp/balance_sheet_processor.cpp cpp/income_statement_processor.cpp cpp/cvm_financial_utils.cpp -o $@

$(CVM_STATEMENT_PROCESSOR_CLI): cpp/cvm_statement_processor_cli.cpp cpp/cvm_statement_files.cpp cpp/cvm_statement_files.hpp cpp/balance_sheet_processor.cpp cpp/balance_sheet_processor.hpp cpp/income_statement_processor.cpp cpp/income_statement_processor.hpp cpp/cvm_financial_utils.cpp cpp/cvm_financial_utils.hpp cpp/csv.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) cpp/cvm_statement_processor_cli.cpp cpp/cvm_statement_files.cpp cpp/balance_sheet_processor.cpp cpp/income_statement_processor.cpp cpp/cvm_financial_utils.cpp -o $@

$(CVM_CDA_COLLECTOR_TEST): tests/cvm_cda_collector_test.cpp cpp/cvm_cda_collector.cpp cpp/cvm_cda_collector.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/cvm_cda_collector_test.cpp cpp/cvm_cda_collector.cpp -o $@

$(CVM_FUND_REGISTRY_TEST): tests/cvm_fund_registry_collector_test.cpp cpp/cvm_fund_registry_collector.cpp cpp/cvm_fund_registry_collector.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/cvm_fund_registry_collector_test.cpp cpp/cvm_fund_registry_collector.cpp -o $@

$(CVM_FCA_COLLECTOR_TEST): tests/cvm_fca_collector_test.cpp cpp/cvm_fca_collector.cpp cpp/cvm_fca_collector.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/cvm_fca_collector_test.cpp cpp/cvm_fca_collector.cpp -o $@

$(CVM_OPEN_FUNDS_TEST): tests/cvm_open_funds_collector_test.cpp cpp/cvm_open_funds_collector.cpp cpp/cvm_open_funds_collector.hpp cpp/cvm_fund_registry_collector.cpp cpp/cvm_fund_registry_collector.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/cvm_open_funds_collector_test.cpp cpp/cvm_open_funds_collector.cpp cpp/cvm_fund_registry_collector.cpp -o $@

$(CVM_OPEN_FUND_FILES_TEST): tests/cvm_open_fund_data_files_test.cpp cpp/cvm_open_fund_data_files.cpp cpp/cvm_open_fund_data_files.hpp cpp/csv.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/cvm_open_fund_data_files_test.cpp cpp/cvm_open_fund_data_files.cpp -o $@

$(CVM_BALANCE_PLAN_TEST): tests/cvm_balance_collector_plan_test.cpp cpp/cvm_balance_collector_plan.cpp cpp/cvm_balance_collector_plan.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/cvm_balance_collector_plan_test.cpp cpp/cvm_balance_collector_plan.cpp -o $@

$(CVM_BALANCE_ARCHIVE_TEST): tests/cvm_balance_collector_archive_test.cpp cpp/cvm_balance_collector_archive.cpp cpp/cvm_balance_collector_archive.hpp cpp/cvm_balance_collector_plan.cpp cpp/cvm_balance_collector_plan.hpp cpp/csv.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/cvm_balance_collector_archive_test.cpp cpp/cvm_balance_collector_archive.cpp cpp/cvm_balance_collector_plan.cpp -o $@

$(CVM_BALANCE_COLLECTOR_TEST): tests/cvm_balance_collector_test.cpp cpp/cvm_balance_collector.cpp cpp/cvm_balance_collector.hpp cpp/cvm_balance_collector_archive.cpp cpp/cvm_balance_collector_archive.hpp cpp/cvm_balance_collector_plan.cpp cpp/cvm_balance_collector_plan.hpp cpp/csv.hpp third_party/nlohmann/json.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/cvm_balance_collector_test.cpp cpp/cvm_balance_collector.cpp cpp/cvm_balance_collector_archive.cpp cpp/cvm_balance_collector_plan.cpp -o $@

$(CVM_DAILY_INFORME_TEST): tests/cvm_daily_informe_test.cpp cpp/cvm_daily_informe.cpp cpp/cvm_daily_informe.hpp cpp/cvm_fund_registry_collector.cpp cpp/cvm_fund_registry_collector.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) tests/cvm_daily_informe_test.cpp cpp/cvm_daily_informe.cpp cpp/cvm_fund_registry_collector.cpp -o $@

$(CVM_BALANCE_COLLECTOR_CLI): cpp/cvm_balance_collector_cli.cpp cpp/cvm_balance_collector.cpp cpp/cvm_balance_collector.hpp cpp/cvm_balance_collector_archive.cpp cpp/cvm_balance_collector_archive.hpp cpp/cvm_balance_collector_plan.cpp cpp/cvm_balance_collector_plan.hpp cpp/csv.hpp third_party/nlohmann/json.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) cpp/cvm_balance_collector_cli.cpp cpp/cvm_balance_collector.cpp cpp/cvm_balance_collector_archive.cpp cpp/cvm_balance_collector_plan.cpp -o $@

test: $(BUILD_DIR)/learning-classifier $(BUILD_DIR)/fund-csv $(BUILD_DIR)/fund-comparison $(BUILD_DIR)/fund-risk-test $(BUILD_DIR)/quant-aum-report $(BUILD_DIR)/correlation-report $(BUILD_DIR)/forecast-time-series $(BUILD_DIR)/allocation-demo $(BUILD_DIR)/indicator-signals $(PORTFOLIO_OPT_TEST) $(BACKTEST_TEST) $(BACKTEST_CSV_TEST) $(BACKTEST_CSV_CLI) $(EWMA_TEST) $(TECH_INDICATORS_TEST) $(STRATEGY_PORTFOLIO_TEST) $(STRATEGY_OBJECT_TEST) $(CKAN_SCHEMA_TEST) $(CKAN_PIPE_TEST) $(DATA_LAKE_TEST) $(CORRELATION_DETERMINANT_TEST) $(MACD_FILE_TEST) $(RSI_FILE_TEST) $(BOLLINGER_FILE_TEST) $(STOCHASTIC_FILE_TEST) $(CCI_FILE_TEST) $(MOVING_AVERAGE_FILE_TEST) $(ADX_FILE_TEST) $(PSAR_FILE_TEST) $(ICHIMOKU_FILE_TEST) $(CARRY_RATIO_FILE_TEST) $(EWMA_CORRELATION_FILE_TEST) $(STRATEGY_METRICS_TEST) $(DAILY_RETURNS_TEST) $(FORECAST_SIDE) $(FORECAST_CONSENSUS_TEST) $(FORECAST_ANOMALIES_TEST) $(SIGNAL_DATA_GATHERER_TEST) $(STRATEGY_ALLOCATION_TEST) $(FINANCIAL_UTILS_TEST) $(FUND_BACKFILL_TEST) $(FUND_ROLES_TEST) $(BUILD_DIR)/fund-roles $(BUILD_DIR)/fund-reports $(FUND_TYPE_SERIES_TEST) $(FUND_AUM_TEST) $(FUND_INDUSTRY_TEST) $(FUND_INDUSTRY_CLI) $(FUND_INDEX_TEST) $(FUND_SERIES_TEST) $(FUND_DATE_TEST) $(FUND_BENCHMARK_TEST) $(BALANCE_SHEET_TEST) $(INCOME_STATEMENT_TEST) $(CVM_STATEMENT_FILES_TEST) $(CVM_STATEMENT_PROCESSOR_CLI) $(CVM_CDA_COLLECTOR_TEST) $(CVM_FUND_REGISTRY_TEST) $(CVM_FCA_COLLECTOR_TEST) $(CVM_OPEN_FUNDS_TEST) $(CVM_OPEN_FUND_FILES_TEST) $(CVM_BALANCE_PLAN_TEST) $(CVM_BALANCE_ARCHIVE_TEST) $(CVM_BALANCE_COLLECTOR_TEST) $(CVM_DAILY_INFORME_TEST) $(CVM_BALANCE_COLLECTOR_CLI) $(SERVER) $(PRICING_TEST) $(VOLATILITY_TEST) $(LOCAL_VOL_TEST) $(SIMULATION_TEST) $(RANDOM_TEST) $(MARKET_TEST) $(INTERPOLATION_TEST) $(STRATEGY_TEST)
	$(BUILD_DIR)/allocation-demo > $(BUILD_DIR)/allocation-demo.txt
	diff -u tests/fixtures/allocation-demo.txt $(BUILD_DIR)/allocation-demo.txt
	bash tests/http_contract.sh "$(abspath $(SERVER))"
	$(PRICING_TEST)
	$(VOLATILITY_TEST)
	$(LOCAL_VOL_TEST)
	$(SIMULATION_TEST)
	$(RANDOM_TEST)
	$(MARKET_TEST)
	$(INTERPOLATION_TEST)
	$(STRATEGY_TEST)
	$(PORTFOLIO_OPT_TEST)
	$(BACKTEST_TEST)
	$(BACKTEST_CSV_TEST)
	$(EWMA_TEST)
	$(TECH_INDICATORS_TEST)
	$(STRATEGY_PORTFOLIO_TEST)
	$(STRATEGY_OBJECT_TEST)
	$(CKAN_SCHEMA_TEST)
	$(CKAN_PIPE_TEST)
	$(DATA_LAKE_TEST)
	$(CORRELATION_DETERMINANT_TEST)
	$(MACD_FILE_TEST)
	$(RSI_FILE_TEST)
	$(BOLLINGER_FILE_TEST)
	$(STOCHASTIC_FILE_TEST)
	$(CCI_FILE_TEST)
	$(MOVING_AVERAGE_FILE_TEST)
	$(ADX_FILE_TEST)
	$(PSAR_FILE_TEST)
	$(ICHIMOKU_FILE_TEST)
	$(CARRY_RATIO_FILE_TEST)
	$(EWMA_CORRELATION_FILE_TEST)
	$(STRATEGY_METRICS_TEST)
	$(DAILY_RETURNS_TEST)
	node tests/forecast_side_contract.js "$(FORECAST_SIDE)"
	$(FORECAST_CONSENSUS_TEST)
	$(FORECAST_ANOMALIES_TEST)
	$(SIGNAL_DATA_GATHERER_TEST)
	$(STRATEGY_ALLOCATION_TEST)
	$(FINANCIAL_UTILS_TEST)
	$(BUILD_DIR)/fund-risk-test
	$(FUND_BACKFILL_TEST)
	$(FUND_ROLES_TEST)
	bash tests/fund_roles_contract.sh "$(BUILD_DIR)/fund-roles"
	$(FUND_TYPE_SERIES_TEST)
	$(FUND_AUM_TEST)
	bash tests/fund_reports_contract.sh "$(BUILD_DIR)/fund-roles" "$(BUILD_DIR)/fund-reports"
	$(FUND_INDEX_TEST)
	$(FUND_SERIES_TEST)
	$(FUND_DATE_TEST)
	$(FUND_BENCHMARK_TEST)
	$(FUND_INDUSTRY_TEST)
	$(BALANCE_SHEET_TEST)
	$(INCOME_STATEMENT_TEST)
	$(CVM_STATEMENT_FILES_TEST)
	$(CVM_CDA_COLLECTOR_TEST)
	$(CVM_FUND_REGISTRY_TEST)
	$(CVM_FCA_COLLECTOR_TEST)
	$(CVM_OPEN_FUNDS_TEST)
	$(CVM_OPEN_FUND_FILES_TEST)
	$(CVM_BALANCE_PLAN_TEST)
	$(CVM_BALANCE_ARCHIVE_TEST)
	$(CVM_BALANCE_COLLECTOR_TEST)
	$(CVM_DAILY_INFORME_TEST)
	node tests/evaluation_contract.js "$(abspath $(SERVER))"
	node tests/surface_contract.js "$(abspath $(SERVER))"
	node tests/strategies_contract.js "$(abspath $(SERVER))"
	node tests/portfolio_contract.js "$(abspath $(SERVER))"
	node tests/cvm_funds_contract.js "$(abspath $(SERVER))"
	node tests/hedge_funds_contract.js "$(abspath $(SERVER))"
	node tests/options_analytics_contract.js "$(abspath $(SERVER))"
	node tests/data_catalog_contract.js "$(abspath $(SERVER))"
	node tests/openbb_history_contract.js "$(abspath $(SERVER))"

clean:
	rm -rf $(BUILD_DIR)

.PHONY: allocation-demo
allocation-demo: $(BUILD_DIR)/allocation-demo

ALLOCATION_OBJECTS := $(addprefix $(BUILD_DIR)/server/,$(addsuffix .o,allocation_demo allocation_simulation strategy_simulation strategy_object strategy_portfolio strategy_allocation portfolio_optimizer differential_evolution legacy_numpy_random numpy_random))
-include $(ALLOCATION_OBJECTS:.o=.d)
$(BUILD_DIR)/allocation-demo: $(ALLOCATION_OBJECTS)
	$(CXX) $(CXXFLAGS) $^ -o $@

.PHONY: forecast-time-series
forecast-time-series: $(BUILD_DIR)/forecast-time-series

$(BUILD_DIR)/forecast-time-series: cpp/forecast_time_series.cpp cpp/forecast_side.cpp cpp/forecast_side.hpp cpp/csv_reader.hpp cpp/legacy_numpy_random.cpp cpp/legacy_numpy_random.hpp third_party/nlohmann/json.hpp $(XGB_DIR)/c_api.h $(XGB_DIR)/libxgboost4j.so
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) -I$(XGB_DIR) cpp/forecast_time_series.cpp cpp/forecast_side.cpp cpp/legacy_numpy_random.cpp -L$(XGB_DIR) -Wl,-rpath,'$$ORIGIN/xgboost' -lxgboost4j -o $@

.PHONY: correlation-report
correlation-report: $(BUILD_DIR)/correlation-report

CORRELATION_SOURCES := cpp/ewma_correlation_file_workflow.cpp cpp/technical_indicators.cpp cpp/ewma_volatility.cpp cpp/anomaly_measures.cpp
$(BUILD_DIR)/correlation-report: cpp/correlation_report.cpp $(CORRELATION_SOURCES) $(CORRELATION_SOURCES:.cpp=.hpp) cpp/csv_reader.hpp cpp/csv.hpp cpp/iso_day.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) $< $(CORRELATION_SOURCES) -o $@

.PHONY: quant-aum-report
quant-aum-report: $(BUILD_DIR)/quant-aum-report

$(BUILD_DIR)/quant-aum-report: cpp/quant_aum_report.cpp cpp/quant_hedge_fund_index_files.cpp cpp/quant_hedge_fund_index_files.hpp cpp/hedge_fund_index.cpp cpp/hedge_fund_index.hpp cpp/csv_reader.hpp cpp/iso_day.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) $< cpp/quant_hedge_fund_index_files.cpp cpp/hedge_fund_index.cpp -o $@

$(BUILD_DIR)/fund-risk-test: tests/fund_risk_test.cpp cpp/fund_risk.cpp cpp/fund_risk.hpp third_party/nlohmann/json.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) $< cpp/fund_risk.cpp -o $@

.PHONY: fund-comparison
fund-comparison: $(BUILD_DIR)/fund-comparison

$(BUILD_DIR)/fund-comparison: cpp/fund_comparison.cpp cpp/fund_benchmark_utils.cpp cpp/fund_benchmark_utils.hpp third_party/nlohmann/json.hpp cpp/iso_day.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) $< cpp/fund_benchmark_utils.cpp -o $@

.PHONY: fund-csv
fund-csv: $(BUILD_DIR)/fund-csv

$(BUILD_DIR)/fund-csv: cpp/fund_csv.cpp cpp/fund_industry_time_series.cpp cpp/fund_industry_time_series.hpp cpp/csv.hpp cpp/csv_reader.hpp cpp/iso_day.hpp
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) $< cpp/fund_industry_time_series.cpp -o $@

.PHONY: learning-classifier
learning-classifier: $(BUILD_DIR)/learning-classifier

$(BUILD_DIR)/learning-classifier: cpp/learning_classifier.cpp cpp/forecast_side.cpp cpp/forecast_side.hpp cpp/csv_reader.hpp cpp/legacy_numpy_random.cpp cpp/legacy_numpy_random.hpp third_party/nlohmann/json.hpp $(XGB_DIR)/c_api.h $(XGB_DIR)/libxgboost4j.so
	mkdir -p $(BUILD_DIR)
	$(CXX) $(CXXFLAGS) -I$(XGB_DIR) $< cpp/forecast_side.cpp cpp/legacy_numpy_random.cpp -L$(XGB_DIR) -Wl,-rpath,'$$ORIGIN/xgboost' -lxgboost4j -o $@
