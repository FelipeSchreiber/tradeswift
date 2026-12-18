# TradeSwift C++ rewrite

This branch runs the original React interface with the C++ API.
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

## Selected endpoints

| Method | Path | Response |
|---|---|---|
| `GET` | `/api/health` | `{"status":"ok"}` |
| `GET` | `/api/defaults` | Original default market parameters and tenor list |
| `POST` | `/api/surface` | Synthetic market volatility surface |
| `GET` | `/api/evaluation/schema` | Strategy input JSON schema |
| `GET` | `/api/evaluation/strategies` | Random GBM, OU and Merton strategy objects |
| `GET` | `/api/evaluation/cvm-funds` | CVM fund search/listing (`q`, `limit`) |
| `GET` | `/api/evaluation/cvm-fund` | CVM fund return strategy (`cnpj`) |
| `GET` | `/api/hedge-funds/aum-time-series` | Quant-sector AUM, in billions |
| `POST` | `/api/observed-vol` | Noisy option prices, implied vols and delta-pivot smile |
| `POST` | `/api/evaluation/evaluate` | Validates and evaluates a strategy return series |
| `GET` | `/api/portfolio-opt/catalog` | Portfolio metric and algorithm catalog |
| `GET` | `/api/portfolio-opt/assets` | Seeded synthetic asset metadata and business dates |
| `POST` | `/api/experimental/portfolio-opt/optimize` | Experimental caller-supplied return-matrix optimizer |
| `POST` | `/api/portfolio-opt/optimize` | Simulated portfolio comparison for implemented optimizer algorithms |

The experimental endpoint accepts `returns` plus optional `metric`, `direction`,
`algorithm`, `seed`, and `iterations`. It supports equal-weight, minimum-variance,
maximum-Sharpe, and random-search algorithms and returns weights, metrics,
objective, evaluation count, and history. This is not yet full parity with the
Python orchestration: it does not generate the asset return matrix, execute the
complete six-algorithm suite, or return per-algorithm equity/drawdown, top
weights, ranks, and runtime metadata.

The standard optimizer compares six algorithms. See the migration ledger for
remaining convergence and random-stream differences from SciPy.
The surface endpoint currently supports non-negative seeds up to 2^64-1;
unusual JSON parsing and validation diagnostics may differ from the original.
The observed-vol endpoint accepts the same market object, uses seed + 1 and
also accepts seed -1; its largest supported seed is 2^64-2. Its implied-vol
solver uses Brent interpolation with the original SciPy tolerances; numerical
results can still differ for ill-conditioned inputs.

Portfolio assets accept integer query parameters `seed` (default 7),
`n_assets` (default 30), and `n` (default 756). Seeds must fit unsigned 64-bit;
`n_assets` is limited to 500, `n` to 10,000, and their product to 1,000,000.
Negative values, oversized seeds or dimensions, and empty return series for
nonempty assets return HTTP 500. These resource limits intentionally differ
from the original; floating-point results are close but not bit-identical.

The strategies endpoint accepts `pontos` (60–5040, default 3780), `mu`
(-2–2, default 0.12), and `sigma` (greater than 0 through 5, default 0.18).
Each request seeds PCG64 from system entropy; there is no public seed parameter,
so results are not reproducible across requests. Dates are weekdays ending
2025-12-31. Generated objects can be posted directly to the evaluation endpoint.
The implementation seeds from 64 bits supplied by `std::random_device` (system
entropy on the supported Linux image), rather than NumPy's 128-bit default.
Like the original, extreme parameters can generate returns at or below -1,
causing HTTP 500. Unusual query encoding or numeric parsing may differ from
Pydantic. The internal deterministic generator supports unsigned 64-bit seeds;
its normal sampler is numerically close, not guaranteed bit-identical to NumPy.

The CVM endpoints read `cdi_quant_feeder_funds.csv` from
`data/processors/funds/` (or the original fallback locations
`etl/get_or_generate_data/hedge_fund_industry/` and
`hedge_fund_industry/`) relative to the process working directory. CSV names
are decoded as Latin-1, matching the original pandas loader. Set
`TRADESWIFT_CVM_FUNDS_CSV` to use an explicit CSV path. If no file is present,
the endpoints preserve the original behavior: the listing is empty and a fund
lookup returns 404.
Equal-point records use deterministic ascending CNPJ ordering, including when
search filters or `limit` values cut through a tie. This can differ from the
original pandas/NumPy unstable quicksort ordering, which varies with the
filtered subset and NumPy's CPU-specific sort implementation.

