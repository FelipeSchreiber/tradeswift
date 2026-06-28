import { useEffect, useState } from 'react'
import { api } from '../api.js'
import Plot from './Plot.jsx'
import Doc from './Doc.jsx'

const METHOD_ORDER = ['linear', 'spline', 'poly', 'svi', 'sabr']
const COLORS = {
  linear: '#e15759', spline: '#59a14f', poly: '#edc948',
  svi: '#4e79a7', sabr: '#b07aa1',
}

// Aba 3 — cinco métodos de interpolação/ajuste do smile.
export default function Interpolacao({ market }) {
  const [tenor, setTenor] = useState('3M')
  const [beta, setBeta] = useState(0.5)
  const [method, setMethod] = useState('svi') // método da superfície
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
      <Doc title="Sobre · Etapa 3: Interpolação">
        <p>
          Os pontos de mercado (etapa 2) são discretos; para Dupire e precificação precisamos de
          uma curva <b>contínua</b> iv(k) por slice. Comparamos cinco métodos:
        </p>
        <ul className="muted">
          <li><b>Linear por partes</b> — interpolação simples, sem extrapolação (flat nas pontas).</li>
          <li><b>Spline cúbico</b> — suave (C²), pode oscilar nas bordas.</li>
          <li><b>Polinomial (grau 2)</b> — captura nível/skew/curvatura, robusto e rígido.</li>
          <li><b>SVI</b> (Gatheral) — paramétrico em variância total, sem arbitragem se bem ajustado.</li>
          <li><b>SABR</b> (Hagan) — modelo de vol estocástica, β fixo, ajusta α, ρ, ν.</li>
        </ul>
        <div className="formula">w(k) = σ²(k)·T &nbsp;·&nbsp; k = ln(K/F) &nbsp;·&nbsp; RMSE medido em pontos de vol.</div>
      </Doc>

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
          <select value={method} onChange={(e) => setMethod(e.target.value)}>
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
