# TradeSwift Java 21 / Quarkus rewrite

This branch runs the original React interface with the Java 21 / Quarkus API.
It includes the options calculator, strategy evaluation, portfolio comparison,
market data, fund, IBOV and CVM routes. The service needs no Python runtime.
See [PORTING_STATUS.md](PORTING_STATUS.md) for numerical differences and
workflows still under review.

## Run the application

With Docker Compose and BuildKit available, run the following from the repository root.

```sh
docker compose up -d --build --wait
```

Open http://127.0.0.1:5173/ or use `start.bat` on Windows. The web server
serves deep links and forwards `/api/` to the API. Both published ports
bind to loopback. Set `WEB_PORT` and `API_PORT` to override 5173 and 8001.
Use `docker compose down` to stop the stack and retain the data lake volume.
Simulated prices are illustrative. Live collection requires network access.
The image includes the available fund CSVs and ticker overrides. Some reports
require additional processed data and return empty series until it is supplied.

Run `bash tests/stack/run.sh` with Node.js 20+ and Docker Compose to build
a separate test stack on ports 18301 and 18311. This uses synthetic exchange
responses, a disposable volume, and read-only CSV fixtures. It checks the UI
entry point and calls every route in [the Python inventory](tests/stack/routes.json)
through the web proxy, plus the experimental optimizer. CVM plan and pull
are tested with invalid windows to avoid live downloads. The runner removes
its own containers and volume on exit.

The two Python apps use different maturity grids. Interpolation requests
with a `method` and local volatility surface requests with a nested `market`
or `method` use the UI grid through 20 years. The original standalone requests
use eight maturities through one year. Interpolation includes all five fitted
curves under `methods` and retains the top-level `svi` and `sabr` fields.

NumPy random-algorithm attribution is in `third_party/numpy-random-LICENSE`.
For these routes, trailing slashes redirect and CORS permits the original
frontend origins `http://localhost:5173` and `http://127.0.0.1:5173`.

## Build, test and run

With JDK 21 and Maven installed:

```sh
mvn test
mvn package
java -jar target/quarkus-app/quarkus-run.jar
```

The service listens on port 8001:

```sh
curl http://localhost:8001/api/health
curl http://localhost:8001/api/defaults
```

## Docker

The multi-stage image builds the API from source.

```sh
docker build -t tradeswift-java .
docker run --rm -p 127.0.0.1:8001:8001 tradeswift-java
```

The market defaults are simulated inputs, not live market data.
`POST /api/surface` accepts the market fields returned by `/api/defaults`
and generates the original synthetic volatility surface. Unusual JSON parsing
and validation diagnostics may differ from the original service.
`POST /api/observed-vol` accepts the same market fields and derives implied
volatilities and delta smile pivots from simulated noisy option prices.

## Strategy evaluation

`GET /api/evaluation/strategies` generates GBM, Ornstein-Uhlenbeck, and Merton
sample strategies, optionally configured with `pontos`, `mu`, and `sigma`.
The generated samples are random, as in the original service.

The CVM endpoints load `cdi_quant_feeder_funds.csv` from the same three
repository-relative locations as the original; the Docker image includes the
copy under `data/processors/funds`. Data is cached after loading. Results are
sorted by descending observation count; funds tied on count use CNPJ order,
which can differ from NumPy's unstable tie ordering and therefore affect
which tied funds appear when `limit` cuts through a tie.

The AUM endpoint reads `index_master_aum_weighted_pct.csv` from
`data/processors/funds` by default, matching the original API, or from the directory set with
`TRADESWIFT_HEDGE_FUNDS_DIRECTORY`. Mount the directory into the container to
use external data. An absent file or required columns yields the original
empty-series response.

The hedge-fund performance endpoints use the same directory. The image includes
`top_funds_quant.csv` and `cdi_data.csv`; mount the other source CSV files when
available. Dates currently require ISO `YYYY-MM-DD`; duplicate dates retain file
order, which can differ from pandas sorting. CSV parsing and error details can
differ for malformed data.

`POST /api/evaluation/evaluate` accepts an object with string `id`, `name`,
and `model`, optional `description` and numeric `params`, and at least two
`returns` points with strictly increasing dates and finite simple returns
greater than -1. Each point uses `date` and `return` (`ret` is also accepted).
It returns compounded equity, drawdown and episodes, a 50-bin density histogram,
and overall and calendar-year metrics, using 252 trading days per year.
Validation errors use HTTP 422 with a `detail` array. As in the original,
some otherwise valid inputs produce HTTP 500 when a metric is non-finite,
including series or calendar-year slices with no losses (infinite omega) and
constant series long enough for undefined skewness or kurtosis.