The AUM endpoint reads `data/processors/funds/index_master_aum_weighted_pct.csv`
by default; `TRADESWIFT_HEDGE_FUNDS_DIRECTORY` overrides the directory.
Mount the CSV into the container when available. Missing files, empty datasets
and missing required columns return an empty series. Dates currently require
`YYYY-MM-DD`; pandas accepts additional date formats. Duplicate dates retain
their file order, which can differ from pandas sorting.

For evaluation, send an object with string `id`, `name`, and `model`, and at
least two chronologically increasing `returns` entries, each with a `date` and
simple `return`. Optional `description` and numeric `params` are validated.
The response contains the original equity, drawdown, histogram, performance
metrics, annual breakdown and ranked drawdown episodes. As in the original,
some otherwise valid series (including positive-only or constant series) can
produce non-finite statistics and HTTP 500 rather than a JSON response.

The service matches the original CORS behavior for the two configured
development origins (`http://localhost:5173` and `http://127.0.0.1:5173`),
including preflight responses. Requests to an implemented path with a
trailing slash receive a 307 redirect to the slashless path, preserving the
query string.

To keep resource use bounded, the HTTP server uses four workers and a queue of
up to 32 pending connections; excess connections receive HTTP 503. Request
headers are limited to 16 KiB (a complete oversized header block receives HTTP
400), and bodies to 4 MiB (HTTP 413). Headers and body share a two-second
total read deadline (HTTP 408). Transfer-Encoding, including chunked requests,
and ambiguous or duplicate Content-Length headers are rejected (HTTP 400);
send a single Content-Length. These bounds are intentional differences from
the original server.

## Build and run locally

`cpp/smile_interpolation.hpp` provides a `Smile` callable for `linear`,
`spline`, and `poly`. Linear interpolation uses flat endpoint extrapolation;
the natural cubic spline extrapolates its endpoint polynomials; `poly` fits
one quadratic by least squares and exposes `c2`, `c1`, `c0` via `params()`.
These primitives are internal and are **not API-exposed**; `svi`, `sabr`,
and unknown method names explicitly throw. Inputs must be finite and equally
sized; linear requires at least one strictly increasing knot, spline at least
two, and polynomial fitting at least three points with full quadratic rank.
Unlike NumPy's warning-based rank-deficient polynomial fit and its permissive
linear inputs, these malformed inputs are rejected. Extreme or ill-conditioned
data may differ numerically from NumPy/SciPy.

Local builds use C++17, GNU Make 4.3+, Bash, `curl`, `unzip` and `sha256sum`
on glibc Linux x86-64 or ARM64. Tests also use Node.js 20+ and `zip`. The pinned nlohmann/json 3.11.3 header and its MIT license are vendored
under `third_party/nlohmann`; no system-wide installation is needed.
NumPy random-algorithm attribution is in `third_party/numpy-random-LICENSE`.

```sh
make
./build/tradeswift-api
```

The service listens on `0.0.0.0:8001` by default. Set `PORT` to override it:

```sh
PORT=8001 ./build/tradeswift-api
curl http://127.0.0.1:8001/api/health
curl http://127.0.0.1:8001/api/defaults
```

Run the focused HTTP contract tests with:

```sh
make test
```

The evaluation tests include captured synthetic responses from the original
commit `674c9f2` and compare every JSON field, allowing relative/absolute
floating-point tolerance of `1e-10 * max(1, abs(expected))`. To also compare
against a running original backend over HTTP:

```sh
REFERENCE_URL=http://127.0.0.1:8002 node tests/evaluation_contract.js ./build/tradeswift-api
REFERENCE_URL=http://127.0.0.1:8002 node tests/surface_contract.js ./build/tradeswift-api
REFERENCE_URL=http://127.0.0.1:8002 node tests/strategies_contract.js ./build/tradeswift-api
REFERENCE_URL=http://127.0.0.1:8002 node tests/portfolio_contract.js ./build/tradeswift-api
```

The source's Pydantic and NumPy/SciPy behavior has many edge cases. Exotic date
and malformed JSON diagnostic variants, non-standard NaN/Infinity JSON, and
extreme or numerically ill-conditioned input are not exhaustively equivalent.
The captured cases are not evidence of full application parity.
The interpolation test additionally uses 25 fixture cases verified against
NumPy `interp`/`polyfit` and SciPy `CubicSpline(bc_type="natural")`, including
interior and extrapolated queries.
Strategy generation compares three complete seeded NumPy fixtures, including
the Poisson jump stream, with a `1e-12` floating-point tolerance.

## Run with Docker

