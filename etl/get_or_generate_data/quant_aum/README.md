# Quant AUM Total

Pipeline que soma o AUM diario (`VL_PATRIM_LIQ`) de todos os fundos sinalizados como
quantitativos em `raw_data/fundos/funds_csv.csv` e gera os artefatos consumidos pelo
dashboard React `tradeswift/dashboards/`.

## Entradas

- `tradeswift/raw_data/fundos/funds_csv.csv` - registro dos fundos com a coluna
  `flag_fundo_quant_42000` marcando quem e quant.
- `tradeswift/etl/get_or_generate_data/cvm_funds_data/extracted_files/combined_data.csv`
  - serie diaria de NAV/AUM da CVM (`DT_COMPTC`, `CNPJ_FUNDO`, `VL_PATRIM_LIQ`).

Se o `combined_data.csv` ainda nao existir, gere ele rodando primeiro
`tradeswift/etl/get_or_generate_data/cvm_funds_data/cvm_funds_data.py`.

## Saidas

- `tradeswift/output_data/signal_data/quant_aum_total.csv`
- `tradeswift/dashboards/public/data/quant_aum_total.json` - consumido pela pagina
  `/quant-aum` em [`dashboards/src/pages/QuantAum.tsx`](../../../dashboards/src/pages/QuantAum.tsx).

Formato do JSON:

```json
[
  { "date": "2010-01-04", "total_aum": 12345678.9 },
  { "date": "2010-01-05", "total_aum": 12400000.0 }
]
```

## Como rodar

A partir da raiz `tradeswift/`:

```powershell
python etl/get_or_generate_data/quant_aum/quant_aum.py
```

O script le `combined_data.csv` em chunks de 50k linhas, entao roda em poucos minutos
mesmo com o arquivo de ~10 GB. Reexecute toda vez que `combined_data.csv` ou
`funds_csv.csv` for atualizado.

## Atualizando os dados ate hoje

Para puxar as ultimas informacoes diarias da CVM e regerar o JSON:

```powershell
python etl/get_or_generate_data/cvm_funds_data/cvm_funds_data.py
python etl/get_or_generate_data/quant_aum/quant_aum.py
```

O primeiro comando le o ultimo `DT_COMPTC` ja em `combined_data.csv` e baixa apenas
os meses faltantes (incremental, alguns minutos). Os CSVs mensais novos sao
normalizados (a CVM renomeou `TP_FUNDO`/`CNPJ_FUNDO` para `*_CLASSE` em 2024) e
appendados alinhados ao schema existente.

### Flags uteis do `cvm_funds_data.py`

- `--full`: ignora o `combined_data.csv` existente e refaz o download desde 2000
  (yearly historico + mensal). Use se quiser reconstruir do zero. Demora horas.
- `--truncate-after YYYY-MM-DD`: dropa do `combined_data.csv` toda linha com
  `DT_COMPTC` posterior a essa data e sai. Util para reverter um append ruim
  antes de re-rodar incremental.