HTTP differential tests use synthetic outputs captured from original commit
`674c9f2`; numerical comparisons allow 1e-10 absolute or relative error to
accommodate floating-point implementation differences.
Unusual malformed datetime/JSON error details are not guaranteed to match
Pydantic's parser exactly.

The portfolio assets simulation limits either dimension to 100,000 and the
return matrix to 5,000,000 values to avoid exhausting server memory; requests
exceeding those limits return HTTP 500. The original does not impose these limits.

## Classify fund holdings

From the repository root, run the classifier after collecting the CVM holdings
and preparing the corrected fund universe.

```sh
mvn package
java -cp "target/classes:target/quarkus-app/lib/main/*" com.tradeswift.funds.FundRoleFiles
```

The default lake is `data_lake`. Set `TRADESWIFT_DATA_LAKE` to override it.
The classifier reads `cvm/asset_nav_aum/tp_fundo_corrigido.csv` and
`cvm/cda_cotas_fundos/cda_fi_BLC_2_*.csv` and writes `funds/role_corrigido.csv`.
Optional positional arguments override the universe file, CDA directory and
output file in that order.

## Monthly fund reports

After classification, generate the type counts, assets by category and both
unknown-category reports with the following command.

```sh
java -cp "target/classes:target/quarkus-app/lib/main/*" com.tradeswift.funds.FundReports all
```

Use `types` or `aum` for a single pair of reports. The optional second argument
sets the data lake root. Both modes read the corrected fund file and
`cvm/assets_industry_consolidated/cad_fi_hist_classe.csv`. The AUM report
also reads the role table, holdings and `cvm/asset_nav_aum/extracted_files/combined_data.csv`.
The four CSVs under `funds/` include `aum_by_category.csv` and `aum_unknown_pct.csv`
for the sector API.

## CKAN Parquet resources

Maven packages the DuckDB 1.5.6 JDBC driver. Its native library needs a writable
temporary directory at runtime.
The catalog supports ordered scalar columns with strings, booleans, signed
64-bit integers, floating-point numbers and nulls. Use `format=parquet` in the
resource descriptor. Table previews read a single local file and apply the
requested row limit. See `third_party/duckdb-LICENSE`.

## Direction forecasts

The CPU classifier uses XGBoost 3.0.4 and OpenMP. On Linux, install `libgomp1`.
Maven includes XGBoost4J and its native CPU library.
Run the shared Python fixture from the repository root with the following command.

```sh
mvn package
OMP_NUM_THREADS=1 java -cp "target/classes:target/quarkus-app/lib/main/*:target/quarkus-app/lib/boot/*" com.tradeswift.forecast.ForecastSide tests/fixtures/forecast-side target/forecasts di
```

Replace the input directory with a root containing `gathered_data/<asset>_x_data.csv`
and `price_data/returns_data_<asset>.csv`. Use chronological rows in matching
date order and one `return` column in the target file. Omit the final asset to
process `di`, `ibov` and `usdbrl`. The CLI writes `market_forecast_<asset>.csv`
and `model_<asset>.ubj`, then prints validation scores and holdout predictions.
The holdout model uses a reproducible 33% split with seed 7. The CSV contains
shuffled ten-fold predictions, so these results include future training dates
and cannot establish prospective trading performance.

For a single asset append `regression`, `grid-sample` or `grid` after the asset.
Use a separate output directory per mode to preserve each trained model.
Regression uses the sign of the return as its target. It exports floating-point
signals and reports five- and ten-fold R² plus holdout MSE scaled by 10,000.
Grid search ranks 8,000 classifier configurations by five-fold negative MSE.
The sample uses 16 configurations. Both grid modes export the chosen model
after holdout early stopping and report ten-fold log scores for depths 1, 3,
5, 7 and 9. They leave existing signal CSVs unchanged. Redirect stdout to
`selection.json`, then run `node frontend/render-report.mjs selection.html selection.json`
after installing the frontend dependencies to view the corresponding chart.

### Forecast anomalies and interactive charts

After generating forecasts for all three assets, set `prices` to the directory
containing `returns_data_di.csv`, `returns_data_ibov.csv` and
`returns_data_usdbrl.csv`. The command writes anomaly CSVs and Plotly figures
alongside the returns. It uses the `predicted` column if present and accepts
`signal` from the direction classifier. Use matching ISO dates. These curves
compare forecasts with same-day positive returns. The classifier's training
target uses the next row.

