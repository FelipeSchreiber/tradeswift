import { useEffect, useMemo, useRef, useState } from 'react'
import { createChart, ColorType, CrosshairMode } from 'lightweight-charts'

// Gera OHLC mocado via random walk (GBM simplificado).
// Retorna candles + barras de volume prontos para o lightweight-charts.
function mockOHLC({ symbol = 'BTCUSDT', count = 180, intervalSec = 3600, seed = 1 }) {
  // PRNG determinístico (mulberry32) para o mock ser estável entre renders.
  let s = seed >>> 0
  const rand = () => {
    s |= 0; s = (s + 0x6d2b79f5) | 0
    let t = Math.imul(s ^ (s >>> 15), 1 | s)
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296
  }

  const base = BASE_PRICES[symbol] ?? 100
  const vol = 0.012 // volatilidade por candle
  const candles = []
  const volumes = []
  let price = base
  // Alinha o último candle "agora", contando para trás.
  const now = Math.floor(Date.now() / 1000)
  const start = now - count * intervalSec

  for (let i = 0; i < count; i++) {
    const time = start + i * intervalSec
    const drift = (rand() - 0.5) * vol
    const open = price
    const close = open * (1 + drift)
    const wick = open * vol * rand()
    const high = Math.max(open, close) + wick
    const low = Math.min(open, close) - wick
    const round = (x) => +x.toFixed(price < 1 ? 5 : 2)
    // Colunas extras do mock: volume (quote), vwap (preço médio ponderado) e trades.
    const volume = +(Math.abs(drift) * 5_000_000 + rand() * 1_000_000).toFixed(0)
    const vwap = round((high + low + close) / 3)
    const trades = Math.round(volume / (close * (0.4 + rand() * 0.6)))
    candles.push({
      time,
      open: round(open),
      high: round(high),
      low: round(low),
      close: round(close),
      vwap,
      volume,
      trades,
    })
    volumes.push({
      time,
      value: volume,
      color: close >= open ? 'rgba(38,166,154,0.5)' : 'rgba(239,83,80,0.5)',
    })
    price = close
  }
  return { candles, volumes }
}

// Estatísticas simples da tela de "processamento" sobre os candles mocados.
function computeStats(candles) {
  if (!candles.length) return null
  const closes = candles.map((c) => c.close)
  const rets = []
  for (let i = 1; i < closes.length; i++) rets.push(Math.log(closes[i] / closes[i - 1]))
  const mean = rets.reduce((a, b) => a + b, 0) / (rets.length || 1)
  const variance = rets.reduce((a, b) => a + (b - mean) ** 2, 0) / (rets.length || 1)
  const sigma = Math.sqrt(variance)
  const last = candles[candles.length - 1]
  const first = candles[0]
  return {
    n: candles.length,
    last: last.close,
    change: ((last.close / first.open - 1) * 100),
    high: Math.max(...candles.map((c) => c.high)),
    low: Math.min(...candles.map((c) => c.low)),
    volAnnual: sigma * Math.sqrt(365 * 24) * 100, // candles horários → anualizado
  }
}

// Catálogo de ativos do mock: preço-base por símbolo (fallback 100 p/ ativos digitados livremente).
const BASE_PRICES = {
  BTCUSDT: 62000, ETHUSDT: 3400, SOLUSDT: 150, BNBUSDT: 580, XRPUSDT: 0.52,
  ADAUSDT: 0.45, DOGEUSDT: 0.16, AVAXUSDT: 38, LINKUSDT: 18, MATICUSDT: 0.72,
  DOTUSDT: 7.2, LTCUSDT: 95, TRXUSDT: 0.12, ATOMUSDT: 9.4, NEARUSDT: 6.1,
}
const SYMBOLS = Object.keys(BASE_PRICES)
const INTERVALS = [
  { label: '15m', sec: 900 },
  { label: '1h', sec: 3600 },
  { label: '4h', sec: 14400 },
  { label: '1d', sec: 86400 },
]

