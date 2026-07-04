import { useEffect, useMemo, useRef, useState } from 'react'
import { api } from '../api.js'
import Plot from './Plot.jsx'
import { Tex, TexBlock } from './Tex.jsx'

// Dashboard de avaliação de ALGORITMOS de otimização de portfólio.
//
// 30 ativos simulados (correlacionados por um fator de mercado). Escolhe-se UMA
// métrica da aba de avaliação de PnL e um sentido (max/min); cada algoritmo
// procura os pesos long-only ótimos in-sample. Comparamos os algoritmos pelo
// valor da métrica atingido, nº de avaliações, tempo e curva de convergência.

const rs = String.raw

// Paleta reutilizada por todos os gráficos (uma cor por algoritmo).
const PALETTE = ['#4e79a7', '#e15759', '#59a14f', '#f28e2b', '#b07aa1', '#76b7b2', '#edc948', '#ff9da7']

// Métricas exibidas em % (as demais são ratios/contagens).
const PERCENT_METRICS = new Set([
  'ann_return', 'total_return', 'ann_vol', 'max_drawdown', 'var', 'cvar', 'worst', 'hit_ratio',
])

const fmtMetric = (metricId, v) =>
  v == null ? '—' : PERCENT_METRICS.has(metricId) ? `${(v * 100).toFixed(2)}%` : v.toFixed(3)

