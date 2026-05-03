# %%
"""Gerador de candles OHLCV mockados para alimentar os indicadores tecnicos.

Cria a arvore `data_lake/data_extracted/data_base/equity_b3/` na raiz do
repositorio e escreve `prices_{ASSET}.csv` com colunas `date, O, H, L, C, V`,
no mesmo formato esperado pelos scripts em
`strategies/indicators/technicals/`.
"""

import os
import numpy as np
import pandas as pd


def generate_ohlcv(
    asset: str,
    n_days: int = 500,
    start_price: float = 20.0,
    seed: int = 42,
    annual_vol: float = 0.30,
    drift: float = 0.05,
    end_date: pd.Timestamp | None = None,
) -> pd.DataFrame:
    """Gera um DataFrame OHLCV usando Geometric Brownian Motion para o close.

    O open de cada barra e derivado do close anterior com um pequeno gap
    aleatorio. High e Low sao expansoes lognormais em torno de
    max(O, C) e min(O, C). Volume e amostrado de uma lognormal.
    """
    rng = np.random.default_rng(seed)

    if end_date is None:
        end_date = pd.Timestamp.today().normalize()
    dates = pd.bdate_range(end=end_date, periods=n_days)

    dt = 1.0 / 252.0
    sigma = annual_vol
    mu = drift

    shocks = rng.normal(loc=0.0, scale=1.0, size=n_days)
    log_returns = (mu - 0.5 * sigma**2) * dt + sigma * np.sqrt(dt) * shocks

    close = start_price * np.exp(np.cumsum(log_returns))

    open_gap = rng.normal(loc=0.0, scale=0.002, size=n_days)
    open_ = np.empty(n_days)
    open_[0] = start_price * (1.0 + open_gap[0])
    open_[1:] = close[:-1] * (1.0 + open_gap[1:])

    high_extra = rng.lognormal(mean=-6.0, sigma=0.5, size=n_days)
    low_extra = rng.lognormal(mean=-6.0, sigma=0.5, size=n_days)
    high = np.maximum(open_, close) * (1.0 + high_extra)
    low = np.minimum(open_, close) * (1.0 - low_extra)

    volume = rng.lognormal(mean=np.log(1_000_000), sigma=0.4, size=n_days).astype(int)

    df = pd.DataFrame(
        {
            "date": dates,
            "O": np.round(open_, 4),
            "H": np.round(high, 4),
            "L": np.round(low, 4),
            "C": np.round(close, 4),
            "V": volume,
        }
    )

    df.attrs["asset"] = asset
    return df


def save_mock(asset: str, output_root: str, **kwargs) -> str:
    """Gera e salva o CSV mockado, retornando o caminho final.

    `output_root` deve apontar para a pasta `data_lake`. O CSV final fica em
    `{output_root}/data_extracted/data_base/equity_b3/prices_{asset}.csv`.
    """
    target_dir = os.path.join(
        output_root, "data_extracted", "data_base", "equity_b3"
    )
    os.makedirs(target_dir, exist_ok=True)

    df = generate_ohlcv(asset, **kwargs)
    target_path = os.path.join(target_dir, f"prices_{asset}.csv")
    df.to_csv(target_path, index=False)
    return target_path


# %%
if __name__ == "__main__":
    asset = "VBBR3"

    output_root = os.path.join(
        os.path.dirname(os.path.abspath(__file__)),
        "..",
        "..",
        "data_lake",
    )

    final_path = save_mock(asset, output_root)
    print(f"Mock OHLCV salvo em: {os.path.abspath(final_path)}")
