# TradeSwift source map

The reference is Python commit `f53e8cf16e5aabeb925b8bd04556fe8e2a6a9850`.
The inventory covers 390 public module-level functions and classes,
40 public methods across 89 source files and 7 additional scripts.
It counts declarations in both import trees. It excludes private helpers,
tests, notebooks, manuals and package metadata.

The union of the `api` and `backend` decorators contains 48 distinct
method and path pairs. They match [the route list](tests/stack/routes.json).
[The Compose test](tests/stack/contract.mjs) exercises all of them through
the UI proxy, plus the experimental portfolio optimizer. In the Python
reference, research, execution, intelligence and portfolio each have a
health endpoint. The options dashboard uses the backend's default inputs.

Java identifiers below are source class names under
`src/main/java/com/tradeswift`. C++ identifiers are file stems under `cpp`.
The shared frontend supplies `indicator-charts.mjs`, `fund-charts.mjs`,
`decision-tree.mjs`, `forecast-selection.mjs` and `render-report.mjs`
for the Python plotting functions. The map identifies implementation
locations. See [migration notes](PORTING_STATUS.md) for numerical checks,
version choices and known differences.

## Data compatibility

The Strategy persistence methods use JSON in both runtimes. For historical
pickle input, use the [trusted offline converter](tools/legacy/strategy_pickle_to_json.py)
with the original Python Strategy class. Only convert files you trust. The native services
do not execute pickle data. The plotting workflows emit portable reports
and use caller-supplied paths. Classification models use XGBoost's native
formats. These are deliberate interface differences.

## Implementations

