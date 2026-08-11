import { useEffect, useMemo, useState } from 'react'
import { api } from '../api.js'
import Plot from './Plot.jsx'
import SubTabs from './SubTabs.jsx'
import { sviIV } from '../sviMath.js'
import { gkPrice } from '../lib/blackScholes.js'

const METHOD_ORDER = ['linear', 'spline', 'poly', 'svi', 'sabr']
const COLORS = {
  linear: '#e15759', spline: '#59a14f', poly: '#edc948',
  svi: '#4e79a7', sabr: '#b07aa1',
}
const METHOD_LABELS = {
  linear: 'Linear por partes', spline: 'Spline cúbico', poly: 'Polinomial (grau 2)',
  svi: 'SVI (Gatheral)', sabr: 'SABR (Hagan)',
}

// Aba 3 — interpolação/ajuste do smile.
//   • Simulado: cinco métodos sobre o slice escolhido + superfície.
//   • Binance: ajuste simples por vencimento, amostrado na grade de delta 10/25/50/75/90.
export default function Interpolacao({
  market, ds = { source: 'sim' }, method = 'svi', setMethod, views = [], view, onView,
}) {
  if (ds.source === 'binance') {
    // Ajuste Binance não tem sub-views por ora (uma tela só).
    return <BinanceSmileFit underlying={ds.underlying} method={method} setMethod={setMethod} />
  }
  return (
    <InterpolacaoSimulado
      market={market} method={method} setMethod={setMethod}
      views={views} view={view} onView={onView}
    />
  )
}