export default function OtimizacaoPortfolio() {
  const [catalog, setCatalog] = useState(null)
  const [metric, setMetric] = useState('sharpe')
  const [direction, setDirection] = useState('auto')          // auto | higher | lower
  const [selectedAlgos, setSelectedAlgos] = useState(null)     // Set | null (todos)
  const [seed, setSeed] = useState(7)
  const [nAssets, setNAssets] = useState(30)
  const [out, setOut] = useState(null)
  const [running, setRunning] = useState(false)
  const [err, setErr] = useState(null)
  const [showAbout, setShowAbout] = useState(false)
  const autoRan = useRef(false)

  // Catálogo (métricas + algoritmos) uma vez.
  useEffect(() => {
    let alive = true
    api.portfolioOptCatalog()
      .then((d) => {
        if (!alive) return
        setCatalog(d)
        setSelectedAlgos(new Set(d.algorithms.map((a) => a.id)))
      })
      .catch((e) => alive && setErr(e.message))
    return () => { alive = false }
  }, [])

  // Roda uma vez automaticamente com os defaults, para o dashboard já abrir populado.
  useEffect(() => {
    if (!selectedAlgos || autoRan.current) return
    autoRan.current = true
    run()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [selectedAlgos])

  const toggleAlgo = (id) =>
    setSelectedAlgos((prev) => {
      const next = new Set(prev)
      next.has(id) ? next.delete(id) : next.add(id)
      return next
    })

  const run = async () => {
    if (!selectedAlgos || selectedAlgos.size === 0) return
    setRunning(true)
    setErr(null)
    try {
      const body = {
        metric,
        direction: direction === 'auto' ? null : direction,
        algorithms: [...selectedAlgos],
        seed: Number(seed),
        n_assets: Number(nAssets),
      }
      setOut(await api.portfolioOptimize(body))
    } catch (e) {
      setErr(e.message)
    } finally {
      setRunning(false)
    }
  }

  if (!catalog) {
    return <div className="opt-wrap"><p className="muted">Carregando catálogo…{err && ` — ${err}`}</p></div>
  }

  return (
    <div className="opt-wrap">
      <header className="opt-head">
        <h2>🧮 Otimização de Portfólio · Avaliação de Algoritmos</h2>
        <p className="muted">
          {nAssets} ativos simulados (correlacionados por um fator de mercado). Cada algoritmo busca
          os pesos long-only (<Tex>{rs`w \ge 0,\ \sum w = 1`}</Tex>) que otimizam a métrica escolhida
          <b> in-sample</b>. Compare pelo valor atingido, nº de avaliações e convergência.
        </p>
      </header>

      {/* Controles */}
      <div className="opt-controls">
        <label className="field">
          <span>Métrica a otimizar</span>
          <select value={metric} onChange={(e) => setMetric(e.target.value)}>
            {catalog.metrics.map((m) => (
              <option key={m.id} value={m.id}>{m.label}</option>
            ))}
          </select>
        </label>

        <label className="field">
          <span>Sentido</span>
          <select value={direction} onChange={(e) => setDirection(e.target.value)}>
            <option value="auto">Automático (recomendado)</option>
            <option value="higher">Maximizar</option>
            <option value="lower">Minimizar</option>
          </select>
        </label>

        <label className="field">
          <span>Seed</span>
          <input type="number" value={seed} onChange={(e) => setSeed(e.target.value)} />
        </label>

        <label className="field">
          <span>Nº de ativos</span>
          <input type="number" min="2" max="100" value={nAssets} onChange={(e) => setNAssets(e.target.value)} />
        </label>

        <div className="opt-algos">
          <span className="opt-algos-label">Algoritmos</span>
          <div className="opt-algos-list">
            {catalog.algorithms.map((a, i) => (
              <label key={a.id} className="opt-chk">
                <input
                  type="checkbox"
                  checked={selectedAlgos?.has(a.id) ?? false}
                  onChange={() => toggleAlgo(a.id)}
                />
                <span className="opt-swatch" style={{ background: PALETTE[i % PALETTE.length] }} />
                {a.label}
              </label>
            ))}
          </div>
        </div>

        <button className="primary opt-run" onClick={run} disabled={running || (selectedAlgos?.size ?? 0) === 0}>
          {running ? 'Otimizando…' : '▶ Otimizar e comparar'}
        </button>
      </div>

      {err && <div className="error">Erro: {err}</div>}

      {out && <OptResults out={out} />}

      {/* Metodologias */}
      <button className="doc-link-btn opt-about-toggle" onClick={() => setShowAbout((s) => !s)}>
        {showAbout ? '▾' : '▸'} Metodologias de otimização
      </button>
      {showAbout && <OptAbout />}
    </div>
  )
}

// --------------------------------------------------------------------------- //
// Resultados
// --------------------------------------------------------------------------- //
function OptResults({ out }) {
  const { results, metric, metric_label, direction, dates, assets } = out
  // Mapeia id do algoritmo -> índice de cor estável (ordem do catálogo preservada).
  const colorOf = useMemo(() => {
    const m = {}
    results.forEach((r, i) => { m[r.id] = PALETTE[i % PALETTE.length] })
    return m
  }, [results])

  const ranked = useMemo(() => [...results].sort((a, b) => a.rank - b.rank), [results])
  const winner = ranked[0]
  const senseLabel = direction === 'higher' ? 'maximizar' : 'minimizar'

  return (
    <div className="opt-results">
      <p className="opt-summary">
        Objetivo: <b>{senseLabel} {metric_label}</b>. Vencedor:{' '}
        <b style={{ color: colorOf[winner.id] }}>{winner.name}</b>{' '}
        ({fmtMetric(metric, winner.objective)}).
      </p>

      <h4>🏆 Leaderboard</h4>
      <Leaderboard ranked={ranked} metric={metric} colorOf={colorOf} />

      <h4>📉 Convergência (melhor métrica × nº de avaliações)</h4>
      <ConvergenceChart results={results} metric={metric} colorOf={colorOf} />

      <h4>📈 Curvas de capital dos portfólios ótimos</h4>
      <EquityOverlay results={results} dates={dates} colorOf={colorOf} />

      <h4>⚖️ Pesos por algoritmo (heatmap)</h4>
      <WeightsHeatmap results={results} assets={assets} />

      <h4>🎯 Maiores posições — {winner.name}</h4>
      <TopHoldings holdings={winner.top_weights} />
    </div>
  )
}

const LEADER_COLS = [
  { key: 'sharpe', label: 'Sharpe', fmt: (v) => v.toFixed(2) },
  { key: 'ann_return', label: 'Ret. a.a.', fmt: (v) => `${(v * 100).toFixed(1)}%` },
  { key: 'ann_vol', label: 'Vol a.a.', fmt: (v) => `${(v * 100).toFixed(1)}%` },
  { key: 'max_drawdown', label: 'Max DD', fmt: (v) => `${(v * 100).toFixed(1)}%` },
  { key: 'calmar', label: 'Calmar', fmt: (v) => v.toFixed(2) },
]

function Leaderboard({ ranked, metric, colorOf }) {
  return (
    <div className="table-wrap">
      <table>
        <thead>
          <tr>
            <th className="row-head">#</th>
            <th className="row-head">Algoritmo</th>
            <th>{`Objetivo (${metric})`}</th>
            {LEADER_COLS.map((c) => <th key={c.key}>{c.label}</th>)}
            <th>Avaliações</th>
            <th>Tempo</th>
          </tr>
        </thead>
        <tbody>
          {ranked.map((r) => (
            <tr key={r.id} className={r.rank === 1 ? 'metrics-total' : undefined}>
              <td>{r.rank}</td>
              <td className="row-head">
                <span className="opt-swatch" style={{ background: colorOf[r.id] }} /> {r.name}
              </td>
              <td><b>{fmtMetric(metric, r.objective)}</b></td>
              {LEADER_COLS.map((c) => <td key={c.key}>{c.fmt(r.metrics[c.key])}</td>)}
              <td>{r.n_eval.toLocaleString('pt-BR')}</td>
              <td>{(r.seconds * 1000).toFixed(0)} ms</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

function ConvergenceChart({ results, metric, colorOf }) {
  const traces = results
    .filter((r) => r.history.length > 1)
    .map((r) => ({
      type: 'scatter', mode: 'lines', name: r.name,
      x: r.history.map((h) => h.n),
      y: r.history.map((h) => (PERCENT_METRICS.has(metric) ? h.value * 100 : h.value)),
      line: { color: colorOf[r.id], shape: 'hv' },
    }))
  if (!traces.length) return <p className="muted small">Sem algoritmos iterativos selecionados.</p>
  return (
    <Plot
      data={traces}
      layout={{
        height: 340, margin: { l: 60, r: 10, t: 10, b: 45 },
        xaxis: { title: 'nº de avaliações da função-objetivo', type: 'log' },
        yaxis: { title: `melhor ${metric}${PERCENT_METRICS.has(metric) ? ' (%)' : ''}` },
        legend: { orientation: 'h', y: -0.2 },
      }}
      style={{ height: 340 }}
    />
  )
}

function EquityOverlay({ results, dates, colorOf }) {
  const traces = results.map((r) => ({
    type: 'scatter', mode: 'lines', name: r.name,
    x: dates, y: r.equity, line: { color: colorOf[r.id] },
  }))
  return (
    <Plot
      data={traces}
      layout={{
        height: 360, margin: { l: 55, r: 10, t: 10, b: 40 },
        xaxis: { title: 'data' }, yaxis: { title: 'capital (base 1.0)' },
        legend: { orientation: 'h', y: -0.2 },
      }}
      style={{ height: 360 }}
    />
  )
}

function WeightsHeatmap({ results, assets }) {
  return (
    <Plot
      data={[{
        type: 'heatmap',
        z: results.map((r) => r.weights),
        x: assets.map((a) => a.name),
        y: results.map((r) => r.name),
        colorscale: 'YlGnBu',
        colorbar: { title: 'peso' },
        hovertemplate: '%{y}<br>%{x}: %{z:.1%}<extra></extra>',
      }]}
      layout={{
        height: 60 + results.length * 46,
        margin: { l: 210, r: 10, t: 10, b: 60 },
        xaxis: { title: 'ativo', tickangle: -60 },
      }}
      style={{ height: 60 + results.length * 46 }}
    />
  )
}

function TopHoldings({ holdings }) {
  if (!holdings.length) return <p className="muted small">Sem posições relevantes.</p>
  return (
    <Plot
      data={[{
        type: 'bar', orientation: 'h',
        x: holdings.map((h) => h.weight * 100).reverse(),
        y: holdings.map((h) => h.name).reverse(),
        marker: { color: '#4e79a7' },
        hovertemplate: '%{y}: %{x:.2f}%<extra></extra>',
      }]}
      layout={{
        height: 60 + holdings.length * 30, margin: { l: 60, r: 10, t: 10, b: 40 },
        xaxis: { title: 'peso (%)' },
      }}
      style={{ height: 60 + holdings.length * 30 }}
    />
  )
}

// --------------------------------------------------------------------------- //
// Metodologias (documentação)
// --------------------------------------------------------------------------- //
function OptAbout() {
  return (
    <div className="doc-page-body opt-about">
      <p>
        O portfólio tem retorno diário <Tex>{rs`r_p = R\,w`}</Tex> (matriz <Tex>{rs`R`}</Tex> de
        retornos <Tex>{rs`n \times 30`}</Tex>, pesos <Tex>{rs`w`}</Tex>), sob as restrições
        long-only <Tex>{rs`w_i \ge 0,\ \sum_i w_i = 1`}</Tex>. Otimiza-se uma métrica
        <Tex>{rs`\ \mathcal{M}(r_p)`}</Tex> da aba de avaliação:
      </p>
      <TexBlock>{rs`w^\star = \arg\max_{w \in \Delta}\ \mathcal{M}(R\,w) \quad\text{(ou } \arg\min\text{)},\qquad \Delta = \{w \ge 0,\ \mathbf 1^\top w = 1\}.`}</TexBlock>

      <p>
        Métricas suaves (Sharpe, Sortino, vol) são quase-convexas — gradiente resolve. Métricas de
        caminho (<b>Calmar, Max Drawdown, CVaR, pior retorno</b>) são não-suaves/não-convexas — daí a
        importância de métodos globais. Por isso comparamos famílias distintas:
      </p>

      <h3>Formas fechadas (média-variância)</h3>
      <p><b>Mínima variância</b> e <b>carteira tangência</b> (Sharpe máximo) têm solução analítica:</p>
      <TexBlock>{rs`w_{\min\text{-var}} = \frac{\Sigma^{-1}\mathbf 1}{\mathbf 1^\top \Sigma^{-1}\mathbf 1}, \qquad w_{\text{tang}} \propto \Sigma^{-1}\mu.`}</TexBlock>
      <p className="muted small">
        Projetadas no simplex para respeitar long-only. Baratíssimas (1 inversão de matriz), mas
        assumem que só média e covariância importam — subótimas para métricas de cauda.
      </p>

      <h3>SLSQP (Sequential Quadratic Programming)</h3>
      <p>
        Método de gradiente que resolve subproblemas quadráticos respeitando as restrições
        <Tex>{rs`\ \sum w = 1`}</Tex> e <Tex>{rs`w \ge 0`}</Tex> diretamente. Rápido e preciso em
        objetivos suaves; usamos <b>multi-start</b> (vários pontos iniciais) para escapar de ótimos
        locais.
      </p>

      <h3>Evolução Diferencial (global)</h3>
      <p>
        Metaheurística populacional: evolui um conjunto de candidatos por mutação/recombinação, sem
        usar gradiente. Robusta em superfícies não-suaves (Calmar, MaxDD, CVaR) ao custo de muitas
        avaliações. Pesos parametrizados por <Tex>{rs`w = \mathrm{softmax}(x)`}</Tex>, sempre no simplex.
      </p>

      <h3>Busca aleatória (Monte Carlo)</h3>
      <p>
        Amostra pesos uniformemente no simplex (<Tex>{rs`w \sim \mathrm{Dirichlet}(\mathbf 1)`}</Tex>)
        e guarda o melhor. Baseline honesto: qualquer método sofisticado precisa bater a sorte pura.
      </p>

      <h3>Extensões possíveis</h3>
      <p className="muted small">
        Risk Parity / HRP (López de Prado), CVaR via programação linear (Rockafellar–Uryasev),
        CMA-ES e PSO, além de validação <b>out-of-sample</b> para medir overfitting da otimização
        in-sample.
      </p>
    </div>
  )
}
