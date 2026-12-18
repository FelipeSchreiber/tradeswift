"""Endpoints de avaliação (backend/main.py) com o contrato StrategyObject."""
import pandas as pd
import pytest
from fastapi.testclient import TestClient

from backend.main import app
from src import cvm_funds, strategy_eval

client = TestClient(app)


def _obj(**over):
    base = {
        "id": "x",
        "name": "Minha",
        "model": "Manual",
        "returns": [
            {"date": "2024-12-27", "return": 0.01},
            {"date": "2024-12-30", "return": -0.003},
            {"date": "2025-01-02", "return": -0.005},
            {"date": "2025-01-03", "return": 0.002},
        ],
    }
    base.update(over)
    return base


def test_evaluate_ecoa_identificacao_e_avalia():
    r = client.post("/api/evaluation/evaluate", json=_obj())
    assert r.status_code == 200
    body = r.json()
    assert (body["id"], body["name"], body["model"]) == ("x", "Minha", "Manual")
    assert body["dates"] == ["2024-12-27", "2024-12-30", "2025-01-02", "2025-01-03"]
    assert [p["period"] for p in body["by_period"]] == ["2024", "2025", "Total"]


def test_evaluate_aceita_saida_do_simulador():
    s = strategy_eval.simulate_strategies(seed=0, n=120)[2]
    r = client.post("/api/evaluation/evaluate", json=s)
    assert r.status_code == 200
    assert r.json()["id"] == "jump"


@pytest.mark.parametrize("bad", [
    _obj(returns=[{"date": "2025-01-02", "return": 0.0}]),                       # < 2 pontos
    _obj(returns=[{"date": "2025-01-03", "return": 0.0},
                  {"date": "2025-01-02", "return": 0.0}]),                        # fora de ordem
    _obj(returns=[{"date": "2025-01-02", "return": 0.0},
                  {"date": "2025-01-03", "return": -1.0}]),                       # <= -100%
    _obj(extra=1),                                                                # campo extra
    {k: v for k, v in _obj().items() if k != "model"},                            # falta 'model'
])
def test_evaluate_rejeita_fora_do_contrato(bad):
    assert client.post("/api/evaluation/evaluate", json=bad).status_code == 422


@pytest.mark.xfail(strict=True, reason="omega_ratio devolve inf sem dias de perda -> JSON inválido (bug pré-existente)")
def test_evaluate_periodo_sem_perdas():
    obj = _obj(returns=[
        {"date": "2024-12-30", "return": 0.01},   # 2024: só ganhos
        {"date": "2025-01-02", "return": -0.005},
        {"date": "2025-01-03", "return": 0.002},
    ])
    assert client.post("/api/evaluation/evaluate", json=obj).status_code == 200


def test_schema_endpoint():
    r = client.get("/api/evaluation/schema")
    assert r.status_code == 200
    assert r.json()["title"] == "StrategyObject"


def test_strategies_default_15_anos():
    r = client.get("/api/evaluation/strategies")
    assert r.status_code == 200
    body = r.json()
    assert body["defaults"]["pontos"] == 3780
    assert all(len(s["returns"]) == 3780 for s in body["strategies"])


def test_cvm_fund_404(monkeypatch):
    monkeypatch.setattr(cvm_funds, "_load", lambda: pd.DataFrame())
    assert client.get("/api/evaluation/cvm-fund", params={"cnpj": "x"}).status_code == 404


def test_cvm_fund_serie_fora_do_contrato_vira_422(monkeypatch):
    # cota indo a zero => retorno de -100%, que o contrato rejeita
    df = pd.DataFrame({
        "CNPJ_FUNDO": ["A"] * 3,
        "DT_COMPTC": ["2025-01-02", "2025-01-03", "2025-01-06"],
        "VL_QUOTA": [10.0, 11.0, 0.0],
        "nome_fundo_42000": ["A"] * 3,
    })
    monkeypatch.setattr(cvm_funds, "_load", lambda: df)
    r = client.get("/api/evaluation/cvm-fund", params={"cnpj": "A"})
    assert r.status_code == 422
    assert "fora do contrato" in r.json()["detail"]
