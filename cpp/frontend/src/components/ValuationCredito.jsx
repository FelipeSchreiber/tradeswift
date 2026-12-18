import { Fragment, useEffect, useMemo, useState } from 'react'
import { api } from '../api.js'
import InfoTip from './InfoTip.jsx'
import Plot from './Plot.jsx'

const TABS = [
  { id: 'balanco', label: 'Balanço' },
  { id: 'composicao', label: 'Composição' },
  { id: 'indicadores', label: 'Indicadores de crédito' },
  { id: 'tabela', label: 'Tabela' }
]

const SCOPE_LABEL = { con: 'Consolidado', ind: 'Individual' }

// --------------------------------------------------------------------------- //
// Helpers
// --------------------------------------------------------------------------- //
const UNITS = [
  { div: 1e9, label: 'R$ bi' },
  { div: 1e6, label: 'R$ mi' },
  { div: 1e3, label: 'R$ mil' },
  { div: 1, label: 'R$' }
]

// Unidade de exibição a partir do maior valor absoluto da série.
const unitFor = (values) => {
  const max = Math.max(0, ...values.filter((v) => v != null).map(Math.abs))
  return UNITS.find((u) => max >= u.div) ?? UNITS[UNITS.length - 1]
}

const fmtBRL = (v) => {
  if (v == null) return '—'
  const u = unitFor([v])
  const n = (v / u.div).toLocaleString('pt-BR', { maximumFractionDigits: 2 })
  const suffix = u.label.slice(3) // 'R$ bi' → 'bi'
  return suffix ? `R$ ${n} ${suffix}` : `R$ ${n}`
}

const fmtPct = (v, digits = 1) =>
  v == null ? '—' : `${(v * 100).toLocaleString('pt-BR', { maximumFractionDigits: digits, minimumFractionDigits: digits })}%`

const fmtX = (v) =>
  v == null ? '—' : `${v.toLocaleString('pt-BR', { maximumFractionDigits: 2, minimumFractionDigits: 2 })}x`

const ratio = (a, b) => (a == null || b == null || b === 0 ? null : a / b)

const normalize = (s) =>
  String(s).normalize('NFKD').replace(/[\u0300-\u036f]/g, '').trim().toLowerCase()

// Conta de nível 2 cuja descrição começa com `prefix` (ex.: 'ativo circulante').
// startsWith evita casar "Ativo Não Circulante".
const findAccount = (composicao, prefix) =>
  composicao.find((c) => normalize(c.ds_conta).startsWith(prefix)) ?? null

// Índice do mesmo trimestre um ano antes ('2024T1' → '2023T1').
const yoyIndex = (quarters, i) => {
  const m = /^(\d{4})T(\d)$/.exec(quarters[i] ?? '')
  return m ? quarters.indexOf(`${Number(m[1]) - 1}T${m[2]}`) : -1
}

const growth = (series, quarters, i) => {
  const j = yoyIndex(quarters, i)
  if (j < 0) return null
  const prev = series[j]
  const cur = series[i]
  return cur == null || prev == null || prev === 0 ? null : cur / Math.abs(prev) - (prev < 0 ? -1 : 1)
}

const scaled = (values, div) => values.map((v) => (v == null ? null : v / div))

