# Python → Java 21 / C++ migration status

This file is the shared migration ledger. Update it in the same commit as each port. The Python implementation on `main` is the behavioral reference until parity is accepted.

## Collaboration protocol

Copilot and ChatGPT are both assisting with this migration. Before changing a module, inspect the Python source and the counterpart in the other language. Avoid duplicate work; use small commits and add parity tests. A maintainer retains merge authority.

## Current verification

The [source map](PYTHON_MAP.md) covers all 390 public top-level declarations
and 40 public methods on published Python main at `f53e8cf`. The 48 distinct
routes extracted from both FastAPI applications match the list in
`tests/stack/routes.json`. The separate legacy converter contributes three
additional Python entry points in the local reference checkout.

Java `dea1039` and C++ `b3caab6` passed local Docker builds, 49 route checks
each, and nine Chromium journeys per image. Java passed 195 tests, C++
passed `make -j2 test`, and each branch passed 16 frontend tests. The
stack uses local exchange responses and isolated data fixtures. Published
service contracts, production-scale input, and numerical behavior beyond
the checked samples still need evaluation in their target environments.

The sections below record the migration in chronological order. Later test
results supersede earlier backlog notes for the same feature.

## Initial inventory and migration backlog

| Python source / domain | Java status | C++ status | Acceptance work |
|---|---|---|---|
| `src/black_scholes.py` and `quant/models/options/black_scholes.py` | Scalar pricing and arbitrary-rank `gk_price` broadcasting | Scalar pricing and arbitrary-rank `gk_price` broadcasting | Full boundary/error parity and scalar implied-vol cross-language fixtures |
| `src/market_data.py`, `quant/models/options/market_data.py` | Seeded custom tenor/strike surfaces and sparse pivots | Seeded custom tenor/strike surfaces and sparse pivots | Broader seed and malformed-input coverage |
| `src/svi.py`, `src/sabr.py`, `quant/models/options/{svi,sabr}.py` | Volatility primitives, reflective trust-region slice fits, and SVI tenor grouping used by both import surfaces | Volatility primitives, reflective trust-region slice fits, and SVI tenor grouping used by both import surfaces | SciPy trust-region parameter and edge-case parity |
| `src/interpolation.py` | Five-method smile and selected surface | Five-method smile and selected surface | Nondefault beta and extrapolation cases |
| `src/local_vol.py`, `quant/models/options/local_vol.py` | Dupire surface and decomposition, SVI/SABR/poly/spline/linear fit selection, seeded European MC and Longstaff–Schwartz pricing, plus local-vol/GBM/SLV path ensembles shared across import surfaces | Same local-volatility functionality shared across import surfaces | PCG64 normal-stream fixtures, histogram/path parity, LSM regression parity, fit numerical parity and boundary cases |
| `src/strategy_object.py` | Reusable model, builder, aliased JSON/table serialization and schema; simulated producer and evaluator use the model | Reusable model, builder, aliased JSON/table serialization and schema; simulated producer and evaluator use the model | Remaining direct-parser coercion/error details and cross-language edge fixtures |
| `src/strategy_eval.py` | HTTP evaluation plus reusable metric, date-range, period-grouping and drawdown-episode helpers | HTTP evaluation plus reusable metric, date-range, period-grouping and drawdown-episode helpers | Numeric edge parity, broader pandas period/date parsing, and complete seeded simulation parity |
| `src/portfolio_opt.py` | Asset simulation, six optimizer IDs, experimental optimizer core, risk-budget weights | Asset simulation, six optimizer IDs, experimental optimizer core, risk-budget weights | SciPy SLSQP convergence, broader DE polishing and error/history parity, API limits |
| `quant/signals/laboratorio_allocation/allocation/*` | Strategy return-date alignment, equal weight, Markowitz and risk parity | Strategy return-date alignment, equal weight, Markowitz and risk parity | SciPy SLSQP convergence parity, pandas date parsing, duplicate-date behavior, and nondefault demo inputs |
| `backtest_engine/backtest_engine.py` | Backtest core, CSV ingestion/duplicate-index joins, and Plotly-compatible figure JSON with signal-position shading | Backtest core, CSV ingestion/duplicate-index joins, and Plotly-compatible figure JSON with signal-position shading | Full malformed-input/date parity and renderer/version default-template parity |
| `backend/main.py` legacy options and Binance routes | Shared options routes plus Binance status, chain, observed surface/smile, delta fit, and observed local-vol surface/decomposition/simulation | Shared options routes plus Binance status, chain, observed surface/smile, delta fit, and observed local-vol surface/decomposition/simulation | American/European pricing and other shared routes are present; API error/method parity, cache semantics and market/numerical fixtures remain |
| `backend/other_data.py` | Status/plan/pull API routes and asynchronous CVM→processors→FCA→ticker-map pipeline | Status/plan/pull API routes and asynchronous CVM→processors→FCA→ticker-map pipeline | Job lifecycle and log parity, cancellation/restart behavior, network/partial-failure fixtures, and concurrent pull semantics |
| `data/processors/ibov/ticker_map.py` | FCA exact/root matching, CVM code normalization, sector cleanup, financial classification and overrides | FCA exact/root matching, CVM code normalization, sector cleanup, financial classification and overrides | Fixture parity for yearly precedence, Latin-1 fields, duplicate tickers, and overrides |
| `backend/ibov.py` | Composition and analytics with typed financial snapshots | Same | Broader pandas joins, missing values and weighted medians |
| `backend/setores.py` | Category AUM and unknown totals with fixtures | Same | Production CSV variations |
| `backend/valuation_credito.py` | Company search and balance sheets with query, scope and rounding fixtures | Same | Malformed CSV and search error cases |
| `src/cvm_funds.py`, `api/routers/hedge_funds.py`, `backend/hedge_funds.py` | CVM endpoints and all hedge-fund table/performance/AUM routes; legacy backend router resolves to consolidated handlers | Same CVM and hedge-fund routes; legacy backend router resolves to consolidated handlers | CSV edge cases and tied-order differences; legacy router's stale `backend/hedge_fund_industry` data path is not present in source checkout |
| `data/collectors/cvm/*`, `etl/.../cvm_funds_data.py` | CDA, class history, consolidated registry, annual FCA, open-fund archive/aggregation, DFP/ITR smart collector orchestration/CLI, and daily-informe full/incremental CVM archives with schema normalization, append, and truncate modes | CDA, class history, consolidated registry, annual FCA, open-fund archive/aggregation, DFP/ITR smart collector orchestration/CLI, and daily-informe full/incremental CVM archives with schema normalization, append, and truncate modes | Retry/cache behavior and broader schema/integration parity; open-fund gather retains the Python 2020–2025 filename window; live CVM access not invoked |
| `data/processors/cvm_balancos/*` | Shared utilities, balance-sheet and DRE/DVA YTD/LTM builders, Latin-1 CSV ingestion, output CSVs and CLI summaries ported | Shared utilities, balance-sheet and DRE/DVA YTD/LTM builders, Latin-1 CSV ingestion, output CSVs and CLI summaries ported | Exact pandas CSV float/date formatting parity and data-backed validation remain |
| `data/processors/funds/classify_master_feeder_role.py` | `FundRoleFiles` and `FundRoles` | `fund_role_files.cpp`, `fund_roles.cpp` and `fund-roles` | Large historical files and malformed inputs beyond the shared fixture |
| `data/processors/funds/{fund_type_time_series,aum_by_category}.py` | `FundReports`, `FundTypeTimeSeries`, `FundAumByCategory` | `fund-reports`, `fund_type_time_series.cpp`, `fund_aum_by_category.cpp` | Full historical volume and malformed dates |
| `data/processors/funds/*` | TP_FUNDO correction, monthly categories, AUM indices, same-base performance, CDI excess returns, rolling AUM changes, information ratio, risk-budget allocation, and daily registry active-fund counts ported | TP_FUNDO correction, monthly categories, AUM indices, same-base performance, CDI excess returns, rolling AUM changes, information ratio, risk-budget allocation, and daily registry active-fund counts ported | Remaining data-backed workflows, plotting/Quarto rendering, CDA/file ingestion and broad production-data validation |
| `data/lake.py` | `DataLake` root/category creation, `.parquet` asset paths, clear, and representation | `DataLake` root/category creation, `.parquet` asset paths, clear, and representation | Default root/configuration convention differences; data formats are handled by callers |
| `data/ckan/schema.py`, `data/ckan/pipe.py`; `data/collectors/market/binance.py`, `binance_ckan.py`; `data/collectors/macro/*` | Frictionless metadata model, CKAN byte persistence/upserts, typed CSV and Parquet serialization; paginated Binance Spot collection; macro collector package is empty | Same CKAN metadata/persistence functions and typed CSV and Parquet serialization; paginated Binance Spot collection; macro collector package is empty | Broader CSV dtype/null and JSON/NDJSON date/precision/Unicode parity, nested Parquet types, C++ CSV encodings beyond UTF-8 and Latin-1; broader Python/C++/Java collector parity; no macro functions currently exist |
| `etl/*` | Threshold signal, daily close-return wrapper/CLI, signal CSV gather/outer join, policy-signal split, first-difference/daily OHLC workflows, daily-informe full/incremental collector with schema normalization/append/truncate, seeded mock OHLCV and legacy RandomState simulated-price generators ported; hedge-fund NAV/EWMA/inverse-volatility core, NAV CSV→index CLI, quant-DI registry/liquidation filter, fund-return/index CSV outputs, and quant AUM streaming/CSV/JSON outputs ported | Threshold signal, daily close-return wrapper/CLI, signal CSV gather/outer join, policy-signal split, first-difference/daily OHLC workflows, daily-informe full/incremental collector with schema normalization/append/truncate, seeded mock OHLCV and legacy RandomState simulated-price generators ported; hedge-fund NAV/EWMA/inverse-volatility core, NAV CSV→index CLI, quant-DI registry/liquidation filter, fund-return/index CSV outputs, and quant AUM streaming/CSV/JSON outputs ported | Remaining file workflows, other AUM workflows, Plotly output, schemas/idempotency/error handling, seeded file fixtures and pandas missing/duplicate-date parity; real source data was unavailable for some ports |
| `strategies/indicators/*` | Nine technical-indicator cores, trend strength, carry ratio, EWMA volatility file workflow, rolling mode, EWMA correlation/covariance, rolling determinant, MACD, RSI, Bollinger, Stochastic, CCI, moving-average, ADX, PSAR, Ichimoku, carry-ratio and EWMA correlation CSV workflows ported; hedge-fund index vs CDI raw and 63-row smoothed signal CSV workflow ported | Same numerical cores and file workflows ported; hedge-fund index vs CDI raw and 63-row smoothed signal CSV workflow ported | All nine technical charts and PDFs available via the shared frontend. Remaining work includes other CSV/plot wrappers and broad missing-data parity |
| `strategies/forecasting_returns/*` | XGBoost direction classification, consensus and forecast-vs-return anomaly CSVs and ROC reports | XGBoost direction classification, consensus and forecast-vs-return anomaly CSVs and ROC reports | Direction classifier grid, sign regression and calendar demo verified below. Book exercises covered below. Broader date parsing remains |
| `lib/strategy_and_portfolio_obj.py` | Signal-return calculation, Strategy/Portfolio models and JSON persistence; legacy pickle-to-JSON converter | Signal-return calculation, Strategy/Portfolio models and JSON persistence; legacy pickle-to-JSON converter | Full pandas missing/non-finite parity; converter only accepts trusted pickles and a schema-matched Strategy object |
| `src/binance_data.py` | Public EAPI status and option-chain proxy | Public EAPI status and option-chain proxy | Exchange cache TTL, response/error details and live EAPI contract fixtures |
| `src/binance_surface.py` | Observed IV surface, smile pivots, 61-point log-moneyness grid, delta-grid fit and observed local-vol surface/decompose/simulation routes ported | Observed IV surface, smile pivots, 61-point log-moneyness grid, delta-grid fit and observed local-vol surface/decompose/simulation routes ported | Raw-precision observed-data fitting, market fixtures, full method-fit parity and numerical parity |
| `api/routers/options.py` | Surface, interpolation, local-vol surface and price routes present; local-vol methods SVI/SABR/poly/spline/linear selected | Surface, interpolation, local-vol surface and price routes present; local-vol methods SVI/SABR/poly/spline/linear selected | Full request/response, seeded numerical parity and malformed-input parity |
| `api/routers/data_catalog.py`, `research.py`, `portfolio.py`, `execution.py`, `intelligence.py` | Catalog/dataset/CSV-JSON-NDJSON-Parquet preview and Binance ingest routes; four domain health stubs | Catalog/dataset/CSV-JSON-NDJSON-Parquet preview and Binance ingest routes; four domain health stubs | Nested Parquet types, wider Python CSV/hash parity, and domain services beyond health stubs |
| `api/main.py`, `backend/main.py` health | `GET /api/health` returns `{"status":"ok"}` | Same health route | Root response parity covered by API contract; application startup exercised through Compose |
| `execution/*`, `research/*`, `evaluation/*` | Package docstrings only in Python | Same | Implemented routes and metrics are tracked separately |
| `frontend/*` | Original React UI with Quarkus and Nginx | Original React UI with C++ and Nginx | More browser flows and live data integration |

