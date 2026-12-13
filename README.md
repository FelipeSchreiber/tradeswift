# TradeSwift — Java rewrite (initial batch)

This is a **partial** Java 21 / Quarkus rewrite. `GET /api/health`,
`GET /api/defaults`, `POST /api/surface`, `POST /api/observed-vol`, and
`GET /api/evaluation/schema`, `GET /api/evaluation/strategies`, and
`POST /api/evaluation/evaluate`, `GET /api/portfolio-opt/catalog`, and
`GET /api/portfolio-opt/assets`, `GET /api/evaluation/cvm-funds` and
`GET /api/evaluation/cvm-fund`, and `GET /api/hedge-funds/aum-time-series` are implemented. Portfolio optimization itself
is not implemented.
The hedge-fund top, selected, all, and industry performance endpoints are also
available.
The experimental matrix-based optimizer is available separately at
`POST /api/experimental/portfolio-opt/optimize`; its contract and algorithms
do not match the Python portfolio optimization API. It supports equal-weight,
minimum-variance, maximum-Sharpe, and random search; generated assets, the full
six-algorithm suite, equity/drawdown outputs, rankings, and runtime metadata
remain outstanding.
Scalar Black-Scholes, SVI,
SABR, local-volatility and seeded
simulation primitives are not exposed through the API. The PCG64 normal sampler
is used for synthetic market surfaces and seeded simulation primitives;
linear, natural-cubic-spline, and quadratic smile interpolation primitives are
available internally, but SVI/SABR calibration remains unimplemented. Other API routes, calculations,
and integrations are not implemented; the
existing frontend cannot yet work as a complete application. The original
implementation remains on `main`.
No Python runtime is required for this Java service.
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

Build the application first with `mvn package`, then:

```sh
docker build -t tradeswift-java .
docker run --rm -p 8001:8001 tradeswift-java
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
