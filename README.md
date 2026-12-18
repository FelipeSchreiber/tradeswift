# TradeSwift

Three implementations of TradeSwift live side by side on `main`. Each directory contains the corresponding source, frontend, tests, configuration, and documentation from its own snapshot. Run commands from that implementation's directory unless otherwise noted.

| Implementation | Start here | Source snapshot |
| --- | --- | --- |
| [Python](python/README.md) | Research/reference implementation and FastAPI apps | `f53e8cf` |
| [C++](cpp/README.md) | Native API; `cpp/cpp/` is its existing source directory | `2c083fb` |
| [Java](java/README.md) | Java 21 / Quarkus API | `736421b` |

Snapshot consolidation is not a claim of full feature or numerical parity. See [C++ porting status](cpp/PORTING_STATUS.md) and [Java porting status](java/PORTING_STATUS.md). The existing rewrite branches remain intact.

## Run Python

From the repository root, open two terminals:

```sh
cd python
python -m venv .venv
. .venv/bin/activate
python -m pip install -r requirements.txt
python -m uvicorn backend.main:app --host 127.0.0.1 --port 8001
```

```sh
cd python/frontend
npm ci
npm run dev
```

Open http://localhost:5173. The UI uses `backend.main:app`; `api.main:app` remains available as a separate API entry point. The standalone dashboard project is in [python/dashboards/](python/dashboards/).

## Run C++ or Java with Docker

From the repository root, choose one:

```sh
docker compose -p tradeswift-cpp -f cpp/compose.yaml up -d --build --wait
# or
docker compose -p tradeswift-java -f java/compose.yaml up -d --build --wait
```

Both default to the same host ports (web 5173, API 8001); run one at a time or assign different `WEB_PORT` and `API_PORT` values. The explicit project names keep their data volumes separate. They do not automatically adopt a previous `tradeswift_data_lake` volume. Do not use `down --volumes` unless you intend to erase that stack's lake.

## Tests and data

- Python: `cd python && python -m pytest -q`.
- C++: `cd cpp && make -j2 test`.
- Java: `cd java && mvn --batch-mode --no-transfer-progress verify`.
- GitHub Actions runs all three on pushes and pull requests to `main`. The C++ and Java workflows also exercise their packaged UI/API stacks.
- [BQuant setup](cpp/integrations/README-bquant.md) and [OpenBB setup](cpp/integrations/market-data-setup.md) are present in the native implementations. The BQuant workflow uses a licensed, separate Python notebook export and CSV import, not a live feed. Keep licensed exports and local data out of Git.
