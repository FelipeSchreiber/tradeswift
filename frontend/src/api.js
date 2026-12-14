// Acesso à API pelo proxy de mesma origem em /api.

async function post(path, body) {
  const res = await fetch(path, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body ?? {})
  })
  if (!res.ok) throw new Error(`${path} -> HTTP ${res.status}`)
  return res.json()
}

async function get(path) {
  const res = await fetch(path)
  if (!res.ok) throw new Error(`${path} -> HTTP ${res.status}`)
  return res.json()
}

export const api = {
  defaults: () => get('/api/defaults?profile=backend'),
  surface: (market) => post('/api/surface?profile=backend', market),
  observedVol: (market) => post('/api/observed-vol', market),
  interpolation: (market, tenor, beta, method) =>
    post('/api/interpolation', { market, tenor, beta, method }),
  localvolSurface: (market, method) =>
    post('/api/localvol/surface', { market, method }),
  localvolDecompose: (market, method, k, T) =>
    post('/api/localvol/decompose', { market, method, k, T }),
  simulate: (market, method, T, n_paths, n_keep, model = 'local_vol', params = {}) =>
    post('/api/simulate', { market, method, T, n_paths, n_keep, model, ...params }),
  price: (market, option, style, T, K, n_paths, method) =>
    post('/api/price', { market, option, style, T, K, n_paths, method }),
  greeks: (market, option, style, T, K, method) =>
    post('/api/greeks', { market, option, style, T, K, method }),
  binanceOptionsChain: (underlying = 'BTCUSDT') =>
    get(`/api/binance/options/chain?underlying=${underlying}`),
  binanceObservedSurface: (underlying = 'BTCUSDT') =>
    get(`/api/binance/options/surface?underlying=${underlying}`),
  binanceOptionsFit: (underlying = 'BTCUSDT', method = 'poly') =>
    get(`/api/binance/options/fit?underlying=${underlying}&method=${method}`),
  binanceLocalvolSurface: (underlying, method) =>
    post('/api/binance/localvol/surface', { underlying, method }),
  binanceLocalvolDecompose: (underlying, method, k, T) =>
    post('/api/binance/localvol/decompose', { underlying, method, k, T }),
  binanceSimulate: (underlying, method, T, n_paths, n_keep, model = 'local_vol', params = {}) =>
    post('/api/binance/simulate', { underlying, method, T, n_paths, n_keep, model, ...params }),
  binanceStatus: () => get('/api/binance/status'),
  // Catálogo CKAN (Get Data → pipe de dados)
  dataCatalog: () => get('/api/data/catalog'),
  dataDataset: (org, name) =>
    get(`/api/data/dataset/${encodeURIComponent(org)}/${encodeURIComponent(name)}`),
  dataResourcePreview: (org, name, resource, limit = 20) =>
    get(`/api/data/dataset/${encodeURIComponent(org)}/${encodeURIComponent(name)}/resource/${encodeURIComponent(resource)}/preview?limit=${limit}`),
  dataIngestBinance: (body) => post('/api/data/ingest/binance', body),
  evaluationStrategies: ({ pontos, mu, sigma } = {}) => {
    const qs = new URLSearchParams()
    if (pontos != null) qs.set('pontos', pontos)
    if (mu != null) qs.set('mu', mu)
    if (sigma != null) qs.set('sigma', sigma)
    const q = qs.toString()
    return get(`/api/evaluation/strategies${q ? `?${q}` : ''}`)
  },
  evaluateStrategy: (strategy) => post('/api/evaluation/evaluate', strategy),
  // Fundos CVM — nova dimensão de objeto-estratégia (retornos = variação da cota)
  evaluationCvmFunds: (q = '') =>
    get(`/api/evaluation/cvm-funds?q=${encodeURIComponent(q)}`),
  evaluationCvmFund: (cnpj) =>
    get(`/api/evaluation/cvm-fund?cnpj=${encodeURIComponent(cnpj)}`),
  // Otimização de portfólio — comparação de algoritmos
  portfolioOptCatalog: () => get('/api/portfolio-opt/catalog'),
  portfolioOptimize: (body) => post('/api/portfolio-opt/optimize', body),
  hedgeFundTable: () => get('/api/hedge-funds/fund-table'),
  topQuantFunds: () => get('/api/hedge-funds/top-quant-funds'),
  selectedQuantFunds: () => get('/api/hedge-funds/selected-quant-funds'),
  allQuantFunds: () => get('/api/hedge-funds/all-quant-funds'),
  industryFunds: () => get('/api/hedge-funds/industry-funds'),
  aumTimeSeries: () => get('/api/hedge-funds/aum-time-series'),
  // Setores > Indústria de Fundos
  setoresAumPorCategoria: () => get('/api/setores/industria-fundos/aum-por-categoria'),
  // Valuation e Crédito — balanços CVM de companhias abertas
  valuationCompanies: (q = '', limit = 300) =>
    get(`/api/valuation-credito/companies?q=${encodeURIComponent(q)}&limit=${limit}`),
  valuationBalanceSheet: (cdCvm, scope = 'con') =>
    get(`/api/valuation-credito/balance-sheet?cd_cvm=${encodeURIComponent(cdCvm)}&scope=${scope}`),
  // IBOV — composição do índice × balanços CVM
  ibovComposition: () => get('/api/ibov/composition'),
  ibovAnalytics: () => get('/api/ibov/analytics'),
  // Other Data — coleta dos balanços CVM (DFP + ITR) em background
  cvmBalancosStatus: () => get('/api/other-data/cvm-balancos/status'),
  cvmBalancosPlan: (years = 5) => get(`/api/other-data/cvm-balancos/plan?years=${years}`),
  cvmBalancosPull: (years = 5) => post('/api/other-data/cvm-balancos/pull', { years })
}
