"""Objeto-estratégia: o contrato único de entrada do pipe de avaliação.

Toda estratégia que entra no sistema — simulada (GBM, OU, Merton), um fundo da
CVM ou qualquer outra fonte — é representada por **um único objeto padronizado**,
validado por :class:`StrategyObject`. Em JSON::

    {
      "id": "gbm",                          # identificador único da estratégia
      "name": "Tendência (GBM)",            # nome exibido nos relatórios
      "model": "Movimento Browniano Geométrico",  # origem / modelo gerador
      "description": "Retornos i.i.d. ...", # texto livre
      "params": {"mu": 0.12, "sigma": 0.18},     # parâmetros numéricos (pode ser {})
      "returns": [                          # série de retornos simples diários
        {"date": "2025-01-02", "return": 0.0012},
        {"date": "2025-01-03", "return": -0.0040}
      ]
    }

Regras do contrato:

- ``returns`` tem ao menos 2 pontos, com datas ISO (``YYYY-MM-DD``) estritamente
  crescentes (sem duplicatas);
- ``return`` é o retorno **simples** do dia (não log), finito e maior que -100%;
- campos fora do contrato são rejeitados.

Os produtores (:func:`src.strategy_eval.simulate_strategies`,
:func:`src.cvm_funds.fund_strategy`) montam o objeto via :func:`make_strategy` e o
endpoint ``POST /api/evaluation/evaluate`` recebe exatamente este objeto.
"""
from __future__ import annotations

import datetime as dt
import math

from pydantic import BaseModel, ConfigDict, Field, field_validator, model_validator


class ReturnPoint(BaseModel):
    """Um ponto da série: data e retorno simples do dia."""

    # 'return' é palavra reservada em Python -> campo 'ret' exposto via alias
    model_config = ConfigDict(populate_by_name=True, extra="forbid")

    date: dt.date = Field(description="Data do retorno (ISO YYYY-MM-DD).")
    ret: float = Field(alias="return", description="Retorno simples do dia (0.01 = +1%).")

    @field_validator("ret")
    @classmethod
    def _finite_simple_return(cls, v: float) -> float:
        if not math.isfinite(v):
            raise ValueError("retorno deve ser um número finito")
        if v <= -1.0:
            raise ValueError("retorno simples deve ser maior que -1 (-100%)")
        return v


class StrategyObject(BaseModel):
    """Objeto-estratégia padronizado — única porta de entrada da avaliação."""

    model_config = ConfigDict(extra="forbid")

    id: str = Field(description="Identificador único (ex.: 'gbm', 'cvm:<cnpj>').")
    name: str = Field(description="Nome exibido nos relatórios.")
    model: str = Field(description="Origem ou modelo gerador dos retornos.")
    description: str = Field(default="", description="Descrição livre da estratégia.")
    params: dict[str, float] = Field(
        default_factory=dict, description="Parâmetros numéricos do modelo (pode ser vazio)."
    )
    returns: list[ReturnPoint] = Field(
        min_length=2, description="Série de retornos diários em ordem cronológica."
    )

    @model_validator(mode="after")
    def _dates_strictly_increasing(self) -> "StrategyObject":
        for prev, cur in zip(self.returns, self.returns[1:]):
            if cur.date <= prev.date:
                raise ValueError(
                    f"datas de 'returns' devem ser estritamente crescentes e sem duplicatas "
                    f"({prev.date} seguido de {cur.date})"
                )
        return self

    def to_dict(self) -> dict:
        """Forma serializada (JSON) do objeto, com a chave ``return``."""
        return self.model_dump(by_alias=True, mode="json")


def make_strategy(sid, name, model, description, params, dates, returns) -> StrategyObject:
    """Monta e valida um objeto-estratégia a partir de vetores de datas e retornos."""
    return StrategyObject(
        id=sid,
        name=name,
        model=model,
        description=description,
        params={k: float(v) for k, v in params.items()},
        returns=[
            # Timestamps/datetimes (pandas) viram date; strings ISO são validadas pelo modelo
            ReturnPoint(date=d.date() if isinstance(d, dt.datetime) else d, ret=float(r))
            for d, r in zip(dates, returns)
        ],
    )


def to_table(obj: StrategyObject) -> list[dict]:
    """Tabela genérica ``[{date, return}]`` consumida por ``evaluate_strategy``."""
    return [{"date": p.date.isoformat(), "return": p.ret} for p in obj.returns]


def json_schema() -> dict:
    """JSON Schema do objeto-estratégia (referência do contrato)."""
    return StrategyObject.model_json_schema(by_alias=True)
