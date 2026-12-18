import { useEffect, useMemo, useState } from 'react'
import { api } from '../api.js'
import InfoTip from './InfoTip.jsx'
import Plot from './Plot.jsx'

const TABS = [
  { id: 'composicao', label: 'Composição' },
  { id: 'setores', label: 'Concentração e setores' },
  { id: 'lookthrough', label: 'IBOV look-through' },
  { id: 'scatter', label: 'Peso × fundamentos' }
]

const MATCH_LABEL = {
  fca: { text: 'FCA', color: '#047857', title: 'Código de negociação idêntico no cadastro (FCA) da CVM' },
  raiz: { text: 'raiz', color: '#b45309', title: 'Mesma raiz de 4 letras de um ticker do FCA' },
  override: { text: 'manual', color: '#2563eb', title: 'Associação manual (data/processors/ibov/ticker_overrides.csv)' },
  '': { text: 'sem match', color: '#b91c1c', title: 'Ticker sem companhia CVM associada' }
}

// Indicadores por empresa: rótulo, formatação e se só vale para não-financeiras.
const METRICS = {
  roe: { label: 'ROE (LTM)', fmt: 'pct' },
  passivo_pl: { label: 'Passivo de terceiros / PL', fmt: 'x' },
  margem_ebitda: { label: 'Margem EBITDA (LTM)', fmt: 'pct', naoFin: true },
  margem_liquida: { label: 'Margem líquida (LTM)', fmt: 'pct', naoFin: true },
  dl_ebitda: { label: 'Dívida líquida / EBITDA', fmt: 'x', naoFin: true }
}

const COLOR_FIN = '#7c3aed'
const COLOR_NAO_FIN = '#2563eb'

// --------------------------------------------------------------------------- //
// Helpers
// --------------------------------------------------------------------------- //
const fmtPct = (v, digits = 1) =>
  v == null ? '—' : `${(v * 100).toLocaleString('pt-BR', { maximumFractionDigits: digits, minimumFractionDigits: digits })}%`

const fmtX = (v) =>
  v == null ? '—' : `${v.toLocaleString('pt-BR', { maximumFractionDigits: 2, minimumFractionDigits: 2 })}x`

const fmtNum = (v, digits = 0) =>
  v == null ? '—' : v.toLocaleString('pt-BR', { maximumFractionDigits: digits })

const fmtBRL = (v) => {
  if (v == null) return '—'
  const units = [[1e9, 'bi'], [1e6, 'mi'], [1e3, 'mil']]
  const [div, suffix] = units.find(([d]) => Math.abs(v) >= d) ?? [1, '']
  return `R$ ${(v / div).toLocaleString('pt-BR', { maximumFractionDigits: 1 })}${suffix ? ` ${suffix}` : ''}`
}

const fmtMetric = (key, v) => (METRICS[key]?.fmt === 'pct' ? fmtPct(v) : fmtX(v))

// --------------------------------------------------------------------------- //
// Componente principal
// --------------------------------------------------------------------------- //
export default function Ibov() {
  const [tab, setTab] = useState('composicao')
  const [comp, setComp] = useState(null)
  const [an, setAn] = useState(null)
  const [err, setErr] = useState(null)

  useEffect(() => {
    let alive = true
    Promise.all([api.ibovComposition(), api.ibovAnalytics()])
      .then(([c, a]) => {
        if (!alive) return
        setComp(c)
        setAn(a)
      })
      .catch((e) => alive && setErr(e.message))
    return () => {
      alive = false
    }
  }, [])

  return (
    <div>
      <h2>🇧🇷 IBOV</h2>
      <p className="muted">
        Composição do Ibovespa ligada aos balanços das companhias na CVM (Balanço + DRE/DVA):
        concentração, setores e fundamentos do índice.
      </p>

      {err && (
        <div className="error">
          Erro ao carregar o IBOV: {err}. Confira se o snapshot está em{' '}
          <code>data_lake/b3/ibov/composition/</code> e rode{' '}
          <code>python -m data.processors.ibov.ticker_map</code>.
        </div>
      )}
      {!err && !an && <div className="muted">Carregando…</div>}

      {comp && an && (
        <>
          <Kpis comp={comp} an={an} />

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
            {tab === 'composicao' && <ComposicaoTab comp={comp} an={an} />}
            {tab === 'setores' && <SetoresTab an={an} />}
            {tab === 'lookthrough' && <LookThroughTab an={an} />}
            {tab === 'scatter' && <ScatterTab an={an} />}
          </section>
        </>
      )}
    </div>
  )
}

