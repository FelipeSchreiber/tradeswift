# Market-data integrations

Use [the BQuant workflow](README-bquant.md) to export historical bars within your
entitled Bloomberg Python session. It produces a local CSV for the native
indicator pipeline. That workflow is separate from the HTTP connector below.

## OpenBB Docker → TradeSwift

Enable only the origins you operate or trust:

| Source | TradeSwift configuration | Default service port |
|---|---|---|
| OpenBB Platform API | `TRADESWIFT_OPENBB_URL` | 6900 |
| OpenBB Brazilian companion, including Broadcast | `TRADESWIFT_OPENBB_BRAZIL_URL` | 6901 |

Use origins without a path, query, fragment, or username/password. Optional
`TRADESWIFT_OPENBB_TOKEN` and `TRADESWIFT_OPENBB_BRAZIL_TOKEN` are bearer tokens
for your HTTPS gateways, not Bloomberg or Broadcast credentials. Never commit these
values or add them to a URL. Without an origin, the associated path is
disabled. Existing simulated data and analysis defaults are unchanged.

When services run directly on one host, their origins can use loopback. In
Docker, loopback inside the TradeSwift container is **not** the host or another
container. Put the services on a private shared Docker network and use their
service names (for example `http://openbb-platform:6900` and
`http://openbb-brazil-api:6901`). Keep published ports restricted; authenticate
and authorize users at the gateway before enabling a licensed data source.
Configure the Broadcast account only in the Brazilian companion, not in
TradeSwift. A connection doesn't grant data use or redistribution rights.

With a working upstream and a running TradeSwift API, issue one of these
read-only requests:

```bash
curl --fail-with-body --get 'http://127.0.0.1:8001/api/market-data/openbb/equity/history' \
  --data-urlencode 'symbol=PETR4.SA' --data-urlencode 'provider=yfinance' \
  --data-urlencode 'start_date=2026-01-01' --data-urlencode 'end_date=2026-01-31'

curl --fail-with-body --get 'http://127.0.0.1:8001/api/market-data/openbb/equity/history' \
  --data-urlencode 'symbol=PETR4' --data-urlencode 'provider=broadcast' \
  --data-urlencode 'start_date=2026-01-01' --data-urlencode 'end_date=2026-01-31'
```

These examples use daily history and illustrate provider-specific ticker
syntax. Use a provider installed in the pinned image and a symbol your account
can access. TradeSwift does not silently substitute another provider or turn
missing prices into zeroes. Check the installed OpenBB API at `/docs`
if the provider or symbols differ. References: [OpenBB Docker](https://github.com/FelipeSchreiber/openbb-docker)
and [OpenBB equity history](https://docs.openbb.co/odp/python/reference/equity/price/historical/).