// --------------------------------------------------------------------------- //
// Componente principal
// --------------------------------------------------------------------------- //
export default function ValuationCredito() {
  const [tab, setTab] = useState('balanco')
  const [query, setQuery] = useState('')
  const [companies, setCompanies] = useState(null)
  const [total, setTotal] = useState(0)
  const [listErr, setListErr] = useState(null)
  const [cdCvm, setCdCvm] = useState('')
  const [scope, setScope] = useState('con')
  const [bs, setBs] = useState(null)
  const [bsErr, setBsErr] = useState(null)
  const [loading, setLoading] = useState(false)

  // Busca no servidor com debounce (são milhares de companhias).
  useEffect(() => {
    let alive = true
    const t = setTimeout(() => {
      api.valuationCompanies(query.trim())
        .then((d) => {
          if (!alive) return
          setCompanies(d.companies)
          setTotal(d.total)
          setListErr(null)
        })
        .catch((e) => alive && setListErr(e.message))
    }, 300)
    return () => {
      alive = false
      clearTimeout(t)
    }
  }, [query])

  useEffect(() => {
    if (!cdCvm) {
      setBs(null)
      return
    }
    let alive = true
    setLoading(true)
    setBsErr(null)
    api.valuationBalanceSheet(cdCvm, scope)
      .then((d) => {
        if (!alive) return
        setBs(d)
        // O backend cai pro escopo disponível se o pedido não existe.
        if (d.scope !== scope) setScope(d.scope)
      })
      .catch((e) => alive && setBsErr(e.message))
      .finally(() => alive && setLoading(false))
    return () => {
      alive = false
    }
  }, [cdCvm, scope])

  const noData = companies && companies.length === 0 && !query.trim()

  return (
    <div>
      <h2>💳 Valuation e Crédito</h2>
      <p className="muted">
        Balanços patrimoniais das companhias abertas (CVM — DFP anual + ITR trimestral):
        estrutura de capital, composição e indicadores de crédito.
      </p>

      {listErr && <div className="error">Erro ao listar empresas: {listErr}</div>}

      {noData ? (
        <div className="warn">
          Nenhum balanço processado ainda. Rode a coleta em{' '}
          <b>Dados → Other Data → CVM Balance sheet data</b> e volte aqui.
        </div>
      ) : (
        <div className="toolbar">
          <CompanyPicker
            companies={companies ?? []}
            total={total}
            query={query}
            onQuery={setQuery}
            cdCvm={cdCvm}
            onSelect={setCdCvm}
          />
          {bs && (
            <div className="field">
              <span>
                Escopo <InfoTip title="Consolidado × Individual"><ScopeHelp /></InfoTip>
              </span>
              <div className="subtabs" style={{ border: 'none', padding: 0, margin: 0 }}>
                {['con', 'ind'].map((s) => (
                  <button
                    key={s}
                    className={scope === s ? 'tab active' : 'tab'}
                    disabled={!bs.scopes.includes(s)}
                    title={bs.scopes.includes(s) ? '' : 'Não publicado por esta empresa'}
                    onClick={() => setScope(s)}
                  >
                    {SCOPE_LABEL[s]}
                  </button>
                ))}
              </div>
            </div>
          )}
        </div>
      )}

      {bsErr && <div className="error">Erro: {bsErr}</div>}
      {loading && <div className="muted">Carregando balanço…</div>}

      {bs && !loading && (
        <>
          <p className="muted small">
            <b>{bs.denom_cia}</b> — CNPJ {bs.cnpj} · CVM {bs.cd_cvm} · {SCOPE_LABEL[bs.scope]} ·{' '}
            {bs.quarters[0]} → {bs.quarters[bs.quarters.length - 1]} ({bs.quarters.length} períodos)
          </p>
          <Kpis bs={bs} />

          <nav className="subtabs">
            {TABS.map((t) => (
              <button
                key={t.id}
                className={tab === t.id ? 'tab active' : 'tab'}
                onClick={() => setTab(t.id)}
              >
                {t.label}
              </button>
            ))}
          </nav>

          <section className="panel">
            {tab === 'balanco' && <BalancoTab bs={bs} />}
            {tab === 'composicao' && <ComposicaoTab bs={bs} />}
            {tab === 'indicadores' && <IndicadoresTab bs={bs} />}
            {tab === 'tabela' && <TabelaTab bs={bs} />}
          </section>
        </>
      )}
    </div>
  )
}

// Explicação do seletor de escopo (popover do (i) ao lado de "Escopo").
function ScopeHelp() {
  return (
    <>
      <p>
        Toda companhia aberta entrega à CVM até duas versões do balanço:
      </p>
      <p>
        <b>Consolidado</b> — a controladora <i>e suas controladas</i> como se fossem uma
        empresa só: ativos e passivos do grupo somados linha a linha, operações entre
        empresas do grupo eliminadas e participação de minoritários (não controladores)
        incluída no PL. É a visão econômica do grupo — a padrão para análise de crédito
        e valuation.
      </p>
      <p>
        <b>Individual</b> — só a controladora, como pessoa jurídica. As controladas não
        entram linha a linha: aparecem numa única conta de <i>Investimentos</i>
        (equivalência patrimonial). Mostra a holding em si: quanto de dívida está nela e
        quanto ela depende das controladas.
      </p>
      <p>
        <b>Exemplo:</b> uma dívida dentro de uma subsidiária aparece no Consolidado, mas
        não no Individual — por isso a alavancagem pode diferir bastante entre os dois.
      </p>
      <p className="muted">
        Escopo indisponível fica desabilitado: empresas sem controladas costumam
        publicar só o Individual.
      </p>
    </>
  )
}

