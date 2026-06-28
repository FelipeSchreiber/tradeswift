import { useEffect, useState } from 'react'
import { api } from '../api.js'
import Plot from './Plot.jsx'

export default function Interpolacao({ market }) {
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
      .interpolation(market, tenor, beta)
      .then((d) => alive && setData(d))
      .catch((e) => alive && setErr(e.message))
      .finally(() => alive && setLoading(false))
    return () => {
      alive = false
    }
  }, [market, tenor, beta])

  if (err) return <div className="error">Erro: {err}</div>

  const tenors = data?.tenors ?? ['1W', '1M', '2M', '3M', '6M', '9M', '1Y']

  return (
    <div>
      <h2>Interpolacao do smile · SVI e SABR</h2>

      <div className="toolbar">
        <label className="field inline">
          <span>Tenor</span>
          <select value={tenor} onChange={(e) => setTenor(e.target.value)}>
            {tenors.map((t) => (
              <option key={t} value={t}>{t}</option>
            ))}
          </select>
        </label>
        <label className="field inline">
          <span>SABR β: {beta.toFixed(2)}</span>
          <input
            type="range" min="0" max="1" step="0.05"
            value={beta} onChange={(e) => setBeta(parseFloat(e.target.value))}
          />
        </label>
        {loading && <span className="muted">ajustando…</span>}
      </div>

      {data && (
        <>
          <Plot
            data={[
              {
                type: 'scatter', mode: 'markers', name: 'Mercado (sim.)',
                x: data.market.map((p) => p.k), y: data.market.map((p) => p.iv * 100),
                marker: { size: 9, color: '#111' }
              },
              {
                type: 'scatter', mode: 'lines', name: 'SVI',
                x: data.svi.curve.map((p) => p.k), y: data.svi.curve.map((p) => p.iv * 100)
              },
              {
                type: 'scatter', mode: 'lines', name: 'SABR',
                x: data.sabr.curve.map((p) => p.k), y: data.sabr.curve.map((p) => p.iv * 100)
              }
            ]}
            layout={{
              height: 440,
              title: `Slice ${data.tenor} · T=${data.T.toFixed(3)}a · F=${data.F.toFixed(4)}`,
              margin: { l: 50, r: 10, t: 40, b: 45 },
              xaxis: { title: 'log-moneyness k = ln(K/F)' },
              yaxis: { title: 'vol implicita (%)' }
            }}
            style={{ height: 440 }}
          />

          <div className="cards">
            <ParamCard title="SVI (raw, Gatheral)" params={data.svi.params} rmse={data.svi.rmse} />
            <ParamCard title="SABR (Hagan)" params={data.sabr.params} rmse={data.sabr.rmse} />
          </div>

          <h3>Superficie SVI ajustada (todos os slices)</h3>
          <Plot
            data={[
              {
                type: 'surface', x: data.surface.ks, y: data.surface.Ts,
                z: data.surface.z.map((row) => row.map((v) => v * 100)),
                colorscale: 'Cividis', colorbar: { title: 'vol %' }
              }
            ]}
            layout={{
              height: 500, margin: { l: 0, r: 0, t: 10, b: 0 },
              scene: {
                xaxis: { title: 'k' }, yaxis: { title: 'T (anos)' },
                zaxis: { title: 'vol SVI (%)' }
              }
            }}
            style={{ height: 500 }}
          />
        </>
      )}
    </div>
  )
}

function ParamCard({ title, params, rmse }) {
  return (
    <div className="card">
      <h4>{title}</h4>
      <table className="kv">
        <tbody>
          {Object.entries(params).map(([k, v]) => (
            <tr key={k}>
              <td>{k}</td>
              <td>{Number(v).toFixed(5)}</td>
            </tr>
          ))}
        </tbody>
      </table>
      <div className="rmse">RMSE: <b>{(rmse * 1e4).toFixed(2)} bps</b></div>
    </div>
  )
}
