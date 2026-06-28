// Helpers de acesso a API FastAPI (proxy /api -> :8000 via vite.config.js)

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
  defaults: () => get('/api/defaults'),
  surface: (market) => post('/api/surface', market),
  interpolation: (market, tenor, beta) =>
    post('/api/interpolation', { market, tenor, beta }),
  localvolSurface: (market) => post('/api/localvol/surface', market),
  price: (market, option, T, K, n_paths) =>
    post('/api/localvol/price', { market, option, T, K, n_paths }),
  hedgeFundTable: () => get('/api/hedge-funds/fund-table'),
  topQuantFunds: () => get('/api/hedge-funds/top-quant-funds'),
  selectedQuantFunds: () => get('/api/hedge-funds/selected-quant-funds'),
  allQuantFunds: () => get('/api/hedge-funds/all-quant-funds'),
  industryFunds: () => get('/api/hedge-funds/industry-funds'),
  aumTimeSeries: () => get('/api/hedge-funds/aum-time-series')
}
