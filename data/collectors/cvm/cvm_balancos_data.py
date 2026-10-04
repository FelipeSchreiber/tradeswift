"""Baixa os balanços (demonstrações financeiras) das companhias abertas da CVM.

Diferente dos outros coletores de `cvm/` (que tratam de FUNDOS), este puxa os balanços
das COMPANHIAS ABERTAS — as empresas listadas que entregam demonstrações à CVM:

  - DFP (Demonstrações Financeiras Padronizadas): pacote ANUAL, fechamento do exercício.
  - ITR (Informações Trimestrais): pacote TRIMESTRAL, trimestres intermediários.

Cada pacote anual é um zip (`dfp_cia_aberta_AAAA.zip` / `itr_cia_aberta_AAAA.zip`) com um
CSV por tipo de demonstração, em duas versões — `con` (consolidado) e `ind` (individual):

    dfp_cia_aberta_AAAA.csv            índice/cabeçalho dos documentos (CNPJ, empresa, datas)
    dfp_cia_aberta_BPA_{con,ind}_AAAA  Balanço Patrimonial Ativo
    dfp_cia_aberta_BPP_{con,ind}_AAAA  Balanço Patrimonial Passivo
    dfp_cia_aberta_DRE_{con,ind}_AAAA  Demonstração do Resultado
    dfp_cia_aberta_DFC_*, DMPL, DVA, DRA, composicao_capital, parecer ...

Por padrão guardamos o **Balanço Patrimonial** (BPA + BPP), a **DRE** e a **DVA** (con +
ind) mais o CSV de índice. A DVA entra pela conta fixa 7.04.01 (Depreciação, Amortização
e Exaustão), a forma padronizada de obter o D&A para o EBITDA. Use `--all-statements`
para guardar tudo (DFC etc.) ou `--statements BPA,BPP` para escolher.

Os CSVs são salvos CRUS no data lake (coleta = ingestão bruta; transformação fica em
`data/processors/`):

    data_lake/cvm/balancos_cia_aberta/DFP/dfp_cia_aberta_BPA_con_AAAA.csv
    data_lake/cvm/balancos_cia_aberta/ITR/itr_cia_aberta_BPP_ind_AAAA.csv

Coleta incremental (modo `smart`, padrão)
-----------------------------------------
A CVM regera TODOS os zips toda semana (o Last-Modified não diz nada), mas o tamanho do
zip (Content-Length, via HEAD) só muda quando o conteúdo muda. O coletor guarda em
`_manifest.json` o tamanho de cada zip baixado e, a cada rodada, decide por (doc, ano):

    new      ano na janela pedida sem nada local                 → baixa
    missing  falta algum CSV pedido localmente                   → baixa
    refresh  ano entre os `--refresh-years` mais recentes        → baixa (sempre)
    changed  tamanho remoto ≠ manifesto (qualquer ano já local)  → baixa
    adopt    arquivos locais sem manifesto, mais novos que o zip → só registra
    skip     nada mudou                                          → nada

Assim, um balanço novo publicado num ano antigo (ex.: empresa recém-listada com histórico)
é detectado sem rebaixar tudo. Ao baixar, o índice do ano é comparado com o anterior e o
log mostra empresas novas e documentos novos/reapresentados. `--mode full` rebaixa tudo
na janela; `--plan` só mostra as decisões.

Fonte CVM (dados abertos):
    https://dados.cvm.gov.br/dados/CIA_ABERTA/DOC/DFP/DADOS/
    https://dados.cvm.gov.br/dados/CIA_ABERTA/DOC/ITR/DADOS/

Uso:
    python -m data.collectors.cvm.cvm_balancos_data                 # DFP, balanço patrimonial, todos os anos
    python -m data.collectors.cvm.cvm_balancos_data --doc both      # DFP + ITR
    python -m data.collectors.cvm.cvm_balancos_data --doc both --start-year 2022 --plan
    python -m data.collectors.cvm.cvm_balancos_data --all-statements
"""
from __future__ import annotations

import argparse
import csv
import io
import json
import os
import re
import sys
import zipfile
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timezone
from email.utils import parsedate_to_datetime
from pathlib import Path