// --------------------------------------------------------------------------- //
// KPIs
// --------------------------------------------------------------------------- //
function Kpis({ comp, an }) {
  const c = an.concentracao.empresas ?? an.concentracao.tickers
  const items = [
    { label: 'Snapshot', value: comp.date, sub: `${an.concentracao.tickers.n} ativos · ${c.n} empresas` },
    { label: 'Top 10 empresas', value: fmtPct(c.top10), sub: `top 5: ${fmtPct(c.top5)}` },
    {
      label: 'Nº efetivo de empresas',
      value: fmtNum(c.n_efetivo, 1),
      sub: `HHI ${fmtNum(c.hhi * 10000)} · 1/HHI`
    },
    {
      label: 'Peso associado à CVM',
      value: fmtPct(an.matched_weight),
      sub: `${comp.rows.filter((r) => r.cd_cvm).length}/${comp.rows.length} tickers`
    }
  ]
  return (
    <div className="metrics">
      {items.map((it) => (
        <div className="metric" key={it.label}>
          <span className="metric-label">{it.label}</span>
          <span className="metric-value">{it.value}</span>
          <span className="metric-sub">{it.sub}</span>
        </div>
      ))}
    </div>
  )
}

// --------------------------------------------------------------------------- //
// Composição + associação ticker → CVM
// --------------------------------------------------------------------------- //
function useSort(rows, initialKey, initialDir = 'desc') {
  const [key, setKey] = useState(initialKey)
  const [dir, setDir] = useState(initialDir)
  const sorted = useMemo(() => {
    const out = [...rows]
    out.sort((a, b) => {
      const va = a[key]
      const vb = b[key]
      if (va == null && vb == null) return 0
      if (va == null) return 1
      if (vb == null) return -1
      const cmp = typeof va === 'number' ? va - vb : String(va).localeCompare(String(vb), 'pt-BR')
      return dir === 'asc' ? cmp : -cmp
    })
    return out
  }, [rows, key, dir])
  const toggle = (k) => {
    if (k === key) setDir((d) => (d === 'asc' ? 'desc' : 'asc'))
    else {
      setKey(k)
      setDir('desc')
    }
  }
  const arrow = (k) => (k === key ? (dir === 'asc' ? ' ▲' : ' ▼') : '')
  return { sorted, toggle, arrow }
}

