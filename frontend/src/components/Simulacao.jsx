import { useState } from 'react'
import { api } from '../api.js'
import Plot from './Plot.jsx'

const METHOD_ORDER = ['linear', 'spline', 'poly', 'svi', 'sabr']
const METHOD_LABELS = {
  linear: 'Linear por partes', spline: 'Spline cúbico', poly: 'Polinomial (grau 2)',
  svi: 'SVI (Gatheral)', sabr: 'SABR (Hagan)',
}

// Modelos de simulação disponíveis. `local_vol` é o Monte Carlo sob vol local
// (comportamento histórico); GBM e SLV são as novas opções. A vol local só é
// usada por `local_vol` e `slv` — por isso o combobox de Interpolação some no GBM.
const MODEL_ORDER = ['local_vol', 'gbm', 'slv']
const MODEL_LABELS = {
  local_vol: 'Vol Local (Dupire)',
  gbm: 'GBM (vol constante)',
  slv: 'SLV (vol local × Heston)',
}

// '' -> undefined (usa default do backend, derivado da vol ATM); senão float.
const num = (s) => {
  if (s === '' || s == null) return undefined
  const v = parseFloat(s)
  return Number.isNaN(v) ? undefined : v
}

// Aba 5 — simulação de Monte Carlo: escolha do modelo + paths + densidade no vencimento.
export default function Simulacao({
  market, ds = { source: 'sim', underlying: 'BTCUSDT' }, method = 'svi', setMethod,
}) {
  const [model, setModel] = useState('local_vol')
  const [T, setT] = useState(0.5)
  const [nPaths, setNPaths] = useState(20000)
  // Parâmetros não estimados (vazio = default do ATM). Vols entram como vol e são
  // convertidas em variância antes de enviar.
  const [sigmaVol, setSigmaVol] = useState('') // GBM: σ
  const [vol0, setVol0] = useState('')         // SLV: √v₀ (vol inicial)
  const [kappa, setKappa] = useState('')       // SLV: κ
  const [volLR, setVolLR] = useState('')       // SLV: √θ (vol de longo prazo)
  const [xi, setXi] = useState('')             // SLV: ξ (vol-of-vol)
  const [rho, setRho] = useState('')           // SLV: ρ
  const [data, setData] = useState(null)
  const [err, setErr] = useState(null)
  const [loading, setLoading] = useState(false)

  const binance = ds.source === 'binance'

  const buildParams = () => {
    if (model === 'gbm') return { sigma: num(sigmaVol) }
    if (model === 'slv') {
      const v0 = num(vol0)
      const th = num(volLR)
      return {
        v0: v0 != null ? v0 * v0 : undefined,
        theta: th != null ? th * th : undefined,
        kappa: num(kappa), xi: num(xi), rho: num(rho),
      }
    }
    return {}
  }

  const run = async () => {
    setLoading(true)
    setErr(null)
    try {
      const params = buildParams()
      const d = binance
        ? await api.binanceSimulate(ds.underlying, method, T, nPaths, 80, model, params)
        : await api.simulate(market, method, T, nPaths, 80, model, params)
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
      <h2>Simulação · {MODEL_LABELS[model]}</h2>

      <div className="toolbar">
        <label className="field inline">
          <span>Modelo</span>
          <select value={model} onChange={(e) => setModel(e.target.value)}>
            {MODEL_ORDER.map((m) => <option key={m} value={m}>{MODEL_LABELS[m]}</option>)}
          </select>
        </label>
        {model !== 'gbm' && (
          <label className="field inline">
            <span>Interpolação</span>
            <select value={method} onChange={(e) => setMethod && setMethod(e.target.value)}>
              {METHOD_ORDER.map((m) => <option key={m} value={m}>{METHOD_LABELS[m]}</option>)}
            </select>
          </label>
        )}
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

      {/* Parâmetros não estimados do modelo (vazio = usar vol ATM/defaults). */}
      {model === 'gbm' && (
        <div className="toolbar">
          <ParamField label="σ (vol)" value={sigmaVol} onChange={setSigmaVol}
            step="0.01" placeholder="ATM" />
        </div>
      )}
      {model === 'slv' && (
        <div className="toolbar">
          <ParamField label="√v₀ (vol inicial)" value={vol0} onChange={setVol0}
            step="0.01" placeholder="ATM" />
          <ParamField label="√θ (vol L.P.)" value={volLR} onChange={setVolLR}
            step="0.01" placeholder="ATM" />
          <ParamField label="κ (reversão)" value={kappa} onChange={setKappa}
            step="0.1" placeholder="2.0" />
          <ParamField label="ξ (vol-of-vol)" value={xi} onChange={setXi}
            step="0.1" placeholder="0.5" />
          <ParamField label="ρ (correl.)" value={rho} onChange={setRho}
            step="0.05" placeholder="-0.5" />
        </div>
      )}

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

// Input numérico de parâmetro de modelo; vazio = default do backend (vol ATM).
function ParamField({ label, value, onChange, step, placeholder }) {
  return (
    <label className="field inline">
      <span>{label}</span>
      <input type="number" step={step} placeholder={placeholder}
        value={value} onChange={(e) => onChange(e.target.value)} />
    </label>
  )
}
