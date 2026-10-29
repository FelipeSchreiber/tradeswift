"""Contrato do objeto-estratégia (src/strategy_object.py)."""
import datetime as dt
import math

import pandas as pd
import pytest
from pydantic import ValidationError

from src.strategy_object import StrategyObject, json_schema, make_strategy, to_table


def _payload(**over):
    base = {
        "id": "x",
        "name": "X",
        "model": "Teste",
        "description": "",
        "params": {"mu": 0.1},
        "returns": [
            {"date": "2025-01-02", "return": 0.01},
            {"date": "2025-01-03", "return": -0.02},
        ],
    }
    base.update(over)
    return base


def test_objeto_valido_e_roundtrip_json():
    obj = StrategyObject.model_validate(_payload())
    d = obj.to_dict()
    assert d["returns"][0] == {"date": "2025-01-02", "return": 0.01}
    assert "ret" not in d["returns"][0]
    assert StrategyObject.model_validate(d) == obj


def test_description_e_params_tem_default():
    p = _payload()
    del p["description"], p["params"]
    obj = StrategyObject.model_validate(p)
    assert obj.description == "" and obj.params == {}


@pytest.mark.parametrize("ret", [-1.0, -1.5, math.inf, -math.inf, math.nan])
def test_retorno_fora_do_contrato_rejeitado(ret):
    p = _payload(returns=[{"date": "2025-01-02", "return": 0.0},
                          {"date": "2025-01-03", "return": ret}])
    with pytest.raises(ValidationError):
        StrategyObject.model_validate(p)


def test_retorno_proximo_de_menos_100_aceito():
    p = _payload(returns=[{"date": "2025-01-02", "return": 0.0},
                          {"date": "2025-01-03", "return": -0.9999}])
    StrategyObject.model_validate(p)


def test_minimo_dois_pontos():
    with pytest.raises(ValidationError):
        StrategyObject.model_validate(_payload(returns=[{"date": "2025-01-02", "return": 0.0}]))


@pytest.mark.parametrize("dates", [
    ["2025-01-03", "2025-01-02"],  # decrescente
    ["2025-01-02", "2025-01-02"],  # duplicada
])
def test_datas_estritamente_crescentes(dates):
    p = _payload(returns=[{"date": d, "return": 0.0} for d in dates])
    with pytest.raises(ValidationError, match="estritamente crescentes"):
        StrategyObject.model_validate(p)


def test_data_invalida_rejeitada():
    p = _payload(returns=[{"date": "2025-13-01", "return": 0.0},
                          {"date": "2025-12-02", "return": 0.0}])
    with pytest.raises(ValidationError):
        StrategyObject.model_validate(p)


def test_campos_extras_rejeitados():
    with pytest.raises(ValidationError):
        StrategyObject.model_validate(_payload(extra="x"))
    p = _payload()
    p["returns"][0]["foo"] = 1
    with pytest.raises(ValidationError):
        StrategyObject.model_validate(p)


def test_params_nao_numericos_rejeitados():
    with pytest.raises(ValidationError):
        StrategyObject.model_validate(_payload(params={"mu": "alto"}))


def test_make_strategy_aceita_timestamps_datas_e_strings():
    for dates in (
        pd.bdate_range("2025-01-02", periods=3),
        [dt.date(2025, 1, 2), dt.date(2025, 1, 3), dt.date(2025, 1, 6)],
        ["2025-01-02", "2025-01-03", "2025-01-06"],
    ):
        obj = make_strategy("s", "S", "M", "", {"k": 1}, dates, [0.01, 0.0, -0.01])
        assert [p.date for p in obj.returns] == [
            dt.date(2025, 1, 2), dt.date(2025, 1, 3), dt.date(2025, 1, 6)
        ]
        assert obj.params == {"k": 1.0}
        assert isinstance(obj.params["k"], float)


def test_make_strategy_converte_numpy():
    import numpy as np
    obj = make_strategy("s", "S", "M", "", {"k": np.float64(2)},
                        pd.bdate_range("2025-01-02", periods=2), np.array([0.01, 0.02]))
    assert type(obj.returns[0].ret) is float
    assert obj.to_dict()["params"] == {"k": 2.0}


def test_to_table():
    obj = StrategyObject.model_validate(_payload())
    assert to_table(obj) == [
        {"date": "2025-01-02", "return": 0.01},
        {"date": "2025-01-03", "return": -0.02},
    ]


def test_json_schema_usa_alias_return():
    s = json_schema()
    assert set(s["required"]) >= {"id", "name", "model", "returns"}
    rp = s["$defs"]["ReturnPoint"]
    assert "return" in rp["properties"] and "ret" not in rp["properties"]
    assert s["additionalProperties"] is False