# Usa o trust store do Windows para o TLS interceptado pelo proxy corporativo
# (o certifi embutido no requests não tem a CA corporativa). No-op se indisponível.
try:
    import truststore

    truststore.inject_into_ssl()
except Exception:  # pragma: no cover - ambiente sem truststore
    pass

import requests

_PROJECT_ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(_PROJECT_ROOT))
from config import settings  # noqa: E402

DEST_DIR = settings.DATA_LAKE_DIR / "cvm" / "balancos_cia_aberta"
MANIFEST_PATH = DEST_DIR / "_manifest.json"

# Diretórios de dados abertos da CVM, por tipo de documento.
BASE_URL = {
    "DFP": "https://dados.cvm.gov.br/dados/CIA_ABERTA/DOC/DFP/DADOS/",
    "ITR": "https://dados.cvm.gov.br/dados/CIA_ABERTA/DOC/ITR/DADOS/",
}
# Ano inicial de fallback caso a listagem do diretório não possa ser lida.
FIRST_YEAR = {"DFP": 2010, "ITR": 2011}

# Balanço Patrimonial = Ativo (BPA) + Passivo (BPP); DRE = resultado; DVA = D&A.
DEFAULT_STATEMENTS = ["BPA", "BPP", "DRE", "DVA"]
DEFAULT_SCOPES = ["con", "ind"]

# Anos mais recentes que são sempre rebaixados (DFP/ITR do exercício corrente e do
# anterior continuam recebendo entregas e reapresentações).
REFRESH_YEARS = 2

DOWNLOAD_DECISIONS = {"new", "missing", "refresh", "changed", "full"}

_TIMEOUT = 180
_CSV_ENCODING = "latin-1"


# ── Manifesto local ─────────────────────────────────────────────────────────

def load_manifest() -> dict:
    try:
        return json.loads(MANIFEST_PATH.read_text(encoding="utf-8"))
    except (FileNotFoundError, json.JSONDecodeError):
        return {}


def _save_manifest(manifest: dict) -> None:
    DEST_DIR.mkdir(parents=True, exist_ok=True)
    tmp = MANIFEST_PATH.with_suffix(".json.tmp")
    tmp.write_text(json.dumps(manifest, indent=2, sort_keys=True), encoding="utf-8")
    os.replace(tmp, MANIFEST_PATH)


# ── Remoto ──────────────────────────────────────────────────────────────────

def _zip_url(doc: str, year: int) -> str:
    return f"{BASE_URL[doc]}{doc.lower()}_cia_aberta_{year}.zip"


def _list_years(doc: str) -> list[int]:
    """Lê a listagem do diretório da CVM e retorna os anos disponíveis para `doc`."""
    prefix = doc.lower()
    try:
        resp = requests.get(BASE_URL[doc], timeout=_TIMEOUT)
        resp.raise_for_status()
        years = re.findall(rf"{prefix}_cia_aberta_(\d{{4}})\.zip", resp.text)
        return sorted({int(y) for y in years})
    except Exception as exc:  # fallback: range fixo até o ano corrente
        print(f"  WARN: nao consegui listar anos de {doc} ({exc}); usando fallback")
        return list(range(FIRST_YEAR[doc], datetime.today().year + 1))


def _meta_from_headers(headers) -> dict:
    return {
        "zip_bytes": int(headers.get("Content-Length") or 0) or None,
        "etag": headers.get("ETag"),
        "last_modified": headers.get("Last-Modified"),
    }


def _remote_meta(doc: str, year: int) -> dict | None:
    """HEAD no zip: tamanho/etag/data. None se não existir ou falhar a rede."""
    try:
        resp = requests.head(_zip_url(doc, year), timeout=60)
    except Exception:
        return None
    if resp.status_code != 200:
        return None
    return _meta_from_headers(resp.headers)


# ── Arquivos locais ─────────────────────────────────────────────────────────

def _index_name(doc: str, year: int) -> str:
    return f"{doc.lower()}_cia_aberta_{year}.csv"


def _expected_members(doc: str, year: int, statements: list[str] | None, scopes: list[str]) -> list[str]:
    """CSVs que devem existir localmente para (doc, ano). Com `statements=None`
    (todas as demonstrações) não dá pra saber a lista sem abrir o zip — exige só o índice."""
    names = [_index_name(doc, year)]
    if statements is not None:
        names += [f"{doc.lower()}_cia_aberta_{s.upper()}_{sc}_{year}.csv" for s in statements for sc in scopes]
    return names