function CompanyPicker({ companies, total, query, onQuery, cdCvm, onSelect }) {
  const selectedMissing = cdCvm && !companies.some((c) => c.cd_cvm === cdCvm)
  return (
    <div className="field" style={{ minWidth: 420 }}>
      <span>Empresa</span>
      <input
        type="text"
        className="eval-fund-search"
        placeholder="Buscar por nome, CNPJ ou código CVM…"
        value={query}
        onChange={(e) => onQuery(e.target.value)}
      />
      <select value={cdCvm} onChange={(e) => onSelect(e.target.value)}>
        <option value="">
          {companies.length
            ? `Selecione uma empresa (${companies.length}${total > companies.length ? ` de ${total}` : ''})`
            : 'Nenhuma empresa encontrada'}
        </option>
        {selectedMissing && <option value={cdCvm}>(selecionada)</option>}
        {companies.map((c) => (
          <option key={c.cd_cvm} value={c.cd_cvm}>
            {c.name} — {c.cnpj} ({c.primeiro.slice(0, 4)}→{c.ultimo.slice(0, 4)}, {c.n_periodos} per.)
          </option>
        ))}
      </select>
    </div>
  )
}

// --------------------------------------------------------------------------- //
// KPIs do último período
// --------------------------------------------------------------------------- //
function Kpis({ bs }) {
  const i = bs.quarters.length - 1
  const alav = bs.passivo_terceiros.map((t, k) => ratio(t, bs.patrimonio_liquido[k]))
  const items = [
    { label: 'Ativo Total', value: fmtBRL(bs.ativo_total[i]), g: growth(bs.ativo_total, bs.quarters, i) },
    { label: 'Passivo de Terceiros', value: fmtBRL(bs.passivo_terceiros[i]), g: growth(bs.passivo_terceiros, bs.quarters, i) },
    { label: 'Patrimônio Líquido', value: fmtBRL(bs.patrimonio_liquido[i]), g: growth(bs.patrimonio_liquido, bs.quarters, i) },
    { label: 'Alavancagem (Terc./PL)', value: fmtX(alav[i]), g: growth(alav, bs.quarters, i) }
  ]
  return (
    <div className="metrics">
      {items.map((it) => (
        <div className="metric" key={it.label}>
          <span className="metric-label">{it.label} · {bs.quarters[i]}</span>
          <span className="metric-value">{it.value}</span>
          <span
            className="metric-sub"
            style={{ color: it.g == null ? undefined : it.g >= 0 ? '#047857' : '#b91c1c' }}
          >
            {it.g == null ? 'sem comparativo YoY' : `${it.g >= 0 ? '▲' : '▼'} ${fmtPct(it.g)} YoY`}
          </span>
        </div>
      ))}
    </div>
  )
}

// --------------------------------------------------------------------------- //
// Abas
// --------------------------------------------------------------------------- //
const baseLayout = (yTitle, extra = {}) => ({
  height: 460,
  hovermode: 'x unified',
  margin: { l: 70, r: 20, t: 10, b: 50 },
  legend: { orientation: 'h', y: -0.15 },
  xaxis: { type: 'category', title: 'Trimestre' },
  yaxis: { title: yTitle },
  ...extra
})

function BalancoTab({ bs }) {
  const u = unitFor(bs.ativo_total)
  const series = [
    { name: 'Ativo Total', y: bs.ativo_total, color: '#2563eb' },
    { name: 'Passivo de Terceiros', y: bs.passivo_terceiros, color: '#dc2626' },
    { name: 'Patrimônio Líquido', y: bs.patrimonio_liquido, color: '#059669' }
  ]
  const data = series.map((s) => ({
    type: 'scatter',
    mode: 'lines+markers',
    name: s.name,
    x: bs.quarters,
    y: scaled(s.y, u.div),
    line: { color: s.color, width: 2 },
    marker: { size: 4 },
    hovertemplate: `<b>${s.name}</b>: %{y:,.2f} ${u.label}<extra></extra>`
  }))
  return (
    <div>
      <h3>Estrutura de capital ao longo do tempo</h3>
      <p className="muted">
        Ativo Total = Passivo de Terceiros + Patrimônio Líquido. Passivo de Terceiros é o
        Passivo Total menos o PL (dívida + demais obrigações).
      </p>
      <Plot data={data} layout={baseLayout(u.label)} />
    </div>
  )
}

