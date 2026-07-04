import { useEffect, useState } from 'react'
import { api } from '../api.js'
import Plot from './Plot.jsx'
import { Tex, TexBlock } from './Tex.jsx'
import OtimizacaoPortfolio from './OtimizacaoPortfolio.jsx'

// Arquitetura genérica de avaliação de estratégias.
// Uma "estratégia" é qualquer objeto com uma tabela de retornos {date, return}.
//
// Reuso: a seleção (StrategyPicker) e o relatório/gráficos (StrategyReport e os
// componentes de gráfico) são genéricos. O runner orquestra N estratégias —
// 1 (aba "1 Estratégia") ou 2 lado a lado (aba "2 Estratégias").
export default function Avaliacao({ evalType = 'one' }) {
  if (evalType === 'sobre') return <AvaliacaoSobre />
  if (evalType === 'optim') return <OtimizacaoPortfolio />
  const count = evalType === 'two' ? 2 : 1
  return <AvaliacaoRunner count={count} />
}

function AvaliacaoRunner({ count }) {
  const [strategies, setStrategies] = useState([])
  const [selectedIds, setSelectedIds] = useState([])
  const [results, setResults] = useState(null)
  const [err, setErr] = useState(null)
  const [loadingList, setLoadingList] = useState(true)
  const [running, setRunning] = useState(false)
  const [panelOpen, setPanelOpen] = useState(true)

  // Carrega a lista de objetos-estratégia uma vez.
  useEffect(() => {
    let alive = true
    api
      .evaluationStrategies()
      .then((d) => alive && setStrategies(d.strategies))
      .catch((e) => alive && setErr(e.message))
      .finally(() => alive && setLoadingList(false))
    return () => { alive = false }
  }, [])

  // Define a seleção default (N estratégias distintas) e limpa resultados ao
  // trocar a quantidade ou quando a lista chega.
  useEffect(() => {
    if (!strategies.length) return
    const ids = strategies.map((s) => s.id)
    setSelectedIds(Array.from({ length: count }, (_, i) => ids[Math.min(i, ids.length - 1)]))
    setResults(null)
  }, [count, strategies])

  const setSelectedAt = (i, id) =>
    setSelectedIds((prev) => prev.map((v, j) => (j === i ? id : v)))

  const canRun = selectedIds.length === count && selectedIds.every(Boolean)

  const run = async () => {
    if (!canRun) return
    setRunning(true)
    setErr(null)
    try {
      const objs = selectedIds.map((id) => strategies.find((s) => s.id === id))
      const res = await Promise.all(objs.map((o) => api.evaluateStrategy(o)))
      setResults(res)
    } catch (e) {
      setErr(e.message)
    } finally {
      setRunning(false)
    }
  }

  return (
    <div className="eval-layout">
      {/* Resultados (à direita) — 1 ou 2 relatórios lado a lado */}
      <section className="eval-main">
        <div className="eval-run-bar">
          <button className="primary" onClick={run} disabled={!canRun || running}>
            {running ? 'Avaliando…' : count > 1 ? '▶ Avaliar estratégias' : '▶ Avaliar estratégia'}
          </button>
        </div>

        {err && <div className="error">Erro: {err}</div>}

        {results && (
          <div className={count > 1 ? 'eval-reports cols' : 'eval-reports'}>
            {results.map((res, i) => (
              <StrategyReport key={i} result={res} />
            ))}
          </div>
        )}
      </section>

      {/* Menu lateral do objeto-estratégia (colapsa na borda esquerda) */}
      <StrategyPicker
        open={panelOpen}
        onToggle={() => setPanelOpen((o) => !o)}
        strategies={strategies}
        loading={loadingList}
        count={count}
        selectedIds={selectedIds}
        onSelect={setSelectedAt}
      />
    </div>
  )
}

