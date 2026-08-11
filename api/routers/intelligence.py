"""Router FastAPI para Pilar 1: Market Intelligence & Data.

[STUB] Integrará:
  - Dados de mercado em tempo real
  - Análise de sentimento
  - Calendário econômico
"""
from fastapi import APIRouter

router = APIRouter(prefix="/api/intelligence", tags=["intelligence"])


@router.get("/health")
def health():
    return {"status": "stub"}