def _wanted_member(name: str, doc: str, year: int, tokens: set[str] | None) -> bool:
    """Decide se um membro do zip deve ser extraído.

    Guarda sempre o CSV de índice (`{doc}_cia_aberta_{year}.csv`). Para as demonstrações,
    `tokens` é o conjunto de marcadores aceitos (ex.: `{"_BPA_con_", "_BPP_ind_"}`);
    `tokens=None` significa guardar tudo (--all-statements).
    """
    base = os.path.basename(name)
    if base == _index_name(doc, year):
        return True
    if tokens is None:
        return base.endswith(".csv")
    return any(tok in base for tok in tokens)


def _read_index(fobj) -> dict[tuple[str, str, str], str]:
    """Índice de documentos → {(cnpj, dt_refer, versao): denom_cia}."""
    text = io.TextIOWrapper(fobj, encoding=_CSV_ENCODING, newline="")
    out = {}
    for row in csv.DictReader(text, delimiter=";"):
        out[(row.get("CNPJ_CIA", ""), row.get("DT_REFER", ""), row.get("VERSAO", ""))] = row.get("DENOM_CIA", "")
    return out


def _index_diff(old: dict, new: dict) -> str:
    """Resumo legível do que entrou no índice: empresas novas e documentos novos."""
    old_cnpjs = {k[0] for k in old}
    new_companies = sorted({new[k] for k in new if k[0] not in old_cnpjs})
    new_docs = len(set(new) - set(old))
    if not old:
        return f"{len({k[0] for k in new})} empresas, {len(new)} documentos"
    if not new_docs:
        return "sem documentos novos no indice"
    txt = f"+{new_docs} documento(s) novo(s)/reapresentado(s)"
    if new_companies:
        shown = ", ".join(new_companies[:5]) + (" ..." if len(new_companies) > 5 else "")
        txt += f", +{len(new_companies)} empresa(s) nova(s): {shown}"
    return txt


# ── Planejamento ────────────────────────────────────────────────────────────

def plan(
    docs: list[str],
    start_year: int | None = None,
    end_year: int | None = None,
    statements: list[str] | None = DEFAULT_STATEMENTS,
    scopes: list[str] = DEFAULT_SCOPES,
    refresh_years: int = REFRESH_YEARS,
    mode: str = "smart",
) -> list[dict]:
    """Decide, para cada (doc, ano), se precisa baixar — sem baixar nada.

    Considera os anos da janela [start_year, end_year] MAIS os anos que já existem
    localmente (pra detectar zips antigos republicados pela CVM).
    """
    manifest = load_manifest()
    current_year = datetime.today().year
    refresh_from = current_year - refresh_years + 1

    def in_window(y: int) -> bool:
        return (start_year is None or y >= start_year) and (end_year is None or y <= end_year)

    jobs = []
    for doc in docs:
        for year in _list_years(doc):
            has_local = (DEST_DIR / doc / _index_name(doc, year)).exists()
            if in_window(year) or has_local:
                jobs.append((doc, year, has_local))

    with ThreadPoolExecutor(max_workers=8) as pool:
        metas = list(pool.map(lambda j: _remote_meta(j[0], j[1]), jobs))

    rows = []
    for (doc, year, has_local), meta in zip(jobs, metas):
        out_dir = DEST_DIR / doc
        missing = [m for m in _expected_members(doc, year, statements, scopes) if not (out_dir / m).exists()]
        entry = manifest.get(doc, {}).get(str(year))
        remote_bytes = meta["zip_bytes"] if meta else None

        if mode == "full" and in_window(year):
            decision, reason = "full", "modo full"
        elif not has_local:
            decision, reason = "new", "ainda nao baixado"
        elif missing:
            decision, reason = "missing", f"faltam {len(missing)} arquivo(s)"
        elif year >= refresh_from:
            decision, reason = "refresh", f"ano recente (ultimos {refresh_years})"
        elif meta is None:
            decision, reason = "skip", "HEAD falhou; mantendo local"
        elif entry:
            if entry.get("zip_bytes") != remote_bytes:
                decision, reason = "changed", f"zip mudou na CVM ({entry.get('zip_bytes')} -> {remote_bytes} bytes)"
            else:
                decision, reason = "skip", "em dia"
        else:
            # Arquivos baixados antes do manifesto existir: se são mais novos que o zip
            # remoto, o conteúdo é o mesmo — só registra; senão, rebaixa.
            local_mtime = datetime.fromtimestamp(
                (out_dir / _index_name(doc, year)).stat().st_mtime, tz=timezone.utc
            )
            try:
                remote_mtime = parsedate_to_datetime(meta["last_modified"])
            except Exception:
                remote_mtime = None
            if remote_mtime and local_mtime >= remote_mtime:
                decision, reason = "adopt", "local mais novo que o zip; registrando no manifesto"
            else:
                decision, reason = "changed", "local mais antigo que o zip da CVM"

        rows.append({
            "doc": doc,
            "year": year,
            "decision": decision,
            "download": decision in DOWNLOAD_DECISIONS,
            "reason": reason,
            "zip_bytes": remote_bytes,
            "meta": meta,
        })
    return rows


