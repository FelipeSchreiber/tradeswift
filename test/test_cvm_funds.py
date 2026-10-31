"""fund_strategy (src/cvm_funds.py) sobre uma base sintética (sem depender do CSV)."""
import numpy as np
import pandas as pd
import pytest

from src import cvm_funds
from src.strategy_object import StrategyObject


def _base(rows):
    return pd.DataFrame(rows, columns=["CNPJ_FUNDO", "DT_COMPTC", "VL_QUOTA", "nome_fundo_42000"])


@pytest.fixture
def fake_load(monkeypatch):
    def install(df):
        monkeypatch.setattr(cvm_funds, "_load", lambda: df)
    return install


def test_fund_strategy_monta_objeto_valido(fake_load):
    fake_load(_base([
        ("A", "2025-01-03", 101.0, "FUNDO  A"),
        ("A", "2025-01-02", 100.0, "FUNDO  A"),   # fora de ordem
        ("A", "2025-01-06", 99.99, "FUNDO  A"),
        ("B", "2025-01-02", 50.0, "FUNDO B"),
    ]))
    obj = cvm_funds.fund_strategy("A")
    StrategyObject.model_validate(obj)
    assert obj["id"] == "cvm:A"
    assert obj["name"] == "FUNDO A"
    assert obj["model"] == "Fundo CVM"
    assert obj["params"] == {}
    assert [p["date"] for p in obj["returns"]] == ["2025-01-03", "2025-01-06"]
    assert obj["returns"][0]["return"] == pytest.approx(0.01)
    assert obj["returns"][1]["return"] == pytest.approx(99.99 / 101 - 1)


def test_fund_strategy_datas_duplicadas_mantem_ultima(fake_load):
    fake_load(_base([
        ("A", "2025-01-02", 100.0, "A"),
        ("A", "2025-01-03", 999.0, "A"),
        ("A", "2025-01-03", 110.0, "A"),
        ("A", "2025-01-06", 121.0, "A"),
    ]))
    obj = cvm_funds.fund_strategy("A")
    assert [p["return"] for p in obj["returns"]] == pytest.approx([0.10, 0.10])


def test_fund_strategy_descarta_retornos_nao_finitos(fake_load):
    # cota 0 gera retorno infinito no dia seguinte; deve ser filtrado
    fake_load(_base([
        ("A", "2025-01-02", 0.0, "A"),
        ("A", "2025-01-03", 10.0, "A"),
        ("A", "2025-01-06", 11.0, "A"),
        ("A", "2025-01-07", 12.1, "A"),
    ]))
    obj = cvm_funds.fund_strategy("A")
    rets = [p["return"] for p in obj["returns"]]
    assert all(np.isfinite(rets))
    assert [p["date"] for p in obj["returns"]] == ["2025-01-06", "2025-01-07"]


@pytest.mark.parametrize("rows", [
    [],                                              # base vazia
    [("B", "2025-01-02", 1.0, "B")],                 # CNPJ inexistente
    [("A", "2025-01-02", 1.0, "A"),
     ("A", "2025-01-03", 1.1, "A")],                 # só 1 retorno (< 2)
])
def test_fund_strategy_retorna_none(fake_load, rows):
    fake_load(_base(rows) if rows else pd.DataFrame())
    assert cvm_funds.fund_strategy("A") is None


def test_fund_strategy_nome_vazio_usa_cnpj(fake_load):
    fake_load(_base([("A", f"2025-01-0{i}", 1.0 + i / 100, "�") for i in (2, 3, 6)]))
    assert cvm_funds.fund_strategy("A")["name"] == "A"
