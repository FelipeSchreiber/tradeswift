import { useState } from 'react'
import { api } from '../api.js'
import Plot from './Plot.jsx'
import Doc from './Doc.jsx'

const METHOD_ORDER = ['linear', 'spline', 'poly', 'svi', 'sabr']
const METHOD_LABELS = {
  linear: 'Linear por partes', spline: 'Spline cúbico', poly: 'Polinomial (grau 2)',
  svi: 'SVI (Gatheral)', sabr: 'SABR (Hagan)',
}

// Aba 5 — simulação de Monte Carlo sob vol local: paths + densidade no vencimento.
export default function Simulacao({ market }) {
  const [method, setMethod] = useState('svi')
  const [T, setT] = useState(0.5)
  const [nPaths, setNPaths] = useState(20000)
  const [data, setData] = useState(null)
  const [err, setErr] = useState(null)
  const [loading, setLoading] = useState(false)

  const run = async () => {
    setLoading(true)
    setErr(null)
    try {
      const d = await api.simulate(market, method, T, nPaths, 80)
      setData(d)
    } catch (e) {
      setErr(e.message)
    } finally {
      setLoading(false)
    }
  }

  const pathTraces = data
    ? data.paths.map((p, i) => ({
        type: 'scatter', mode: 'lines', x: data.t, y: p,
        line: { width: 1, color: 'rgba(78,121,167,0.25)' },
        hoverinfo: 'skip', showlegend: false,
      }))
    : []

  return (
    <div>
      <h2>Simulação · Monte Carlo sob vol local</h2>
      <Doc title="Sobre · Etapa 5: Simulação">
        <p>
          Com a vol local σ<sub>LV</sub>(S, t) da etapa 4, simulamos trajetórias do log-spot por
          Euler-Maruyama sob a medida risk-neutral doméstica:
        </p>
        <div className="formula">
          d ln S = (r<sub>d</sub> − r<sub>f</sub> − ½σ<sub>LV</sub>²) dt + σ<sub>LV</sub>(S, t) dW
        </div>
        <p>
          O gráfico de <b>paths</b> mostra uma amostra das trajetórias; o de <b>densidade</b> mostra
          a distribuição de S<sub>T</sub> no vencimento (com cauda assimétrica vinda do skew). Troque
          a metodologia de interpolação para ver como ela molda a densidade terminal.
        </p>
      </Doc>

      <div className="toolbar">
        <label className="field inline">
          <span>Interpolação</span>
          <select value={method} onChange={(e) => setMethod(e.target.value)}>
            {METHOD_ORDER.map((m) => <option key={m} value={m}>{METHOD_LABELS[m]}</option>)}
          </select>
        </label>
        <label className="field inline">
          <span>T (anos)</span>
          <input type="number" step="0.05" min="0.05" max="1"
            value={T} onChange={(e) => setT(parseFloat(e.target.value))} />
        </label>
        <label className="field inline">
          <span>Caminhos MC</span>
          <select value={nPaths} onChange={(e) => setNPaths(parseInt(e.target.value))}>
            {[10000, 20000, 40000, 80000].map((n) => (
              <option key={n} value={n}>{n.toLocaleString()}</option>
            ))}
          </select>
        </label>
        <button className="primary" onClick={run} disabled={loading}>
          {loading ? 'Simulando…' : 'Simular'}
        </button>
      </div>

      {err && <div className="error">Erro: {err}</div>}

      {data && (
        <>
          <div className="metrics">
            <Metric label="E[S_T]" value={data.mean.toFixed(4)} />
            <Metric label="Forward F(T)" value={data.F.toFixed(4)} />
            <Metric label="desv-pad S_T" value={data.std.toFixed(4)} />
          </div>

          <h3>Trajetórias (amostra de {data.paths.length})</h3>
          <Plot
            data={pathTraces}
            layout={{
              height: 420, margin: { l: 50, r: 10, t: 10, b: 40 },
              xaxis: { title: 't (anos)' }, yaxis: { title: 'S(t)' },
            }}
            style={{ height: 420 }}
          />

          <h3>Densidade de S_T no vencimento</h3>
          <Plot
            data={[
              {
                type: 'bar', name: 'densidade MC',
                x: data.ST.x, y: data.ST.density,
                marker: { color: 'rgba(89,161,79,0.6)' },
              },
              {
                type: 'scatter', mode: 'lines', name: 'F(T)',
                x: [data.F, data.F], y: [0, Math.max(...data.ST.density)],
                line: { color: '#e15759', dash: 'dash' },
              },
            ]}
            layout={{
              height: 360, margin: { l: 50, r: 10, t: 10, b: 40 },
              xaxis: { title: 'S_T' }, yaxis: { title: 'densidade' },
            }}
            style={{ height: 360 }}
          />
        </>
      )}
    </div>
  )
}

function Metric({ label, value }) {
  return (
    <div className="metric">
      <span className="metric-label">{label}</span>
      <span className="metric-value">{value}</span>
    </div>
  )
}
