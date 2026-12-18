import { useEffect, useRef, useState } from 'react'
import { api } from '../api.js'
import OptionsChain from './OptionsChain.jsx'

export default function Dados({ dadosType = 'history', dadosView = 'price' }) {
  if (dadosType === 'stream') {
    if (dadosView === 'options') return <OptionsData />
    if (dadosView === 'status') return <StatusPage />
    return <PriceData />
  }
  if (dadosType === 'other') return <CvmBalanceSheetData />
  return <DataPipeDashboard />
}

// ──────────────────────────────────────────────────────────────────────────
// Dashboard do pipe de dados (catálogo CKAN do data lake)
// Visualiza e gere os datasets padronizados e dispara novas ingestões.
// ──────────────────────────────────────────────────────────────────────────

const INTERVALS = ['1m', '5m', '15m', '1h', '4h', '1d', '1w']

function fmtBytes(n) {
  if (n == null) return '—'
  if (n < 1024) return `${n} B`
  const units = ['KB', 'MB', 'GB', 'TB']
  let v = n / 1024
  let i = 0
  while (v >= 1024 && i < units.length - 1) { v /= 1024; i++ }
  return `${v.toFixed(v < 10 ? 1 : 0)} ${units[i]}`
}

function fmtNum(n) {
  return n == null ? '—' : n.toLocaleString('pt-BR')
}

function fmtDate(s) {
  if (!s) return '—'
  const d = new Date(s)
  return Number.isNaN(d.getTime()) ? s : d.toLocaleString('pt-BR')
}

function DataPipeDashboard() {
  const [catalog, setCatalog] = useState(null)
  const [err, setErr] = useState(null)
  const [loading, setLoading] = useState(true)
  const [selected, setSelected] = useState(null) // { org, name }

  const load = () => {
    setLoading(true)
    api.dataCatalog()
      .then((d) => { setCatalog(d); setErr(null) })
      .catch((e) => setErr(e.message))
      .finally(() => setLoading(false))
  }

  useEffect(() => { load() }, [])

  const stats = catalog?.stats
  const datasets = catalog?.datasets ?? []

  // Agrupa datasets por organização para a listagem.
  const byOrg = {}
  for (const d of datasets) (byOrg[d.owner_org] ??= []).push(d)

  return (
    <div className="pipe-dash">
      <div className="pipe-head">
        <div>
          <h2>🗄️ Pipe de Dados — Catálogo CKAN</h2>
          <p className="muted">
            Datasets históricos padronizados no data lake (Organization → Dataset → Resource).
            {catalog?.updated && <> Atualizado em {fmtDate(catalog.updated)}.</>}
          </p>
        </div>
        <button className="primary" onClick={load} disabled={loading}>
          {loading ? '…' : '↻ Atualizar'}
        </button>
      </div>

      {err && <div className="error">Erro ao carregar catálogo: {err}</div>}

      {stats && (
        <div className="cards pipe-stats">
          <StatCard label="Datasets" value={fmtNum(stats.n_datasets)} icon="📦" />
          <StatCard label="Recursos" value={fmtNum(stats.n_resources)} icon="🧩" />
          <StatCard label="Organizações" value={fmtNum(stats.n_orgs)} icon="🏛️" />
          <StatCard label="Linhas" value={fmtNum(stats.total_rows)} icon="📊" />
          <StatCard label="Tamanho" value={fmtBytes(stats.total_bytes)} icon="💾" />
        </div>
      )}

      <IngestPanel onIngested={load} />

      {datasets.length === 0 && !loading && !err && (
        <div className="warn">Nenhum dataset no catálogo ainda. Use o painel acima para ingerir.</div>
      )}

      {Object.entries(byOrg).map(([org, list]) => (
        <div key={org} className="pipe-org">
          <h3 className="pipe-org-title">🏛️ {org} <span className="muted small">({list.length})</span></h3>
          <div className="pipe-grid">
            {list.map((d) => (
              <DatasetCard
                key={d.id}
                ds={d}
                active={selected?.org === d.owner_org && selected?.name === d.name}
                onOpen={() => setSelected({ org: d.owner_org, name: d.name })}
              />
            ))}
          </div>
        </div>
      ))}

      {selected && (
        <DatasetDetail
          org={selected.org}
          name={selected.name}
          onClose={() => setSelected(null)}
        />
      )}
    </div>
  )
}

