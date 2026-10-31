"""Estratégias simuladas (src/strategy_eval.py) e conformidade com o contrato."""
import pandas as pd

from src import strategy_eval
from src.strategy_object import StrategyObject


def test_default_n_e_15_anos():
    assert strategy_eval.DEFAULT_N == 15 * strategy_eval.TRADING_DAYS


def test_dates_ancoradas_no_fim_e_dias_uteis():
    d = strategy_eval._dates(strategy_eval.DEFAULT_N)
    assert len(d) == strategy_eval.DEFAULT_N
    assert d[-1] <= pd.Timestamp("2025-12-31")
    assert d.is_monotonic_increasing and d.is_unique
    assert (d.dayofweek < 5).all()


def test_simulacao_default_respeita_contrato():
    strats = strategy_eval.simulate_strategies(seed=0)
    assert [s["id"] for s in strats] == ["gbm", "ou", "jump"]
    for s in strats:
        StrategyObject.model_validate(s)  # levanta se sair do contrato
        assert len(s["returns"]) == strategy_eval.DEFAULT_N
        assert s["returns"][-1]["date"] <= "2025-12-31"


def test_simulacao_reprodutivel_com_seed():
    a = strategy_eval.simulate_strategies(seed=42, n=100)
    b = strategy_eval.simulate_strategies(seed=42, n=100)
    assert a == b


def test_simulacao_parametros_propagados():
    strats = {s["id"]: s for s in strategy_eval.simulate_strategies(seed=1, n=60, mu=0.05, sigma=0.3)}
    assert strats["gbm"]["params"] == {"mu": 0.05, "sigma": 0.3}
    assert strats["jump"]["params"]["sigma"] == 0.3
    assert all(isinstance(v, float) for s in strats.values() for v in s["params"].values())


def test_evaluate_strategy_sobre_objeto_simulado():
    s = strategy_eval.simulate_strategies(seed=3, n=600)[0]
    res = strategy_eval.evaluate_strategy(s["returns"])
    assert len(res["dates"]) == len(res["equity"]) == 600
    assert res["by_period"][-1]["period"] == "Total"
    assert res["metrics"] is not None