## Required definition of done

- Every implemented Python public function and API route has a target-language mapping or an explicitly approved exclusion.
- Numerical outputs match shared Python-generated fixtures within documented tolerances.
- Randomized routines have deterministic seeded fixtures; where NumPy RNG compatibility is not exact, the deviation is explicit.
- Input validation, missing-data behavior, units, date conventions, and errors are tested.
- Java: Maven build and JUnit/REST-assured suites pass.
- C++: `make test` passes with warnings enabled.
- Integration tests exercise all public routes.
- No module is marked complete based solely on source presence or compilation.

## Current limitations

The initial inventory is retained for historical context. Refer to the verification summary and individual entries below for the latest evidence.

Java and C++ Black-Scholes pricing now accept arbitrary-rank array inputs for
the four array-capable `gk_price` arguments, including NumPy-style trailing-axis
broadcasting and empty outputs. The shared grid now includes implied volatilities. Full NumPy exception semantics remain unverified.

Java and C++ now implement the backtest's close-to-close return core with a
one-row signal lag, left-joined signal dates, forward-filled missing closes,
and compounded strategy equity. Java and C++ CSV adapters now read prices and
signals, ignore the legacy auxiliary signal columns, preserve duplicate-date
many-to-many left-join rows, and write the computed return/equity table. Their
Plotly-compatible figure JSON includes both traces, subplot axes, annotations,
and long/short shading with the source transition and trailing-run opacity.
Full malformed-input/date and renderer/version default-template parity remain open.