function StatCard({ label, value, icon }) {
  return (
    <div className="card pipe-stat">
      <div className="pipe-stat-icon">{icon}</div>
      <div>
        <div className="pipe-stat-value">{value}</div>
        <div className="muted small">{label}</div>
      </div>
    </div>
  )
}

function DatasetCard({ ds, active, onOpen }) {
  return (
    <button className={`pipe-ds-card ${active ? 'active' : ''}`} onClick={onOpen}>
      <div className="pipe-ds-title">{ds.title || ds.name}</div>
      <div className="muted small">{ds.id} · v{ds.version}</div>
      <div className="pipe-ds-meta">
        <span>{fmtNum(ds.rowcount)} linhas</span>
        <span>{ds.resources.length} recurso(s)</span>
        <span>{fmtBytes(ds.bytes)}</span>
      </div>
      {ds.keywords?.length > 0 && (
        <div className="pipe-tags">
          {ds.keywords.slice(0, 5).map((k) => <span key={k} className="pipe-tag">{k}</span>)}
        </div>
      )}
      <div className="muted small">⏱ {fmtDate(ds.last_modified)}</div>
    </button>
  )
}

function IngestPanel({ onIngested }) {
  const [open, setOpen] = useState(false)
  const [symbol, setSymbol] = useState('BTCUSDT')
  const [interval, setIntervalV] = useState('1d')
  const [start, setStart] = useState('')
  const [limit, setLimit] = useState(1000)
  const [busy, setBusy] = useState(false)
  const [result, setResult] = useState(null)
  const [err, setErr] = useState(null)

  const run = () => {
    setBusy(true); setErr(null); setResult(null)
    api.dataIngestBinance({
      symbol: symbol.trim().toUpperCase(),
      interval,
      start: start || null,
      limit: start ? null : Number(limit),
    })
      .then((r) => { setResult(r); onIngested?.() })
      .catch((e) => setErr(e.message))
      .finally(() => setBusy(false))
  }

  return (
    <div className="pipe-ingest">
      <button className="pipe-ingest-toggle" onClick={() => setOpen((o) => !o)}>
        {open ? '▾' : '▸'} ⬇️ Nova ingestão (Binance → CKAN)
      </button>
      {open && (
        <div className="pipe-ingest-body">
          <div className="toolbar">
            <label className="field inline">
              <span>Símbolo</span>
              <input value={symbol} onChange={(e) => setSymbol(e.target.value)} placeholder="BTCUSDT" />
            </label>
            <label className="field inline">
              <span>Intervalo</span>
              <select value={interval} onChange={(e) => setIntervalV(e.target.value)}>
                {INTERVALS.map((i) => <option key={i} value={i}>{i}</option>)}
              </select>
            </label>
            <label className="field inline">
              <span>Início (opcional)</span>
              <input type="date" value={start} onChange={(e) => setStart(e.target.value)} />
            </label>
            <label className="field inline">
              <span>Limite (sem início)</span>
              <input type="number" value={limit} min={1} max={100000}
                disabled={!!start} onChange={(e) => setLimit(e.target.value)} />
            </label>
            <button className="primary" onClick={run} disabled={busy}>
              {busy ? 'Ingerindo…' : 'Ingerir'}
            </button>
          </div>
          <p className="muted small">
            Define o início para puxar histórico por período (o limite é ignorado); senão, pega os
            últimos N candles.
          </p>
          {err && <div className="error">{err}</div>}
          {result && (
            <div className="ok">
              ✓ <b>{result.dataset_id}</b> — {fmtNum(result.rows)} linhas
              ({result.coverage_start?.slice(0, 10)} → {result.coverage_end?.slice(0, 10)}).
            </div>
          )}
        </div>
      )}
    </div>
  )
}

