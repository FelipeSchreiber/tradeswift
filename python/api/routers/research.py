"""Router FastAPI para Pilar 4: Research & Backtesting.

[STUB] Integrará:
  - Backtesting de estratégias
  - Otimização de parâmetros
  - Walk-forward analysis
"""
from fastapi import APIRouter

router = APIRouter(prefix="/api/research", tags=["research"])


@router.get("/health")
def health():
    return {"status": "stub"}
