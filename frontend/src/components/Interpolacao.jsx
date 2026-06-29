import { useEffect, useState } from 'react'
import { api } from '../api.js'
import Plot from './Plot.jsx'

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
export default function Interpolacao({ market, ds = { source: 'sim' }, method = 'svi', setMethod }) {
  if (ds.source === 'binance') {
    return <BinanceSmileFit underlying={ds.underlying} method={method} setMethod={setMethod} />
  }
  return <InterpolacaoSimulado market={market} method={method} setMethod={setMethod} />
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
function InterpolacaoSimulado({ market, method, setMethod }) {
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
    <div>
      <h2>Interpolação do smile · 5 métodos</h2>

      <div className="toolbar">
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
        <label className="field inline">
          <span>Superfície (método)</span>
          <select value={method} onChange={(e) => setMethod && setMethod(e.target.value)}>
            {METHOD_ORDER.map((m) => (
              <option key={m} value={m}>{labels[m] ?? m}</option>
            ))}
          </select>
        </label>
        {loading && <span className="muted">ajustando…</span>}
      </div>

      {data && (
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
    </div>
  )
}
