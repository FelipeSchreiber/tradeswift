// Biblioteca de estruturas de opções + agregação de payoff/P&L.
// Reusa a precificação da lib canônica de BS (./blackScholes.js) — não
// reimplementa Black-Scholes aqui.
import { gkPrice } from './blackScholes.js'

// Vencimentos disponíveis (espelha src/market_data.py TENORS). Cada perna
// escolhe um; T em anos. DEFAULT_TENOR é o vencimento inicial das pernas.
export const TENORS = [
  ['1W', 1 / 52], ['2W', 2 / 52], ['1M', 1 / 12], ['2M', 2 / 12], ['3M', 3 / 12],
  ['6M', 6 / 12], ['9M', 9 / 12], ['1Y', 1], ['15M', 15 / 12], ['18M', 18 / 12],
  ['2Y', 2], ['3Y', 3], ['4Y', 4], ['5Y', 5], ['7Y', 7], ['10Y', 10], ['15Y', 15], ['20Y', 20],
].map(([label, T]) => ({ label, T }))
export const DEFAULT_TENOR = '3M'

let _uid = 0
// Cria uma perna. kind 'option' (call/put) ou 'spot' (ativo subjacente).
// `tenor` é o rótulo do vencimento da perna (permite calendar spreads).
const leg = (kind, type, side, qty, K) =>
  ({ id: ++_uid, kind, type, side, qty, K, tenor: DEFAULT_TENOR })
const call = (side, qty, K) => leg('option', 'call', side, qty, K)
const put = (side, qty, K) => leg('option', 'put', side, qty, K)
const spot = (side, qty) => leg('spot', null, side, qty, null)

// Arredonda strike p/ um múltiplo "redondo" do spot (visual mais limpo).
const strike = (s, mult) => {
  const raw = s * mult
  const step = Math.pow(10, Math.floor(Math.log10(raw)) - 1)
  return Math.round((Math.round(raw / step) * step) * 1e6) / 1e6 // limpa ruído de float
}

