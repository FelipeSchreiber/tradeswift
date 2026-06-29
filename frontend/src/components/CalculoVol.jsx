import { useEffect, useState } from 'react'
import { api } from '../api.js'
import Plot from './Plot.jsx'

// Aba 2 — preços de opções observados → superfície de vol implícita por inversão
// de Black-Scholes / Garman-Kohlhagen.
export default function CalculoVol({ market, ds = { source: 'sim', underlying: 'BTCUSDT' } }) {
  const [data, setData] = useState(null)
  const [err, setErr] = useState(null)
  const [loading, setLoading] = useState(false)
  const [tenor, setTenor] = useState(null)

  const binance = ds.source === 'binance'

  useEffect(() => {
    let alive = true
    setLoading(true)
    setErr(null)
    setTenor(null)
    const req = binance ? api.binanceObservedSurface(ds.underlying) : api.observedVol(market)
    req
      .then((d) => {
        if (!alive) return
        setData(d)
        setTenor((t) => t ?? d.tenors[0])
      })
      .catch((e) => alive && setErr(e.message))
      .finally(() => alive && setLoading(false))
    return () => { alive = false }
  }, [market, binance, ds.underlying])

  if (err) return <div className="error">Erro: {err}</div>

  const surf = data && {
    type: 'surface',
    x: data.ks,
    y: data.Ts,
    z: data.z.map((row) => row.map((v) => v * 100)),
    colorscale: 'Viridis',
    colorbar: { title: 'IV %' },
  }
  const rows = data ? data.points.filter((p) => p.tenor === tenor) : []

  return (
    <div>
      <h2>
        Cálculo de vol · superfície observada (Black-Scholes)
        {binance && <span className="muted small"> · Binance {ds.underlying}</span>}
      </h2>

      {loading || !data ? (
        <div className="muted">Calculando superfície observada…</div>
      ) : (
        <>
          <Plot
            data={[surf]}
            layout={{
              height: 520, margin: { l: 0, r: 0, t: 10, b: 0 },
              scene: {
                xaxis: { title: 'k = ln(K/F)' },
                yaxis: { title: 'T (anos)' },
                zaxis: { title: 'IV observada (%)' },
              },
            }}
            style={{ height: 520 }}
          />

          <h3>Preços de opções → IV (por tenor)</h3>
          <div className="toolbar">
            <label className="field inline">
              <span>Tenor</span>
              <select value={tenor ?? ''} onChange={(e) => setTenor(e.target.value)}>
                {data.tenors.map((t) => (
                  <option key={t} value={t}>{t}</option>
                ))}
              </select>
            </label>
          </div>
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>tipo</th><th>k</th><th>strike K</th><th>preço</th><th>IV (%)</th>
                </tr>
              </thead>
              <tbody>
                {rows.map((p, i) => (
                  <tr key={i}>
                    <td>{p.option}</td>
                    <td>{p.k >= 0 ? `+${p.k.toFixed(3)}` : p.k.toFixed(3)}</td>
                    <td>{p.K.toFixed(4)}</td>
                    <td>{p.price.toFixed(5)}</td>
                    <td>{(p.iv * 100).toFixed(2)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </>
      )}
    </div>
  )
}
