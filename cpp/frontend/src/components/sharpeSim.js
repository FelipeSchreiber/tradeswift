// Simulações Monte Carlo de Sharpe Ratio (matemática pura, sem React).

// PRNG determinístico (mulberry32) — mesma seed, mesmo resultado
export function mulberry32(seed) {
  let a = seed >>> 0
  return () => {
    a = (a + 0x6d2b79f5) >>> 0
    let t = a
    t = Math.imul(t ^ (t >>> 15), t | 1)
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61)
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296
  }
}

// Normal padrão via Box–Muller (guarda o segundo valor gerado)
export function normalGen(rng) {
  let spare = null
  return () => {
    if (spare !== null) {
      const z = spare
      spare = null
      return z
    }
    let u = 0
    while (u === 0) u = rng()
    const v = rng()
    const m = Math.sqrt(-2 * Math.log(u))
    spare = m * Math.sin(2 * Math.PI * v)
    return m * Math.cos(2 * Math.PI * v)
  }
}

// Percentil com interpolação linear sobre um array JÁ ORDENADO
const quantile = (sorted, q) => {
  const pos = (sorted.length - 1) * q
  const lo = Math.floor(pos)
  const hi = Math.ceil(pos)
  return sorted[lo] + (sorted[hi] - sorted[lo]) * (pos - lo)
}

export const HEATMAP_SHARPES = Array.from({ length: 12 }, (_, i) => +((i + 1) * 0.05).toFixed(2))
export const BAND_SHARPES = [0.25, 0.5, 0.75, 1]

// Aba 1 — Sharpe médio de uma carteira equal-weight de X estratégias brownianas
// independentes, cada uma com Sharpe verdadeiro SR.
//   r_i = μ·dt + σ√dt·Z_i,  μ = SR·σ   ⇒   r_P = μ·dt + σ√dt·Z̄_X
// O Sharpe anualizado observado sai na forma exata:
//   SR̂ = (SR·σ·dt + σ√dt·m) / (σ√dt·s) · √ppy = (SR·√dt + m)/s · √ppy
// onde m e s são média e desvio-padrão amostrais de Z̄_X. Assim, uma única
// simulação dos choques serve para todos os SR da grade.
export function simPortfolioHeatmap({
  nSims = 1000, years = 10, ppy = 252, sharpes = HEATMAP_SHARPES, maxN = 10, seed = 1,
} = {}) {
  const nz = normalGen(mulberry32(seed))
  const T = Math.round(years * ppy)
  const dt = 1 / ppy
  const sqdt = Math.sqrt(dt)
  const sqppy = Math.sqrt(ppy)
  const sum = new Float64Array(maxN)
  const sum2 = new Float64Array(maxN)
  // obs[X-1][j] = Float64Array(nSims) com o Sharpe observado em cada rodada
  const obs = Array.from({ length: maxN }, () => sharpes.map(() => new Float64Array(nSims)))

  for (let s = 0; s < nSims; s++) {
    sum.fill(0)
    sum2.fill(0)
    for (let t = 0; t < T; t++) {
      let cum = 0
      for (let k = 0; k < maxN; k++) {
        cum += nz()
        const zbar = cum / (k + 1)
        sum[k] += zbar
        sum2[k] += zbar * zbar
      }
    }
    for (let k = 0; k < maxN; k++) {
      const m = sum[k] / T
      const sd = Math.sqrt((sum2[k] - T * m * m) / (T - 1))
      for (let j = 0; j < sharpes.length; j++) {
        obs[k][j][s] = ((sharpes[j] * sqdt + m) / sd) * sqppy
      }
    }
  }

  const ns = Array.from({ length: maxN }, (_, k) => k + 1)
  const sorted = obs.map((row) => row.map((arr) => Array.from(arr).sort((a, b) => a - b)))
  // Erro-padrão assintótico do Sharpe anualizado (Lo, 2002) — ver simHorizonBands
  const se = (srP) => Math.sqrt((1 + (srP * srP) / (2 * ppy)) / years)
  return {
    sharpes,
    ns,
    mean: sorted.map((row) => row.map((arr) => arr.reduce((a, b) => a + b, 0) / nSims)),
    // Percentil 2,5% (= média − 1,96·EP sob normalidade): limite inferior do IC de 95%
    p025: sorted.map((row) => row.map((arr) => quantile(arr, 0.025))),
    theory: ns.map((n) => sharpes.map((sr) => sr * Math.sqrt(n))),
    theoryP025: ns.map((n) => sharpes.map((sr) => sr * Math.sqrt(n) - 1.96 * se(sr * Math.sqrt(n)))),
  }
}

// Aba 2 — distribuição do Sharpe observado em 1..maxYears anos para uma
// estratégia GBM com Sharpe verdadeiro SR (σ fixo, rf = 0, retornos simples diários).
// Cada rodada simula maxYears anos e mede o Sharpe nos prefixos de 1, 2, … anos;
// os mesmos choques Z são usados para todos os SR (common random numbers).
export function simHorizonBands({
  nSims = 1000, sharpes = BAND_SHARPES, maxYears = 10, ppy = 252, sigma = 0.2, seed = 2,
} = {}) {
  const nz = normalGen(mulberry32(seed))
  const dt = 1 / ppy
  const sqdt = Math.sqrt(dt)
  const sqppy = Math.sqrt(ppy)
  const drift = sharpes.map((sr) => (sr * sigma - 0.5 * sigma * sigma) * dt)
  // obs[i][y] = Float64Array(nSims) com o Sharpe observado em (y+1) anos
  const obs = sharpes.map(() => Array.from({ length: maxYears }, () => new Float64Array(nSims)))
  const sum = new Float64Array(sharpes.length)
  const sum2 = new Float64Array(sharpes.length)

  for (let s = 0; s < nSims; s++) {
    sum.fill(0)
    sum2.fill(0)
    let n = 0
    for (let y = 0; y < maxYears; y++) {
      for (let d = 0; d < ppy; d++) {
        const shock = sigma * sqdt * nz()
        for (let i = 0; i < sharpes.length; i++) {
          const ret = Math.exp(drift[i] + shock) - 1
          sum[i] += ret
          sum2[i] += ret * ret
        }
        n++
      }
      for (let i = 0; i < sharpes.length; i++) {
        const m = sum[i] / n
        const sd = Math.sqrt((sum2[i] - n * m * m) / (n - 1))
        obs[i][y][s] = (m / sd) * sqppy
      }
    }
  }

  const years = Array.from({ length: maxYears }, (_, y) => y + 1)
  return {
    years,
    series: sharpes.map((sr, i) => ({
      sr,
      stats: obs[i].map((arr, y) => {
        const sorted = Array.from(arr).sort((a, b) => a - b)
        // Erro-padrão assintótico do Sharpe anualizado com n = ppy·T amostras
        // i.i.d. normais (Lo, 2002): √((1 + SR²/(2·ppy)) / T)
        const se = Math.sqrt((1 + (sr * sr) / (2 * ppy)) / years[y])
        // Banda de 90%: percentis 5% e 95% (teórico: SR ± 1,645·EP)
        return {
          p05: quantile(sorted, 0.05),
          p95: quantile(sorted, 0.95),
          lo: sr - 1.645 * se,
          hi: sr + 1.645 * se,
        }
      }),
    })),
  }
}