```sh
prices="$PWD/price_data"
java -cp "target/classes:target/quarkus-app/lib/main/*:target/quarkus-app/lib/boot/*" \
  com.tradeswift.forecast.ForecastAnomaliesCli target/forecasts "$prices"
npm --prefix frontend ci
npm --prefix frontend run report -- "$PWD/roc.html" "$prices"/roc_*.plotly.json
```

Open `roc.html` locally. It embeds the input data and Plotly for offline use.
Choose a new output filename for each run. The renderer also accepts other
local Plotly JSON files containing `data` and `layout`.

### Batch technical indicators

Use Node 20 or newer for reports. The command below reads chronological
`date,O,H,L,C` prices and creates a new directory containing nine signal CSVs.
Replace `di` and the example input with your asset name and prices. The
technical charts display the last 84 rows. CSVs retain the entire history.

```sh
mvn -q package
java -cp "target/classes:target/quarkus-app/lib/main/*:target/quarkus-app/lib/boot/*" \
  com.tradeswift.indicators.IndicatorSignals di tests/fixtures/indicator-signals/prices.csv target/signals
signals="$PWD/target/signals"
npm --prefix frontend ci
npm --prefix frontend run report -- "$signals/indicators.html" "$signals"/*.csv
```

For individual PDFs, set `CHROME_BIN` to a local Chromium executable or
install the matching browser with `frontend/node_modules/.bin/playwright-core install chromium`.
Choose an existing destination without previous PDFs of the same names.

```sh
npm --prefix frontend run report -- --pdf "$signals" "$signals"/*.csv
```

The batch keeps the reference's disabled moving-average crossover logic
and the shifted Ichimoku inputs. These historical reports include forward
information and should not be used as evidence of live trading performance.

### Forecast consensus

Pass three forecasts in DI, IBOV, USDBRL order. The fourth argument receives
signals for dates with exactly three populated values. An optional fifth
argument saves all dates for the sum chart, including partial observations.
The original logic counts populated text fields too, but sums numeric fields
only. Keep auxiliary labels outside the inputs for the usual three-asset case.

```sh
forecasts=target/forecasts
java -cp "target/classes:target/quarkus-app/lib/main/*:target/quarkus-app/lib/boot/*" \
  com.tradeswift.forecast.ForecastConsensusCli \
  "$forecasts/market_forecast_di.csv" "$forecasts/market_forecast_ibov.csv" \
  "$forecasts/market_forecast_usdbrl.csv" consensus.csv history.csv
npm --prefix frontend run report -- "$PWD/history.html" "$PWD/history.csv"
```

The indicator batch also writes one portable JSON strategy per indicator
under `<new-output-dir>/objetos_portfolio`. Each includes the original
signals and a daily return series. For example, `di_ma_slow_signals.csv`
produces `di_ma_cross_strategy.json`. Use a fresh directory for each batch.

### Compare strategy allocations

Run the seeded dashboard simulation and print the equal-weight, Markowitz
and risk-parity allocations and combined annualized metrics. Optional
arguments are the seed and number of business days.

```sh
mvn -q package
java -cp 'target/classes:target/quarkus-app/lib/main/*:target/quarkus-app/lib/boot/*' com.tradeswift.math.AllocationDemo 7 756
```

### Calendar regression demo

Generate a Plotly figure with the full time series and a 20-day forecast.
The figure's layout metadata contains five expanding-window RMSE values,
their mean and the final holdout RMSE.

```sh
mvn -q package
java -cp 'target/classes:target/quarkus-app/lib/main/*:target/quarkus-app/lib/boot/*' com.tradeswift.forecast.ForecastTimeSeries > forecast.json
npm --prefix frontend ci
node frontend/render-report.mjs forecast.html forecast.json
```

### Correlation and market anomalies

From the repo root, run the following commands with the frontend dependencies installed.

```sh
mvn package
java -cp 'target/classes:target/quarkus-app/lib/main/*:target/quarkus-app/lib/boot/*' com.tradeswift.indicators.CorrelationReport tests/fixtures/correlation-report target/correlations
node frontend/render-report.mjs target/correlations.html target/correlations/{signal_data,market_anomaly_measures}/*.csv
```

