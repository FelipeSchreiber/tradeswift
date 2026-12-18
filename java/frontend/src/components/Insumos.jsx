import { useEffect, useState } from 'react'
import { api } from '../api.js'
import Plot from './Plot.jsx'
import SubTabs from './SubTabs.jsx'
import OptionsChain from './OptionsChain.jsx'

// Etapa 1 — "observações de mercado". Cada sub-view (cadeia/superficie/
// estrutura_atm/matriz) vem da URL. Superfície/ATM/Matriz são iguais para as
// duas fontes (via a superfície de cada); a Cadeia (preços brutos) só na Binance.
export default function Insumos({
  market, ds = { source: 'sim', underlying: 'BTCUSDT' }, views = [], view, onView,
}) {
  const activeView = view ?? views[0]?.id

  return (
    <div>
      <h2>
        Insumos · observações de mercado
        {ds.source === 'binance' && <span className="muted small"> · Binance {ds.underlying}</span>}
      </h2>
      <SubTabs tabs={views} active={activeView} onSelect={onView} />

      {activeView === 'cadeia' ? (
        <OptionsChain underlying={ds.underlying} />
      ) : (
        <MarketObservations market={market} ds={ds} view={activeView} />
      )}
    </div>
  )
}

// Superfície de vol observada + gráficos derivados, a partir do shape comum
// { ks, Ts, z, tenors, points } — sim via /api/surface, binance via observed-surface.
function MarketObservations({ market, ds, view }) {
  const [data, setData] = useState(null)
  const [err, setErr] = useState(null)
  const [loading, setLoading] = useState(false)

  const binance = ds.source === 'binance'

  useEffect(() => {
    let alive = true
    setLoading(true)
    setErr(null)
    const req = binance ? api.binanceObservedSurface(ds.underlying) : api.surface(market)
    req
      .then((d) => alive && setData(d))
      .catch((e) => alive && setErr(e.message))
      .finally(() => alive && setLoading(false))
    return () => { alive = false }
  }, [binance, ds.underlying, market])

  if (err) return <div className="error">Erro: {err}</div>
  if (loading || !data) return <div className="muted">Carregando observações…</div>

  const atm = atmTermStructure(data)

  return (
    <>
      <div className="metrics">
        {binance ? (
          <>
            <Metric label="Spot índice" value={data.spot?.toLocaleString('en-US', { maximumFractionDigits: 2 })} />
            <Metric label="Vencimentos" value={data.tenors.length} />
          </>
        ) : (
          <>
            <Metric label="Spot" value={market.spot.toFixed(4)} />
            <Metric label="rd (BRL)" value={`${(market.rd * 100).toFixed(2)}%`} />
            <Metric label="rf (USD)" value={`${(market.rf * 100).toFixed(2)}%`} />
            <Metric label="Tenores" value={data.tenors.length} />
          </>
        )}
      </div>

      {view === 'superficie' && (
        <Plot
          data={[{
            type: 'surface', x: data.ks, y: data.Ts,
            z: data.z.map((row) => row.map((v) => v * 100)),
            colorscale: 'Viridis', colorbar: { title: 'vol %' },
          }]}
          layout={{
            height: 520, margin: { l: 0, r: 0, t: 10, b: 0 },
            scene: {
              xaxis: { title: 'log-moneyness k' },
              yaxis: { title: 'T (anos)' },
              zaxis: { title: 'vol (%)' },
            },
          }}
          style={{ height: 520 }}
        />
      )}

      {view === 'estrutura_atm' && (
        <>
          <h3>Estrutura a termo ATM</h3>
          <Plot
            data={[{
              type: 'scatter', mode: 'lines+markers',
              x: atm.map((a) => a.T), y: atm.map((a) => a.iv * 100),
            }]}
            layout={{
              height: 360, margin: { l: 50, r: 10, t: 10, b: 40 },
              xaxis: { title: 'T (anos)' },
              yaxis: { title: 'vol ATM (%)' },
            }}
            style={{ height: 360 }}
          />
        </>
      )}

      {view === 'matriz' && (
        <>
          <h3>Matriz tenor × k (vol %)</h3>
          <SurfaceTable data={data} />
        </>
      )}
    </>
  )
}

// ATM (iv no menor |k| por tenor) derivado dos pontos — unifica sim e binance.
function atmTermStructure(data) {
  const byTenor = {}
  data.points.forEach((p) => {
    const cur = byTenor[p.tenor]
    if (!cur || Math.abs(p.k) < Math.abs(cur.k)) byTenor[p.tenor] = p
  })
  return data.tenors
    .map((t) => byTenor[t])
    .filter(Boolean)
    .sort((a, b) => a.T - b.T)
    .map((p) => ({ T: p.T, iv: p.iv }))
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
