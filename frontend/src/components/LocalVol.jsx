import { useEffect, useState } from 'react'
import { api } from '../api.js'
import Plot from './Plot.jsx'

const METHOD_ORDER = ['linear', 'spline', 'poly', 'svi', 'sabr']
const METHOD_LABELS = {
  linear: 'Linear por partes', spline: 'Spline cúbico', poly: 'Polinomial (grau 2)',
  svi: 'SVI (Gatheral)', sabr: 'SABR (Hagan)',
}

// Aba 4 — vol local de Dupire derivada da interpolação escolhida.
export default function LocalVol({
  market, ds = { source: 'sim', underlying: 'BTCUSDT' }, method = 'svi', setMethod,
}) {
  const [surf, setSurf] = useState(null)
  const [err, setErr] = useState(null)
  const [loading, setLoading] = useState(false)

  const binance = ds.source === 'binance'

  useEffect(() => {
    let alive = true
    setLoading(true)
    setErr(null)
    const req = binance
      ? api.binanceLocalvolSurface(ds.underlying, method)
      : api.localvolSurface(market, method)
    req
      .then((d) => alive && setSurf(d))
      .catch((e) => alive && setErr(e.message))
      .finally(() => alive && setLoading(false))
    return () => { alive = false }
  }, [market, method, binance, ds.underlying])

  if (err) return <div className="error">Erro: {err}</div>

  return (
    <div>
      <h2>Calculadora LV · vol local de Dupire (Gatheral)</h2>

      <div className="toolbar">
        <label className="field inline">
          <span>Interpolação base</span>
          <select value={method} onChange={(e) => setMethod && setMethod(e.target.value)}>
            {METHOD_ORDER.map((m) => (
              <option key={m} value={m}>{METHOD_LABELS[m]}</option>
            ))}
          </select>
        </label>
        {loading && <span className="muted">calculando…</span>}
      </div>

      {loading || !surf ? (
        <div className="muted">Calculando superfície de vol local…</div>
      ) : (
        <>
          <Plot
            data={[
              {
                type: 'surface', name: 'local vol', x: surf.ks, y: surf.Ts,
                z: surf.local.map((row) => row.map((v) => v * 100)),
                colorscale: 'Inferno', colorbar: { title: 'LV %' },
              },
              {
                type: 'surface', name: 'implied vol', x: surf.ks, y: surf.Ts,
                z: surf.implied.map((row) => row.map((v) => v * 100)),
                colorscale: 'Blues', opacity: 0.4, showscale: false,
              },
            ]}
            layout={{
              height: 540, margin: { l: 0, r: 0, t: 10, b: 0 },
              scene: {
                xaxis: { title: 'k = ln(K/F)' }, yaxis: { title: 'T (anos)' },
                zaxis: { title: 'vol (%)' },
              },
            }}
            style={{ height: 540 }}
          />
          <p className="muted small">
            Superfície sólida = vol local (Gatheral); superfície azul translúcida = vol implícita.
            A vol local é alimentada à simulação (etapa 5) e à precificação (etapa 6).
          </p>
        </>
      )}
    </div>
  )
}