function DatasetDetail({ org, name, onClose }) {
  const [dp, setDp] = useState(null)
  const [preview, setPreview] = useState(null)
  const [err, setErr] = useState(null)
  const [loading, setLoading] = useState(true)
  const [activeRes, setActiveRes] = useState(null)

  useEffect(() => {
    setLoading(true); setErr(null); setDp(null); setPreview(null)
    api.dataDataset(org, name)
      .then((d) => {
        setDp(d)
        const first = d.resources?.[0]?.name ?? null
        setActiveRes(first)
      })
      .catch((e) => setErr(e.message))
      .finally(() => setLoading(false))
  }, [org, name])

  useEffect(() => {
    if (!activeRes) return
    setPreview(null)
    api.dataResourcePreview(org, name, activeRes, 20)
      .then(setPreview)
      .catch((e) => setErr(e.message))
  }, [org, name, activeRes])

  const resource = dp?.resources?.find((r) => r.name === activeRes)
  const fields = resource?.schema?.fields ?? []

  return (
    <div className="pipe-detail">
      <div className="pipe-detail-head">
        <h3>{dp?.title || name}</h3>
        <button className="doc-link-btn" onClick={onClose}>✕ Fechar</button>
      </div>

      {err && <div className="error">{err}</div>}
      {loading && <p className="muted">Carregando dataset…</p>}

      {dp && (
        <>
          <p className="muted">{dp.description}</p>
          <div className="cards">
            <div className="card">
              <h4>Metadados</h4>
              <table className="kv">
                <tbody>
                  <tr><td>Organização</td><td>{dp.owner_org}</td></tr>
                  <tr><td>Versão</td><td>{dp.version}</td></tr>
                  <tr><td>Atualizado</td><td>{fmtDate(dp.last_modified)}</td></tr>
                  {dp.extras?.coverage_start && (
                    <tr><td>Cobertura</td><td>{dp.extras.coverage_start} → {dp.extras.coverage_end}</td></tr>
                  )}
                  {dp.licenses?.[0] && (
                    <tr><td>Licença</td><td>{dp.licenses[0].title || dp.licenses[0].name}</td></tr>
                  )}
                  {dp.sources?.[0] && (
                    <tr><td>Fonte</td><td>{dp.sources[0].title}</td></tr>
                  )}
                </tbody>
              </table>
            </div>
          </div>

          {dp.resources.length > 1 && (
            <div className="toolbar">
              <label className="field inline">
                <span>Recurso</span>
                <select value={activeRes} onChange={(e) => setActiveRes(e.target.value)}>
                  {dp.resources.map((r) => <option key={r.name} value={r.name}>{r.name}</option>)}
                </select>
              </label>
            </div>
          )}

          {resource && (
            <p className="muted small">
              <code>{resource.path}</code> · {resource.format} · {fmtNum(resource.rowcount)} linhas ·
              {' '}{fmtBytes(resource.bytes)} · {resource.hash}
            </p>
          )}

          {fields.length > 0 && (
            <>
              <h4>Schema ({fields.length} campos)</h4>
              <div className="table-wrap">
                <table>
                  <thead>
                    <tr><th className="row-head">Campo</th><th className="row-head">Tipo</th><th className="row-head">Descrição</th></tr>
                  </thead>
                  <tbody>
                    {fields.map((f) => (
                      <tr key={f.name}>
                        <td className="row-head">
                          {f.name}
                          {resource?.schema?.primaryKey?.includes(f.name) && <span className="pipe-pk"> 🔑</span>}
                        </td>
                        <td className="row-head"><span className="pipe-tag">{f.type}</span></td>
                        <td className="row-head">{f.description || '—'}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </>
          )}

          {preview && (
            <>
              <h4>Preview ({preview.preview_rows} de {fmtNum(preview.rowcount)} linhas)</h4>
              <div className="table-wrap">
                <table>
                  <thead>
                    <tr>{preview.columns.map((c) => <th key={c}>{c}</th>)}</tr>
                  </thead>
                  <tbody>
                    {preview.rows.map((row, i) => (
                      <tr key={i}>{row.map((cell, j) => <td key={j}>{cell == null ? '—' : String(cell)}</td>)}</tr>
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


// ──────────────────────────────────────────────────────────────────────────
// Other Data › CVM Balance sheet data
// Coleta INCREMENTAL dos balanços CVM (DFP + ITR): antes de confirmar, o backend
// monta um plano (HEAD nos zips da CVM × manifesto local) dizendo o que precisa
// baixar; a coleta (data.collectors.cvm.cvm_balancos_data --mode smart) roda em
// background e o front acompanha o log até terminar.
// ──────────────────────────────────────────────────────────────────────────

const CVM_PULL_YEARS = 5
const CVM_REQUIRED_GB = 5

// Rótulo de cada decisão do planejador (ver plan() no coletor)
const CVM_DECISIONS = {
  new: 'novo',
  missing: 'arquivos faltando',
  refresh: 'atualização (ano recente)',
  changed: 'mudou na CVM',
  full: 'rebaixar',
  adopt: 'já no disco (registrar)',
  skip: 'em dia',
}

function CvmBalanceSheetData() {
  const [status, setStatus] = useState(null)
  const [err, setErr] = useState(null)
  const [plan, setPlan] = useState(null)
  const [planning, setPlanning] = useState(false)
  const [starting, setStarting] = useState(false)

  const load = () =>
    api.cvmBalancosStatus()
      .then((d) => { setStatus(d); setErr(null) })
      .catch((e) => setErr(e.message))

  useEffect(() => { load() }, [])

  // Enquanto a coleta roda, consulta o status a cada 2 s.
  const running = status?.state === 'running'
  useEffect(() => {
    if (!running) return
    const id = setInterval(load, 2000)
    return () => clearInterval(id)
  }, [running])

  // 1º passo do botão: pergunta ao backend o que precisa ser baixado.
  const askPlan = () => {
    setPlanning(true)
    setErr(null)
    api.cvmBalancosPlan(CVM_PULL_YEARS)
      .then(setPlan)
      .catch((e) => setErr(e.message))
      .finally(() => setPlanning(false))
  }

  const pull = () => {
    setPlan(null)
    setStarting(true)
    api.cvmBalancosPull(CVM_PULL_YEARS)
      .then((d) => { setStatus(d); setErr(null) })
      .catch((e) => setErr(e.message))
      .finally(() => setStarting(false))
  }

  const lake = status?.data_lake
  const toDownload = plan?.rows.filter((r) => r.download) ?? []
  const lowDisk = plan && plan.disk_free_bytes / 1024 ** 3 < CVM_REQUIRED_GB

  return (
    <div>
      <h2>🏛️ CVM Balance sheet data</h2>
      <p className="muted">
        Balanços patrimoniais (Ativo + Passivo, consolidado e individual) das companhias abertas,
        a partir dos dados abertos da CVM: DFP (anual) + ITR (trimestral). A coleta é incremental:
        só baixa anos novos, anos que mudaram na CVM (ex.: empresa nova com histórico) e os{' '}
        {plan?.refresh_years ?? 2} anos mais recentes. Depois, a série usada em Valuation e Crédito
        é reprocessada automaticamente.
      </p>

      {err && <div className="error">Erro: {err}</div>}

      {status && (
        <div className="cards">
          <div className="card">
            <h4>Data lake</h4>
            <table className="kv">
              <tbody>
                <tr><td>DFP (anual)</td><td>{fmtNum(lake?.DFP.files)} arquivos · {fmtBytes(lake?.DFP.bytes)}</td></tr>
                <tr><td>ITR (trimestral)</td><td>{fmtNum(lake?.ITR.files)} arquivos · {fmtBytes(lake?.ITR.bytes)}</td></tr>
                <tr><td>Última sincronização</td><td>{fmtDate(status.last_sync)}</td></tr>
                <tr><td>Espaço livre no disco</td><td>{fmtBytes(status.disk_free_bytes)}</td></tr>
              </tbody>
            </table>
          </div>
          <div className="card">
            <h4>Última coleta</h4>
            <table className="kv">
              <tbody>
                <tr><td>Estado</td><td>{status.state}{status.step ? ` (${status.step})` : ''}</td></tr>
                <tr><td>Anos</td><td>{status.start_year ? `${status.start_year} → ${status.end_year}` : '—'}</td></tr>
                <tr><td>Pacotes baixados</td><td>{fmtNum(status.downloaded)}</td></tr>
                <tr><td>Início</td><td>{fmtDate(status.started_at)}</td></tr>
                <tr><td>Fim</td><td>{fmtDate(status.finished_at)}</td></tr>
              </tbody>
            </table>
          </div>
        </div>
      )}

      <div className="toolbar" style={{ marginTop: 14 }}>
        <button
          className="primary"
          onClick={askPlan}
          disabled={running || starting || planning || !!plan}
        >
          {running
            ? 'Puxando balanços…'
            : planning
              ? 'Verificando o que precisa baixar…'
              : `Puxar ${CVM_PULL_YEARS} anos de balanço CVM`}
        </button>
      </div>

      {plan && (
        <div className="warn">
          <p style={{ marginTop: 0 }}>
            <b>Você tem pelo menos {CVM_REQUIRED_GB} GB de espaço livre no computador?</b>
          </p>
          <p>
            {toDownload.length > 0 ? (
              <>
                Vai baixar <b>{toDownload.length} pacote(s)</b> (~{fmtBytes(plan.download_bytes)} compactado)
                da CVM; <b>{plan.n_up_to_date}</b> já estão em dia e não serão baixados de novo.
              </>
            ) : (
              <>Tudo em dia — nenhum pacote precisa ser baixado.</>
            )}{' '}
            Espaço livre detectado: <b>{fmtBytes(plan.disk_free_bytes)}</b>.
          </p>
          {lowDisk && <p><b>⚠️ O disco tem menos de {CVM_REQUIRED_GB} GB livres.</b></p>}

          {toDownload.length > 0 && (
            <ul style={{ margin: '0 0 10px', paddingLeft: 20 }}>
              {toDownload.map((r) => (
                <li key={`${r.doc}-${r.year}`}>
                  {r.doc} {r.year} — {CVM_DECISIONS[r.decision] ?? r.decision}
                  {r.zip_bytes ? ` · ${fmtBytes(r.zip_bytes)}` : ''}
                </li>
              ))}
            </ul>
          )}

          <details style={{ marginBottom: 10 }}>
            <summary className="small">Ver plano completo ({plan.rows.length} pacotes)</summary>
            <div className="table-wrap">
              <table>
                <thead>
                  <tr><th>Doc</th><th>Ano</th><th>Decisão</th><th>Zip</th><th>Motivo</th></tr>
                </thead>
                <tbody>
                  {plan.rows.map((r) => (
                    <tr key={`${r.doc}-${r.year}`}>
                      <td>{r.doc}</td>
                      <td>{r.year}</td>
                      <td>{CVM_DECISIONS[r.decision] ?? r.decision}</td>
                      <td>{fmtBytes(r.zip_bytes)}</td>
                      <td>{r.reason}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </details>

          <div className="toolbar">
            <button className="primary" onClick={pull}>
              {toDownload.length > 0 ? `Sim, tenho ${CVM_REQUIRED_GB} GB — puxar` : 'Sincronizar mesmo assim'}
            </button>
            <button className="doc-link-btn" onClick={() => setPlan(null)}>Cancelar</button>
          </div>
        </div>
      )}

      {status?.state === 'done' && (
        <div className="ok">
          {status.downloaded
            ? `✓ ${status.downloaded} pacote(s) atualizado(s) e série reprocessada.`
            : '✓ Tudo em dia — nada novo para baixar.'}
        </div>
      )}
      {status?.state === 'error' && (
        <div className="error" style={{ marginTop: 10 }}>
          A coleta falhou (código {status.returncode ?? '—'}). Veja o log abaixo.
        </div>
      )}

      {status?.log?.length > 0 && (
        <>
          <h4>Log</h4>
          <pre className="formula" style={{ maxHeight: 320, overflow: 'auto', fontSize: 12 }}>
            {status.log.join('\n')}
          </pre>
        </>
      )}
    </div>
  )
}
