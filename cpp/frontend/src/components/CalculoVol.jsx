import { useEffect, useState } from 'react'
import { api } from '../api.js'
import Plot from './Plot.jsx'
import SubTabs from './SubTabs.jsx'

// Uma curva IV(%)×k por vencimento, a partir dos pontos observados (sim/binance).
function tenorSmiles(data) {
  const byTenor = {}
  data.points.forEach((p) => {
    (byTenor[p.tenor] = byTenor[p.tenor] || []).push(p)
  })
  return data.tenors
    .filter((t) => byTenor[t])
    .map((t) => {
      const pts = byTenor[t].slice().sort((a, b) => a.k - b.k)
      return {
        type: 'scatter', mode: 'lines+markers', name: t,
        x: pts.map((p) => p.k), y: pts.map((p) => p.iv * 100),
        marker: { size: 4 },
      }
    })
}

// Aba 2 — preços de opções observados → superfície de vol implícita por inversão
// de Black-Scholes / Garman-Kohlhagen. As sub-views (superficie/smile_por_delta/
// precos) vêm da URL via props `views`/`view`/`onView`.
export default function CalculoVol({
  market, ds = { source: 'sim', underlying: 'BTCUSDT' }, views = [], view, onView,
}) {
  const [data, setData] = useState(null)
  const [err, setErr] = useState(null)
  const [loading, setLoading] = useState(false)
  const [tenor, setTenor] = useState(null)

  const activeView = view ?? views[0]?.id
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

      <SubTabs tabs={views} active={activeView} onSelect={onView} />

      {loading || !data ? (
        <div className="muted">Calculando superfície observada…</div>
      ) : (
        <>
          {activeView === 'por_vencimento' && (
            <>
              <h3>Vol implícita por vencimento (IV × k)</h3>
              <Plot
                data={tenorSmiles(data)}
                layout={{
                  height: 480, margin: { l: 55, r: 10, t: 10, b: 45 },
                  xaxis: { title: 'log-moneyness k = ln(K/F)' },
                  yaxis: { title: 'vol implícita (%)' },
                  legend: { title: { text: 'vencimento' } },
                }}
                style={{ height: 480 }}
              />
            </>
          )}

          {activeView === 'superficie' && (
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
          )}

          {activeView === 'smile_por_delta' && (
            data.smile ? (
              <>
                <h3>Smile por delta · IV (%) por tenor em DU</h3>
                <div className="table-wrap">
                  <table>
                    <thead>
                      <tr>
                        <th>tenor (DU)</th>
                        <th>10Δp</th><th>25Δp</th><th>ATM</th><th>25Δc</th><th>10Δc</th>
                      </tr>
                    </thead>
                    <tbody>
                      {data.smile.map((r) => (
                        <tr key={r.tenor}>
                          <td>
                            {r.du} <span className="muted small">({r.tenor})</span>
                          </td>
                          {['p10', 'p25', 'atm', 'c25', 'c10'].map((c) => (
                            <td key={c}>{r[c] == null ? '—' : (r[c] * 100).toFixed(2)}</td>
                          ))}
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </>
            ) : (
              <p className="muted">Smile por delta indisponível para esta fonte.</p>
            )
          )}

          {activeView === 'precos' && (
            <>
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
        </>
      )}
    </div>
  )
}
