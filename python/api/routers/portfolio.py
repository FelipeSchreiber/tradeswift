"""Router FastAPI para Pilar 6: Evaluation & Portfolio.

[STUB] Integrará:
  - Atribuição de retorno
  - Análise de risco
  - Relatórios regulatórios
  - Dashboard de monitoramento
"""
from fastapi import APIRouter

router = APIRouter(prefix="/api/portfolio", tags=["portfolio"])


@router.get("/health")
def health():
    return {"status": "stub"}