def _print_plan(rows: list[dict]) -> None:
    print(f"{'doc':<4} {'ano':<5} {'decisao':<8} {'zip':>9}  motivo")
    for r in rows:
        size = f"{r['zip_bytes'] / 1e6:.1f}MB" if r["zip_bytes"] else "?"
        print(f"{r['doc']:<4} {r['year']:<5} {r['decision']:<8} {size:>9}  {r['reason']}")
    todo = [r for r in rows if r["download"]]
    total = sum(r["zip_bytes"] or 0 for r in todo)
    print(f"-> {len(todo)} pacote(s) a baixar (~{total / 1e6:.0f} MB), {len(rows) - len(todo)} em dia")


# ── Download ────────────────────────────────────────────────────────────────

def _download_doc_year(doc: str, year: int, tokens: set[str] | None) -> dict | None:
    """Baixa o zip de um ano e (re)escreve os membros desejados de forma atômica.

    Retorna a entrada do manifesto (tamanho do zip, membros, diff do índice) ou None.
    """
    out_dir = DEST_DIR / doc
    out_dir.mkdir(parents=True, exist_ok=True)

    url = _zip_url(doc, year)
    try:
        resp = requests.get(url, timeout=_TIMEOUT)
    except Exception as exc:
        print(f"  WARN: erro de rede em {url} ({exc})")
        return None
    if resp.status_code != 200:
        print(f"  WARN: falhou {url} (HTTP {resp.status_code})")
        return None

    index_path = out_dir / _index_name(doc, year)
    old_index = {}
    if index_path.exists():
        with open(index_path, "rb") as f:
            old_index = _read_index(f)

    with zipfile.ZipFile(io.BytesIO(resp.content)) as zf:
        members = [n for n in zf.namelist() if _wanted_member(n, doc, year, tokens)]
        if not members:
            print(f"  WARN: nenhum membro desejado em {url}")
            return None
        new_index = {}
        for member in members:
            dest = out_dir / os.path.basename(member)
            tmp = dest.with_name(dest.name + ".tmp")
            with zf.open(member) as src, open(tmp, "wb") as dst:
                dst.write(src.read())
            os.replace(tmp, dest)
            if dest.name == index_path.name:
                with open(dest, "rb") as f:
                    new_index = _read_index(f)

    diff = _index_diff(old_index, new_index)
    print(f"  {doc} {year}: {len(members)} arquivo(s) gravados | {diff}")
    meta = _meta_from_headers(resp.headers)
    meta["zip_bytes"] = len(resp.content)
    return {
        **meta,
        "downloaded_at": datetime.now().isoformat(timespec="seconds"),
        "members": sorted(os.path.basename(m) for m in members),
        "diff": diff,
    }