export default function Processamento({ view = 'price' }) {
  const [symbol, setSymbol] = useState('BTCUSDT')
  const [intervalSec, setIntervalSec] = useState(3600)
  const [count, setCount] = useState(180)

  const { candles, volumes } = useMemo(
    () => mockOHLC({ symbol, count, intervalSec, seed: symbol.length * 7 + intervalSec }),
    [symbol, intervalSec, count],
  )
  const stats = useMemo(() => computeStats(candles), [candles])

  return (
    <div>
      <div style={{ display: 'flex', alignItems: 'center', gap: 10, flexWrap: 'wrap' }}>
        <h2 style={{ margin: 0 }}>⚙️ View &amp; Process</h2>
        <code style={{
          fontSize: 12, padding: '2px 8px', borderRadius: 6,
          background: '#f1f5f9', color: '#0f172a', border: '1px solid #e2e8f0',
        }}>
          GET /view_and_process
        </code>
      </div>

      {view === 'price' && (
        <PriceView
          symbol={symbol} setSymbol={setSymbol}
          intervalSec={intervalSec} setIntervalSec={setIntervalSec}
          count={count} setCount={setCount}
          candles={candles} volumes={volumes} stats={stats}
        />
      )}

      {view === 'other' && (
        <div>
          <p className="muted">
            Colunas adicionais derivadas do mock OHLC — <b>{symbol}</b> · VWAP, volume e nº de trades por candle.
          </p>
          <div className="toolbar">
            <AssetSelector symbol={symbol} setSymbol={setSymbol} />
          </div>
          <OHLCTable candles={candles} />
        </div>
      )}

      {view === 'pipe' && (
        <div>
          <p className="muted">Pipeline de processamento dos candles mocados.</p>
          <div className="panel" style={{ padding: 16 }}>
            <ol style={{ margin: 0, paddingLeft: 20, lineHeight: 1.9 }}>
              <li>Gera OHLC mocado (random walk determinístico — <code>mulberry32</code>).</li>
              <li>Normaliza para o formato de candle do <code>lightweight-charts</code>.</li>
              <li>Calcula retornos log e volatilidade anualizada.</li>
              <li>Renderiza candles + volume com o pacote da TradingView.</li>
            </ol>
          </div>
          <p className="muted small" style={{ marginTop: 10 }}>
            Substituir o mock pela fonte real (Binance klines) mantém o mesmo formato de candle —
            as etapas seguintes do pipeline permanecem inalteradas.
          </p>
        </div>
      )}
    </div>
  )
}