function ComposicaoTab({ bs }) {
  const [mode, setMode] = useState('abs')
  return (
    <div>
      <div className="toolbar" style={{ marginTop: 0 }}>
        <div className="subtabs" style={{ border: 'none', padding: 0, margin: 0 }}>
          <button className={mode === 'abs' ? 'tab active' : 'tab'} onClick={() => setMode('abs')}>R$</button>
          <button className={mode === 'pct' ? 'tab active' : 'tab'} onClick={() => setMode('pct')}>% do total</button>
        </div>
      </div>
      <h3>Composição do Ativo</h3>
      <StackedComposition bs={bs} rows={bs.ativo_composicao} totals={bs.ativo_total} mode={mode} />
      <h3>Composição do Passivo + PL</h3>
      <StackedComposition bs={bs} rows={bs.passivo_composicao} totals={bs.passivo_total} mode={mode} />
    </div>
  )
}

function StackedComposition({ bs, rows, totals, mode }) {
  const u = unitFor(totals)
  const data = rows.map((r) => {
    const y = mode === 'pct'
      ? r.values.map((v, k) => {
        const p = ratio(v, totals[k])
        return p == null ? null : p * 100
      })
      : scaled(r.values, u.div)
    const label = `${r.cd_conta} ${r.ds_conta}`
    return {
      type: 'scatter',
      mode: 'lines',
      name: label,
      x: bs.quarters,
      y,
      stackgroup: 'comp',
      hovertemplate: mode === 'pct'
        ? `<b>${label}</b>: %{y:.1f}%<extra></extra>`
        : `<b>${label}</b>: %{y:,.2f} ${u.label}<extra></extra>`
    }
  })
  if (!data.length) return <p className="muted">Sem contas de nível 2 para esta empresa.</p>
  return <Plot data={data} layout={baseLayout(mode === 'pct' ? '% do total' : u.label)} />
}

function IndicadoresTab({ bs }) {
  const ac = findAccount(bs.ativo_composicao, 'ativo circulante')
  const pc = findAccount(bs.passivo_composicao, 'passivo circulante')

  const ratios = [
    {
      name: 'Alavancagem (Terceiros / PL)',
      y: bs.passivo_terceiros.map((t, k) => ratio(t, bs.patrimonio_liquido[k])),
      fmt: 'x',
      color: '#dc2626'
    },
    ac && pc && {
      name: 'Liquidez corrente (AC / PC)',
      y: ac.values.map((a, k) => ratio(a, pc.values[k])),
      fmt: 'x',
      color: '#7c3aed'
    }
  ].filter(Boolean)

  const shares = [
    {
      name: 'Endividamento (Terceiros / Ativo)',
      y: bs.passivo_terceiros.map((t, k) => ratio(t, bs.ativo_total[k])),
      color: '#ea580c'
    },
    {
      name: 'Capitalização (PL / Ativo)',
      y: bs.patrimonio_liquido.map((e, k) => ratio(e, bs.ativo_total[k])),
      color: '#059669'
    }
  ]

  const ratioData = ratios.map((s) => ({
    type: 'scatter',
    mode: 'lines+markers',
    name: s.name,
    x: bs.quarters,
    y: s.y,
    line: { color: s.color, width: 2 },
    marker: { size: 4 },
    hovertemplate: `<b>${s.name}</b>: %{y:.2f}x<extra></extra>`
  }))
  const shareData = shares.map((s) => ({
    type: 'scatter',
    mode: 'lines+markers',
    name: s.name,
    x: bs.quarters,
    y: s.y.map((v) => (v == null ? null : v * 100)),
    line: { color: s.color, width: 2 },
    marker: { size: 4 },
    hovertemplate: `<b>${s.name}</b>: %{y:.1f}%<extra></extra>`
  }))

  const i = bs.quarters.length - 1
  return (
    <div>
      <div className="metrics">
        {[...ratios.map((s) => ({ ...s, v: fmtX(s.y[i]) })), ...shares.map((s) => ({ ...s, v: fmtPct(s.y[i]) }))].map((s) => (
          <div className="metric" key={s.name}>
            <span className="metric-label">{s.name}</span>
            <span className="metric-value">{s.v}</span>
            <span className="metric-sub muted">{bs.quarters[i]}</span>
          </div>
        ))}
      </div>

      <h3>Múltiplos (x)</h3>
      <Plot data={ratioData} layout={baseLayout('x')} style={{ height: 380 }} />
      {!(ac && pc) && (
        <p className="muted small">
          Liquidez corrente omitida: a empresa não separa Ativo/Passivo Circulante no plano
          de contas (típico de bancos e seguradoras).
        </p>
      )}

      <h3>Estrutura (% do Ativo Total)</h3>
      <Plot
        data={shareData}
        layout={baseLayout('% do Ativo', { yaxis: { title: '% do Ativo', ticksuffix: '%' } })}
        style={{ height: 380 }}
      />
    </div>
  )
}