// ---------------------------------------------------------------------------
// Binance — ajuste do smile + pontos de delta 10/25/50/75/90 por vencimento
// ---------------------------------------------------------------------------
function BinanceSmileFit({ underlying, method, setMethod }) {
  const [data, setData] = useState(null)
  const [err, setErr] = useState(null)
  const [loading, setLoading] = useState(false)
  const [tenor, setTenor] = useState(null)

  // Binance: ajustes robustos primeiro (poly/spline). SVI/SABR podem falhar em
  // slices esparsos — o backend descarta o vencimento nesses casos.
  const fitMethod = method === 'linear' ? 'poly' : method

  useEffect(() => {
    let alive = true
    setLoading(true)
    setErr(null)
    setTenor(null)
    api
      .binanceOptionsFit(underlying, fitMethod)
      .then((d) => {
        if (!alive) return
        setData(d)
        setTenor((t) => t ?? d.slices[0]?.tenor ?? null)
      })
      .catch((e) => alive && setErr(e.message))
      .finally(() => alive && setLoading(false))
    return () => { alive = false }
  }, [underlying, fitMethod])

  if (err) return <div className="error">Erro: {err}</div>

  const slice = data?.slices.find((s) => s.tenor === tenor) ?? data?.slices[0]

  return (
    <div>
      <h2>Ajuste do smile · grade de delta (Binance {underlying})</h2>

      <div className="toolbar">
        <label className="field inline">
          <span>Método</span>
          <select value={fitMethod} onChange={(e) => setMethod && setMethod(e.target.value)}>
            {['poly', 'spline', 'svi', 'sabr'].map((m) => (
              <option key={m} value={m}>{METHOD_LABELS[m]}</option>
            ))}
          </select>
        </label>
        {data && (
          <label className="field inline">
            <span>Vencimento</span>
            <select value={tenor ?? ''} onChange={(e) => setTenor(e.target.value)}>
              {data.slices.map((s) => <option key={s.tenor} value={s.tenor}>{s.tenor}</option>)}
            </select>
          </label>
        )}
        {loading && <span className="muted">ajustando…</span>}
      </div>

      {slice && (
        <>
          <Plot
            data={[
              {
                type: 'scatter', mode: 'markers', name: 'Mercado (obs.)',
                x: slice.market.map((p) => p.k), y: slice.market.map((p) => p.iv * 100),
                marker: { size: 8, color: '#111' },
              },
              {
                type: 'scatter', mode: 'lines', name: METHOD_LABELS[fitMethod] ?? fitMethod,
                line: { color: COLORS[fitMethod] ?? '#4e79a7' },
                x: slice.curve.map((p) => p.k), y: slice.curve.map((p) => p.iv * 100),
              },
              {
                type: 'scatter', mode: 'markers+text', name: 'Δ 10/25/50/75/90',
                x: slice.delta_points.map((p) => p.k),
                y: slice.delta_points.map((p) => p.iv * 100),
                text: slice.delta_points.map((p) => `${Math.round(p.delta * 100)}Δ`),
                textposition: 'top center',
                marker: { size: 11, color: '#f28e2b', symbol: 'diamond' },
              },
            ]}
            layout={{
              height: 460,
              title: `Slice ${slice.tenor} · T=${slice.T.toFixed(3)}a · RMSE ${(slice.rmse * 1e4).toFixed(1)} bps`,
              margin: { l: 50, r: 10, t: 40, b: 45 },
              xaxis: { title: 'log-moneyness k = ln(K/F)' },
              yaxis: { title: 'vol implícita (%)' },
            }}
            style={{ height: 460 }}
          />

          <h3>Pontos de delta ajustados</h3>
          <div className="table-wrap">
            <table>
              <thead>
                <tr><th>delta</th><th>k</th><th>strike K</th><th>IV (%)</th></tr>
              </thead>
              <tbody>
                {slice.delta_points.map((p) => (
                  <tr key={p.delta}>
                    <td>{Math.round(p.delta * 100)}Δ</td>
                    <td>{p.k >= 0 ? `+${p.k.toFixed(3)}` : p.k.toFixed(3)}</td>
                    <td>{p.K.toLocaleString('en-US')}</td>
                    <td>{(p.iv * 100).toFixed(2)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          {slice.params && (
            <div className="card" style={{ maxWidth: 360, marginTop: 12 }}>
              <h4 style={{ color: COLORS[fitMethod] }}>{METHOD_LABELS[fitMethod]}</h4>
              <table className="kv">
                <tbody>
                  {Object.entries(slice.params).map(([k, v]) => (
                    <tr key={k}><td>{k}</td><td>{Number(v).toFixed(5)}</td></tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
          <p className="muted small">
            O método escolhido aqui alimenta a vol local (etapa 4) e a simulação (etapa 5).
          </p>
        </>
      )}
    </div>
  )
}

// ---------------------------------------------------------------------------
// Simulado — cinco métodos de interpolação/ajuste do smile (comportamento original)
// ---------------------------------------------------------------------------
function InterpolacaoSimulado({ market, method, setMethod, views = [], view, onView }) {
  const activeView = view ?? views[0]?.id

  return (
    <div>
      <h2>Interpolação do smile · 5 métodos</h2>
      <SubTabs tabs={views} active={activeView} onSelect={onView} />
      {activeView === 'svi_lab' ? (
        <SviLab market={market} />
      ) : (
        <SmileESuperficie market={market} method={method} setMethod={setMethod} view={activeView} />
      )}
    </div>
  )
}

// Sub-abas "Smile" e "Superfície ajustada" — compartilham o mesmo ajuste.
function SmileESuperficie({ market, method, setMethod, view }) {
  const [tenor, setTenor] = useState('3M')
  const [beta, setBeta] = useState(0.5)
  const [data, setData] = useState(null)
  const [err, setErr] = useState(null)
  const [loading, setLoading] = useState(false)

  useEffect(() => {
    let alive = true
    setLoading(true)
    setErr(null)
    api
      .interpolation(market, tenor, beta, method)
      .then((d) => alive && setData(d))
      .catch((e) => alive && setErr(e.message))
      .finally(() => alive && setLoading(false))
    return () => { alive = false }
  }, [market, tenor, beta, method])

  if (err) return <div className="error">Erro: {err}</div>

  const tenors = data?.tenors ?? ['1W', '1M', '2M', '3M', '6M', '9M', '1Y']
  const labels = data?.labels ?? {}

  return (
    <>
      <div className="toolbar">
        {view === 'smile' && (
          <>
            <label className="field inline">
              <span>Tenor (slice)</span>
              <select value={tenor} onChange={(e) => setTenor(e.target.value)}>
                {tenors.map((t) => <option key={t} value={t}>{t}</option>)}
              </select>
            </label>
            <label className="field inline">
              <span>SABR β: {beta.toFixed(2)}</span>
              <input type="range" min="0" max="1" step="0.05"
                value={beta} onChange={(e) => setBeta(parseFloat(e.target.value))} />
            </label>
          </>
        )}
        {view === 'superficie' && (
          <label className="field inline">
            <span>Superfície (método)</span>
            <select value={method} onChange={(e) => setMethod && setMethod(e.target.value)}>
              {METHOD_ORDER.map((m) => (
                <option key={m} value={m}>{labels[m] ?? m}</option>
              ))}
            </select>
          </label>
        )}
        {loading && <span className="muted">ajustando…</span>}
      </div>

      {data && view === 'smile' && (
        <>
          <Plot
            data={[
              {
                type: 'scatter', mode: 'markers', name: 'Mercado (obs.)',
                x: data.market.map((p) => p.k), y: data.market.map((p) => p.iv * 100),
                marker: { size: 9, color: '#111' },
              },
              ...METHOD_ORDER.map((m) => ({
                type: 'scatter', mode: 'lines', name: labels[m] ?? m,
                line: { color: COLORS[m] },
                x: data.methods[m].curve.map((p) => p.k),
                y: data.methods[m].curve.map((p) => p.iv * 100),
              })),
            ]}
            layout={{
              height: 460,
              title: `Slice ${data.tenor} · T=${data.T.toFixed(3)}a · F=${data.F.toFixed(4)}`,
              margin: { l: 50, r: 10, t: 40, b: 45 },
              xaxis: { title: 'log-moneyness k = ln(K/F)' },
              yaxis: { title: 'vol implícita (%)' },
            }}
            style={{ height: 460 }}
          />

          <div className="cards">
            {METHOD_ORDER.map((m) => (
              <div key={m} className="card">
                <h4 style={{ color: COLORS[m] }}>{labels[m] ?? m}</h4>
                {data.methods[m].params ? (
                  <table className="kv">
                    <tbody>
                      {Object.entries(data.methods[m].params).map(([k, v]) => (
                        <tr key={k}><td>{k}</td><td>{Number(v).toFixed(5)}</td></tr>
                      ))}
                    </tbody>
                  </table>
                ) : (
                  <p className="muted small">não-paramétrico</p>
                )}
                <div className="rmse">RMSE: <b>{(data.methods[m].rmse * 1e4).toFixed(2)} bps</b></div>
              </div>
            ))}
          </div>
        </>
      )}

      {data && view === 'superficie' && (
        <>
          <h3>Superfície ajustada · {labels[method] ?? method}</h3>
          <Plot
            data={[{
              type: 'surface', x: data.surface.ks, y: data.surface.Ts,
              z: data.surface.z.map((row) => row.map((v) => v * 100)),
              colorscale: 'Cividis', colorbar: { title: 'vol %' },
            }]}
            layout={{
              height: 500, margin: { l: 0, r: 0, t: 10, b: 0 },
              scene: {
                xaxis: { title: 'k' }, yaxis: { title: 'T (anos)' },
                zaxis: { title: 'vol (%)' },
              },
            }}
            style={{ height: 500 }}
          />
        </>
      )}
    </>
  )
}

// ---------------------------------------------------------------------------
// SVI Lab — o usuário escolhe o tenor e arrasta os 5 parâmetros SVI (raw) para
// ver, em tempo real, o smile e a dinâmica de precificação (Garman-Kohlhagen).
// Parte do ajuste SVI do backend como ponto de partida de cada slice.
// ---------------------------------------------------------------------------
// Cada slider abre uma janela ESTREITA em torno do valor ajustado (zoom alto),
// para que um arrasto pequeno mude pouco a curva. Os limites são derivados do
// ajuste do slice: [fit - span, fit + span], respeitando os bounds do SVI.
const SVI_SLIDERS = [
  { key: 'a', label: 'a · nível', span: 0.025, step: 0.0005, lo: -1, hi: 1 },
  { key: 'b', label: 'b · inclinação', span: 0.2, step: 0.002, lo: 1e-6, hi: 5 },
  { key: 'rho', label: 'ρ · assimetria', span: 0.03, step: 0.0005, lo: -0.999, hi: 0.999 },
  { key: 'm', label: 'm · deslocamento', span: 0.1, step: 0.001, lo: -1, hi: 1 },
  { key: 'sigma', label: 'σ · curvatura', span: 0.015, step: 0.0005, lo: 1e-4, hi: 2 },
]

// Janela [min, max] do slider, centrada no ajuste e presa aos bounds válidos.
function sviWindow(s, center) {
  return {
    min: Math.max(s.lo, center - s.span),
    max: Math.min(s.hi, center + s.span),
  }
}

function SviLab({ market }) {
  const [tenor, setTenor] = useState('3M')
  const [data, setData] = useState(null)
  const [err, setErr] = useState(null)
  const [loading, setLoading] = useState(false)
  const [params, setParams] = useState(null)
  const [fitted, setFitted] = useState(null)

  // Puxa o slice + ajuste SVI do backend; usa os params ajustados como ponto de
  // partida dos sliders. β é irrelevante aqui (não usamos SABR).
  useEffect(() => {
    let alive = true
    setLoading(true)
    setErr(null)
    api
      .interpolation(market, tenor, 0.5, 'svi')
      .then((d) => {
        if (!alive) return
        setData(d)
        const p = d.methods?.svi?.params ?? null
        setFitted(p)
        setParams(p)
      })
      .catch((e) => alive && setErr(e.message))
      .finally(() => alive && setLoading(false))
    return () => { alive = false }
  }, [market, tenor])

  // Grade de k para curva e strikes de precificação, com base no slice observado.
  const grid = useMemo(() => {
    if (!data) return { ks: [], strikes: [] }
    const ks = data.market.map((p) => p.k)
    const lo = Math.min(...ks) - 0.02
    const hi = Math.max(...ks) + 0.02
    const fine = Array.from({ length: 121 }, (_, i) => lo + ((hi - lo) * i) / 120)
    return { ks: fine, strikes: ks }
  }, [data])

  if (err) return <div className="error">Erro: {err}</div>

  const T = data?.T ?? 0
  const F = data?.F ?? 0
  const { spot, rd, rf } = market
  const tenors = data?.tenors ?? ['1W', '1M', '2M', '3M', '6M', '9M', '1Y']

  // Curva SVI viva a partir dos sliders + linha ajustada de referência.
  const liveCurve = params ? grid.ks.map((k) => sviIV(k, T, params) * 100) : []
  const fitCurve = fitted ? grid.ks.map((k) => sviIV(k, T, fitted) * 100) : []

  // Tabela de preços: strikes observados, IV do SVI atual, preço GK OTM.
  const priceRows = params
    ? grid.strikes.map((k) => {
        const K = F * Math.exp(k)
        const iv = sviIV(k, T, params)
        const option = k < 0 ? 'put' : 'call'
        return { k, K, iv, option, price: gkPrice(spot, K, T, rd, rf, iv, option) }
      })
    : []

  return (
    <>
      <div className="toolbar">
        <label className="field inline">
          <span>Tenor</span>
          <select value={tenor} onChange={(e) => setTenor(e.target.value)}>
            {tenors.map((t) => <option key={t} value={t}>{t}</option>)}
          </select>
        </label>
        {data && (
          <span className="muted small">T={T.toFixed(3)}a · F={F.toFixed(4)}</span>
        )}
        {loading && <span className="muted">ajustando…</span>}
        {fitted && (
          <button className="btn-small" onClick={() => setParams(fitted)}>↺ Reset ajuste</button>
        )}
      </div>

      {params && (
        <>
          <div className="svi-params">
            {SVI_SLIDERS.map((s) => {
              const { min, max } = sviWindow(s, fitted[s.key])
              return (
                <label key={s.key} className="svi-param">
                  <span className="svi-param-head">
                    <code>{s.label}</code>
                    <span>{params[s.key].toFixed(4)}</span>
                  </span>
                  <input
                    type="range"
                    min={min} max={max} step={s.step}
                    value={params[s.key]}
                    onChange={(e) =>
                      setParams((p) => ({ ...p, [s.key]: parseFloat(e.target.value) }))
                    }
                  />
                  <span className="svi-param-range muted small">
                    {min.toFixed(4)} … {max.toFixed(4)}
                  </span>
                </label>
              )
            })}
          </div>

          <Plot
            data={[
              {
                type: 'scatter', mode: 'markers', name: 'Mercado (obs.)',
                x: data.market.map((p) => p.k), y: data.market.map((p) => p.iv * 100),
                marker: { size: 9, color: '#111' },
              },
              {
                type: 'scatter', mode: 'lines', name: 'SVI ajustado',
                x: grid.ks, y: fitCurve,
                line: { color: '#9aa0a6', dash: 'dot' },
              },
              {
                type: 'scatter', mode: 'lines', name: 'SVI (sliders)',
                x: grid.ks, y: liveCurve,
                line: { color: COLORS.svi, width: 3 },
              },
            ]}
            layout={{
              height: 440,
              title: `SVI · slice ${data.tenor}`,
              margin: { l: 50, r: 10, t: 40, b: 45 },
              xaxis: { title: 'log-moneyness k = ln(K/F)' },
              yaxis: { title: 'vol implícita (%)' },
            }}
            style={{ height: 440 }}
          />

          <h3>Dinâmica de precificação · Garman-Kohlhagen (OTM)</h3>
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>tipo</th><th>k</th><th>strike K</th><th>IV SVI (%)</th><th>preço</th>
                </tr>
              </thead>
              <tbody>
                {priceRows.map((p, i) => (
                  <tr key={i}>
                    <td>{p.option}</td>
                    <td>{p.k >= 0 ? `+${p.k.toFixed(3)}` : p.k.toFixed(3)}</td>
                    <td>{p.K.toFixed(4)}</td>
                    <td>{(p.iv * 100).toFixed(2)}</td>
                    <td>{p.price.toFixed(5)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </>
      )}
    </>
  )
}
