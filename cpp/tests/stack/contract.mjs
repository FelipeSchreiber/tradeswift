import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { api } from '../../frontend/src/api.js'

assert.match(process.env.WEB_PORT || '', /^\d+$/, 'Run tests/stack/run.sh to create an isolated test stack')
const url = 'http://127.0.0.1:' + process.env.WEB_PORT
const request = globalThis.fetch
const routes = new Set()
globalThis.fetch = (path, options = {}) => {
  const target = new URL(path, url)
  assert.equal(target.origin, url)
  if (target.pathname.startsWith('/api/')) {
    const route = target.pathname
      .replace(/^\/api\/data\/dataset\/[^/]+\/[^/]+/, '/api/data/dataset/{owner_org}/{name}')
      .replace(/\/resource\/[^/]+\/preview$/, '/resource/{resource}/preview')
    routes.add((options.method || 'GET') + ' ' + route)
  }
  return request(target, { ...options, signal: AbortSignal.timeout(30000) })
}

async function json(path, body, status = 200) {
  const res = await fetch('/api/' + path, body === undefined ? {} : {
    method: 'POST', headers: {'Content-Type': 'application/json'}, body: JSON.stringify(body)
  })
  assert.equal(res.status, status, path)
  return res.json()
}

function compare(actual, expected, label, tolerance = 1e-12) {
  if (typeof expected === 'number') {
    assert.ok(Number.isFinite(actual) && Math.abs(actual - expected) <= tolerance,
      label + ': ' + actual + ' vs ' + expected)
  } else if (expected && typeof expected === 'object') {
    assert.equal(Array.isArray(actual), Array.isArray(expected), label)
    assert.deepEqual(Object.keys(actual).sort(), Object.keys(expected).sort(), label)
    for (const key of Object.keys(expected))
      compare(actual[key], expected[key], label + '.' + key, tolerance)
  } else assert.equal(actual, expected, label)
}

const fixture = name => JSON.parse(readFileSync(new URL(name, import.meta.url)))
const html = await (await fetch('/avaliacao/1_estrategia')).text()
assert.match(html, /<title>TradeSwift<\/title>/)
const entry = html.match(/src="(\/assets\/[^"]+\.js)"/)[1]
assert.match((await fetch(entry)).headers.get('content-type'), /javascript/)
assert.deepEqual(await json('health'), {status:'ok'})
for (const domain of ['portfolio','execution','research','intelligence'])
  assert.deepEqual(await json(domain + '/health'), {status:'stub'})

const {market, tenors} = await api.defaults()
const full = fixture('full-surface.json')
assert.deepEqual({market, tenors}, full.defaults)
compare(await api.surface(market), full.surface, 'backend.surface')
assert.equal((await json('defaults')).tenors.length, 8)
assert.equal((await json('surface', market)).points.length, 72)
assert.equal((await api.observedVol(market)).smile.length, 18)
const expected = fixture('interpolation.json')
for (const method of Object.keys(expected.labels)) {
  const result = await api.interpolation(market, '3M', .5, method)
  assert.equal(result.method, method)
  assert.deepEqual(result.labels, expected.labels)
  assert.deepEqual(result.svi, result.methods.svi)
  assert.deepEqual(result.sabr, result.methods.sabr)
  const fit = result.methods[method]
  assert.equal(fit.curve.length, 160)
  const sampled = {rmse:fit.rmse, curve:[0,1,40,79,120,159].map(i => fit.curve[i])}
  if ('params' in expected.fits[method]) sampled.params = fit.params
  const tolerance = method === 'svi' ? 1e-5 : method === 'sabr' ? 1e-7 : 1e-12
  compare(sampled, expected.fits[method], method, tolerance)
  const grid = result.surface.z.map(row => [0,13,25,38,49].map(i => row[i]))
  assert.equal(result.tenors.at(-1), '20Y')
  assert.equal(grid.length, 18)
  compare(grid, expected.grids[method], method + '.surface', tolerance)
}
assert.equal((await json('interpolation', {market})).tenors.length, 8)
assert.equal((await json('localvol/surface', market)).Ts.at(-1), 1)
const local = await api.localvolSurface(market, 'linear')
assert.equal(local.method, 'linear')
assert.equal(local.local.length, 35)
assert.equal(local.Ts.at(-1), 20)
assert.equal((await api.localvolDecompose(market, 'poly', 0, 25)).T, 20)
assert.ok((await api.localvolDecompose(market, 'poly', 0, .5)).w > 0)
assert.equal((await api.simulate(market, 'poly', .5, 128, 4)).paths.length, 4)
assert.ok((await api.price(market, 'put', 'american', .5, 5.4, 128, 'poly')).price > 0)
for (const {request, price, greeks} of Object.values(fixture('pricing-parity.json'))) {
  const {option, style, T, K, n_paths, method} = request
  compare(await api.price(market, option, style, T, K, n_paths, method), price, style + '.price', 1e-10)
  compare(await api.greeks(market, option, style, T, K, method), greeks, style + '.greeks', 1e-11)
}
assert.ok((await json('localvol/price', {n_paths:128})).price > 0)

