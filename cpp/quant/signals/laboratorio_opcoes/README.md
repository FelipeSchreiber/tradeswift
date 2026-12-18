# Laboratório de Opções

Projetos e experimentos com **opções**: estratégias, sinais e estudos que
consomem os modelos de precificação e superfície de volatilidade.

## Modelos-base (reuso)
Os modelos vivem em `quant/models/options/` (infra compartilhada, usada também
pela API em `api/routers/options.py`) e são importados aqui:

| Módulo | Conteúdo |
|--------|----------|
| `black_scholes.py` | Black-Scholes / Garman-Kohlhagen, `forward`, `gk_price` |
| `svi.py` | Parametrização SVI da smile |
| `sabr.py` | Modelo SABR |
| `local_vol.py` | Superfície de volatilidade local (`LocalVolSurface`) |
| `market_data.py` | `MarketParams`, `TENORS`, `simulate_surface` |

```python
from quant.models.options.black_scholes import gk_price
from quant.models.options import sabr, svi
from quant.models.options.local_vol import LocalVolSurface
```

## Como adicionar um novo projeto
Crie uma subpasta aqui (ex.: `vol_arbitrage/`, `gamma_scalping/`) com seu
próprio `__init__.py`, importando os modelos-base acima. Mantenha aqui apenas a
**lógica de estratégia/sinal**; a precificação fica em `quant/models/options/`.