Java and C++ now also implement `calculate_ewma_volatility` using pandas
adjusted EWMA weights, unbiased variance and missing-return weight aging. Both
ports also provide the EWMA volatility CSV workflow.

The forecast anomaly CSV workflow now retains Pandas many-to-many expansion for
duplicate dates, writes the per-asset CSV index column, and sorts combined
outer-join rows by date. Full pandas date parsing remains open.

The forecast consensus CSV runner counts non-null cells across every column
except the date index. Only numeric columns contribute to the sum. A mixed
fixture verifies that a label can raise the count to four and exclude a date
from the three-observation signal export. The optional history CSV includes
all dates as in the original sum plot.
Focused C++ tests now cover extra numeric columns, duplicate-date Cartesian
joins, per-asset index formatting, and date ordering.

The optimizer cores are not verified as Python-equivalent. Java and C++ now offer all six catalog algorithms in the simulated endpoint. Random-search Dirichlet draws and SLSQP restart initialization use NumPy PCG64 `standard_exponential`; seeded fixtures match for the random-search result. SLSQP is implemented as a finite-difference sequential-quadratic search with active bounds and damped BFGS; differential evolution uses scrambled Sobol initialization, deferred best/1/bin generations and bounded limited-memory BFGS refinement. Broader solver stopping and numerical parity remain. The matrix-based experimental API remains at `/api/experimental/portfolio-opt/optimize`. Analytic covariance methods use a symmetric pseudoinverse with a relative cutoff of 1e-15. SVI/SABR use bounded trust-region reflective fits with the limitations described below. The shared options API routes and all five local-vol method selections are present, but seeded response fixtures and edge-case parity remain. CVM fund ordering is deterministic but differs from pandas for ties; a limit cutting a tie can select different funds.

Python-generated covariance fixtures revealed that the analytical portfolio
candidates must normalize the inverse-covariance solution before projecting
onto the long-only simplex. Java and C++ now follow that order; deterministic
two-asset tests verify minimum-variance and maximum-Sharpe weights. The small
fixture and its singular extension match within 1e-12.
The public simulated API is also checked against the Python seed-7, 2-asset,
60-observation fixture (minimum-variance weight 0.5423845881 and maximum-Sharpe
weight 0.3431956358, each within 2e-6).

The two risk allocation profiles use different bounds and stopping tolerances.
The comparison below covers both profiles.

C++ AUM dates currently accept ISO dates only, and equal-date ordering is
stable; pandas accepts other date formats and may order ties differently.

The data catalog routes load the local CKAN catalog and datapackages, preview
CSV/JSON/NDJSON resources, and fetch and ingest Binance OHLCV through the
public Spot API. The C++ target uses the `curl` executable for HTTPS requests.
Broader pandas CSV/hash parity remains unverified. Catalog
roots default to `data_lake/ckan` and can be overridden with
`TRADESWIFT_CKAN_DIR`.
The Binance ingest response now formats coverage bounds as UTC timestamps,
matching the Python route; datapackage coverage extras remain date-only as in
the Python CKAN adapter. A local mock Binance response verifies both shapes.
The route also rejects non-object bodies and invalid field types with HTTP 422
before contacting Binance, matching the Pydantic request model; null limits and
integral numeric/string limits are handled explicitly.