function ComposicaoTab({ comp, an }) {
  const byCvm = useMemo(
    () => Object.fromEntries(an.companies.map((c) => [c.cd_cvm, c])),
    [an]
  )
  const rows = useMemo(
    () => comp.rows.map((r) => ({ ...r, dt_balanco: byCvm[r.cd_cvm]?.dt_balanco ?? null, defasado: byCvm[r.cd_cvm]?.defasado })),
    [comp, byCvm]
  )
  const { sorted, toggle, arrow } = useSort(rows, 'weight')
  const cols = [
    ['ticker', 'Ticker'],
    ['weight', 'Peso'],
    ['position', 'Qtd. teórica'],
    ['denom_cia', 'Companhia (CVM)'],
    ['cd_cvm', 'Cód. CVM'],
    ['setor', 'Setor'],
    ['match_method', 'Associação'],
    ['dt_balanco', 'Último balanço']
  ]

  return (
    <>
      <p className="muted small">
        Cada ticker é ligado à companhia pelo <b>FCA</b> (Formulário Cadastral da CVM: código
        de negociação → CNPJ → código CVM). Units e casos que o FCA não lista ficam em{' '}
        <code>ticker_overrides.csv</code>. Classes da mesma empresa (PETR3/PETR4, BBDC3/BBDC4)
        caem na mesma companhia.
      </p>
      <div className="table-wrap">
        <table style={{ width: '100%' }}>
          <thead>
            <tr>
              {cols.map(([k, label]) => (
                <th key={k} onClick={() => toggle(k)} style={{ cursor: 'pointer', whiteSpace: 'nowrap' }}>
                  {label}{arrow(k)}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {sorted.map((r) => {
              const m = MATCH_LABEL[r.match_method] ?? MATCH_LABEL['']
              return (
                <tr key={r.ticker}>
                  <td style={{ textAlign: 'left', fontWeight: 600 }}>{r.ticker}</td>
                  <td>{fmtPct(r.weight, 2)}</td>
                  <td>{fmtNum(r.position)}</td>
                  <td style={{ textAlign: 'left' }}>
                    {r.denom_cia ?? '—'}
                    {r.financeira && <span className="muted small"> · financeira</span>}
                  </td>
                  <td>{r.cd_cvm ?? '—'}</td>
                  <td style={{ textAlign: 'left' }}>{r.setor ?? '—'}</td>
                  <td style={{ color: m.color }} title={m.title}>{m.text}</td>
                  <td style={{ color: r.defasado ? '#b91c1c' : undefined }} title={r.defasado ? 'Balanço defasado em relação ao resto do índice' : ''}>
                    {r.dt_balanco ?? '—'}
                  </td>
                </tr>
              )
            })}
          </tbody>
        </table>
      </div>
    </>
  )
}

// --------------------------------------------------------------------------- //
// Concentração e setores
// --------------------------------------------------------------------------- //
function SetoresTab({ an }) {
  const treemap = useMemo(() => {
    const sectors = an.setores.map((s) => s.setor)
    const labels = ['IBOV', ...sectors]
    const parents = ['', ...sectors.map(() => 'IBOV')]
    // branchvalues 'remainder': o valor do setor é a soma das empresas (evita erro de
    // arredondamento do modo 'total', em que filhos não podem passar do pai).
    const values = [0, ...sectors.map(() => 0)]
    const ids = ['IBOV', ...sectors]
    for (const c of an.companies) {
      ids.push(`${c.setor}/${c.cd_cvm}`)
      labels.push(`${c.tickers.join(' ')}`)
      parents.push(c.setor)
      values.push(c.weight)
    }
    return [{
      type: 'treemap',
      ids,
      labels,
      parents,
      values,
      branchvalues: 'remainder',
      maxdepth: 3,
      texttemplate: '%{label}<br>%{value:.1%}',
      hovertemplate: '<b>%{label}</b><br>peso %{value:.2%}<br>%{percentParent:.0%} do pai<extra></extra>'
    }]
  }, [an])

  const bars = useMemo(() => {
    const s = [...an.setores].reverse()
    return [{
      type: 'bar',
      orientation: 'h',
      x: s.map((r) => r.weight * 100),
      y: s.map((r) => r.setor),
      marker: { color: COLOR_NAO_FIN },
      hovertemplate: '%{y}: %{x:.1f}%<extra></extra>'
    }]
  }, [an])

  const cE = an.concentracao.empresas
  const cT = an.concentracao.tickers

  return (
    <>
      <div className="cards">
        <div className="card">
          <h4>
            Concentração{' '}
            <InfoTip title="HHI e nº efetivo">
              <p>
                <b>HHI</b> (Herfindahl-Hirschman) = Σ peso². Vai de 1/N (pesos iguais) a 1
                (um ativo só).
              </p>
              <p>
                <b>Nº efetivo</b> = 1/HHI: quantas empresas de mesmo peso dariam a mesma
                concentração. Um IBOV com ~{fmtNum(cE?.n_efetivo)} "empresas efetivas" é bem menos
                diversificado do que as {cE?.n} empresas sugerem.
              </p>
            </InfoTip>
          </h4>
          <table style={{ width: '100%' }}>
            <thead>
              <tr><th style={{ textAlign: 'left' }}></th><th>Por ticker</th><th>Por empresa</th></tr>
            </thead>
            <tbody>
              <tr><td style={{ textAlign: 'left' }}>N</td><td>{cT.n}</td><td>{cE?.n ?? '—'}</td></tr>
              <tr><td style={{ textAlign: 'left' }}>Top 5</td><td>{fmtPct(cT.top5)}</td><td>{fmtPct(cE?.top5)}</td></tr>
              <tr><td style={{ textAlign: 'left' }}>Top 10</td><td>{fmtPct(cT.top10)}</td><td>{fmtPct(cE?.top10)}</td></tr>
              <tr><td style={{ textAlign: 'left' }}>HHI (×10⁴)</td><td>{fmtNum(cT.hhi * 1e4)}</td><td>{fmtNum(cE?.hhi * 1e4)}</td></tr>
              <tr><td style={{ textAlign: 'left' }}>Nº efetivo</td><td>{fmtNum(cT.n_efetivo, 1)}</td><td>{fmtNum(cE?.n_efetivo, 1)}</td></tr>
            </tbody>
          </table>
        </div>
      </div>

      <h3>Mapa do índice — setor → empresa</h3>
      <p className="muted small">
        Setor da CVM (FCA); holdings ("Emp. Adm. Part.") entram no setor das controladas.
        Clique num setor para abrir.
      </p>
      <Plot data={treemap} layout={{ height: 560, margin: { l: 0, r: 0, t: 10, b: 0 } }} style={{ height: 560 }} />

      <h3>Peso por setor</h3>
      <Plot
        data={bars}
        layout={{
          height: Math.max(320, an.setores.length * 24),
          margin: { l: 300, r: 20, t: 10, b: 40 },
          xaxis: { title: 'Peso no índice (%)' }
        }}
        style={{ height: Math.max(320, an.setores.length * 24) }}
      />
    </>
  )
}

// --------------------------------------------------------------------------- //
// Look-through ponderado
// --------------------------------------------------------------------------- //
const GROUPS = [
  { id: 'nao_financeiras', label: 'Não-financeiras' },
  { id: 'financeiras', label: 'Financeiras' },
  { id: 'todas', label: 'Índice inteiro' }
]

function LookThroughTab({ an }) {
  const lt = an.look_through
  return (
    <>
      <p className="muted small">
        Indicadores de cada empresa (último balanço + DRE dos últimos 12 meses) agregados
        pelo <b>peso no índice</b>. A mediana ponderada é mais robusta a casos extremos
        (PL pequeno, EBITDA perto de zero).{' '}
        <InfoTip title="Por que média ponderada e não soma dos balanços?">
          <p>
            Um look-through "de verdade" somaria a fração de cada empresa que R$ 1 no índice
            compra — isso exige o valor de mercado (preço × ações), que ainda não temos aqui.
            A média ponderada pelo peso responde a uma pergunta parecida: "qual o ROE/alavancagem
            típico de onde o meu dinheiro está?".
          </p>
          <p>
            Bancos e seguradoras ficam separados: o plano de contas deles não tem EBITDA nem
            Dívida Líquida no sentido usual, e a alavancagem (Passivo/PL ~10x) é estrutural.
          </p>
          <p>
            Dívida bruta = empréstimos e financiamentos (2.01.04 + 2.02.01); caixa = caixa
            + aplicações (1.01.01 + 1.01.02). Arrendamentos lançados em conta própria não
            entram.
          </p>
        </InfoTip>
      </p>

      <div className="cards">
        {GROUPS.map((g) => {
          const grp = lt[g.id]
          return (
            <div className="card" key={g.id}>
              <h4>{g.label}</h4>
              <p className="muted small" style={{ marginTop: 0 }}>
                {grp.n} empresas · {fmtPct(grp.peso)} do índice
              </p>
              <table style={{ width: '100%' }}>
                <thead>
                  <tr>
                    <th style={{ textAlign: 'left' }}>Indicador</th>
                    <th>Média pond.</th>
                    <th>Mediana pond.</th>
                    <th>Cobertura</th>
                  </tr>
                </thead>
                <tbody>
                  {Object.entries(grp.metrics).map(([k, m]) => (
                    <tr key={k}>
                      <td style={{ textAlign: 'left' }}>{METRICS[k].label}</td>
                      <td>{fmtMetric(k, m.media)}</td>
                      <td>{fmtMetric(k, m.mediana)}</td>
                      <td title="% do peso do grupo com o indicador disponível">{fmtPct(m.cobertura, 0)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )
        })}
      </div>

      <h3>Fundamentos por empresa</h3>
      <CompaniesTable companies={an.companies} />
    </>
  )
}

function CompaniesTable({ companies }) {
  const { sorted, toggle, arrow } = useSort(companies, 'weight')
  const cols = [
    ['denom_cia', 'Companhia', (c) => c.denom_cia, 'left'],
    ['weight', 'Peso', (c) => fmtPct(c.weight, 2)],
    ['setor', 'Setor', (c) => c.setor, 'left'],
    ['pl', 'PL', (c) => fmtBRL(c.pl)],
    ['receita_ltm', 'Receita LTM', (c) => fmtBRL(c.receita_ltm)],
    ['lucro_ltm', 'Lucro LTM', (c) => fmtBRL(c.lucro_ltm)],
    ['ebitda_ltm', 'EBITDA LTM', (c) => fmtBRL(c.ebitda_ltm)],
    ['divida_liquida', 'Dívida líq.', (c) => fmtBRL(c.divida_liquida)],
    ['roe', 'ROE', (c) => fmtPct(c.roe)],
    ['passivo_pl', 'Passivo/PL', (c) => fmtX(c.passivo_pl)],
    ['margem_ebitda', 'Mg. EBITDA', (c) => fmtPct(c.margem_ebitda)],
    ['dl_ebitda', 'DL/EBITDA', (c) => fmtX(c.dl_ebitda)],
    ['dt_balanco', 'Balanço', (c) => `${c.dt_balanco ?? '—'}${c.scope === 'ind' ? ' (ind.)' : ''}`]
  ]
  return (
    <div className="table-wrap">
      <table style={{ width: '100%' }}>
        <thead>
          <tr>
            {cols.map(([k, label]) => (
              <th key={k} onClick={() => toggle(k)} style={{ cursor: 'pointer', whiteSpace: 'nowrap' }}>
                {label}{arrow(k)}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {sorted.map((c) => (
            <tr key={c.cd_cvm}>
              {cols.map(([k, , render, align]) => (
                <td
                  key={k}
                  style={{
                    textAlign: align ?? 'right',
                    whiteSpace: 'nowrap',
                    color: k === 'dt_balanco' && c.defasado ? '#b91c1c' : undefined
                  }}
                  title={k === 'denom_cia' ? c.tickers.join(', ') : undefined}
                >
                  {render(c)}
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

// --------------------------------------------------------------------------- //
// Scatter peso × fundamentos
// --------------------------------------------------------------------------- //
function ScatterTab({ an }) {
  const [xKey, setXKey] = useState('dl_ebitda')
  const [yKey, setYKey] = useState('roe')
  const naoFinOnly = METRICS[xKey].naoFin || METRICS[yKey].naoFin

  const { data, excluded } = useMemo(() => {
    const pts = an.companies.filter((c) => c[xKey] != null && c[yKey] != null)
    const maxW = Math.max(...an.companies.map((c) => c.weight))
    const isPct = (k) => METRICS[k].fmt === 'pct'
    const scale = (k, v) => (isPct(k) ? v * 100 : v)
    const trace = (fin, name, color) => {
      const p = pts.filter((c) => c.financeira === fin)
      return {
        type: 'scatter',
        mode: 'markers+text',
        name,
        x: p.map((c) => scale(xKey, c[xKey])),
        y: p.map((c) => scale(yKey, c[yKey])),
        text: p.map((c) => (c.weight >= 0.012 ? c.tickers[0] : '')),
        textposition: 'top center',
        textfont: { size: 10 },
        customdata: p.map((c) => [c.denom_cia, c.tickers.join(' '), c.weight * 100, c.setor]),
        hovertemplate:
          '<b>%{customdata[1]}</b> — %{customdata[0]}<br>%{customdata[3]}<br>' +
          `peso %{customdata[2]:.2f}%<br>${METRICS[xKey].label}: %{x:.2f}<br>${METRICS[yKey].label}: %{y:.2f}<extra></extra>`,
        marker: {
          size: p.map((c) => 8 + 42 * Math.sqrt(c.weight / maxW)),
          color,
          opacity: 0.6,
          line: { width: 1, color: '#fff' }
        }
      }
    }
    const traces = [trace(false, 'Não-financeiras', COLOR_NAO_FIN)]
    if (!naoFinOnly) traces.push(trace(true, 'Financeiras', COLOR_FIN))
    const totalW = an.companies.reduce((a, c) => a + c.weight, 0)
    const shownW = pts.filter((c) => !naoFinOnly || !c.financeira).reduce((a, c) => a + c.weight, 0)
    return { data: traces, excluded: 1 - shownW / totalW }
  }, [an, xKey, yKey, naoFinOnly])

  const axisTitle = (k) => `${METRICS[k].label}${METRICS[k].fmt === 'pct' ? ' (%)' : ' (x)'}`

  return (
    <>
      <div className="toolbar">
        <label className="field">
          <span>Eixo X</span>
          <select value={xKey} onChange={(e) => setXKey(e.target.value)}>
            {Object.entries(METRICS).map(([k, m]) => <option key={k} value={k}>{m.label}</option>)}
          </select>
        </label>
        <label className="field">
          <span>Eixo Y</span>
          <select value={yKey} onChange={(e) => setYKey(e.target.value)}>
            {Object.entries(METRICS).map(([k, m]) => <option key={k} value={k}>{m.label}</option>)}
          </select>
        </label>
      </div>
      <p className="muted small">
        Tamanho da bolha = peso no índice. Procure bolhas grandes em regiões ruins (alavancagem
        alta, ROE baixo): são os nomes em que o índice mais concentra risco de balanço.
        {naoFinOnly && ' Indicador só de não-financeiras — bancos e seguradoras ficam de fora.'}
        {' '}Fora do gráfico (sem dado): {fmtPct(excluded)} do peso.
      </p>
      <Plot
        data={data}
        layout={{
          height: 560,
          margin: { l: 70, r: 20, t: 10, b: 60 },
          hovermode: 'closest',
          legend: { orientation: 'h', y: -0.12 },
          xaxis: { title: axisTitle(xKey), zeroline: true },
          yaxis: { title: axisTitle(yKey), zeroline: true }
        }}
        style={{ height: 560 }}
      />
    </>
  )
}
