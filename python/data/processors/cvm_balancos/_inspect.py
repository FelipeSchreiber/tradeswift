"""Testa o router valuation_credito direto (descartável)."""
import sys, json
from pathlib import Path
sys.path.insert(0, r"C:\Users\55219\Documents\tradeswift\PROJETOS\tradeswift")
from backend import valuation_credito as vc

res = vc.companies(q="petrobras", limit=300)
print("companies(petrobras) total:", res["total"])
for c in res["companies"][:3]:
    print("  ", c["cd_cvm"], c["name"], c["scopes"], c["n_periodos"], c["primeiro"], "->", c["ultimo"])

bs = vc.balance_sheet(cd_cvm="9512", scope="con")
print("\nbalance-sheet", bs["denom_cia"], "| scope", bs["scope"], "| scopes", bs["scopes"])
print("n periodos:", len(bs["dates"]), bs["quarters"][0], "->", bs["quarters"][-1])
print("ativo_total[-4:] (bi):", [round(v/1e9,1) if v else None for v in bs["ativo_total"][-4:]])
print("PL[-4:] (bi):", [round(v/1e9,1) if v else None for v in bs["patrimonio_liquido"][-4:]])
print("passivo_terceiros[-4:] (bi):", [round(v/1e9,1) if v else None for v in bs["passivo_terceiros"][-4:]])
print("ativo_composicao contas:", [(a["cd_conta"], a["ds_conta"]) for a in bs["ativo_composicao"]])
print("passivo_composicao contas:", [(a["cd_conta"], a["ds_conta"]) for a in bs["passivo_composicao"]])

# Banco (plano setorial: PL em 2.07)
bb = vc.balance_sheet(cd_cvm="1023", scope="con")
print("\n", bb["denom_cia"], "PL[-1] (bi):", round(bb["patrimonio_liquido"][-1]/1e9,1) if bb["patrimonio_liquido"][-1] else None)
print("  passivo_composicao:", [(a["cd_conta"], a["ds_conta"]) for a in bb["passivo_composicao"]])