The CVM company-statement processors now discover DFP/ITR CSV files, decode
Latin-1 semicolon input, build balance-sheet snapshots and DRE/DVA YTD/LTM
series, and write UTF-8 processed CSVs. The calculations include current-period
filtering, latest refilings, scale normalization, annual-flow selection,
zero-period removal, and D&A sign normalization. The Java and C++ processor
CLIs generate the processed datasets and print row/company/period summaries
(plus income-item LTM coverage). Exact pandas CSV float formatting and
validation against a broad real CVM sample remain.

The fund-industry daily count transform now matches the registry script's
inclusive registration date, exclusive cancellation date, date bounds, CSV
shape, and same-day output cache. Java and C++ tests cover cancellation edges
and cache behavior. The Python script's Quarto report rendering is still not
ported.

The DFP/ITR raw-data collectors now have smart/full planning, directory year
discovery with fallback, HEAD metadata, local-file adoption, selective ZIP
extraction, index-diff summaries, atomic manifest persistence, and CLI entry
points in Java and C++. Their end-to-end collector tests use a local HTTP
fixture and verify both download and unchanged-archive skip behavior. The
collector's broad live-CVM behavior and failure/retry parity have not been
verified against production endpoints.

The strategy and portfolio domain objects now have native C++ models,
signal-to-return calculations, cumulative-return calculations, and JSON
persistence shared in shape with Java. `tools/legacy/strategy_pickle_to_json.py` converts
trusted legacy Strategy pickles to that JSON schema; its Python unit test passes.
The Java and C++ runtimes do not load pickle bytes.

Latest full acceptance run (2026-12-13): Java 21 `mvn -q test` passed all 151
tests and C++ `make test` passed after correcting the legacy `/api/price`
contract. C++ exercised HTTP hardening, API contracts, allocation, daily-return
CSV, forecast consensus and anomaly workflows, signal data gatherer, and the CVM
collector/processor suite. The Python pickle converter test also passed
separately. Live Binance access and byte-for-byte pandas CSV/hash parity remain
unverified.


## Portfolio optimization slice (experimental)

- Added `cpp/portfolio_optimizer.hpp/.cpp` with 12 Python-compatible metric identifiers, long-only simplex projection, equal-weight baseline, seeded Dirichlet Monte Carlo search, and covariance-based minimum-variance / maximum-Sharpe candidates.
- Added `tests/portfolio_optimizer_test.cpp` and wired it into `make test`; corrected the test target variable in the Makefile.
- The original catalog includes SLSQP and differential evolution; neither is implemented in the experimental optimizer.
- `make test` passed including the optimizer test after defining its build target.
- `POST /api/experimental/portfolio-opt/optimize` accepts caller-supplied returns and optional metric, direction, algorithm, seed, and iteration count. The HTTP contract test covers this route.
- The public simulated endpoint now returns generated dates, asset metadata, per-algorithm equity/drawdown, top weights, ranking, and runtime for the four supported algorithms; six-algorithm parity remains outstanding.


### Portfolio optimizer metric parity update

- Java and C++ optimizer metric blocks now include the full 19-field output of Python `strategy_eval.compute_metrics`: sample size, omega, skewness, excess kurtosis, best/worst return, arithmetic mean daily return, and sample daily volatility in addition to the existing 12 fields.
- Added deterministic tests against a four-observation return vector for the added statistics.
- The 12-item metric *selection* catalog remains unchanged because it mirrors `src/portfolio_opt.py::METRICS`; the additional seven fields are returned as diagnostics, not selectable optimization objectives.
- Edge cases with zero downside produce infinite Omega in the mathematical definition; constant-return skew/kurtosis are undefined (NaN), matching SciPy semantics. JSON transport behavior for these non-finite edge cases still needs explicit parity tests.
- This historical note is superseded by the six-algorithm section below: SLSQP and differential evolution are now implemented locally, and the NumPy PCG64 exponential generator is used for Dirichlet samples. Solver parity and DE initialization/RNG parity are incomplete.

### Six optimizer algorithms available

- Java and C++ now accept the six Python catalog IDs and default simulated comparisons to all six.
- Added constrained local optimization using finite-difference gradients, BFGS Hessian updates and simplex projection, plus deferred-generation differential evolution with a local polish stage.
- Added deterministic long-only/result-shape tests and API coverage confirming the six default algorithm IDs.
- These are not SciPy numerical reproductions: the SLSQP constrained subproblem and stopping criteria differ, and the later differential evolution update below supersedes the original initialization and RNG. A Python-generated random-search objective/weight fixture now matches; broader objective/weight fixtures and convergence parity remain acceptance work.
- The NumPy 2.2.6 PCG64 exponential Ziggurat stream is ported in C++ and checked against 12 Python-generated values for seed 42. Random search and SLSQP restarts use this stream. The seed-7 simulated random-search fixture (2 assets, 60 observations, 4,000 evaluations) passes in the public route.


### Continuous integration and latest edge-case work

- Added a branch-scoped GitHub Actions workflow at `.github/workflows/ci.yml`: Java uses Temurin 21 and runs `mvn verify`; C++ installs the compiler/build tools and runs `make clean test`.
- C++ strategy evaluation now represents Omega with positive infinity when there are no negative observations, matching the Python mathematical definition and Java's in-memory metric. The public JSON evaluation layer rejects non-finite results, so the transport-level behavior remains an error rather than silently substituting a finite value.
- Both branch workflows now run on push, including offline reports and packaged Compose checks.

- The legacy valuation-credit routes are now exposed in both rewrites: `GET /api/valuation-credito/companies` and `GET /api/valuation-credito/balance-sheet`. C++ reads `TRADESWIFT_VALUATION_CREDIT_DIR` (default `data_lake/cvm/balancos_cia_aberta/processed`); Java reads `tradeswift.valuation-credit.directory` with the same default. Both compile. Response-validation details and parity against real processed CVM files still need fixture verification.

- Ported `GET /api/setores/industria-fundos/aum-por-categoria` in both rewrites. Java reads `tradeswift.funds.directory` (default `data_lake/funds`); C++ reads `TRADESWIFT_FUNDS_DIR` (same default). Compile and processed-data parity remain to be verified.

