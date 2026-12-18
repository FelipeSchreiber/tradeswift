"""Interface unificada ao data_lake/ (fora do git).

Responsabilidades:
  - Gerenciar o ciclo de vida do data_lake (criação, limpeza)
  - Expor métodos convenientes para leitura/escrita de dados
  - Registrar metadados (timestamps, schema, versões)
"""
from __future__ import annotations

from pathlib import Path

import sys
sys.path.insert(0, str(Path(__file__).parent.parent))

from config import settings


class DataLake:
    """Gerenciador centralizado do data lake."""

    def __init__(self):
        self.root = settings.DATA_LAKE_DIR
        self.root.mkdir(exist_ok=True)

    def get_path(self, category: str, name: str) -> Path:
        """Retorna o path para um asset no data lake.

        Exemplo: lake.get_path("funds", "cdi_data") → data_lake/funds/cdi_data.parquet
        """
        cat_dir = self.root / category
        cat_dir.mkdir(exist_ok=True)
        return cat_dir / f"{name}.parquet"

    def clear(self) -> None:
        """Remove todos os dados do lake (use com cuidado)."""
        import shutil

        if self.root.exists():
            shutil.rmtree(self.root)
        self.root.mkdir(exist_ok=True)

    def __repr__(self) -> str:
        return f"DataLake(root={self.root})"


lake = DataLake()
