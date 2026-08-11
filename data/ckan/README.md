# Camada CKAN — padronização e ingestão de dados históricos

Padroniza como dados históricos entram no `data_lake/`, seguindo a arquitetura
**CKAN** (Organization → Dataset → Resource) e o padrão de metadados
**Frictionless Data Package** (`datapackage.json`), que o CKAN consome
nativamente.

## Layout no data lake

```
data_lake/ckan/
├── catalog.json                      # índice global de todos os datasets
└── <owner_org>/                      # organização publicadora (ex.: binance)
    └── <dataset_name>/
        ├── datapackage.json          # metadados do dataset + schema dos recursos
        └── <resource_name>.csv       # dados físicos (1 recurso = 1 arquivo)
```

## Componentes

| Arquivo | Papel |
|---|---|
| `schema.py` | Modelo de metadados: `Dataset`, `Resource`, `Field` + serialização `datapackage.json`. `slugify`, `fields_from_dataframe` (infere schema a partir de dtypes). |
| `pipe.py` | `CKANPipe`: `ingest()` materializa um DataFrame como recurso (CSV/parquet/json), calcula `bytes`/`hash`/`rowcount`, grava o `datapackage.json` e faz upsert no `catalog.json`. `read_resource()` recarrega como DataFrame. |

A ingestão é **idempotente por recurso**: reingerir reescreve o arquivo e
atualiza o descritor, sem duplicar entradas.

## Uso genérico (qualquer fonte)

```python
import pandas as pd
from data.ckan import CKANPipe, Dataset, Resource, fields_from_dataframe

df = ...  # seu DataFrame histórico

pipe = CKANPipe()
ds = Dataset(name="minha-serie", title="Minha Série", owner_org="minha-org",
             keywords=["macro"])
res = Resource(name="serie", path="serie.csv",
               fields=fields_from_dataframe(df), primary_key=["data"])
pipe.ingest(df, ds, res)

# de volta:
back = pipe.read_resource("minha-org", "minha-serie", "serie")
```

## Binance (já adaptado)

Coletor: `data/collectors/market/binance.py` → `fetch_klines()` (OHLCV Spot,
paginado, sem dependências externas).
Adaptador CKAN: `data/collectors/market/binance_ckan.py` →
`ingest_binance_history()`.

Script executável:

```bash
# 1000 candles diários mais recentes de BTCUSDT
python etl/get_or_generate_data/get_data/binance/ingest_binance_history.py

# intervalo e par específicos
python etl/get_or_generate_data/get_data/binance/ingest_binance_history.py \
    --symbol ETHUSDT --interval 1h --start 2024-01-01 --end 2024-06-01
```

Gera o dataset `binance/binance-<symbol>-<interval>` com schema tabular
completo, licença, fonte e `extras` (símbolo, intervalo, cobertura).