// --------------------------------------------------------------------------- //
// Seleção de objeto-estratégia (reutilizável p/ 1 ou N estratégias)
// --------------------------------------------------------------------------- //
function StrategyPicker({ open, onToggle, strategies, loading, count, selectedIds, onSelect }) {
  return (
    <aside className={open ? 'eval-panel open' : 'eval-panel'}>
      <button className="eval-panel-toggle" onClick={onToggle} title={open ? 'Recolher' : 'Expandir'}>
        <span className="eval-panel-caret">{open ? '◂' : '▸'}</span>
        <span className="eval-panel-label">Objeto-estratégia</span>
      </button>

      {open && (
        <div className="eval-panel-body">
          {loading ? (
            <div className="muted">Carregando…</div>
          ) : (
            Array.from({ length: count }).map((_, i) => (
              <StrategySlot
                key={i}
                index={i}
                count={count}
                strategies={strategies}
                selectedId={selectedIds[i]}
                onSelect={(id) => onSelect(i, id)}
              />
            ))
          )}
        </div>
      )}
    </aside>
  )
}

function StrategySlot({ index, count, strategies, selectedId, onSelect }) {
  const selected = strategies.find((s) => s.id === selectedId) ?? null
  return (
    <div className="eval-slot">
      <label className="field">
        <span>{count > 1 ? `Estratégia ${index + 1}` : 'Estratégia'}</span>
        <select value={selectedId ?? ''} onChange={(e) => onSelect(e.target.value)}>
          {strategies.map((s) => (
            <option key={s.id} value={s.id}>{s.name}</option>
          ))}
        </select>
      </label>
      {selected && (
        <div className="eval-strat-meta">
          <p className="muted small">{selected.model} — {selected.description}</p>
          <table className="kv">
            <tbody>
              <tr><td>pontos</td><td>{selected.returns.length}</td></tr>
              {Object.entries(selected.params).map(([k, v]) => (
                <tr key={k}><td>{k}</td><td>{Number(v).toFixed(4)}</td></tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  )
}

// --------------------------------------------------------------------------- //
// Relatório de uma estratégia (reutilizado tantas vezes quantas necessário)
// --------------------------------------------------------------------------- //
function StrategyReport({ result }) {
  return (
    <div className="eval-report">
      <h3 className="eval-report-title">{result.name}</h3>

      <h4>Métricas por ano</h4>
      <MetricsTable rows={result.by_period} />

      <h4>Equity curve (acumulador de retorno)</h4>
      <EquityChart result={result} />

      <h4>Drawdown</h4>
      <DrawdownChart result={result} />

      <h4>Distribuição dos retornos</h4>
      <DistChart result={result} />
    </div>
  )
}

// --- componentes geradores de gráfico (reutilizáveis) --------------------- //
function EquityChart({ result }) {
  return (
    <Plot
      data={[{
        type: 'scatter', mode: 'lines', name: 'equity',
        x: result.dates, y: result.equity, line: { color: '#4e79a7' },
      }]}
      layout={{
        height: 320, margin: { l: 55, r: 10, t: 10, b: 40 },
        xaxis: { title: 'data' }, yaxis: { title: 'capital (base 1.0)' },
      }}
      style={{ height: 320 }}
    />
  )
}

function DrawdownChart({ result }) {
  return (
    <Plot
      data={[{
        type: 'scatter', mode: 'lines', name: 'drawdown',
        x: result.dates, y: result.drawdown.map((v) => v * 100),
        fill: 'tozeroy', line: { color: '#e15759' },
      }]}
      layout={{
        height: 280, margin: { l: 55, r: 10, t: 10, b: 40 },
        xaxis: { title: 'data' }, yaxis: { title: 'drawdown (%)' },
      }}
      style={{ height: 280 }}
    />
  )
}

function DistChart({ result }) {
  return (
    <Plot
      data={[{
        type: 'bar', name: 'densidade',
        x: result.hist.x.map((v) => v * 100), y: result.hist.density,
        marker: { color: 'rgba(89,161,79,0.6)' },
      }]}
      layout={{
        height: 300, margin: { l: 55, r: 10, t: 10, b: 40 }, bargap: 0.02,
        xaxis: { title: 'retorno diário (%)' }, yaxis: { title: 'densidade' },
      }}
      style={{ height: 300 }}
    />
  )
}

// --- tabela de métricas por período --------------------------------------- //
const TABLE_COLS = [
  { key: 'n', label: 'Dias', fmt: (v) => v },
  { key: 'total_return', label: 'Retorno', fmt: (v) => `${(v * 100).toFixed(2)}%` },
  { key: 'ann_vol', label: 'Vol a.a.', fmt: (v) => `${(v * 100).toFixed(2)}%` },
  { key: 'sharpe', label: 'Sharpe', fmt: (v) => v.toFixed(2) },
  { key: 'sortino', label: 'Sortino', fmt: (v) => v.toFixed(2) },
  { key: 'calmar', label: 'Calmar', fmt: (v) => v.toFixed(2) },
  { key: 'max_drawdown', label: 'Max DD', fmt: (v) => `${(v * 100).toFixed(2)}%` },
  { key: 'mdd_vol', label: 'MoV', fmt: (v) => v.toFixed(2) },
  { key: 'var', label: 'VaR 95%', fmt: (v) => `${(v * 100).toFixed(2)}%` },
  { key: 'cvar', label: 'CVaR 95%', fmt: (v) => `${(v * 100).toFixed(2)}%` },
  { key: 'worst', label: 'Pior', fmt: (v) => `${(v * 100).toFixed(2)}%` },
  { key: 'hit_ratio', label: 'Hit', fmt: (v) => `${(v * 100).toFixed(1)}%` },
  { key: 'skew', label: 'Assimetria', fmt: (v) => v.toFixed(2) },
  { key: 'kurtosis', label: 'Curtose', fmt: (v) => v.toFixed(2) },
]

function MetricsTable({ rows }) {
  return (
    <div className="table-wrap">
      <table>
        <thead>
          <tr>
            <th className="row-head">Período</th>
            {TABLE_COLS.map((c) => <th key={c.key}>{c.label}</th>)}
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => {
            const total = row.period === 'Total'
            return (
              <tr key={row.period} className={total ? 'metrics-total' : undefined}>
                <td className="row-head">{row.period}</td>
                {TABLE_COLS.map((c) => (
                  <td key={c.key}>{c.fmt(row.metrics[c.key])}</td>
                ))}
              </tr>
            )
          })}
        </tbody>
      </table>
    </div>
  )
}

// --------------------------------------------------------------------------- //
// Documentação (aba "Sobre")
// --------------------------------------------------------------------------- //
const rs = String.raw

function AvaliacaoSobre() {
  return (
    <div className="eval-sobre">
      <h2>📈 Avaliação de Estratégias · Sobre</h2>
      <div className="doc-page-body">
        <p>
          Arquitetura <b>genérica</b> de avaliação: uma estratégia é qualquer objeto com uma
          tabela de retornos (<code>date</code>, <code>return</code>). Dado o vetor de retornos
          <Tex>{rs`\;r_1,\dots,r_n`}</Tex>, computam-se as séries e métricas abaixo. Os três tipos
          de avaliação (1 estratégia, 2 estratégias, período) compartilham a mesma seleção de
          estratégia e os mesmos geradores de gráfico/métricas.
        </p>

        <h3>Equity curve (acumulador de retorno)</h3>
        <p>Capital acumulado por capitalização composta, partindo de base 1:</p>
        <TexBlock>{rs`E_t = \prod_{i=1}^{t} (1 + r_i).`}</TexBlock>

        <h3>Drawdown</h3>
        <p>Queda relativa ao pico histórico do capital até o instante <Tex>{rs`t`}</Tex>:</p>
        <TexBlock>{rs`\mathrm{DD}_t = \frac{E_t}{\max_{s \le t} E_s} - 1 \;\le\; 0, \qquad \mathrm{MaxDD} = \min_t \mathrm{DD}_t.`}</TexBlock>

        <h3>Distribuição dos retornos</h3>
        <p>
          Histograma (densidade) de <Tex>{rs`\{r_i\}`}</Tex>, resumido pela média, volatilidade,
          assimetria e curtose:
        </p>
        <TexBlock>{rs`\hat\mu = \frac1n\sum_i r_i, \quad \hat\sigma = \sqrt{\frac{1}{n-1}\sum_i (r_i-\hat\mu)^2},`}</TexBlock>
        <TexBlock>{rs`\text{skew} = \frac{\frac1n\sum_i (r_i-\hat\mu)^3}{\hat\sigma^3}, \qquad \text{kurt}_{\text{exc}} = \frac{\frac1n\sum_i (r_i-\hat\mu)^4}{\hat\sigma^4} - 3.`}</TexBlock>

        <h3>Métricas de performance e risco</h3>
        <p>Anualizando com <Tex>{rs`A = 252`}</Tex> dias úteis:</p>
        <TexBlock>{rs`R_{\text{tot}} = E_n - 1, \qquad R_{\text{a.a.}} = E_n^{\,A/n} - 1, \qquad \sigma_{\text{a.a.}} = \hat\sigma\sqrt{A}.`}</TexBlock>
        <TexBlock>{rs`\text{Sharpe} = \frac{R_{\text{a.a.}}}{\sigma_{\text{a.a.}}}, \qquad \text{Sortino} = \frac{R_{\text{a.a.}}}{\sigma^{-}\sqrt{A}}, \quad \sigma^{-} = \mathrm{sd}\big(r_i \mid r_i < 0\big),`}</TexBlock>
        <TexBlock>{rs`\text{Hit ratio} = \frac1n \#\{\, i : r_i > 0 \,\}.`}</TexBlock>
        <p>
          Métricas adicionais de cauda e de risco relativo (com <Tex>{rs`\alpha = 5\%`}</Tex>):
        </p>
        <TexBlock>{rs`\text{Calmar} = \frac{R_{\text{a.a.}}}{|\mathrm{MaxDD}|}, \qquad \text{MoV} = \frac{|\mathrm{MaxDD}|}{\sigma_{\text{a.a.}}}, \qquad \text{Pior} = \min_i r_i.`}</TexBlock>
        <TexBlock>{rs`\mathrm{VaR}_\alpha = Q_\alpha(\{r_i\}), \qquad \mathrm{CVaR}_\alpha = \mathbb{E}\!\left[\, r_i \mid r_i \le \mathrm{VaR}_\alpha \,\right],`}</TexBlock>
        <p className="muted small">
          onde <Tex>{rs`Q_\alpha`}</Tex> é o quantil-<Tex>{rs`\alpha`}</Tex> histórico dos retornos
          (VaR 95% = quantil de 5%) e o CVaR (Expected Shortfall) é a média da cauda abaixo dele.
        </p>
        <p className="muted small">
          A tabela “Métricas por ano” aplica exatamente estas fórmulas a cada recorte anual da
          amostra (e à amostra inteira, na linha Total), reusando a mesma função de cálculo.
        </p>

        <h3>Modelos dos portfólios simulados</h3>
        <p>
          Os objetos-estratégia de exemplo vêm de três processos (passo diário
          <Tex>{rs`\;\Delta t = 1/252`}</Tex>):
        </p>
        <p><b>GBM</b> — retornos i.i.d. gaussianos:</p>
        <TexBlock>{rs`r_t = \left(\mu - \tfrac12 \sigma^2\right)\Delta t + \sigma\sqrt{\Delta t}\,Z_t.`}</TexBlock>
        <p><b>Ornstein–Uhlenbeck</b> — retornos com reversão à média:</p>
        <TexBlock>{rs`r_t = r_{t-1} + \theta(\mu - r_{t-1})\Delta t + \sigma\sqrt{\Delta t}\,Z_t.`}</TexBlock>
        <p><b>Merton jump-diffusion</b> — difusão + saltos de Poisson (caudas pesadas):</p>
        <TexBlock>{rs`r_t = \left(\mu - \tfrac12\sigma^2\right)\Delta t + \sigma\sqrt{\Delta t}\,Z_t + \sum_{j=1}^{N_t} Y_j, \quad N_t \sim \text{Poisson}(\lambda\,\Delta t),\;\; Y_j \sim \mathcal{N}(\mu_J, \sigma_J^2).`}</TexBlock>
      </div>
    </div>
  )
}
