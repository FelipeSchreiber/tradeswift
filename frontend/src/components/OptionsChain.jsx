import { useEffect, useState } from 'react'
import { api } from '../api.js'

// Cadeia de opções (via backend proxy da Binance EAPI), atualizada
// periodicamente para aproximar o streaming dos preços de opção.
// Reutilizada na aba Dados (Options data) e na etapa 1 (Insumos) da calculadora.
export default function OptionsChain({ underlying = 'BTCUSDT' }) {
  const [data, setData] = useState(null)
  const [err, setErr] = useState(null)
  const [loading, setLoading] = useState(true)
  const [auto, setAuto] = useState(true)

  const load = () => {
    setLoading(true)
    api
      .binanceOptionsChain(underlying)
      .then((d) => { setData(d); setErr(null) })
      .catch((e) => setErr(e.message))
      .finally(() => setLoading(false))
  }

  useEffect(() => {
    load()
    if (!auto) return
    const id = setInterval(load, 6000)
    return () => clearInterval(id)
  }, [auto, underlying])

  return (
    <div className="opt-chain">
      <div className="toolbar">
        <h3 style={{ margin: 0 }}>Cadeia de opções · {underlying}</h3>
        <div className="stream-status">
          <span className={`stream-dot ${auto ? 'live' : 'closed'}`} />
          <span className="muted small">{auto ? 'atualizando a cada 6s' : 'pausado'}</span>
        </div>
        <label className="field inline">
          <span>Auto</span>
          <input type="checkbox" checked={auto} onChange={(e) => setAuto(e.target.checked)} />
        </label>
        <button className="primary" onClick={load} disabled={loading}>
          {loading ? 'Carregando…' : '↻ Atualizar'}
        </button>
        {data && <span className="muted small">spot índice: {data.spot.toLocaleString('en-US', { maximumFractionDigits: 2 })}</span>}
      </div>

      {err && <div className="error">Erro: {err}</div>}
      {!data && !err && <div className="muted">Carregando cadeia de opções…</div>}

      {data && data.expiries.map((exp) => (
        <div key={exp.expiry} className="opt-expiry">
          <h4>Vencimento {exp.expiry_label}</h4>
          <div className="table-wrap">
            <table className="opt-table">
              <thead>
                <tr>
                  <th colSpan={3} className="opt-call-head">CALL</th>
                  <th className="opt-strike-head">Strike</th>
                  <th colSpan={3} className="opt-put-head">PUT</th>
                </tr>
                <tr>
                  <th>Bid</th><th>Mid</th><th>Ask</th>
                  <th className="opt-strike-head"></th>
                  <th>Bid</th><th>Mid</th><th>Ask</th>
                </tr>
              </thead>
              <tbody>
                {[...exp.rows].sort((a, b) => b.strike - a.strike).map((row) => (
                  <tr key={row.strike} className={row.atm ? 'opt-atm' : undefined}>
                    <Px v={row.call.bid} /><Px v={row.call.mid} /><Px v={row.call.ask} />
                    <td className="opt-strike">{row.strike.toLocaleString('en-US')}</td>
                    <Px v={row.put.bid} /><Px v={row.put.mid} /><Px v={row.put.ask} />
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      ))}
    </div>
  )
}

function Px({ v }) {
  return <td>{v == null ? '—' : v.toLocaleString('en-US', { maximumFractionDigits: 2 })}</td>
}