```sh
docker build -t tradeswift-cpp .
docker run --rm -p 127.0.0.1:8001:8001 tradeswift-cpp
```

In another terminal:

```sh
curl http://127.0.0.1:8001/api/health
curl http://127.0.0.1:8001/api/defaults
```

## Classify fund holdings

From the repository root, run the classifier after collecting the CVM holdings
and preparing the corrected fund universe.

```sh
make fund-roles
./build/fund-roles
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
make fund-reports
./build/fund-reports all
```

Use `types` or `aum` for a single pair of reports. The optional second argument
sets the data lake root. Both modes read the corrected fund file and
`cvm/assets_industry_consolidated/cad_fi_hist_classe.csv`. The AUM report
also reads the role table, holdings and `cvm/asset_nav_aum/extracted_files/combined_data.csv`.
The four CSVs under `funds/` include `aum_by_category.csv` and `aum_unknown_pct.csv`
for the sector API.

## CKAN Parquet resources

The first native build downloads DuckDB 1.5.6 and checks its SHA-256. Set
`DUCKDB_ARCHIVE` to a matching local `libduckdb-linux-<arch>.zip` for offline
builds. Keep `duckdb/libduckdb.so` next to the executable when moving the build.
The catalog supports ordered scalar columns with strings, booleans, signed
64-bit integers, floating-point numbers and nulls. Use `format=parquet` in the
resource descriptor. Table previews read a single local file and apply the
requested row limit. See `third_party/duckdb-LICENSE`.

## Direction forecasts

The CPU classifier uses XGBoost 3.0.4 and OpenMP. On Linux, install `libgomp1`.
The first build downloads the pinned C API header and extracts the native
library from the checksum-verified XGBoost4J distribution. No JVM is needed.
Run the shared Python fixture from the repository root with the following command.

```sh
make forecast-side
OMP_NUM_THREADS=1 ./build/forecast-side tests/fixtures/forecast-side build/forecasts di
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
make build/forecast-anomalies
./build/forecast-anomalies build/forecasts "$prices"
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
make indicator-signals
./build/indicator-signals di tests/fixtures/indicator-signals/prices.csv build/signals
signals="$PWD/build/signals"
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
make build/forecast-consensus
forecasts=build/forecasts
./build/forecast-consensus \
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
make allocation-demo
./build/allocation-demo 7 756
```

### Calendar regression demo

Generate a Plotly figure with the full time series and a 20-day forecast.
The figure's layout metadata contains five expanding-window RMSE values,
their mean and the final holdout RMSE.

```sh
make forecast-time-series
./build/forecast-time-series > forecast.json
npm --prefix frontend ci
node frontend/render-report.mjs forecast.html forecast.json
```

### Correlation and market anomalies

From the repo root, run the following commands with the frontend dependencies installed.

```sh
make correlation-report
build/correlation-report tests/fixtures/correlation-report build/correlations
node frontend/render-report.mjs build/correlations.html build/correlations/{signal_data,market_anomaly_measures}/*.csv
```

For other inputs supply a directory containing `price_data_di.csv`,
`price_data_ibov.csv` and `price_data_usdbrl.csv`. Use ISO dates in `date`
and positive closing prices in `C`. Empty closes are allowed. The report
includes the three pairwise EWMA signals, the three matrix correlations,
the determinant and the square root of the Mahalanobis distance with its
21-observation average. Blank distances indicate a singular matrix.

### Quantitative fund AUM across benchmarks

```sh
make quant-aum-report
build/quant-aum-report tests/fixtures/aum-report/combined.csv build/aum tests/fixtures/aum-report/registry.csv
node frontend/render-report.mjs build/aum.html build/aum/quant_hedge_funds_aum*.csv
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
make fund-comparison
build/fund-comparison tests/fixtures/fund-comparison/input.json > comparison.json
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

Use `build/fund-csv` after `make fund-csv`.
The command accepts these argument lists.

- `filter source.csv CNPJ_FUNDO registry.csv cnpj_fundo_42000 selected.csv` streams matching rows and retains leading zeros.
- `cached-filter source.csv CNPJ_FUNDO registry.csv cnpj_fundo_42000 selected.csv` reuses today's output by local modification date.
- `latest directory-url latest.csv` reads a directory listing with relative filenames ending in YYYY-MM-DD.csv and converts the newest semicolon-delimited file to CSV.

Use a separate output path. For monthly CVM archives use the daily informe collector.

### XGBoost classification examples

```sh
make learning-classifier
build/learning-classifier tests/fixtures/learning-classifier/iris.csv build/example > decision.json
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