- Ported `GET /api/ibov/composition` in both rewrites. Java reads `tradeswift.ibov.directory`; C++ reads `TRADESWIFT_IBOV_DIR` (default `data_lake/b3/ibov`). The separate `/analytics` route remains outstanding.

- Route inventory audit found legacy local-vol decomposition, simulation, pricing/Greeks, and Binance API gaps; these have since been ported in both rewrites. Response and seeded numerical parity still need acceptance fixtures.

- Ported `POST /api/localvol/decompose` in both rewrites, including the time clamp and Gatheral diagnostic fields. All five method selections now build their corresponding local-vol slices; solver and numerical fixture parity remain open.

- Ported `POST /api/greeks` in both rewrites, using the implied-volatility surface to compute the same 60-spot Greek curves and unit scaling. Method-specific local-vol fits and numerical fixture parity remain open.

- Ported `GET /api/ibov/analytics` in both rewrites. The implementations join the composition/ticker map to processed BP and DRE CSVs and expose concentration, company metrics, staleness, and weighted look-through. Both compile; parity against CVM/IBOV data and edge-case fixtures remains unverified.

- Added Java and C++ IBOV ticker-map processor entry points. C++ builds with `make ibov-ticker-map`; Java compiles through Maven. Output parity against real FCA archives remains to be checked.

- Added `/api/other-data/cvm-balancos/status`, `/plan`, and `/pull` in both servers. Pull runs the existing smart CVM collector, statement processors, FCA downloader, and IBOV ticker-map processor asynchronously. Java and C++ builds pass; the collection endpoint was not invoked, and job/network integration parity remains unverified.

- Ported `POST /api/simulate` for local-vol, GBM, and decoupled SLV models in Java and C++, including sampled paths, terminal histogram, moments, and forward. Both builds pass. All five local-vol fit methods are selected; Python-generated output fixtures and RNG parity remain outstanding.

- Ported `POST /api/price` with European Monte Carlo pricing and American Longstaff–Schwartz early exercise in both rewrites. C++ server and Java Maven package builds pass; regression and price fixtures remain unverified.

- Ported public Binance EAPI status, chain, observed surface, smile pivots, delta-grid fitting, local-volatility surface/decomposition and simulation routes in Java and C++. Java Maven and C++ server builds pass. Live EAPI responses were not requested; market fixtures, raw-precision fitting, and method/numerical parity remain outstanding.


- Updated the shared simulated local-volatility endpoints to build SVI, SABR, polynomial, spline, or linear slices according to the requested method. The Java surface request accepts both the newer direct market shape and the legacy nested market shape; C++ now handles both shapes across option analytics. Maven packaging and the C++ server build pass. Numerical fixture parity remains open.

- The simulated portfolio optimization endpoint now applies the Python Pydantic
  dimension bounds (2–100 assets and 60–2,520 observations), treats a null
  direction as the metric default, and distinguishes validation failures (422)
  from optimizer value errors (400). Tests cover the lower-volatility direction,
  negative seeds, explicit-null metric rejection, unknown metrics/algorithms,
  and boundary rejection. This only aligns the request contract; optimizer
  algorithms and generated numerical results still differ from Python.

The generic Frictionless schema model (`Field`, `Resource`, `Dataset`),
dataset slug normalization, pandas dtype mapping, optional metadata
serialization, and CKAN persistence/upsert flow are represented in both
target languages. A shared Python-generated datapackage fixture checks
optional-field omission, resource schema/primary key, byte/hash/row statistics,
and timestamps. Pipe tests cover resource readback and idempotent upserts. The
pipe serializes ordered scalar rows to fixture-matched CSV and JSON/NDJSON
record arrays. JSON date/precision/Unicode edges, nested Parquet types, C++
non-UTF-8 CSV encoding, and broad pandas CSV parity remain open. The standalone
DataLake path manager is ported and tested.

After the schema, DataLake, CKAN persistence, rolling determinant, and MACD CSV
workflow additions, the complete C++ `make test` suite passed, including
Python-generated fixtures and all API contract scripts.

The deprecated rolling correlation-determinant script now has Java and C++
file adapters. They inner-join all three `date,Correlation` CSVs with pandas'
duplicate-key Cartesian expansion, apply the initial missing window, write the
renamed correlation columns and determinant, and match a pandas-generated
fixture.

The MACD CSV runner also writes the source EMA/MACD columns and the
one-observation-lagged crossover signal from the Python process workflow. Java
and C++ match a pandas-generated 15-row fixture with custom spans.

The RSI process runner now writes the `RSI_signal` and lagged crossover columns
to CSV. Both targets match a pandas fixture including the initial rolling NaNs
and signal shift.

The Bollinger CSV runner writes all rolling band variants, normalized band
distance, threshold signal and lagged signal. Both implementations match a
pandas 15-row fixture, including NaN warm-up values and threshold crossings.

The Stochastic oscillator CSV workflow now writes `%K`, `%d`, the oscillator value, and the next-day crossover signal. C++ matches a pandas-generated fixture with custom windows, warm-up NaNs, and crossover shifts.

The CCI CSV workflow now writes typical price, mean-deviation CCI, and next-day threshold-crossing signals. C++ matches a pandas fixture with custom period and threshold, including rolling warm-up and shifted signals.

The moving-average CSV workflow now adds the source 5/21 and 50/200 rolling-average columns and differences. It also preserves the Python runner’s disabled crossover logic, producing a shifted zero signal after the initial missing value. C++ matches a pandas fixture with custom windows.

The ADX CSV workflow now writes directional indicators, ADX strength, signed ADX, and next-day threshold signals. Java and C++ match a pandas fixture with partial rolling windows.

The PSAR CSV workflow writes the source SAR, trend, derived signal score, and next-day close-vs-SAR signal. Java and C++ match a Python fixture using custom acceleration parameters, including reversals.

The Ichimoku CSV workflow writes Tenkan/Kijun, forward-shifted cloud spans, backward-shifted Chikou, S1/S2/S3 components, the combined score, and next-day cloud signal. Both languages match a 68-row pandas fixture spanning the shift boundaries.

CKAN ingestion can now serialize ordered scalar rows into index-free UTF-8 CSV with pandas-compatible quoting, booleans, and nulls, and the resource statistics/upserts use the generated bytes. Java and C++ match a pandas-generated byte fixture. Other formats are covered in later entries.