| Python source | Public declarations | Java 21 | C++17 |
|---|---|---|---|
| `api/main.py` | `health` | `ReferenceResource` | `main` |
| `api/routers/data_catalog.py` | `catalog`, `dataset`, `resource_preview`, `BinanceIngestRequest`, `ingest_binance` | `DataCatalogResource` | `data_catalog` |
| `api/routers/execution.py` | `health` | `ReferenceResource` | `main` |
| `api/routers/hedge_funds.py` | `fund_table`, `top_quant_funds`, `selected_quant_funds`, `all_quant_funds`, `industry_funds`, `aum_time_series` | `HedgeFundsResource` | `hedge_funds` |
| `api/routers/intelligence.py` | `health` | `ReferenceResource` | `main` |
| `api/routers/options.py` | `MarketIn`, `InterpIn`, `PriceIn`, `defaults`, `surface`, `interpolation`, `localvol_surface`, `localvol_price` | `ReferenceResource`, `OptionsAnalyticsResource`, `SurfaceResource` | `main`, `options_api`, `surface_api` |
| `api/routers/portfolio.py` | `health` | `ReferenceResource` | `main` |
| `api/routers/research.py` | `health` | `ReferenceResource` | `main` |
| `backend/hedge_funds.py` | `fund_table`, `top_quant_funds`, `selected_quant_funds`, `all_quant_funds`, `industry_funds`, `aum_time_series` | `HedgeFundsResource` | `hedge_funds` |
| `backend/ibov.py` | `composition`, `analytics` | `IbovResource` | `ibov_analytics`, `ibov_composition` |
| `backend/main.py` | `MarketIn`, `InterpIn`, `SurfaceMethodIn`, `DecomposeIn`, `SimModelParams`, `SimulateIn`, `PriceIn`, `GreeksIn`, `health`, `defaults`, `surface`, `interpolation_route`, `observed_vol`, `localvol_surface`, `localvol_decompose`, `simulate`, `price`, `greeks`, `evaluation_strategies`, `evaluation_cvm_funds`, `evaluation_cvm_fund`, `evaluation_schema`, `evaluation_evaluate`, `OptimizeIn`, `portfolio_opt_catalog`, `portfolio_opt_assets`, `portfolio_opt_optimize`, `binance_options_chain`, `binance_status`, `BinanceSurfaceIn`, `BinanceSimulateIn`, `BinanceDecomposeIn`, `binance_options_surface`, `binance_options_fit`, `binance_localvol_surface`, `binance_localvol_decompose`, `binance_simulate` | `ReferenceResource`, `OptionsAnalyticsResource`, `SurfaceResource`, `BinanceOptionsResource`, `EvaluationResource`, `PortfolioRunResource`, `PortfolioAssetsResource` | `main`, `options_api`, `surface_api`, `binance_options`, `evaluation`, `portfolio_api` |
| `backend/other_data.py` | `PullRequest`, `cvm_balancos_status`, `cvm_balancos_plan`, `cvm_balancos_pull` | `OtherDataResource` | `other_data` |
| `backend/setores.py` | `aum_por_categoria` | `SectorResource` | `sector_aum` |
| `backend/valuation_credito.py` | `companies`, `balance_sheet` | `ValuationCreditResource` | `valuation_credit` |
| `backtest_engine/backtest_engine.py` | `Backtester`, `Backtester.merged_data`, `Backtester.backtest`, `Backtester.plot_results` | `BacktestEngine`, `BacktestCsvFiles`, `BacktestChart` | `backtest_engine`, `backtest_csv_files` |
| `data/ckan/pipe.py` | `CKANPipe`, `CKANPipe.dataset_dir`, `CKANPipe.ingest`, `CKANPipe.read_resource`, `CKANPipe.load_datapackage`, `CKANPipe.load_catalog` | `CkanPipe` | `ckan_pipe` |
| `data/ckan/schema.py` | `slugify`, `utcnow_iso`, `frictionless_type`, `Field`, `Field.to_dict`, `Resource`, `Resource.to_dict`, `Dataset`, `Dataset.to_datapackage`, `fields_from_dataframe` | `CkanSchema` | `ckan_schema` |
| `data/collectors/cvm/cvm_balancos_data.py` | `load_manifest`, `plan`, `download`, `main` | `CvmBalanceCollector`, `CvmBalanceCollectorArchive`, `CvmBalanceCollectorPlan` | `cvm_balance_collector`, `cvm_balance_collector_archive`, `cvm_balance_collector_plan` |
| `data/collectors/cvm/cvm_cad_fi_hist_data.py` | `download` | `CvmFundRegistryCollector` | `cvm_fund_registry_collector` |
| `data/collectors/cvm/cvm_cda_data.py` | `download_all` | `CvmCdaCollector` | `cvm_cda_collector` |
| `data/collectors/cvm/cvm_consolidated_funds_data.py` | `download_and_extract` | `CvmFundRegistryCollector` | `cvm_fund_registry_collector` |
| `data/collectors/cvm/cvm_fca_data.py` | `download_year`, `download`, `main` | `CvmFcaCollector` | `cvm_fca_collector` |
| `data/collectors/cvm/cvm_open_funds_data.py` | `download_and_extract`, `is_business_day`, `download_data`, `gather_csv_data`, `save_and_clean_up` | `CvmOpenFundDataFiles`, `CvmOpenFundsCollector` | `cvm_open_fund_data_files`, `cvm_open_funds_collector` |
| `data/collectors/market/binance.py` | `fetch_klines` | `BinanceKlinesCollector`, `DataCatalogResource` | `data_catalog` |
| `data/collectors/market/binance_ckan.py` | `ingest_binance_history` | `BinanceKlinesCollector`, `DataCatalogResource` | `data_catalog` |
| `data/lake.py` | `DataLake`, `DataLake.get_path`, `DataLake.clear` | `DataLake` | `data_lake` |
| `data/processors/cvm_balancos/_common.py` | `strip_accents`, `norm_desc`, `quarter_label`, `current_only`, `to_reais`, `keep_latest_filing` | `CvmFinancialUtils` | `cvm_financial_utils` |
| `data/processors/cvm_balancos/balance_sheet_timeseries.py` | `build`, `companies_index`, `main` | `BalanceSheetProcessor`, `BalanceSheetTimeseriesCli`, `CvmStatementFiles` | `balance_sheet_processor`, `cvm_statement_files` |
| `data/processors/cvm_balancos/income_statement_timeseries.py` | `build`, `main` | `IncomeStatementProcessor`, `IncomeStatementTimeseriesCli`, `CvmStatementFiles` | `income_statement_processor`, `cvm_statement_files` |
| `data/processors/funds/_utils.py` | `calculate_information_ratio_of_series`, `ewma_covariance`, `ewma_risk_measure`, `compute_daily_ewma_cov_matrices`, `calculate_risk_budget_weights`, `generate_trend_strength`, `make_same_base_index`, `filter_cdi_funds_for_month`, `filter_cdi_funds_for_date`, `add_asq_into_cnpj_list`, `load_filtered_data`, `calculate_3_month_variation`, `find_predecessor_date`, `treat_cdi`, `treat_ihfa`, `calculate_excess_return`, `asq_vs_summary_for_client`, `asq_vs_index`, `cache_dataframe`, `generate_index`, `return_funds_compared`, `plot_fund_table`, `plot_funds_nav_curves`, `calculate_quant_index_master_aum`, `calculate_quant_index_feeder_aum` | `FundRisk`, `FundSeriesPerformance`, `FundDateUtils`, `FundCsv`, `FundBenchmarkUtils`, `FundIndexUtils`, `FundComparison`, `TechnicalIndicators`, `StrategyAllocation`, `PortfolioOptimizer` | `fund_risk`, `fund_series_performance`, `fund_date_utils`, `fund_csv`, `fund_benchmark_utils`, `fund_index_utils`, `fund_comparison`, `technical_indicators`, `strategy_allocation`, `portfolio_optimizer` |
| `data/processors/funds/aum_by_category.py` | `closing_snapshot_dates`, `attach_vl_patrim_liq`, `load_monthly_cotas_totals`, `split_feeder_by_month`, `split_fof_by_month`, `main` | `FundAumByCategory`, `FundReports` | `fund_aum_by_category`, `fund_reports` |
| `data/processors/funds/backfill_tp_fundo.py` | `load_slim`, `backfill_tp_fundo`, `load_cadastro_lookup`, `apply_cadastro_estrutural`, `main` | `TpFundoBackfill` | `tp_fundo_backfill` |
| `data/processors/funds/classify_master_feeder_role.py` | `load_fund_universe`, `aggregate_cotas_positions`, `build_role_table`, `main` | `FundRoles`, `FundRoleFiles` | `fund_roles`, `fund_role_files` |
| `data/processors/funds/fund_type_time_series.py` | `collapse_to_fund_months`, `load_classe_history`, `resolve_categoria_cvm`, `build_time_series`, `main` | `FundTypeTimeSeries`, `FundReports` | `fund_type_time_series`, `fund_reports` |
| `data/processors/funds/hedge_fund_industry.py` | `file_updated_today`, `update_file` | `FundIndustryTimeSeries` | `fund_industry_time_series` |
| `data/processors/ibov/ticker_map.py` | `latest_composition`, `build`, `main` | `IbovTickerMapProcessor` | `ibov_ticker_map` |
| `etl/get_or_generate_data/convert_data/convert_to_daily.py` | `plot_ohlc_plotly`, `ohlc_aggregation` | `DailyOhlc`, `DailyOhlcFiles` | `daily_ohlc_files` |
| `etl/get_or_generate_data/convert_data/fomc_and_copom_threatment_file.py` | `main` | `PolicySignalFiles` | `daily_returns` |
| `etl/get_or_generate_data/convert_data/turn_daily_into_returns.py` | `calculate_returns` | `DailyReturns`, `DailyReturnsFiles` | `daily_returns` |
| `etl/get_or_generate_data/cvm_funds_data/cvm_funds_data.py` | `download_and_extract`, `is_business_day`, `two_business_days_ago`, `iter_months`, `download_data`, `normalize_schema`, `gather_csv_data`, `get_last_date_in_combined`, `save_and_clean_up`, `truncate_after_date`, `parse_args` | `CvmDailyInformeCollector`, `CvmDailyInformeCli` | `cvm_daily_informe`, `cvm_daily_informe_cli` |
| `etl/get_or_generate_data/gather_signal_data_x.py` | `gather_specific_column_from_csv` | `SignalDataGatherer` | `signal_data_gatherer` |
| `etl/get_or_generate_data/get_csv_data.py` | `fetch_hedge_fund_data_cvm` | `FundCsv` | `fund_csv` |
| `etl/get_or_generate_data/get_data/binance/ingest_binance_history.py` | `main` | `BinanceKlinesCollector`, `DataCatalogResource` | `data_catalog` |
| `etl/get_or_generate_data/get_data/mock_market_data/generate_mock_ohlc.py` | `generate_ohlcv`, `save_mock` | `MockOhlcvGenerator` | `mock_ohlcv` |
| `etl/get_or_generate_data/hedge_fund_industry/_utils.py` | `calculate_information_ratio_of_series`, `ewma_covariance`, `ewma_risk_measure`, `compute_daily_ewma_cov_matrices`, `calculate_risk_budget_weights`, `generate_trend_strength`, `make_same_base_index`, `filter_cdi_funds_for_month`, `filter_cdi_funds_for_date`, `add_asq_into_cnpj_list`, `load_filtered_data`, `calculate_3_month_variation`, `find_predecessor_date`, `treat_cdi`, `treat_ihfa`, `calculate_excess_return`, `asq_vs_summary_for_client`, `asq_vs_index`, `cache_dataframe`, `generate_index`, `return_funds_compared`, `plot_fund_table`, `plot_funds_nav_curves`, `calculate_quant_index_master_aum`, `calculate_quant_index_feeder_aum` | `FundRisk`, `FundSeriesPerformance`, `FundDateUtils`, `FundCsv`, `FundBenchmarkUtils`, `FundIndexUtils`, `FundComparison`, `TechnicalIndicators`, `StrategyAllocation`, `PortfolioOptimizer` | `fund_risk`, `fund_series_performance`, `fund_date_utils`, `fund_csv`, `fund_benchmark_utils`, `fund_index_utils`, `fund_comparison`, `technical_indicators`, `strategy_allocation`, `portfolio_optimizer` |
| `etl/get_or_generate_data/hedge_fund_industry/hedge_fund_industry.py` | `file_updated_today`, `update_file` | `FundIndustryTimeSeries` | `fund_industry_time_series` |
| `etl/get_or_generate_data/index_of_hedge_funds.py` | `calculate_nav_returns`, `calculate_ewma_volatility`, `plot_cnpj_fundo_days`, `create_risk_parity_index`, `create_risk_parity_index_with_correlation`, `generate_equity_curve_with_column`, `save_indicator_data`, `plot_equity_curve`, `load_all_quant_funds_aum_data`, `plot_aum_volume`, `create_aum_summary_table`, `create_quant_hedge_fund_index`, `create_plots_and_analysis`, `check_if_index_created_today` | `HedgeFundIndex`, `HedgeFundIndexFiles`, `QuantHedgeFundIndexFiles`, `QuantAumReport`, `FundIndustryTimeSeries` | `hedge_fund_index`, `hedge_fund_index_files`, `quant_hedge_fund_index_files`, `quant_aum_report`, `fund_industry_time_series` |
| `etl/get_or_generate_data/quant_aum/quant_aum.py` | `get_quant_cnpjs`, `aggregate_total_aum`, `save_outputs` | `QuantAumFiles` | `quant_aum_files` |
| `etl/get_or_generate_data/simulated_prices/simulated_price.py` | `generate_and_save_price_data` | `SimulatedPriceFiles` | `simulated_price_files` |
| `etl/transform_data/cut_strategies_threshold.py` | `create_signal_column` | `TechnicalIndicators` | `technical_indicators` |
| `etl/transform_data/take_first_diff_of_x.py` | Script | `FirstDifference` | `daily_returns` |
| `lib/strategy_and_portfolio_obj.py` | `compute_returns_from_signal`, `Portfolio`, `Portfolio.cumulative_returns`, `Strategy`, `Strategy.to_pickle`, `Strategy.from_pickle` | `StrategyPortfolio` | `strategy_portfolio` |
| `quant/models/options/black_scholes.py` | `forward`, `gk_price`, `gk_delta`, `gk_vega`, `implied_vol` | `BlackScholes` | `black_scholes` |
| `quant/models/options/local_vol.py` | `LocalVolSurface`, `LocalVolSurface.total_variance`, `LocalVolSurface.implied_vol`, `LocalVolSurface.local_variance`, `LocalVolSurface.local_vol`, `LocalVolSurface.local_vol_from_spot`, `LocalVolSurface.mc_price` | `LocalVolSurface`, `LogSpotSimulation` | `local_vol_surface`, `log_spot_simulation` |
| `quant/models/options/market_data.py` | `MarketParams`, `vol_from_shape`, `simulate_surface`, `surface_pivot` | `MarketSurface` | `market_surface` |
| `quant/models/options/sabr.py` | `SABRParams`, `sabr_vol`, `fit_slice` | `VolatilityModels` | `volatility_models` |
| `quant/models/options/svi.py` | `SVIParams`, `SVIParams.as_tuple`, `total_variance`, `implied_vol`, `fit_slice`, `fit_surface` | `VolatilityModels` | `volatility_models` |
| `quant/signals/laboratorio_allocation/allocation/__main__.py` | `main` | `AllocationDemo` | `allocation_demo` |
| `quant/signals/laboratorio_allocation/allocation/allocation.py` | `returns_matrix`, `equal_weight`, `markowitz`, `risk_parity` | `StrategyAllocation` | `strategy_allocation` |
| `quant/signals/laboratorio_allocation/allocation/simulate.py` | `simulate_strategies` | `StrategyAllocation`, `AllocationDemo` | `allocation_simulation` |
| `src/binance_data.py` | `service_status`, `options_chain` | `BinanceOptionsResource` | `binance_options` |
| `src/binance_surface.py` | `observed_surface`, `delta_grid_fit` | `BinanceOptionsResource` | `binance_surface`, `binance_fit` |
| `src/black_scholes.py` | `forward`, `gk_price`, `gk_delta`, `gk_vega`, `gk_gamma`, `gk_theta`, `gk_rho`, `implied_vol` | `BlackScholes` | `black_scholes` |
| `src/cvm_funds.py` | `list_funds`, `fund_strategy` | `CvmFundsResource` | `cvm_funds` |
| `src/interpolation.py` | `fit_slice_curve`, `fit_slice_all`, `build_slice_vol_fns`, `surface` | `SmileInterpolation` | `smile_interpolation` |
| `src/local_vol.py` | `LocalVolSurface`, `LocalVolSurface.from_svi`, `LocalVolSurface.from_surface`, `LocalVolSurface.total_variance`, `LocalVolSurface.implied_vol`, `LocalVolSurface.local_variance`, `LocalVolSurface.local_variance_decomp`, `LocalVolSurface.local_vol`, `LocalVolSurface.local_vol_from_spot`, `LocalVolSurface.mc_price`, `LocalVolSurface.mc_paths`, `LocalVolSurface.gbm_paths`, `LocalVolSurface.slv_paths`, `LocalVolSurface.lsm_price` | `LocalVolSurface`, `LogSpotSimulation` | `local_vol_surface`, `log_spot_simulation` |
| `src/market_data.py` | `MarketParams`, `vol_from_shape`, `simulate_surface`, `surface_pivot` | `MarketSurface` | `market_surface` |
| `src/portfolio_opt.py` | `metrics_catalog`, `simulate_assets`, `project_simplex`, `Objective`, `Objective.value`, `Objective.minimize`, `algorithms_catalog`, `run_optimization` | `PortfolioOptimizer`, `PortfolioAssets`, `PortfolioWeights`, `DifferentialEvolution` | `portfolio_optimizer`, `differential_evolution` |
| `src/sabr.py` | `SABRParams`, `sabr_vol`, `fit_slice` | `VolatilityModels` | `volatility_models` |
| `src/strategy_eval.py` | `simulate_strategies`, `equity_curve`, `drawdown_series`, `total_return`, `annualized_return`, `annualized_vol`, `downside_vol`, `sharpe_ratio`, `sortino_ratio`, `max_drawdown`, `calmar_ratio`, `value_at_risk`, `conditional_var`, `worst_return`, `mdd_vol_ratio`, `hit_ratio`, `omega_ratio`, `skewness`, `excess_kurtosis`, `compute_metrics`, `metrics_by_period`, `drawdown_episodes`, `metrics_for_range`, `evaluate_strategy` | `StrategyEvaluation`, `StrategySimulation`, `EvaluationResource` | `evaluation`, `strategy_simulation` |
| `src/strategy_object.py` | `ReturnPoint`, `StrategyObject`, `StrategyObject.to_dict`, `make_strategy`, `to_table`, `json_schema` | `StrategyObject` | `strategy_object` |
| `src/svi.py` | `SVIParams`, `SVIParams.as_tuple`, `total_variance`, `implied_vol`, `fit_slice`, `fit_surface` | `VolatilityModels` | `volatility_models` |
| `strategies/anon/__init__.py` | `build_strategy`, `build_all` | `IndicatorSignals` | `indicator_strategies`, `indicator_signals_cli` |
| `strategies/forecasting_returns/convertion_kit_brasil_into_one.py` | `read_and_process_files`, `plot_sum_over_time` | `ForecastConsensus` | `forecast_consensus` |
| `strategies/forecasting_returns/kit_brasil_forecast_to_anomaly.py` | Script | `ForecastAnomalies` | `forecast_anomalies` |
| `strategies/forecasting_returns/learning_xgboost/leaning_by_book_3.py` | Script | `LearningClassifier` | `learning_classifier` |
| `strategies/forecasting_returns/learning_xgboost/learning_by_the_book_1.py` | Script | `LearningClassifier` | `learning_classifier` |
| `strategies/forecasting_returns/learning_xgboost/learning_by_the_book_2_iris.py` | Script | `LearningClassifier` | `learning_classifier` |
| `strategies/forecasting_returns/learning_xgboost/learning_xgboost.py` | `create_features` | `ForecastTimeSeries` | `forecast_time_series` |
| `strategies/forecasting_returns/learning_xgboost/learning_xgboost_plot_tree.py` | Script | `LearningClassifier` | `learning_classifier` |
| `strategies/forecasting_returns/model_selection/model_selection_for_side.py` | `return_x_y_data`, `assert_train_test_data`, `plot_test_and_prediction` | `ForecastSide`, `ForecastSelection` | `forecast_side`, `forecast_selection` |
| `strategies/indicators/signals_others/carry_signal.py` | `read_and_merge_data`, `calculate_indicator`, `save_indicator_data` | `CarryRatioFileWorkflow`, `TechnicalIndicators` | `carry_ratio_file_workflow`, `technical_indicators` |
| `strategies/indicators/signals_others/correlation.py` | `plotly_plot_series`, `plot_both_maha`, `calculate_determinants`, `plot_dates`, `plot_ewma_correlation`, `extract_correlations`, `calculate_ewma_correlation`, `process_correlation_data`, `calculate_ewma_varcovar_matrix`, `ewma_cov_matrix`, `cov_to_corr` | `CorrelationReport`, `EwmaCorrelationFileWorkflow`, `AnomalyMeasures`, `TechnicalIndicators` | `correlation_report`, `ewma_correlation_file_workflow`, `anomaly_measures`, `technical_indicators` |
| `strategies/indicators/signals_others/determinant_deprecated.py` | `load_correlation_data`, `calculate_correlation_matrix`, `calculate_rolling_determinant`, `plot_rolling_determinant` | `CorrelationDeterminantFiles` | `correlation_determinant_files` |
| `strategies/indicators/signals_others/generate_below_and_above_hedge_fund_index.py` | `plot_cdi_table`, `calculate_moving_mode` | `HedgeFundIndexSignalFiles`, `TechnicalIndicators` | `hedge_fund_index_signal_files`, `technical_indicators` |
| `strategies/indicators/signals_others/mahalanobis_distance.py` | Script | `AnomalyMeasures`, `CorrelationReport` | `anomaly_measures`, `correlation_report` |
| `strategies/indicators/signals_others/volatility.py` | `calculate_ewma_volatility`, `process_price_data` | `EwmaVolatility`, `EwmaVolatilityFiles` | `ewma_volatility`, `ewma_volatility_files` |
| `strategies/indicators/technicals/average_convergence_divergence.py` | `plot_candlestick_with_ema_macd`, `calculate_macd`, `generate_macd_signals`, `process_price_data` | `MacdFileWorkflow`, `TechnicalIndicators` | `macd_file_workflow`, `technical_indicators` |
| `strategies/indicators/technicals/average_directional_index.py` | `plot_adx`, `calculate_adx`, `generate_adx_signals`, `process_price_data` | `AdxFileWorkflow`, `TechnicalIndicators` | `adx_file_workflow`, `technical_indicators` |
| `strategies/indicators/technicals/bollinger_bands.py` | `plot_bollinger_band`, `calculate_bollinger_bands`, `generate_bollinger_signals`, `process_price_data` | `BollingerFileWorkflow`, `TechnicalIndicators` | `bollinger_file_workflow`, `technical_indicators` |
| `strategies/indicators/technicals/commodity_channel_index.py` | `plot_cci`, `calculate_cci`, `generate_cci_signals`, `process_price_data` | `CciFileWorkflow`, `TechnicalIndicators` | `cci_file_workflow`, `technical_indicators` |
| `strategies/indicators/technicals/ichimoku_cloud.py` | `plot_ichimoku_cloud`, `calculate_ichimoku_cloud`, `generate_ichimoku_signals`, `process_price_data` | `IchimokuFileWorkflow`, `TechnicalIndicators` | `ichimoku_file_workflow`, `technical_indicators` |
| `strategies/indicators/technicals/moving_average_cross.py` | `plot_moving_averages`, `calculate_moving_average_fast`, `calculate_moving_average_slow`, `generate_ma_signals`, `process_price_data` | `MovingAverageFileWorkflow`, `TechnicalIndicators` | `moving_average_file_workflow`, `technical_indicators` |
| `strategies/indicators/technicals/parabolic_sar.py` | `plot_parabolic_sar`, `calculate_parabolic_sar`, `generate_psar_signals`, `process_price_data` | `PsarFileWorkflow`, `TechnicalIndicators` | `psar_file_workflow`, `technical_indicators` |
| `strategies/indicators/technicals/rsi_signal.py` | `plot_candlestick_with_rsi`, `calculate_rsi`, `generate_rsi_signals`, `process_price_data` | `RsiFileWorkflow`, `TechnicalIndicators` | `rsi_file_workflow`, `technical_indicators` |
| `strategies/indicators/technicals/stochastic_oscilator.py` | `plot_candlestick_with_stochastic`, `calculate_stochastic_oscillator`, `generate_stoch_signals`, `process_price_data` | `StochasticFileWorkflow`, `TechnicalIndicators` | `stochastic_file_workflow`, `technical_indicators` |