// Estruturas prontas: build(spot) -> pernas. Strikes como múltiplos do spot.
export const STRUCTURES = [
  {
    id: 'bull_call', name: 'Bull Call Spread', group: 'Só opções',
    desc: 'Compra call ATM e vende call OTM. Aposta altista com custo e ganho limitados.',
    build: (s) => [call(+1, 1, strike(s, 1.0)), call(-1, 1, strike(s, 1.1))],
  },
  {
    id: 'bear_put', name: 'Bear Put Spread', group: 'Só opções',
    desc: 'Compra put ATM e vende put OTM. Aposta baixista com custo e ganho limitados.',
    build: (s) => [put(+1, 1, strike(s, 1.0)), put(-1, 1, strike(s, 0.9))],
  },
  {
    id: 'straddle', name: 'Long Straddle', group: 'Só opções',
    desc: 'Compra call e put ATM. Ganha com movimento forte em qualquer direção (long vol).',
    build: (s) => [call(+1, 1, strike(s, 1.0)), put(+1, 1, strike(s, 1.0))],
  },
  {
    id: 'strangle', name: 'Long Strangle', group: 'Só opções',
    desc: 'Compra call OTM e put OTM. Como o straddle, mais barato mas precisa de movimento maior.',
    build: (s) => [call(+1, 1, strike(s, 1.05)), put(+1, 1, strike(s, 0.95))],
  },
  {
    id: 'iron_condor', name: 'Iron Condor', group: 'Só opções',
    desc: 'Vende put spread e call spread OTM. Recebe prêmio e lucra se o spot ficar na faixa central.',
    build: (s) => [
      put(-1, 1, strike(s, 0.95)), put(+1, 1, strike(s, 0.9)),
      call(-1, 1, strike(s, 1.05)), call(+1, 1, strike(s, 1.1)),
    ],
  },
  {
    id: 'risk_reversal', name: 'Risk Reversal', group: 'Só opções',
    desc: 'Vende put OTM e compra call OTM. Postura altista financiada pelo prêmio da put (mostra o skew).',
    build: (s) => [put(-1, 1, strike(s, 0.95)), call(+1, 1, strike(s, 1.05))],
  },
  {
    id: 'call_ratio', name: 'Call Ratio Spread', group: 'Só opções',
    desc: 'Long 1 call ATM, short 2 calls OTM. Barato/crédito, mas risco ilimitado acima do strike alto.',
    build: (s) => [call(+1, 1, strike(s, 1.0)), call(-1, 2, strike(s, 1.1))],
  },
  // --- Borboletas ---
  {
    id: 'call_fly', name: 'Fly com call (borboleta)', group: 'Borboletas',
    desc: 'Long 1 call baixa, short 2 calls ATM, long 1 call alta. Aposta que o spot fica perto do centro (short vol).',
    build: (s) => [call(+1, 1, strike(s, 0.9)), call(-1, 2, strike(s, 1.0)), call(+1, 1, strike(s, 1.1))],
  },
  {
    id: 'put_fly', name: 'Fly com put (borboleta)', group: 'Borboletas',
    desc: 'Long 1 put alta, short 2 puts ATM, long 1 put baixa. Mesmo perfil da fly de call (aposta na faixa central).',
    build: (s) => [put(+1, 1, strike(s, 1.1)), put(-1, 2, strike(s, 1.0)), put(+1, 1, strike(s, 0.9))],
  },
  {
    id: 'broken_wing', name: 'Broken Wings (asa quebrada)', group: 'Borboletas',
    desc: 'Borboleta assimétrica: a asa de cima é mais larga (pula um strike). Geralmente montada por crédito, sem risco de um dos lados.',
    build: (s) => [call(+1, 1, strike(s, 1.0)), call(-1, 2, strike(s, 1.05)), call(+1, 1, strike(s, 1.15))],
  },
  // --- Calendars & diagonais (pernas com vencimentos diferentes) ---
  {
    id: 'pmcc', name: 'Homem pobre (PMCC)', group: 'Calendars & diagonais',
    desc: 'Poor Man\'s Covered Call: compra call ITM longa e vende call OTM curta. Simula a venda coberta com menos capital.',
    build: (s) => [
      { ...call(+1, 1, strike(s, 0.8)), tenor: '1Y' },
      { ...call(-1, 1, strike(s, 1.05)), tenor: '1M' },
    ],
  },
  {
    id: 'calendar_wings', name: 'Calendar Wings (duplo calendar)', group: 'Calendars & diagonais',
    desc: '[a confirmar] Duplo calendar: vende opções curtas e compra longas em strikes OTM dos dois lados (put e call).',
    build: (s) => [
      { ...put(-1, 1, strike(s, 0.95)), tenor: '1M' }, { ...put(+1, 1, strike(s, 0.95)), tenor: '3M' },
      { ...call(-1, 1, strike(s, 1.05)), tenor: '1M' }, { ...call(+1, 1, strike(s, 1.05)), tenor: '3M' },
    ],
  },
  // --- Avançadas (construção a confirmar) ---
  {
    id: 'atlas', name: 'Módulo de Atlas', group: 'Avançadas',
    desc: '[definição a confirmar] Estrutura de 4 pernas (condor de call) — envie os strikes/pernas exatos do Atlas p/ ajustar.',
    build: (s) => [
      call(+1, 1, strike(s, 0.95)), call(-1, 1, strike(s, 1.0)),
      call(-1, 1, strike(s, 1.05)), call(+1, 1, strike(s, 1.1)),
    ],
  },
  {
    id: 'booster_reverso', name: 'Booster Reverso', group: 'Avançadas',
    desc: '[a confirmar] Backspread de put: vende 1 put ATM e compra 2 puts OTM — baixista, lucro crescente na queda.',
    build: (s) => [put(-1, 1, strike(s, 1.0)), put(+1, 2, strike(s, 0.9))],
  },
  {
    id: 'booster_horizontal', name: 'Booster Horizontal', group: 'Avançadas',
    desc: '[a confirmar] Booster no tempo: vende 1 call curta ATM e compra 2 calls longas OTM (ratio calendar).',
    build: (s) => [
      { ...call(-1, 1, strike(s, 1.0)), tenor: '1M' },
      { ...call(+1, 2, strike(s, 1.05)), tenor: '3M' },
    ],
  },
  {
    id: 'covered_call', name: 'Venda coberta (Covered Call)', group: 'Com ativo',
    desc: 'Long no ativo e vende call OTM. Gera renda com o prêmio; limita o ganho acima do strike.',
    build: (s) => [spot(+1, 1), call(-1, 1, strike(s, 1.05))],
  },
  {
    id: 'protective_put', name: 'Protective Put', group: 'Com ativo',
    desc: 'Long no ativo e compra put OTM. Seguro contra queda; custa o prêmio da put.',
    build: (s) => [spot(+1, 1), put(+1, 1, strike(s, 0.95))],
  },
  {
    id: 'collar', name: 'Collar', group: 'Com ativo',
    desc: 'Long no ativo, compra put OTM e vende call OTM. Trava a faixa de resultado (proteção financiada).',
    build: (s) => [spot(+1, 1), put(+1, 1, strike(s, 0.95)), call(-1, 1, strike(s, 1.05))],
  },
]