def download(
    docs: list[str],
    statements: list[str] | None,
    scopes: list[str],
    start_year: int | None,
    end_year: int | None,
    mode: str = "smart",
    refresh_years: int = REFRESH_YEARS,
    dry_run: bool = False,
) -> int:
    """Planeja e baixa só o necessário. Retorna nº de pacotes (doc, ano) baixados.

    `statements=None` → guarda todas as demonstrações; senão só as listadas (BPA, BPP, ...).
    """
    tokens: set[str] | None
    if statements is None:
        tokens = None
    else:
        tokens = {f"_{s.upper()}_{sc}_" for s in statements for sc in scopes}

    rows = plan(docs, start_year, end_year, statements, scopes, refresh_years, mode)
    print("\n== Plano de coleta ==")
    _print_plan(rows)
    if dry_run:
        return 0

    DEST_DIR.mkdir(parents=True, exist_ok=True)
    manifest = load_manifest()

    adopted = 0
    for r in rows:
        if r["decision"] == "adopt":
            out_dir = DEST_DIR / r["doc"]
            manifest.setdefault(r["doc"], {})[str(r["year"])] = {
                **r["meta"],
                "downloaded_at": datetime.fromtimestamp(
                    (out_dir / _index_name(r["doc"], r["year"])).stat().st_mtime
                ).isoformat(timespec="seconds"),
                "members": sorted(p.name for p in out_dir.glob(f"*_{r['year']}.csv")),
                "diff": "adotado do disco",
            }
            adopted += 1
    if adopted:
        _save_manifest(manifest)
        print(f"\n{adopted} ano(s) existentes registrados no manifesto sem rebaixar.")

    todo = [r for r in rows if r["download"]]
    if todo:
        print("\n== Baixando ==")
    downloaded = 0
    for r in todo:
        entry = _download_doc_year(r["doc"], r["year"], tokens)
        if entry is None:
            continue
        manifest.setdefault(r["doc"], {})[str(r["year"])] = entry
        _save_manifest(manifest)  # grava a cada ano: uma falha no meio não perde o progresso
        downloaded += 1

    print(f"\nDone. {downloaded} pacote(s) baixado(s). Data lake: {DEST_DIR}")
    # Linha lida pelo backend (backend/other_data.py) pra decidir se reprocessa.
    print(f"DOWNLOADED_PACKAGES={downloaded}")
    return downloaded


def _parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    p = argparse.ArgumentParser(description="Baixa balanços CVM (DFP/ITR) para o data lake.")
    p.add_argument(
        "--doc",
        choices=["dfp", "itr", "both"],
        default="dfp",
        help="qual documento baixar (padrao: dfp)",
    )
    p.add_argument("--start-year", type=int, default=None, help="ano inicial da janela (inclusive)")
    p.add_argument("--end-year", type=int, default=None, help="ano final da janela (inclusive)")
    p.add_argument(
        "--statements",
        default=",".join(DEFAULT_STATEMENTS),
        help=f"demonstracoes separadas por virgula. Padrao: {','.join(DEFAULT_STATEMENTS)}",
    )
    p.add_argument(
        "--all-statements",
        action="store_true",
        help="guarda todas as demonstracoes do pacote (ignora --statements)",
    )
    p.add_argument(
        "--scope",
        choices=["con", "ind", "both"],
        default="both",
        help="consolidado, individual ou ambos (padrao: both)",
    )
    p.add_argument(
        "--mode",
        choices=["smart", "full"],
        default="smart",
        help="smart: so o que mudou (padrao); full: rebaixa toda a janela",
    )
    p.add_argument("--force", action="store_true", help="atalho para --mode full")
    p.add_argument(
        "--refresh-years",
        type=int,
        default=REFRESH_YEARS,
        help=f"anos mais recentes sempre rebaixados (padrao: {REFRESH_YEARS})",
    )
    p.add_argument("--plan", action="store_true", help="so mostra o plano, sem baixar")
    return p.parse_args(argv)


def main(argv: list[str] | None = None) -> None:
    args = _parse_args(argv)
    docs = ["DFP", "ITR"] if args.doc == "both" else [args.doc.upper()]
    scopes = DEFAULT_SCOPES if args.scope == "both" else [args.scope]
    statements = None if args.all_statements else [s.strip() for s in args.statements.split(",") if s.strip()]
    download(
        docs=docs,
        statements=statements,
        scopes=scopes,
        start_year=args.start_year,
        end_year=args.end_year,
        mode="full" if args.force else args.mode,
        refresh_years=args.refresh_years,
        dry_run=args.plan,
    )


if __name__ == "__main__":
    main()