The CKAN pipe also serializes ordered JSON/NDJSON record arrays from scalar rows. Both format labels match the source Python implementation (which writes records arrays for both) on a pandas-generated byte fixture; broader date, precision, and Unicode parity is still open.

The carry-ratio file workflow inner-joins CDI `data` to volatility `date`, preserves duplicate-key Cartesian order, computes `Indicator = valor / Volatility` and `signal = Indicator / 4`, and writes the reduced CSV. Java and C++ match a pandas fixture with duplicate dates.

The EWMA correlation file workflow now date-joins the two close-price CSVs, preserves duplicate-date Cartesian expansion, computes the source log-return covariance divided by adjusted EWMA volatilities, and writes `date,Correlation`. Java and C++ match a pandas fixture with duplicate dates. Malformed-input parity remains open.

CKAN resource readback now returns typed JSON records for CSV, JSON, and NDJSON labels. Scalar CSV columns infer integer, numeric, boolean, or string values with nulls; the JSON-family formats parse the records array emitted by the source pipe. This matches the shared scalar pandas fixture; broader pandas dtype inference remains open.

C++ CKAN CSV serialization now supports Latin-1 aliases as well as UTF-8, converting UTF-8 row strings to the requested bytes and rejecting characters outside the Latin-1 repertoire. Java and C++ both match a pandas Latin-1 fixture with accented values. Other Python codec aliases remain unsupported in C++.

JSON record serialization now follows pandas ASCII escaping for accented and non-BMP text. Java and C++ match a pandas-generated Unicode JSON fixture; additional rounding-boundary cases remain.

JSON record numeric serialization now rounds floating-point values to the pandas default of ten decimal places. Java and C++ match fixtures covering normal precision, a rounding tie, and a value that rounds to zero. Typed date values and edge-case floating-point parity remain open.

## Packaged application and HTTP coverage

The Docker builds compile from source and run the API and React UI as unprivileged
users. `tests/stack/run.sh` checks deep links, static assets, same-origin proxying,
read/write access to the disposable data lake, and every method/path pair from
`api/main.py` and `backend/main.py` at `b46dbdf`. The two routers expose 48 distinct
routes. The experimental optimizer makes 49. The exchange is simulated. The CVM
plan/pull checks cover validation only. An offline Chromium run exercised the
home page, evaluation, options inputs, interpolation, observed volatility, local
volatility, simulation, pricing and portfolio comparison against each image.

The shared CSV fixtures and `expected.json` check IBOV composition and analytics,
fund category AUM, company lookup and balance sheets against Python. Cases include
duplicate matches, missing statements, fallback scope and ties in two-place
rounding. The test uses the supplied fund files where available.

The standalone options contract uses eight tenors. UI interpolation with a method
and nested local-volatility surface requests use all 18. `interpolation.json`
samples six points per 3M smile and five per surface row from `src/interpolation.py`.
Absolute tolerances are 1e-12 for linear, spline and quadratic results, 1e-5 for
SVI and 1e-7 for SABR across all 18 tenors.

## Volatility calibration

Both targets use bounded trust-region reflective least squares with a one-sided
Jacobian, distance-to-bound scaling and the reference single starting point.
The small damped systems use pivoted elimination, so ill-conditioned cases may
differ from SciPy's SVD. SABR uses the median volatility when the forward lies
outside the strike range. Direct fixtures check a one-sided SABR smile, infeasible
SVI initialization and the seed 42 10Y SVI smile with two active bounds. The
previous 0.00149 surface discrepancy at 10Y is now below 1e-7 at the sampled strikes.

## Market surfaces

The library accepts ordered custom tenors and a strike count for `simulate_surface`.
Java `MarketSurface.surfacePivot` and C++ `surface_pivot` average duplicate cells,
sort strikes, keep unknown tenors in first-seen order and fill missing cells with
NaN. A seed 7 pandas fixture checks both Python maturity orders at 1e-13. Tests
include negative, zero and single strike counts. The short grid now generates
only its eight tenors. The HTTP input schema is unchanged.

## Historical CVM fund roles

The fund role commands stream the universe and sorted Latin-1 CDA files, group
positions by investor and destination and export the seven-column role table.
The fixture in `tests/fixtures/cda_roles` compares the complete CSV to the Python
result sorted by CNPJ. It covers both column naming conventions, duplicate funds,
ties, concentration rounding, nonpositive totals, chained holdings, malformed
rows and out-of-universe investors. The commands preserve the last output when
a required input column is missing. Live downloads were not used.

## Monthly fund reports

The two command-line implementations select the latest ISO reporting date per
fund and month, even on unsorted input. They stream the daily NAV file, keep the
first exact-date match and apply the mid-month class lookup. Missing CDA rows
now count as zero holdings for both feeders and diversified funds. The role and
monthly reports use the same holdings scanner. Only the role lookup requires
a destination. The five CSV files in `tests/fixtures/fund_reports/funds` are
from the Python reference, with the role file sorted by fund. Both targets
match the full fixture including expired classes, Latin-1 accents, NAV duplicates,
missing holdings, feeder deductions and fund-of-funds splits. Production memory
use still depends on the number of distinct fund/month pairs.

## CKAN Parquet tables

Both `ingest_records` and `ingestRecords` write Snappy Parquet for scalar rows,
then use the normal resource metadata, SHA-256 and dataset upsert path. The
pipe can read records back. The preview endpoint reads one local file with
a query limit and preserves column order and the manifest row count even
for empty tables. Malformed files return 500 and unsupported labels return 400.
The two `tests/stack/ckan` files were generated by pandas with PyArrow 24.0.0
and no index. In an independent check PyArrow read and verified 2,101 rows
written by each target. Exact binary identity between writers, nested columns,
mixed object columns, decimal precision and timezone metadata remain unverified.

## Forecast direction model

