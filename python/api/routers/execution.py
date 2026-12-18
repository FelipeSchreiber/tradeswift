"""Router FastAPI para Pilar 5: Execution & Operations.

[STUB] Integrará:
  - Order Management System (OMS)
  - Integração com brokers
  - Alocação de capital
  - Liquidação
"""
from fastapi import APIRouter

router = APIRouter(prefix="/api/execution", tags=["execution"])


@router.get("/health")
def health():
    return {"status": "stub"}
