// SVI (raw, Gatheral) — parametrização do smile. A precificação/inversão BS
// vem da lib canônica (./lib/blackScholes.js); aqui só o modelo de vol.

// Variância total implícita: w(k) = a + b*(rho*(k-m) + sqrt((k-m)^2 + sigma^2))
export function sviTotalVariance(k, p) {
  const d = k - p.m
  return p.a + p.b * (p.rho * d + Math.sqrt(d * d + p.sigma * p.sigma))
}

// Vol implícita BS a partir dos params SVI: sigma(k) = sqrt(w(k) / T)
export function sviIV(k, T, p) {
  const w = Math.max(sviTotalVariance(k, p), 1e-10)
  return Math.sqrt(w / T)
}

// Reexporta a precificação BS por conveniência de quem já importa daqui.
export { gkPrice } from './lib/blackScholes.js'