assert.equal((await api.binanceStatus()).overall, true)
assert.equal((await api.binanceOptionsChain()).expiries.length, 4)
assert.equal((await api.binanceObservedSurface()).points.length, 36)
assert.equal((await api.binanceOptionsFit()).slices.length, 4)
assert.equal((await api.binanceLocalvolSurface('BTCUSDT', 'poly')).local.length, 30)
assert.ok((await api.binanceLocalvolDecompose('BTCUSDT', 'poly', 0, .25)).w > 0)
assert.equal((await api.binanceSimulate('BTCUSDT', 'poly', .25, 128, 4)).paths.length, 4)

const columns = ['fund','number','value','active','missing']
assert.deepEqual(await api.dataResourcePreview('acme', 'prices', 'bars', 2), {
  columns, rows: [['São Paulo', 7, .375, true, null], ['🌊', 8, null, false, null]],
  rowcount: 3, preview_rows: 2
})
assert.deepEqual(await api.dataResourcePreview('acme', 'prices', 'empty'), {
  columns, rows: [], rowcount: 0, preview_rows: 0
})

// Exercise writing as the runtime UID, then reading via the same proxy.
const ingest = await api.dataIngestBinance({symbol:'BTCUSDT', interval:'1d', limit:2})
assert.equal(ingest.rows, 2)
const dataset = ['binance','binance-btcusdt-1d']
assert.ok((await api.dataCatalog()).datasets.some(d => d.id === ingest.dataset_id))
assert.equal((await api.dataDataset(...dataset)).resources.length, 1)
assert.equal((await api.dataResourcePreview(...dataset, 'btcusdt-1d')).preview_rows, 2)

assert.ok((await json('evaluation/schema')).properties.returns)
assert.equal((await api.evaluationStrategies({pontos:60})).strategies.length, 3)
const fund = (await api.evaluationCvmFunds()).funds[0]
const strategy = await api.evaluationCvmFund(fund.cnpj)
assert.equal((await api.evaluateStrategy(strategy)).id, strategy.id)
assert.equal((await api.portfolioOptCatalog()).algorithms.length, 6)
assert.equal((await json('portfolio-opt/assets?n_assets=2&n=60')).assets.length, 2)
assert.equal((await api.portfolioOptimize({seed:7,n_assets:2,n:60})).results.length, 6)
assert.equal((await json('experimental/portfolio-opt/optimize', {
  returns:[[.01,.02],[-.01,.01],[.02,-.01],[0,.03]],algorithm:'equal_weight'
})).weights.length, 2)

assert.ok(Array.isArray((await api.hedgeFundTable()).data))
assert.ok(Object.keys((await api.topQuantFunds()).series).length > 0)
for (const read of [api.selectedQuantFunds,api.allQuantFunds,api.industryFunds,api.aumTimeSeries])
  assert.ok((await read()).series)
for (const [path, value] of Object.entries(fixture('expected.json')))
  compare(await json(path), value, path)
assert.equal((await api.valuationCompanies('Test Company')).total, 1)
await json('valuation-credito/companies?limit=1abc', undefined, 422)
await json('valuation-credito/balance-sheet', undefined, 422)
assert.equal((await api.cvmBalancosStatus()).state, 'idle')
// Reject invalid windows before the live CVM collector can start.
await assert.rejects(api.cvmBalancosPlan(0), /HTTP 422/)
await assert.rejects(api.cvmBalancosPull(21), /HTTP 422/)
assert.deepEqual([...routes].sort(), [
  ...fixture('routes.json'), 'POST /api/experimental/portfolio-opt/optimize'
].sort())
console.log('Passed ' + routes.size + ' distinct API routes through the production UI proxy')
