// Black-Scholes / Garman-Kohlhagen — ÚNICA fonte de BS no frontend.
//
// Espelha src/black_scholes.py (mesma convenção: spot S, rd doméstica, rf
// estrangeira, forward F = S·exp((rd-rf)·T), forma baseada no forward). Qualquer
// função do frontend que precifique opções ou inverta preço→IV deve importar
// daqui — não reimplemente BS em outro lugar. Mantenha em sincronia com o .py.

// CDF normal padrão (Abramowitz-Stegun 7.1.26).
export function normCdf(x) {
  const t = 1 / (1 + 0.2316419 * Math.abs(x))
  const d = 0.3989422804014327 * Math.exp(-(x * x) / 2)
  const p =
    d * t * (0.31938153 + t * (-0.356563782 + t * (1.781477937 + t * (-1.821255978 + t * 1.330274429))))
  return x >= 0 ? 1 - p : p
}

// Forward de câmbio (Garman-Kohlhagen).
export function forward(S, rd, rf, T) {
  return S * Math.exp((rd - rf) * T)
}

// Preço de opção europeia de FX (Garman-Kohlhagen), forma baseada no forward
// — idêntica a black_scholes.gk_price.
export function gkPrice(S, K, T, rd, rf, sigma, option = 'call') {
  const F = forward(S, rd, rf, T)
  const df = Math.exp(-rd * T)
  const sqrtT = Math.sqrt(Math.max(T, 1e-12))
  const vol = Math.max(sigma, 1e-8)
  const d1 = (Math.log(F / K) + 0.5 * vol * vol * T) / (vol * sqrtT)
  const d2 = d1 - vol * sqrtT
  if (option === 'put') {
    return df * (K * normCdf(-d2) - F * normCdf(-d1))
  }
  return df * (F * normCdf(d1) - K * normCdf(d2))
}

// Vol implícita por bisseção (preço → IV). Espelha black_scholes.implied_vol
// (mesmos limites 1e-4..5.0). Retorna NaN se o preço estiver abaixo do
// intrínseco (fora do domínio inversível). gkPrice é monotônica em sigma.
export function impliedVol(price, S, K, T, rd, rf, option = 'call') {
  const intrinsic = gkPrice(S, K, T, rd, rf, 1e-6, option)
  if (price <= intrinsic + 1e-12) return NaN
  let lo = 1e-4
  let hi = 5.0
  if (gkPrice(S, K, T, rd, rf, hi, option) < price) return NaN
  for (let i = 0; i < 100; i++) {
    const mid = 0.5 * (lo + hi)
    const diff = gkPrice(S, K, T, rd, rf, mid, option) - price
    if (Math.abs(diff) < 1e-8 || hi - lo < 1e-8) return mid
    if (diff < 0) lo = mid
    else hi = mid
  }
  return 0.5 * (lo + hi)
}
