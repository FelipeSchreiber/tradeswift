import { useEffect, useRef, useState } from 'react'
import { api } from '../api.js'

export default function Dados({ dadosType = 'history', dadosView = 'price' }) {
  if (dadosType === 'stream') {
    if (dadosView === 'options') return <OptionsData />
    if (dadosView === 'status') return <StatusPage />
    return <PriceData />
  }
  return (
    <div>
      <h2>🗄️ Market Data History</h2>
      <p className="muted">Séries históricas de mercado: preços, retornos e ativos.</p>
      {/* TODO: conteúdo do histórico de market data */}
    </div>
  )
}

// Stream de preço ao vivo via WebSocket público da Binance.
// Os streams de market data são públicos e NÃO exigem autenticação (sem API key);
// apenas user-data/trading precisam de chave.
const SYMBOLS = ['BTCUSDT', 'ETHUSDT', 'SOLUSDT', 'BNBUSDT', 'XRPUSDT']

function PriceData() {
  const [symbol, setSymbol] = useState('BTCUSDT')
  const [price, setPrice] = useState(null)
  const [dir, setDir] = useState('') // 'up' | 'down' | ''
  const [status, setStatus] = useState('connecting') // connecting | live | error | closed
  const [lastAt, setLastAt] = useState(null)
  const lastPriceRef = useRef(null)

  useEffect(() => {
    setStatus('connecting')
    setPrice(null)
    setDir('')
    lastPriceRef.current = null

    const url = `wss://stream.binance.com:9443/ws/${symbol.toLowerCase()}@trade`
    const ws = new WebSocket(url)

    ws.onopen = () => setStatus('live')
    ws.onmessage = (ev) => {
      try {
        const d = JSON.parse(ev.data)
        const p = parseFloat(d.p)
        if (!Number.isFinite(p)) return
        const prev = lastPriceRef.current
        setDir(prev == null ? '' : p > prev ? 'up' : p < prev ? 'down' : '')
        lastPriceRef.current = p
        setPrice(p)
        setLastAt(d.T ?? Date.now())
        setStatus('live')
      } catch { /* ignora frames inválidos */ }
    }
    ws.onerror = () => setStatus('error')
    ws.onclose = () => setStatus((s) => (s === 'error' ? 'error' : 'closed'))

    return () => ws.close()
  }, [symbol])

  const statusLabel = {
    connecting: 'conectando…',
    live: 'ao vivo',
    error: 'erro de conexão',
    closed: 'desconectado',
  }[status]

  return (
    <div>
      <h2>📡 Price data</h2>
      <p className="muted">
        Preço ao vivo via WebSocket público da Binance — sem autenticação (somente market data).
      </p>

      <div className="toolbar">
        <label className="field inline">
          <span>Símbolo</span>
          <select value={symbol} onChange={(e) => setSymbol(e.target.value)}>
            {SYMBOLS.map((s) => <option key={s} value={s}>{s}</option>)}
          </select>
        </label>
        <div className="stream-status">
          <span className={`stream-dot ${status}`} />
          <span className="muted">{statusLabel}</span>
        </div>
      </div>

      <div className="stream-card">
        <div className="stream-symbol">{symbol}</div>
        <div className={`stream-price ${dir}`}>
          {price == null ? '—' : price.toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 8 })}
          {dir === 'up' && <span className="stream-arrow"> ▲</span>}
          {dir === 'down' && <span className="stream-arrow"> ▼</span>}
        </div>
        <div className="muted small">
          {lastAt ? `última atualização: ${new Date(lastAt).toLocaleTimeString('pt-BR')}` : 'aguardando trades…'}
        </div>
      </div>

      <p className="muted small">
        Fonte: <code>wss://stream.binance.com:9443/ws/{symbol.toLowerCase()}@trade</code>
      </p>
    </div>
  )
}

// Options data — cadeia de opções (bloco abaixo).
function OptionsData() {
  return (
    <div>
      <h2>🧩 Options data</h2>
      <p className="muted">Cadeia de opções da Binance (bid/mid/ask) por vencimento.</p>
      <OptionsChain />
    </div>
  )
}

// Status Page — avalia o status dos serviços (verde = operacional).
function StatusPage() {
  const [data, setData] = useState(null)
  const [err, setErr] = useState(null)
  const [loading, setLoading] = useState(true)

  const load = () => {
    setLoading(true)
    api
      .binanceStatus()
      .then((d) => { setData(d); setErr(null) })
      .catch((e) => setErr(e.message))
      .finally(() => setLoading(false))
  }

  useEffect(() => {
    load()
    const id = setInterval(load, 10000)
    return () => clearInterval(id)
  }, [])

  return (
    <div>
      <h2>🟢 Status Page</h2>
      <p className="muted">
        Status dos serviços da Binance — verde quando operacional. (Em breve: outros provedores.)
      </p>

      {err && <div className="error">Erro: {err}</div>}

      {data && (
        <>
          <div className="status-overall">
            <span className={`stream-dot ${data.overall ? 'live' : 'error'}`} />
            <b>{data.overall ? 'Todos os serviços operacionais' : 'Há serviços com problemas'}</b>
            <button className="primary" onClick={load} disabled={loading} style={{ marginLeft: 'auto' }}>
              {loading ? '…' : '↻'}
            </button>
          </div>
          <div className="status-grid">
            {data.services.map((s) => (
              <div key={s.service} className="status-card">
                <span className={`stream-dot ${s.ok ? 'live' : 'error'}`} />
                <div>
                  <div className="status-name">{s.service}</div>
                  <div className="muted small">
                    {s.detail}{s.latency_ms != null ? ` · ${s.latency_ms} ms` : ''}
                  </div>
                </div>
              </div>
            ))}
          </div>
        </>
      )}
    </div>
  )
}

// Cadeia de opções do BTCUSDT (via backend proxy da Binance EAPI).
// Atualiza periodicamente para aproximar o streaming dos preços de opção.
function OptionsChain() {
  const [data, setData] = useState(null)
  const [err, setErr] = useState(null)
  const [loading, setLoading] = useState(true)
  const [auto, setAuto] = useState(true)

  const load = () => {
    setLoading(true)
    api
      .binanceOptionsChain()
      .then((d) => { setData(d); setErr(null) })
      .catch((e) => setErr(e.message))
      .finally(() => setLoading(false))
  }

  useEffect(() => {
    load()
    if (!auto) return
    const id = setInterval(load, 6000)
    return () => clearInterval(id)
  }, [auto])

  return (
    <div className="opt-chain">
      <div className="toolbar">
        <h3 style={{ margin: 0 }}>Cadeia de opções · BTCUSDT</h3>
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