// Valor de UMA perna no vencimento (intrínseco) e "hoje" (BS), no spot S.
// `lc` = contexto da perna { T, sigmaFn } (T e σ por perna → calendar spreads).
function valueAtExpiry(l, S) {
  if (l.kind === 'spot') return S
  return l.type === 'call' ? Math.max(S - l.K, 0) : Math.max(l.K - S, 0)
}
function valueNow(l, S, rd, rf, lc) {
  if (l.kind === 'spot') return S
  return gkPrice(S, l.K, lc.T, rd, rf, lc.sigmaFn(l.K), l.type)
}

// Curvas de P&L (vencimento e hoje) da estrutura ao longo de Sgrid.
// P&L desconta o custo de entrada (marcação no spot atual) automaticamente.
// `legCtx[i] = { T, sigmaFn }` fornece vencimento e vol de cada perna.
// `cashRate` (a.a.) remunera o caixa: o prêmio de entrada de cada perna é
// capitalizado até o seu vencimento (exp(cashRate·T)) na curva de vencimento —
// crédito recebido rende juros; débito financiado custa juros.
// Obs.: "no vencimento" soma o intrínseco de cada perna (aprox. p/ calendar).
export function structureCurves(legs, Sgrid, { spot: s0, rd, rf, cashRate = 0 }, legCtx) {
  const entry = legs.map((l, i) => l.side * l.qty * valueNow(l, s0, rd, rf, legCtx[i]))
  const carried = entry.map((e, i) => e * Math.exp(cashRate * legCtx[i].T))
  const netCost = entry.reduce((a, b) => a + b, 0)
  const netCostCarried = carried.reduce((a, b) => a + b, 0)

  const atExpiry = Sgrid.map((S) =>
    legs.reduce((acc, l, i) => acc + l.side * l.qty * valueAtExpiry(l, S) - carried[i], 0)
  )
  const now = Sgrid.map((S) =>
    legs.reduce((acc, l, i) => acc + l.side * l.qty * valueNow(l, S, rd, rf, legCtx[i]) - entry[i], 0)
  )

  // breakevens = trocas de sinal na curva de vencimento (interpolação linear)
  const breakevens = []
  for (let i = 1; i < Sgrid.length; i++) {
    const a = atExpiry[i - 1]
    const b = atExpiry[i]
    if ((a < 0 && b >= 0) || (a > 0 && b <= 0)) {
      const t = a / (a - b)
      breakevens.push(Sgrid[i - 1] + t * (Sgrid[i] - Sgrid[i - 1]))
    }
  }
  // Remuneração do caixa: quanto o prêmio líquido rendeu/custou de juros.
  // >0 rende (crédito), <0 custa (débito financiado).
  const cashInterest = -(netCostCarried - netCost)
  return { atExpiry, now, netCost, netCostCarried, cashInterest, breakevens }
}
