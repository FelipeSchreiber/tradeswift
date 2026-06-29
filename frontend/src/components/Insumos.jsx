import { useEffect, useState } from 'react'
import { api } from '../api.js'
import Plot from './Plot.jsx'
import OptionsChain from './OptionsChain.jsx'

export default function Insumos({ market, ds = { source: 'sim', underlying: 'BTCUSDT' } }) {
  // Modo Binance: os insumos são os PREÇOS reais (cadeia de opções), sem
  // superfície — a superfície de vol é construída na etapa 2 (Cálculo de vol).
  if (ds.source === 'binance') {
    return (
      <div>
        <h2>Insumos · preços de opções observados (Binance ao vivo)</h2>
        <p className="muted">
          Cadeia de opções (bid/mid/ask) por vencimento — insumo bruto do pipe.
          A superfície de volatilidade é reconstruída na etapa 2.
        </p>
        <OptionsChain underlying={ds.underlying} />
      </div>
    )
  }
  return <InsumosSimulado market={market} />
}

function InsumosSimulado({ market }) {
  const [data, setData] = useState(null)
  const [err, setErr] = useState(null)
  const [loading, setLoading] = useState(false)

  useEffect(() => {
    let alive = true
    setLoading(true)
    setErr(null)
    api
      .surface(market)
      .then((d) => alive && setData(d))
      .catch((e) => alive && setErr(e.message))
      .finally(() => alive && setLoading(false))
    return () => {
      alive = false
    }
  }, [market])

  if (err) return <div className="error">Erro: {err}</div>
  if (loading || !data) return <div className="muted">Carregando superficie…</div>

  const surf = {
    type: 'surface',
    x: data.ks,
    y: data.Ts,
    z: data.z.map((row) => row.map((v) => v * 100)),
    colorscale: 'Viridis',
    colorbar: { title: 'vol %' }
  }
  const atm = {
    type: 'scatter',
    mode: 'lines+markers',
    x: data.atm.map((a) => a.T),
    y: data.atm.map((a) => a.iv * 100)
  }

  return (
    <div>
      <h2>Insumos · superficie de vol implicita (simulada)</h2>
      <div className="metrics">
        <Metric label="Spot" value={market.spot.toFixed(4)} />
        <Metric label="rd (BRL)" value={`${(market.rd * 100).toFixed(2)}%`} />
        <Metric label="rf (USD)" value={`${(market.rf * 100).toFixed(2)}%`} />
        <Metric label="Tenores" value={data.tenors.length} />
      </div>

      <Plot
        data={[surf]}
        layout={{
          height: 520,
          margin: { l: 0, r: 0, t: 10, b: 0 },
          scene: {
            xaxis: { title: 'log-moneyness k' },
            yaxis: { title: 'T (anos)' },
            zaxis: { title: 'vol (%)' }
          }
        }}
        style={{ height: 520 }}
      />

      <h3>Estrutura a termo ATM</h3>
      <Plot
        data={[atm]}
        layout={{
          height: 300,
          margin: { l: 50, r: 10, t: 10, b: 40 },
          xaxis: { title: 'T (anos)' },
          yaxis: { title: 'vol ATM (%)' }
        }}
        style={{ height: 300 }}
      />

      <h3>Matriz tenor × k (vol %)</h3>
      <SurfaceTable data={data} />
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

function SurfaceTable({ data }) {
  // monta pivot tenor x k a partir dos pontos tidy
  const byTenor = {}
  data.points.forEach((p) => {
    byTenor[p.tenor] = byTenor[p.tenor] || {}
    byTenor[p.tenor][p.k] = p.iv
  })
  return (
    <div className="table-wrap">
      <table>
        <thead>
          <tr>
            <th>tenor</th>
            {data.ks.map((k) => (
              <th key={k}>{k >= 0 ? `+${k.toFixed(2)}` : k.toFixed(2)}</th>
            ))}
          </tr>
        </thead>
        <tbody>
          {data.tenors.map((t) => (
            <tr key={t}>
              <td className="row-head">{t}</td>
              {data.ks.map((k) => (
                <td key={k}>{((byTenor[t]?.[k] ?? 0) * 100).toFixed(2)}</td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}