// Aba "Price": controles + métricas + candle chart da TradingView.
function PriceView({ symbol, setSymbol, intervalSec, setIntervalSec, count, setCount, candles, volumes, stats }) {
  const containerRef = useRef(null)
  const chartRef = useRef(null)
  const candleSeriesRef = useRef(null)
  const volSeriesRef = useRef(null)

  // Cria o chart ao montar a aba.
  useEffect(() => {
    if (!containerRef.current) return
    const chart = createChart(containerRef.current, {
      layout: {
        background: { type: ColorType.Solid, color: '#ffffff' },
        textColor: '#374151',
        fontFamily: 'inherit',
      },
      grid: {
        vertLines: { color: '#eef2f7' },
        horzLines: { color: '#eef2f7' },
      },
      rightPriceScale: { borderColor: '#e5e7eb' },
      timeScale: { borderColor: '#e5e7eb', timeVisible: true, secondsVisible: false },
      crosshair: { mode: CrosshairMode.Normal },
      autoSize: true,
      height: 460,
    })

    const candleSeries = chart.addCandlestickSeries({
      upColor: '#26a69a', downColor: '#ef5350',
      borderUpColor: '#26a69a', borderDownColor: '#ef5350',
      wickUpColor: '#26a69a', wickDownColor: '#ef5350',
    })
    const volSeries = chart.addHistogramSeries({
      priceFormat: { type: 'volume' },
      priceScaleId: '', // escala sobreposta independente
    })
    volSeries.priceScale().applyOptions({ scaleMargins: { top: 0.82, bottom: 0 } })

    chartRef.current = chart
    candleSeriesRef.current = candleSeries
    volSeriesRef.current = volSeries

    return () => { chart.remove() }
  }, [])

  // Atualiza os dados quando o mock muda.
  useEffect(() => {
    if (!candleSeriesRef.current) return
    candleSeriesRef.current.setData(candles)
    volSeriesRef.current.setData(volumes)
    chartRef.current?.timeScale().fitContent()
  }, [candles, volumes])

  return (
    <div>
      <p className="muted">
        Visualização OHLC de candles via <b>TradingView Lightweight Charts</b> — dados mocados.
      </p>

      <div className="toolbar">
        <AssetSelector symbol={symbol} setSymbol={setSymbol} />
        <label className="field inline">
          <span>Timeframe</span>
          <select value={intervalSec} onChange={(e) => setIntervalSec(Number(e.target.value))}>
            {INTERVALS.map((i) => <option key={i.sec} value={i.sec}>{i.label}</option>)}
          </select>
        </label>
        <label className="field inline">
          <span>Candles</span>
          <select value={count} onChange={(e) => setCount(Number(e.target.value))}>
            {[90, 180, 360, 720].map((n) => <option key={n} value={n}>{n}</option>)}
          </select>
        </label>
      </div>

      {stats && (
        <div className="status-grid" style={{ marginBottom: 14 }}>
          <Stat label="Último" value={stats.last.toLocaleString('en-US')} />
          <Stat label="Variação" value={`${stats.change >= 0 ? '+' : ''}${stats.change.toFixed(2)}%`}
            tone={stats.change >= 0 ? 'live' : 'error'} />
          <Stat label="Máx" value={stats.high.toLocaleString('en-US')} />
          <Stat label="Mín" value={stats.low.toLocaleString('en-US')} />
          <Stat label="Vol. anual" value={`${stats.volAnnual.toFixed(1)}%`} />
          <Stat label="Candles" value={String(stats.n)} />
        </div>
      )}

      <div className="panel" style={{ padding: 8 }}>
        <div ref={containerRef} style={{ width: '100%', height: 460 }} />
      </div>
    </div>
  )
}