The default classification workflow in `model_selection_for_side.py` is mapped
to Java `ForecastSide` and C++ `forecast-side`. Both apply the next-row return shift
before filtering missing rows, preserve the two independent date filters and
reproduce NumPy RandomState permutations. The reference uses seed 7 for KFold
and no seed for the separate train/test split. Both CLIs choose 7 for the
holdout too. Models are native UBJSON per asset in place of a single pickled
wrapper. The shared fixture uses scikit-learn 1.7.2 and XGBoost 3.0.4. All 71
ten-fold signals, all 15 fold scores, holdout indices and 24 predictions match
exactly. Python reloaded both implementations' models for all three asset names
using the same synthetic inputs. This validates file interoperability only.
Grid search, regression diagnostics and learning scripts are covered in the later XGBoost entries.

## Forecast anomaly reports

Both implementations accept the original `predicted` score and the classifier's
`signal` fallback. They group tied scores, drop intermediate ROC thresholds as
in scikit-learn and integrate the curve using the trapezoidal rule. Tests cover
ties and undefined AUC for one class. Both generated the same combined CSV
and three figures from the synthetic 71-row forecasts, with AUC matching
scikit-learn at 0.5057471264367815. Reports use the original same-day join.
The local HTML renderer embeds Plotly and one or more figures. Offline Chromium
checks covered three charts at 375 and 1200 pixels wide.

## CKAN preview compatibility

Both preview endpoints accept the records array written by Python
`DataPipe.ingest` under the `ndjson` label and continue to accept one object
per line. Limit and manifest row count are tested independently. CSV record
readers and previews also honor declared Latin-1 encoding, an extension to
the reference reader's default UTF-8 handling. The byte-level fixture and
decoded strings cover `ação` and `São Paulo`.

## Technical indicator batch and charts

Java `IndicatorSignals` and C++ `indicator-signals` call all nine default CSV
workflows on the same price history. The frontend maps the nine Python plot
functions to `indicatorChart`, plotting the last 84 rows with candlesticks,
indicator panels, threshold guides and the original PDF filenames. It also
accepts daily OHLC, rolling determinant, EWMA correlation and forecast sum
CSVs. The EWMA chart shows the mean and a second panel for adjacent changes,
including duplicate dates. Use the unfiltered consensus history for the
forecast sum chart. The renderer uses a single
Ichimoku fill between spans, Portuguese labels and a responsive layout.
Pixel identity with the Python exports is outside the checks.

The shared fixture uses 340 weekday OHLC rows from NumPy RandomState(175),
rounded to six decimals. Expected signals come from the Python calculation
and signal functions at b46dbdf with pandas 2.3.3, shifted once as in each
file wrapper. CI checks all 3,060 signals, chart dates and panel data. An
independent comparison of all numeric CSV columns passed at absolute and
relative tolerances of 1e-10. Chromium generated nine one-page PDFs per port
on the 68-row Ichimoku price fixture.

## Python API profiles and image tests

The React defaults and surface requests set `profile=backend` to select the
18 maturities in `backend/main.py`. Plain requests retain the eight maturities
from `api/routers/options.py`. The stack test compares the complete seeded
162-point surface to Python b46dbdf, plus all price fields and 60-point
Greek curves for a European call and an American put with polynomial fitting,
a six-month expiry, strike 5.4 and 1,000 paths. Absolute tolerances are 1e-12
for the surface, 1e-10 for pricing and 1e-11 for Greeks. Both Docker builds
passed the 49-route test through Nginx. Exchange responses are fixtures.

## Differential evolution

The solver uses a PCG64 integer seed and RandomState for scrambled 30-bit
Sobol sampling, population shuffles, mutation dithering, forced binomial
crossover and out-of-bounds replacement. It doubles population size up to
the first power of two covering 15 members per asset. The stored direction
numbers support 500 dimensions, including all 100 assets permitted in the
simulated optimization API. The final stage optimizes bounded logits with
limited-memory BFGS and a projected backtracking search. Its line search
can differ from SciPy's L-BFGS-B.

The shared fixture comes from Python b46dbdf with SciPy 1.15.3. Each case
starts with RandomState(43).normal(.0005, .01, (60, assets)), a fresh
Objective and default_rng(seed) passed to _opt_differential_evolution.
Both targets match six complete evaluation counts, all improvement indices,
history values within 1e-9 and weights within 1e-6. These tests cover annual
volatility, hit ratio, Sharpe ratio and total return across two to six assets.

## Singular covariance

Minimum variance and tangency portfolios now use a Jacobi eigendecomposition
of the sample covariance. Both ports apply the pseudoinverse to the vector
of ones or the mean returns, then normalize and project as in Python.
The Python fixture includes a duplicate asset and a constant zero-return
asset. Both its weights and the full-rank baseline match within 1e-12.

## Constrained optimizer comparisons

The six SLSQP restarts share a simplex subproblem solver with Markowitz
and risk allocation. It maintains active bounds, uses damped BFGS updates
and searches along a feasible step. The fund helper uses a 1e-6 tolerance
and the strategy helper uses a 1e-6 weight floor and 1e-14 tolerance.
Both match the reference cases to 1e-7, including unequal risk targets.

The 16 tests in tests/fixtures/slsqp.json use the same seeded returns
generator as the differential evolution cases and Python _opt_slsqp from
b46dbdf with SciPy 1.15.3. Both ports match evaluation counts exactly,
best scores at each evaluation within 1e-5, final scores within 1e-9 and
weights within 1e-5. Floating-point differences can change which evaluations
are recorded as strict improvements. Additional ill-conditioned and
nonsmooth problems may follow different convergence paths.

## Indicator strategy persistence

The batch CLI now calls build_all or buildAll and uses the single-strategy
builder for every entry in strategies/anon. In addition to the signal CSVs
it writes nine portable JSON Strategy objects in objetos_portfolio. Each
embeds the signal table, portfolio metadata and daily position returns. The
ma_slow CSV maps to the Python ma_cross strategy. Both CLIs matched 3,060
Python returns within 1e-12 using lib.compute_returns_from_signal on the
340-row indicator fixture. Dates in the daily fixture use ISO midnight.
The existing converter handles previously saved trusted pickle files.

## Strategy allocation demo