const TABLE_VIEWS = [
  { id: 'periodo', label: 'Período' },
  { id: 'anos', label: '4 anos + último trimestre' }
]

const isPL = (ds) => normalize(ds).startsWith('patrimonio liquido')

// Linhas da tabela: total de cada lado + contas de nível 2 + passivo de terceiros.
// `liability`: obrigação — queda é boa (cor invertida). O PL fica de fora: PL
// crescendo é bom, como no ativo.
const tableRows = (bs) => {
  const side = (cd, ds, total, comp, liability) => [
    { cd, ds, values: total, total, head: true, liability },
    ...comp.map((c) => ({
      cd: c.cd_conta, ds: c.ds_conta, values: c.values, total, liability: liability && !isPL(c.ds_conta)
    }))
  ]
  return [
    ...side('1', 'Ativo Total', bs.ativo_total, bs.ativo_composicao, false),
    ...side('2', 'Passivo Total', bs.passivo_total, bs.passivo_composicao, true),
    { cd: '', ds: 'Passivo de Terceiros (Passivo Total − PL)', values: bs.passivo_terceiros, total: bs.passivo_total, derived: true, liability: true }
  ]
}

const rowStyle = (r) => (r.head ? { fontWeight: 700 } : r.derived ? { fontStyle: 'italic' } : undefined)
// Verde = melhora: alta no ativo/PL, queda nas obrigações.
const growthColor = (g, liability = false) =>
  g == null || g === 0 ? undefined : (g > 0) !== liability ? '#047857' : '#b91c1c'
const fmtGrowth = (g) => (g == null ? '—' : `${g >= 0 ? '+' : ''}${fmtPct(g)}`)

// Unidade única da tabela (R$ bi / mi / mil), escolhida pelo maior valor exibido
// nas colunas `idxs` — as células mostram só o número, a unidade vai no cabeçalho.
const tableUnit = (rows, idxs) => unitFor(rows.flatMap((r) => idxs.map((k) => r.values[k])))

const fmtIn = (v, unit) =>
  v == null
    ? '—'
    : (v / unit.div).toLocaleString('pt-BR', { minimumFractionDigits: 2, maximumFractionDigits: 2 })

function UnitNote({ unit }) {
  return <div className="muted small" style={{ fontWeight: 400 }}>valores em {unit.label}</div>
}

function AccountCells({ r }) {
  return (
    <>
      <td className="row-head" style={rowStyle(r)}>{r.cd}</td>
      <td style={{ textAlign: 'left', paddingLeft: r.head || r.derived ? 10 : 24 }}>{r.ds}</td>
    </>
  )
}

// Fechamentos anuais (T4) dos 4 anos anteriores ao último período + o último período.
const annualColumns = (bs) => {
  const last = bs.quarters.length - 1
  const years = []
  for (let k = last - 1; k >= 0 && years.length < 4; k--) {
    if (bs.quarters[k].endsWith('T4')) years.unshift(k)
  }
  return [
    ...years.map((k) => ({ idx: k, label: bs.quarters[k].slice(0, 4), sub: bs.dates[k] })),
    { idx: last, label: bs.quarters[last], sub: `${bs.dates[last]} · último` }
  ]
}