// Seletor de ativo genérico (combobox): digita para filtrar/escolher; aceita ticker livre.
// Reutilizado em Price e Other data — ambos compartilham o mesmo estado `symbol`.
function AssetSelector({ symbol, setSymbol, options = SYMBOLS }) {
  const [open, setOpen] = useState(false)
  const [query, setQuery] = useState(symbol)
  const boxRef = useRef(null)

  // Mantém o input em sincronia quando o ativo muda por outra aba.
  useEffect(() => { setQuery(symbol) }, [symbol])

  // Fecha o dropdown ao clicar fora.
  useEffect(() => {
    const onDoc = (e) => { if (boxRef.current && !boxRef.current.contains(e.target)) setOpen(false) }
    document.addEventListener('mousedown', onDoc)
    return () => document.removeEventListener('mousedown', onDoc)
  }, [])

  const q = query.trim().toUpperCase()
  const filtered = q ? options.filter((o) => o.includes(q)) : options

  const commit = (val) => {
    const v = (val || '').trim().toUpperCase()
    if (!v) return
    setSymbol(v)
    setQuery(v)
    setOpen(false)
  }

  return (
    <div className="field inline" ref={boxRef} style={{ position: 'relative' }}>
      <span>Ativo</span>
      <input
        value={query}
        onChange={(e) => { setQuery(e.target.value); setOpen(true) }}
        onFocus={() => setOpen(true)}
        onKeyDown={(e) => {
          if (e.key === 'Enter') { e.preventDefault(); commit(filtered[0] || query) }
          if (e.key === 'Escape') setOpen(false)
        }}
        placeholder="Digite o ativo…"
        spellCheck={false}
        autoComplete="off"
        style={{ textTransform: 'uppercase', minWidth: 150 }}
      />
      {open && filtered.length > 0 && (
        <ul style={ddStyle}>
          {filtered.map((o) => (
            <li key={o}
              onMouseDown={(e) => { e.preventDefault(); commit(o) }}
              style={{ ...ddItem, ...(o === symbol ? ddItemActive : null) }}>
              {o}
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}

// Tabela com as colunas do mock: open, high, low, close, vwap, volume, trades.
function OHLCTable({ candles }) {
  const rows = candles.slice(-12).reverse() // mais recentes no topo
  const decimals = (candles[candles.length - 1]?.close ?? 100) < 1 ? 5 : 2
  const fmtPrice = (x) => x.toLocaleString('en-US', { minimumFractionDigits: decimals, maximumFractionDigits: decimals })
  const fmtInt = (x) => x.toLocaleString('en-US')
  const fmtTime = (t) => new Date(t * 1000).toLocaleString('pt-BR', { dateStyle: 'short', timeStyle: 'short' })
  const cols = ['open', 'high', 'low', 'close', 'vwap', 'volume', 'trades']

  return (
    <div className="panel" style={{ marginTop: 14, padding: 0, overflowX: 'auto' }}>
      <table style={{ width: '100%', borderCollapse: 'collapse', fontSize: 13 }}>
        <thead>
          <tr>
            <th style={thStyle}>time</th>
            {cols.map((c) => <th key={c} style={{ ...thStyle, textAlign: 'right' }}>{c}</th>)}
          </tr>
        </thead>
        <tbody>
          {rows.map((r) => (
            <tr key={r.time}>
              <td style={tdStyle}>{fmtTime(r.time)}</td>
              <td style={tdNum}>{fmtPrice(r.open)}</td>
              <td style={tdNum}>{fmtPrice(r.high)}</td>
              <td style={tdNum}>{fmtPrice(r.low)}</td>
              <td style={{ ...tdNum, color: r.close >= r.open ? '#059669' : '#dc2626' }}>{fmtPrice(r.close)}</td>
              <td style={tdNum}>{fmtPrice(r.vwap)}</td>
              <td style={tdNum}>{fmtInt(r.volume)}</td>
              <td style={tdNum}>{fmtInt(r.trades)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

const thStyle = {
  textAlign: 'left', padding: '8px 12px', fontWeight: 600,
  color: '#475569', borderBottom: '1px solid #e2e8f0', whiteSpace: 'nowrap',
}
const tdStyle = { padding: '6px 12px', borderBottom: '1px solid #f1f5f9', whiteSpace: 'nowrap' }
const tdNum = { ...tdStyle, textAlign: 'right', fontVariantNumeric: 'tabular-nums' }

// Dropdown do AssetSelector.
const ddStyle = {
  position: 'absolute', top: '100%', left: 0, zIndex: 20, margin: '4px 0 0', padding: 4,
  listStyle: 'none', minWidth: '100%', maxHeight: 220, overflowY: 'auto',
  background: '#fff', border: '1px solid #e2e8f0', borderRadius: 8,
  boxShadow: '0 8px 24px rgba(15,23,42,0.12)',
}
const ddItem = {
  padding: '6px 10px', borderRadius: 6, cursor: 'pointer', fontSize: 13,
  fontVariantNumeric: 'tabular-nums', whiteSpace: 'nowrap',
}
const ddItemActive = { background: '#eef2ff', color: '#1e40af', fontWeight: 600 }

function Stat({ label, value, tone }) {
  const color = tone === 'live' ? '#059669' : tone === 'error' ? '#dc2626' : undefined
  return (
    <div className="status-card">
      <div>
        <div className="muted small">{label}</div>
        <div className="status-name" style={{ fontSize: 16, color }}>{value}</div>
      </div>
    </div>
  )
}