For other inputs supply a directory containing `price_data_di.csv`,
`price_data_ibov.csv` and `price_data_usdbrl.csv`. Use ISO dates in `date`
and positive closing prices in `C`. Empty closes are allowed. The report
includes the three pairwise EWMA signals, the three matrix correlations,
the determinant and the square root of the Mahalanobis distance with its
21-observation average. Blank distances indicate a singular matrix.

### Quantitative fund AUM across benchmarks

```sh
mvn package
java -cp 'target/classes:target/quarkus-app/lib/main/*:target/quarkus-app/lib/boot/*' com.tradeswift.funds.QuantAumReport tests/fixtures/aum-report/combined.csv target/aum tests/fixtures/aum-report/registry.csv
node frontend/render-report.mjs target/aum.html target/aum/quant_hedge_funds_aum*.csv
```

The optional registry selects quantitative master funds across benchmarks,
excludes non-flagships in economic groups and includes liquidation day.
Omit it for already selected data such as `all_quant_funds_aum.csv`.
Use a dedicated output directory. The report replaces its output files.
Coverage is the count of populated AUM observations divided by elapsed
calendar days, following the Python calculation. Unique days include rows
with missing AUM. A single-day sample with observations has infinite coverage.

### Fund comparisons

```sh
mvn package
java -cp 'target/classes:target/quarkus-app/lib/main/*:target/quarkus-app/lib/boot/*' com.tradeswift.funds.FundComparison tests/fixtures/fund-comparison/input.json > comparison.json
node frontend/render-report.mjs comparison.html comparison.json
```

Supply a fund followed by one or more benchmarks in `series`. Each series
contains a name and chronological rows with unique ISO dates, decimal
`change` and cumulative return `level`. Set `compound` to derive final
performance from daily changes. CDI rates must cover all dates. Include
`ibov` to calculate information ratios on IBOV loss days. Use the fixture
for field names. The renderer also accepts the original compared-fund
NAV CSV and the active-fund AUM table as separate inputs.

### Fund CSV selection and dated downloads

Use `com.tradeswift.funds.FundCsv` with the packaged Java classpath`.
The command accepts these argument lists.

- `filter source.csv CNPJ_FUNDO registry.csv cnpj_fundo_42000 selected.csv` streams matching rows and retains leading zeros.
- `cached-filter source.csv CNPJ_FUNDO registry.csv cnpj_fundo_42000 selected.csv` reuses today's output by local modification date.
- `latest directory-url latest.csv` reads a directory listing with relative filenames ending in YYYY-MM-DD.csv and converts the newest semicolon-delimited file to CSV.

Use a separate output path. For monthly CVM archives use the daily informe collector.

### XGBoost classification examples

```sh
mvn package
java -cp 'target/classes:target/quarkus-app/lib/main/*:target/quarkus-app/lib/boot/*' com.tradeswift.forecast.LearningClassifier tests/fixtures/learning-classifier/iris.csv target/example > decision.json
node frontend/render-report.mjs decision.html decision.json
```

The input is headerless CSV with four or eight numeric features and a final
class label. Try `binary.csv` for the ten-fold exercise. The command saves
the full fit to `classifier.json` and reports holdout accuracy separately.
The second decision tree uses the full fit as in the plotting example.

### Migration checks

See the [Python source map](PYTHON_MAP.md) and [validation notes](PORTING_STATUS.md).
Install the frontend development dependencies, then run the complete
Compose test with an installed Chrome or Chromium browser.

```sh
npm --prefix frontend ci
CHROME_BIN=/path/to/chromium bash tests/stack/run.sh
```

With Playwright's installed headless Chromium use `TEST_BROWSER=1` instead.
The script tests through the production proxy and removes the isolated
Compose project at exit. CI runs these browser checks after the API contracts.

### Trusted legacy Strategy files

The APIs load portable JSON. For existing pickles, run the offline converter
with NumPy and pandas in a Python environment that has access to the original
TradeSwift `lib.strategy_and_portfolio_obj` module. Pickles can execute code.
Only convert inputs from a trusted source. Keep the original file separate.

```sh
export PYTHONPATH=/path/to/python-tradeswift
python3 tools/legacy/test_strategy_pickle_to_json.py
python3 tools/legacy/strategy_pickle_to_json.py trusted.pkl converted.json
```

## External market data

See [market-data integrations](integrations/market-data-setup.md) for the
licensed BQuant CSV workflow and the optional OpenBB / Broadcast history
connector. These integrations do not replace the existing defaults.