function TabelaTab({ bs }) {
  const [view, setView] = useState('periodo')
  const rows = useMemo(() => tableRows(bs), [bs])

  return (
    <div>
      <div className="subtabs" style={{ border: 'none', padding: 0 }}>
        {TABLE_VIEWS.map((v) => (
          <button
            key={v.id}
            className={view === v.id ? 'tab active' : 'tab'}
            onClick={() => setView(v.id)}
          >
            {v.label}
          </button>
        ))}
      </div>
      {view === 'periodo' && <TabelaPeriodo bs={bs} rows={rows} />}
      {view === 'anos' && <TabelaAnual bs={bs} rows={rows} />}
      <p className="muted small">
        Unidade única por tabela (R$ bi / mi / mil, indicada no cabeçalho), escolhida
        pelo maior valor exibido. Cores da Var. YoY:{' '}
        <span style={{ color: '#047857' }}>verde = melhora</span> (alta no ativo e no PL,
        queda nas contas de passivo) e <span style={{ color: '#b91c1c' }}>vermelho = piora</span>.
      </p>
    </div>
  )
}

function TabelaPeriodo({ bs, rows }) {
  const [idx, setIdx] = useState(bs.quarters.length - 1)
  const j = yoyIndex(bs.quarters, idx)
  const unit = tableUnit(rows, j >= 0 ? [idx, j] : [idx])

  return (
    <>
      <div className="toolbar" style={{ marginTop: 0 }}>
        <label className="field">
          <span>Período</span>
          <select value={idx} onChange={(e) => setIdx(Number(e.target.value))}>
            {bs.quarters.map((q, k) => (
              <option key={q + k} value={k}>{q} ({bs.dates[k]})</option>
            ))}
          </select>
        </label>
      </div>
      <div className="table-wrap">
        <table style={{ width: '100%' }}>
          <thead>
            <tr>
              <th className="row-head">Conta</th>
              <th className="row-head">
                Descrição
                <UnitNote unit={unit} />
              </th>
              <th>{bs.quarters[idx]}</th>
              <th>% do lado</th>
              <th>{j >= 0 ? bs.quarters[j] : 'Ano anterior'}</th>
              <th>Var. YoY</th>
            </tr>
          </thead>
          <tbody>
            {rows.map((r) => {
              const cur = r.values[idx]
              const g = growth(r.values, bs.quarters, idx)
              return (
                <tr key={`${r.cd}-${r.ds}`} style={rowStyle(r)}>
                  <AccountCells r={r} />
                  <td>{fmtIn(cur, unit)}</td>
                  <td>{fmtPct(ratio(cur, r.total[idx]))}</td>
                  <td>{fmtIn(j >= 0 ? r.values[j] : null, unit)}</td>
                  <td style={{ color: growthColor(g, r.liability) }}>{fmtGrowth(g)}</td>
                </tr>
              )
            })}
          </tbody>
        </table>
      </div>
    </>
  )
}

function TabelaAnual({ bs, rows }) {
  const cols = annualColumns(bs)
  const unit = tableUnit(rows, cols.map((c) => c.idx))
  // Separador visual entre os blocos (valor | var.) de cada período.
  const sep = { borderLeft: '2px solid var(--muted)' }

  return (
    <>
      <p className="muted small">
        Fechamentos anuais (31/12, DFP) dos últimos 4 anos + o trimestre mais recente.
        Var. YoY compara cada coluna com o mesmo período do ano anterior
        {cols.length < 5 ? ` — esta empresa só tem ${cols.length - 1} fechamento(s) anual(is) antes do último período` : ''}.
      </p>
      <div className="table-wrap">
        <table style={{ width: '100%' }}>
          <thead>
            <tr>
              <th className="row-head" rowSpan={2}>Conta</th>
              <th className="row-head" rowSpan={2}>
                Descrição
                <UnitNote unit={unit} />
              </th>
              {cols.map((c) => (
                <th key={c.idx} colSpan={2} style={sep}>
                  {c.label}
                  <div className="muted small" style={{ fontWeight: 400 }}>{c.sub}</div>
                </th>
              ))}
            </tr>
            <tr>
              {cols.map((c) => (
                <Fragment key={c.idx}>
                  <th style={sep}>Valor</th>
                  <th>Var. YoY</th>
                </Fragment>
              ))}
            </tr>
          </thead>
          <tbody>
            {rows.map((r) => (
              <tr key={`${r.cd}-${r.ds}`} style={rowStyle(r)}>
                <AccountCells r={r} />
                {cols.map((c) => {
                  const g = growth(r.values, bs.quarters, c.idx)
                  return (
                    <Fragment key={c.idx}>
                      <td style={sep}>{fmtIn(r.values[c.idx], unit)}</td>
                      <td style={{ color: growthColor(g, r.liability) }}>{fmtGrowth(g)}</td>
                    </Fragment>
                  )
                })}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </>
  )
}
