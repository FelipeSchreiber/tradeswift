# TradeSwift C++ rewrite

> **Partial rewrite — initial batch only.** This C++ service currently implements
> `GET /api/health` and `GET /api/defaults`. The original options analytics,
> most market-data calculations, routers, and other application features have
> not been ported. Scalar Black-Scholes pricing and Greeks are implemented as
> numerical primitives but are not exposed through the API. This does not yet
> replace the original application or integrate its frontend.

The original TradeSwift project is a study/prototyping environment for pricing
USDBRL FX options from a **simulated** volatility surface. The data is
illustrative, not live market data. The C++ service in this repository has no
Python runtime or Python application dependency.

## Implemented endpoints

| Method | Path | Response |
|---|---|---|
| `GET` | `/api/health` | `{"status":"ok"}` |
| `GET` | `/api/defaults` | Original default market parameters and tenor list |

Other paths are intentionally not implemented in this batch.

The service matches the original CORS behavior for the two configured
development origins (`http://localhost:5173` and `http://127.0.0.1:5173`),
including preflight responses. GET requests to an implemented path with a
trailing slash receive a 307 redirect to the slashless path, preserving the
query string.

To keep resource use bounded, the HTTP server uses four workers and a queue of
up to 32 pending connections; excess connections receive HTTP 503. Request
headers are limited to 16 KiB (a complete oversized header block receives HTTP
400), and an incomplete header block has a two-second total deadline (HTTP
408). The original Python server has no equivalent request-read deadline, so
HTTP 408 is an intentional hardening behavior rather than strict response
parity.

## Build and run locally

Requirements: a C++17 compiler, GNU Make, Bash, and `curl` for tests.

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

## Run with Docker

```sh
docker build -t tradeswift-cpp .
docker run --rm -p 8001:8001 tradeswift-cpp
```

In another terminal:

```sh
curl http://127.0.0.1:8001/api/health
curl http://127.0.0.1:8001/api/defaults
```

## Rewrite status

This batch covers health and defaults from the original entry points and scalar
pricing primitives. Remaining application functionality, frontend integration,
and full differential verification are future work.