The allocation simulator wraps the existing GBM, OU and Merton simulations
in Strategy and Portfolio records with model metadata and seed parameters.
The allocation CLI output matches the complete Python module report for
seed 7 and 756 business days, including four-decimal weights, sums, minima,
annualized return, volatility and Sharpe ratio. The fixture is the stdout
of python -m quant.signals.laboratorio_allocation.allocation at b46dbdf.

## XGBoost time series example

learning_xgboost.py now has calendar feature extraction, the seeded 100-day
series, a chronological 80/20 split and five expanding-window folds in
both ports. The shared fixture was generated by the Python script through
the final predict call with XGBoost 3.0.4. Tests compare all 100 input
values, dates, all 20 predictions, five fold errors and holdout RMSE.
The report can be rendered offline through frontend/render-report.mjs.

## C++ floating-point reproducibility

The 288-row Black-Scholes grid checks Python prices, Greeks and implied
volatility. On GCC 15.2 with FMA enabled, a deep in-the-money put differed
by 1.42e-7 in implied volatility. The default Makefile now disables floating
point contraction so the discounted products round separately as in NumPy.
The same fixture passes with FMA available and the original tolerances.

## Forecast model selection

Both branches implement the optional regression and grid searches from
`model_selection_for_side.py`. The default classifier keeps its existing CSV
and native model output. The Python reference uses an unseeded holdout, so
fixtures use seed 7 for that split and for the original shuffled folds.

Tests check all 71 regression signals, 24 holdout predictions and the fitted
line within 1e-7, and scaled MSE within 1e-6. The 16-candidate fixture uses
scikit-learn GridSearchCV. The full fixture uses Python XGBoost 3.0.4 and
StratifiedKFold, reusing boosting prefixes for the ten tree counts. SHA-256
covers all 8,000 mean classification losses in ParameterGrid order, encoded
as comma-separated counts in units of 1/450 for these five folds. The winner
has rate 0.03, column sample 0.3, depth 5 and 450 trees. Holdout RMSE
selects round 123. Ten-fold depth scores match within 1e-7.

The Python optional path calls a retired fit signature and concatenates an
empty error list. The ports use the selected tree prefix and return usable
diagnostics. They do not infer a percentage error for zero-valued targets.

## Correlation and anomaly reports

The three-asset workflow from `signals_others/correlation.py` uses pairwise
inner joins for log-return signals and an outer join for matrix returns.
It preserves pandas 2.3.3 forward filling before masking absent closes.
Repeated dates update the EWMA in order, with the last matrix retained per
date. Both ports pass the same Python fixture for all 267 exported rows
within 1e-11, including the first four distance rows skipped in Python
and the 21-observation warmup. The chart renderer also reads raw signal
and equity curve CSVs. It exports HTML and PDF in place of the interactive
Python windows and fixed PNG paths.

## All-benchmark AUM analysis

The AUM report covers the comprehensive fund filter, daily totals, summary
statistics, currency formatting and day counts in `index_of_hedge_funds.py`.
It reuses the registry rules without the DI restriction. Filtered exports
retain the three fields needed for analysis and can be passed back explicitly.
Tests cover liquidation day, missing amounts, duplicate dates, leading zeros,
replay and protection against overwriting the input with the filtered file.

Against `etl/get_or_generate_data/hedge_fund_industry/cdi_quant_feeder_funds.csv`
from the Python reference, both ports matched 33,274 observations aggregated
into 587 days and 62 fund summaries. Maximum absolute differences were under
R$0.00001 for totals and R$0.000003 for per-fund statistics. This historical
file was already selected. Registry filtering uses a separate synthetic fixture.

## Fund risk functions

`FundRisk` and `fund_risk.cpp` implement both copies of `_utils.py` for
`ewma_covariance`, `ewma_risk_measure` and `compute_daily_ewma_cov_matrices`.
The shared pandas fixture checks all six modes and every element of the
daily matrices at 1e-14 absolute tolerance. Daily matrices start with the
first outer product and use deviations from the expanding mean thereafter.
The raw variance and covariance modes use uncentered returns. The ports
retain the original spelling of annualization options. The Python branch
for a supplied starting vector raises BrokenPipeError and has no calculation.

## Fund comparisons and tables

Both copies of the fund utilities now have native statistics for the ASQ
summary and single-index comparison. Inputs are explicit series with unique
dates. Both share the existing CDI excess-return and information ratio code.
The renderer supplies both tables and the performance chart, plus the
last-active-fund table and named NAV curves. Non-finite metrics become null.

Tests compare against pandas at 1e-10 absolute tolerance and reject missing
CDI dates. A separate replay used 587 ASQ and 586 feeder and master rows per
index from the Python repository. CDI changes came from the supplied CDI
index with a zero initial change. The IBOV loss filter used a seeded synthetic
series. Maximum metric error was below 5e-13. Historical IBOV coverage is
unverified. The report uses supplied inputs in place of Python module globals.

## Legacy fund CSV utilities

`FundCsv` and `fund-csv` implement the dated listing in `get_csv_data.py`,
streaming `load_filtered_data` and the same-day cache check from both copies
of `_utils.py`. The caller selects the output path and URL explicitly.
Local HTTP tests check listing order, empty listings, 404s and quoted fields.
Filter tests cover leading zeros, repeated IDs, cache refresh and preservation
of the last successful output after malformed data. Live CVM listings can
change format and were not contacted by these tests.

Calendar validation now rejects impossible dated CSV links before any download.
The shared HTTP test includes a February 31 entry.

The optional search checks training alignment, target variability and constant columns using the typed equivalent of assert_train_test_data. A shared negative test uses distinct positive returns whose sign labels are all identical.

## XGBoost book exercises

The learning classifier covers the four stand-alone scripts for holdout
accuracy, binary ten-fold accuracy, Iris label encoding and the second tree.
The missing Pima CSV is represented by a deterministic eight-column synthetic
fixture. Iris uses scikit-learn 1.7.2 load_iris (Fisher 1936, measurements by
Edgar Anderson), exported with species names. Input is supplied locally.
All predictions, binary folds and tree splits, leaves and missing-value
directions match Python XGBoost 3.0.4. These checks do not cover the absent
original Pima file or a live UCI download.
