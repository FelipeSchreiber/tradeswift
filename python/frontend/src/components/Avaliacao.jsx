import { useEffect, useState } from 'react'
import { api } from '../api.js'
import Plot from './Plot.jsx'
import { Tex, TexBlock } from './Tex.jsx'
import SubTabs from './SubTabs.jsx'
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

// Parâmetros centralizados dos modelos simulados (defaults; o backend confirma).
const SIM_DEFAULTS = { pontos: 3780, mu: 0.12, sigma: 0.18 } // 3780 = 15 anos × 252

function AvaliacaoRunner({ count }) {
  // Parâmetros centralizados da simulação (pontos, mu, sigma) — "aplicados".
  const [simParams, setSimParams] = useState(SIM_DEFAULTS)
  const [strategies, setStrategies] = useState([])
  const [cvmFunds, setCvmFunds] = useState([])
  // Um slot por estratégia: { source:'sim'|'cvm', simId, cnpj, obj }.
  const [slots, setSlots] = useState([])
  const [results, setResults] = useState(null)
  const [err, setErr] = useState(null)
  const [loadingList, setLoadingList] = useState(true)
  const [running, setRunning] = useState(false)
  const [panelOpen, setPanelOpen] = useState(true)

  // Estratégias simuladas — refeitas quando os parâmetros centralizados mudam.
  useEffect(() => {
    let alive = true
    setLoadingList(true)
    setResults(null)
    api
      .evaluationStrategies(simParams)
      .then((d) => alive && setStrategies(d.strategies))
      .catch((e) => alive && setErr(e.message))
      .finally(() => alive && setLoadingList(false))
    return () => { alive = false }
  }, [simParams])

  // Lista de fundos CVM (nova dimensão) — carregada uma vez.
  useEffect(() => {
    let alive = true
    api
      .evaluationCvmFunds()
      .then((d) => alive && setCvmFunds(d.funds ?? []))
      .catch(() => {})
    return () => { alive = false }
  }, [])

  // Seleção default: N slots simulados distintos. Reinicia ao trocar a
  // quantidade; ao só refazer os parâmetros, preserva as escolhas do usuário.
  useEffect(() => {
    if (!strategies.length) return
    setSlots((prev) => {
      if (prev.length === count) return prev
      const ids = strategies.map((s) => s.id)
      return Array.from({ length: count }, (_, i) => ({
        source: 'sim', simId: ids[Math.min(i, ids.length - 1)], cnpj: null, obj: null,
      }))
    })
  }, [count, strategies])

  const updateSlot = (i, patch) =>
    setSlots((prev) => prev.map((s, j) => (j === i ? { ...s, ...patch } : s)))

  const setSource = (i, source) =>
    setSlots((prev) => prev.map((s, j) => {
      if (j !== i) return s
      if (source === 'sim' && !s.simId) return { ...s, source, simId: strategies[0]?.id }
      return { ...s, source }
    }))

  const selectSim = (i, id) => updateSlot(i, { source: 'sim', simId: id })

  const selectCvm = async (i, cnpj) => {
    updateSlot(i, { source: 'cvm', cnpj, obj: null })
    if (!cnpj) return
    try {
      const obj = await api.evaluationCvmFund(cnpj)
      setSlots((prev) => prev.map((s, j) => (j === i && s.cnpj === cnpj ? { ...s, obj } : s)))
    } catch (e) {
      setErr(e.message)
    }
  }

  // Objeto-estratégia resolvido de um slot (simulado do catálogo; CVM buscado).
  const slotObj = (slot) =>
    slot.source === 'cvm' ? slot.obj : (strategies.find((s) => s.id === slot.simId) ?? null)

  const canRun = slots.length === count && slots.every((s) => slotObj(s))

  const run = async () => {
    if (!canRun) return
    setRunning(true)
    setErr(null)
    try {
      let freshStrategies = strategies
      if (slots.some((s) => s.source === 'sim')) {
        const d = await api.evaluationStrategies(simParams)
        freshStrategies = d.strategies
        setStrategies(freshStrategies)
      }
      const freshSlotObj = (slot) =>
        slot.source === 'cvm' ? slot.obj : (freshStrategies.find((s) => s.id === slot.simId) ?? null)
      const objs = slots.map(freshSlotObj)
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
        loading={loadingList}
        count={count}
        strategies={strategies}
        cvmFunds={cvmFunds}
        slots={slots}
        simParams={simParams}
        onApplyParams={setSimParams}
        onSetSource={setSource}
        onSelectSim={selectSim}
        onSelectCvm={selectCvm}
      />
    </div>
  )
}

// --------------------------------------------------------------------------- //
// Seleção de objeto-estratégia (reutilizável p/ 1 ou N estratégias)
// --------------------------------------------------------------------------- //
function StrategyPicker({
  open, onToggle, loading, count, strategies, cvmFunds, slots,
  simParams, onApplyParams, onSetSource, onSelectSim, onSelectCvm,
}) {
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
            slots.map((slot, i) => (
              <StrategySlot
                key={i}
                index={i}
                count={count}
                slot={slot}
                strategies={strategies}
                cvmFunds={cvmFunds}
                simParams={simParams}
                onApplyParams={onApplyParams}
                onSetSource={(src) => onSetSource(i, src)}
                onSelectSim={(id) => onSelectSim(i, id)}
                onSelectCvm={(cnpj) => onSelectCvm(i, cnpj)}
              />
            ))
          )}
        </div>
      )}
    </aside>
  )
}

function StrategySlot({
  index, count, slot, strategies, cvmFunds, simParams, onApplyParams,
  onSetSource, onSelectSim, onSelectCvm,
}) {
  const selected =
    slot.source === 'cvm' ? slot.obj : (strategies.find((s) => s.id === slot.simId) ?? null)
  const loadingCvm = slot.source === 'cvm' && slot.cnpj && !slot.obj

  return (
    <div className="eval-slot">
      {/* Fonte da estratégia (combobox) */}
      <label className="field">
        <span>{count > 1 ? `Estratégia ${index + 1} · Fonte` : 'Fonte'}</span>
        <select value={slot.source} onChange={(e) => onSetSource(e.target.value)}>
          <option value="sim">Simulação</option>
          <option value="cvm">CVM</option>
        </select>
      </label>

      {/* Parâmetros / seleções específicos da fonte */}
      {slot.source === 'sim' ? (
        <label className="field">
          <span>Modelo</span>
          <select value={slot.simId ?? ''} onChange={(e) => onSelectSim(e.target.value)}>
            {strategies.map((s) => (
              <option key={s.id} value={s.id}>{s.name}</option>
            ))}
          </select>
        </label>
      ) : (
        <CvmFundPicker funds={cvmFunds} cnpj={slot.cnpj} onSelect={onSelectCvm} />
      )}

      {loadingCvm && <div className="muted small">Carregando cotas…</div>}

      {selected && (
        <div className="eval-strat-meta">
          <p className="muted small">{selected.model} — {selected.description}</p>
          <table className="kv">
            <tbody>
              {slot.source === 'sim' ? (
                // Parâmetros centralizados editáveis (pontos, mu, sigma) + demais
                // parâmetros do modelo (read-only). Editar refaz a simulação.
                <>
                  <tr>
                    <td>pontos</td>
                    <td>
                      <NumCell
                        value={simParams.pontos} step="1"
                        onCommit={(v) => onApplyParams({ ...simParams, pontos: Math.max(60, Math.round(v)) })}
                      />
                    </td>
                  </tr>
                  <tr>
                    <td>mu</td>
                    <td>
                      <NumCell
                        value={simParams.mu} step="0.01"
                        onCommit={(v) => onApplyParams({ ...simParams, mu: v })}
                      />
                    </td>
                  </tr>
                  <tr>
                    <td>sigma</td>
                    <td>
                      <NumCell
                        value={simParams.sigma} step="0.01"
                        onCommit={(v) => onApplyParams({ ...simParams, sigma: Math.max(0.0001, v) })}
                      />
                    </td>
                  </tr>
                  {Object.entries(selected.params)
                    .filter(([k]) => k !== 'mu' && k !== 'sigma')
                    .map(([k, v]) => (
                      <tr key={k}><td>{k}</td><td>{Number(v).toFixed(4)}</td></tr>
                    ))}
                </>
              ) : (
                <tr><td>pontos</td><td>{selected.returns.length}</td></tr>
              )}
            </tbody>
          </table>
        </div>
      )}
    </div>
  )
}

// Célula numérica editável da tabela kv: commita no blur / Enter e refaz a
// simulação. Volta ao valor atual se a entrada for inválida.
function NumCell({ value, step, onCommit }) {
  const [draft, setDraft] = useState(String(value))
  useEffect(() => setDraft(String(value)), [value])

  const commit = () => {
    const n = Number(draft)
    if (Number.isFinite(n) && n !== Number(value)) onCommit(n)
    else setDraft(String(value))
  }

  return (
    <input
      className="eval-kv-input"
      type="number" step={step}
      value={draft}
      onChange={(e) => setDraft(e.target.value)}
      onBlur={commit}
      onKeyDown={(e) => { if (e.key === 'Enter') e.currentTarget.blur() }}
    />
  )
}

// Combobox de fundos CVM com busca (a lista é pequena; filtramos no cliente).
function CvmFundPicker({ funds, cnpj, onSelect }) {
  const [query, setQuery] = useState('')
  const q = query.trim().toLowerCase()
  const filtered = q
    ? funds.filter((f) => f.name.toLowerCase().includes(q) || f.cnpj.toLowerCase().includes(q))
    : funds

  return (
    <div className="field">
      <span>Fundo</span>
      <input
        type="text"
        className="eval-fund-search"
        placeholder="Buscar por nome ou CNPJ…"
        value={query}
        onChange={(e) => setQuery(e.target.value)}
      />
      <select value={cnpj ?? ''} onChange={(e) => onSelect(e.target.value)}>
        <option value="">{funds.length ? `Selecione um fundo (${filtered.length})` : 'Sem fundos disponíveis'}</option>
        {filtered.map((f) => (
          <option key={f.cnpj} value={f.cnpj}>{f.name} — {f.cnpj}</option>
        ))}
      </select>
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

      <h4>10 piores drawdowns</h4>
      <WorstDrawdownsChart result={result} />

      <h4>10 piores períodos submersos (underwater time)</h4>
      <WorstUnderwaterChart result={result} />

      <h4>Sharpe Ratio - Análise outlier (Removendo os melhores X retornos)</h4>
      <SharpeOutlierChart1 result={result} />

      <h4>Sharpe Ratio - Análise outlier (Removendo os piores e melhores X retornos)</h4>
      <SharpeOutlierChart2 result={result} />

      <h4>Cobertura de datas (preenchimento)</h4>
      <DateCoverageChart result={result} />

      <h4>Autocorrelação e autocorrelação parcial (ACF / PACF)</h4>
      <AutocorrelationChart result={result} />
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

function normalPDF(x, mean, std) {
  const z = (x - mean) / std
  return Math.exp(-0.5 * z * z) / (std * Math.sqrt(2 * Math.PI))
}

function DistChart({ result }) {
  const mean = result.metrics.mean_daily
  const std = result.metrics.vol_daily
  const xs = result.hist.x
  const normalY = std > 0 ? xs.map((x) => normalPDF(x, mean, std)) : xs.map(() => 0)

  return (
    <Plot
      data={[
        {
          type: 'bar', name: 'densidade',
          x: xs.map((v) => v * 100), y: result.hist.density,
          marker: { color: 'rgba(89,161,79,0.6)' },
        },
        {
          type: 'scatter', mode: 'lines', name: 'Normal ajustada',
          x: xs.map((v) => v * 100), y: normalY.map((v) => v / 100),
          line: { color: '#000000', width: 2 },
          yaxis: 'y2',
        },
      ]}
      layout={{
        height: 300, margin: { l: 55, r: 55, t: 10, b: 40 }, bargap: 0.02,
        xaxis: { title: 'retorno diário (%)' },
        yaxis: { title: 'densidade (histograma)', rangemode: 'tozero' },
        yaxis2: { title: 'densidade (normal)', overlaying: 'y', side: 'right', showgrid: false, rangemode: 'tozero' },
        legend: { orientation: 'h', y: -0.25 },
      }}
      style={{ height: 300 }}
    />
  )
}

// Cores das barras dos gráficos de piores episódios: histórico em verde,
// episódio atual (na ponta) em vermelho.
const EPISODE_GREEN = 'rgba(144,208,144,0.85)'
const EPISODE_RED = 'rgba(225,87,89,0.85)'

// Episódio de drawdown "atual" — medido na ponta (último ponto) a partir da
// série de drawdown. Espelha o cálculo de duração do backend (n - start_idx):
// o trecho submerso final é a sequência de pontos finais com drawdown < 0.
function currentEpisode(result) {
  const dd = result.drawdown ?? []
  const dates = result.dates ?? []
  const n = dd.length
  if (!n) return null
  let startIdx = n
  for (let i = n - 1; i >= 0 && dd[i] < 0; i--) startIdx = i
  const submerged = startIdx < n
  return {
    depth_pct: dd[n - 1] * 100,
    duration_days: submerged ? n - startIdx : 0,
    start: submerged ? dates[startIdx] : dates[n - 1],
    submerged,
  }
}

// Pinta uma barra histórica de vermelho quando ela é o episódio em curso
// (mesma data de início do atual submerso); senão, verde.
function episodeColor(episode, cur) {
  return cur && cur.submerged && episode.start === cur.start ? EPISODE_RED : EPISODE_GREEN
}

function WorstDrawdownsChart({ result }) {
  const episodes = result.worst_drawdowns ?? []
  if (!episodes.length) return null
  const sorted = [...episodes].sort((a, b) => a.depth_pct - b.depth_pct)
  const cur = currentEpisode(result)
  const curDepth = cur ? cur.depth_pct : 0
  // Folga no eixo p/ os rótulos "outside" da maior barra não serem cortados
  // (drawdowns são ≤ 0; folga embaixo p/ o mais fundo, e um pouco em cima p/ o "Atual" ~0).
  const minY = Math.min(...sorted.map((e) => e.depth_pct), curDepth, 0)
  const pad = Math.max(Math.abs(minY) * 0.15, 1)
  return (
    <Plot
      data={[{
        type: 'bar',
        x: [...sorted.map((e) => e.start), 'Atual'],
        y: [...sorted.map((e) => e.depth_pct), curDepth],
        marker: { color: [...sorted.map((e) => episodeColor(e, cur)), EPISODE_RED] },
        text: [...sorted.map((e) => `${e.depth_pct.toFixed(2)}%`), `${curDepth.toFixed(2)}%`],
        textposition: 'outside',
        cliponaxis: false,
        hovertemplate: '<b>Início:</b> %{x}<br><b>Drawdown:</b> %{y:.2f}%<extra></extra>',
      }]}
      layout={{
        height: 320, margin: { l: 55, r: 10, t: 30, b: 70 },
        xaxis: { title: 'data de início', type: 'category', tickangle: -35 },
        yaxis: { title: 'drawdown (%)', range: [minY - pad, pad] },
      }}
      style={{ height: 320 }}
    />
  )
}

function WorstUnderwaterChart({ result }) {
  const episodes = result.worst_underwater ?? []
  if (!episodes.length) return null
  const sorted = [...episodes].sort((a, b) => b.duration_days - a.duration_days)
  const cur = currentEpisode(result)
  const curDuration = cur ? cur.duration_days : 0
  // Folga no topo do eixo p/ o rótulo "outside" da barra mais alta não ser cortado.
  const maxY = Math.max(...sorted.map((e) => e.duration_days), curDuration, 0)
  const pad = Math.max(maxY * 0.15, 1)
  return (
    <Plot
      data={[{
        type: 'bar',
        x: [...sorted.map((e) => e.start), 'Atual'],
        y: [...sorted.map((e) => e.duration_days), curDuration],
        marker: { color: [...sorted.map((e) => episodeColor(e, cur)), EPISODE_RED] },
        text: [...sorted.map((e) => `${e.duration_days}`), `${curDuration}`],
        textposition: 'outside',
        cliponaxis: false,
        hovertemplate: '<b>Início:</b> %{x}<br><b>Duração:</b> %{y} dias<extra></extra>',
      }]}
      layout={{
        height: 320, margin: { l: 55, r: 10, t: 30, b: 70 },
        xaxis: { title: 'data de início', type: 'category', tickangle: -35 },
        yaxis: { title: 'duração (dias)', range: [0, maxY + pad] },
      }}
      style={{ height: 320 }}
    />
  )
}

// --- Sharpe outlier analysis ----------------------------------------------- //
const ANN = 252

function sharpOf(returns) {
  const n = returns.length
  if (n < 2) return null
  const equity = returns.reduce((acc, r) => acc * (1 + r), 1.0)
  const annRet = Math.pow(equity, ANN / n) - 1
  const mean = returns.reduce((a, b) => a + b, 0) / n
  const variance = returns.reduce((acc, r) => acc + (r - mean) ** 2, 0) / (n - 1)
  const annVol = Math.sqrt(variance * ANN)
  if (annVol <= 0) return null
  const s = annRet / annVol
  return s > 0 ? s : null
}

function buildSharpeOutlierSeries(returns, maxK, mode) {
  // mode 'worst': remove k smallest; mode 'both': remove k smallest + k largest
  const sorted = [...returns].sort((a, b) => a - b)
  const xs = [], ys = [], texts = []
  for (let k = 0; k <= maxK; k++) {
    const subset = mode === 'best'
      ? (k === 0 ? sorted : sorted.slice(0, sorted.length - k))
      : (k === 0 ? sorted : sorted.slice(k, sorted.length - k))
    const s = sharpOf(subset)
    xs.push(String(k))
    ys.push(s ?? null)
    texts.push(s != null ? s.toFixed(2) : '')
  }
  return { xs, ys, texts }
}

function SharpeOutlierChart1({ result }) {
  const { xs, ys, texts } = buildSharpeOutlierSeries(result.returns ?? [], 20, 'best')
  return (
    <Plot
      data={[{
        type: 'bar',
        x: xs, y: ys,
        text: texts, textposition: 'outside',
        marker: { color: 'rgba(78,121,167,0.85)' },
        hovertemplate: '<b>Removidos:</b> %{x}<br><b>Sharpe:</b> %{y:.3f}<extra></extra>',
      }]}
      layout={{
        height: 320, margin: { l: 55, r: 10, t: 10, b: 50 }, bargap: 0.25,
        xaxis: { title: 'retornos removidos (melhores)' },
        yaxis: { title: 'Sharpe Ratio', rangemode: 'tozero' },
      }}
      style={{ height: 320 }}
    />
  )
}

function SharpeOutlierChart2({ result }) {
  const { xs, ys, texts } = buildSharpeOutlierSeries(result.returns ?? [], 20, 'both')
  return (
    <Plot
      data={[{
        type: 'bar',
        x: xs, y: ys,
        text: texts, textposition: 'outside',
        marker: { color: 'rgba(89,161,79,0.85)' },
        hovertemplate: '<b>Removidos (cada lado):</b> %{x}<br><b>Sharpe:</b> %{y:.3f}<extra></extra>',
      }]}
      layout={{
        height: 320, margin: { l: 55, r: 10, t: 10, b: 50 }, bargap: 0.25,
        xaxis: { title: 'retornos removidos (piores + melhores)' },
        yaxis: { title: 'Sharpe Ratio', rangemode: 'tozero' },
      }}
      style={{ height: 320 }}
    />
  )
}

// --- cobertura de datas (preenchimento) ------------------------------------ //
// Dispersão X=Y das datas: cada ponto é uma data (data, data) sobre a diagonal.
// A densidade/uniformidade dos pontos mostra o preenchimento da amostra e
// eventuais lacunas na série de cada estratégia.
function DateCoverageChart({ result }) {
  const dates = result.dates ?? []
  if (!dates.length) return null
  return (
    <Plot
      data={[{
        type: 'scatter', mode: 'markers', name: 'datas',
        x: dates, y: dates,
        marker: { color: 'rgba(78,121,167,0.7)', size: 5 },
        hovertemplate: '%{x}<extra></extra>',
      }]}
      layout={{
        height: 320, margin: { l: 80, r: 10, t: 10, b: 55 },
        xaxis: { title: 'data' }, yaxis: { title: 'data' },
      }}
      style={{ height: 320 }}
    />
  )
}

// --- autocorrelação (ACF) e autocorrelação parcial (PACF) ------------------ //
// Ambas calculadas no cliente a partir de result.returns (mesmo padrão das
// demais séries derivadas). ACF: correlação amostral defasada; PACF via
// recursão de Durbin-Levinson sobre a ACF.
function autocorrelation(r, maxLag) {
  const n = r.length
  const mean = r.reduce((a, b) => a + b, 0) / n
  const dev = r.map((v) => v - mean)
  const denom = dev.reduce((a, b) => a + b * b, 0)
  const acf = []
  for (let k = 0; k <= maxLag; k++) {
    let num = 0
    for (let t = k; t < n; t++) num += dev[t] * dev[t - k]
    acf.push(denom > 0 ? num / denom : 0)
  }
  return acf // acf[0] === 1
}

function partialAutocorrelation(acf, maxLag) {
  const pacf = [1] // lag 0 === 1 por convenção
  let phiPrev = []
  for (let k = 1; k <= maxLag; k++) {
    let num = acf[k]
    let den = 1
    for (let j = 1; j < k; j++) {
      num -= phiPrev[j - 1] * acf[k - j]
      den -= phiPrev[j - 1] * acf[j]
    }
    const phiKK = den !== 0 ? num / den : 0
    const phiCur = new Array(k)
    for (let j = 1; j < k; j++) phiCur[j - 1] = phiPrev[j - 1] - phiKK * phiPrev[k - 1 - j]
    phiCur[k - 1] = phiKK
    pacf.push(phiKK)
    phiPrev = phiCur
  }
  return pacf // pacf[0] === 1
}

function AutocorrelationChart({ result }) {
  const returns = result.returns ?? []
  const n = returns.length
  if (n < 5) return null
  const maxLag = Math.min(10, Math.max(1, Math.floor(n / 2) - 1))
  const acf = autocorrelation(returns, maxLag)
  const pacf = partialAutocorrelation(acf, maxLag)
  const lags = Array.from({ length: maxLag }, (_, i) => i + 1)
  const ci = 1.96 / Math.sqrt(n)
  // Banda de significância (ruído branco) ±1.96/√n para cada subgráfico.
  const band = (xref, yref) => ({
    type: 'rect', xref, yref, layer: 'below',
    x0: 0.5, x1: maxLag + 0.5, y0: -ci, y1: ci,
    fillcolor: 'rgba(120,120,120,0.15)', line: { width: 0 },
  })
  const title = (text, y, x) => ({
    text, xref: 'paper', yref: 'paper', x, y,
    xanchor: 'left', yanchor: 'bottom', showarrow: false, font: { size: 13 },
  })

  return (
    <Plot
      data={[
        {
          type: 'bar', name: 'ACF', x: lags, y: lags.map((k) => acf[k]),
          xaxis: 'x', yaxis: 'y', marker: { color: 'rgba(78,121,167,0.85)' },
          hovertemplate: '<b>Lag:</b> %{x}<br><b>ACF:</b> %{y:.3f}<extra></extra>',
        },
        {
          type: 'bar', name: 'PACF', x: lags, y: lags.map((k) => pacf[k]),
          xaxis: 'x2', yaxis: 'y2', marker: { color: 'rgba(89,161,79,0.85)' },
          hovertemplate: '<b>Lag:</b> %{x}<br><b>PACF:</b> %{y:.3f}<extra></extra>',
        },
      ]}
      layout={{
        height: 320, margin: { l: 55, r: 10, t: 25, b: 45 },
        grid: { rows: 1, columns: 2, pattern: 'independent' },
        showlegend: false,
        xaxis: { title: 'lag' },
        yaxis: { title: 'ACF', range: [-1, 1], zeroline: true, zerolinecolor: '#888' },
        xaxis2: { title: 'lag' },
        yaxis2: { title: 'PACF', range: [-1, 1], zeroline: true, zerolinecolor: '#888' },
        shapes: [band('x', 'y'), band('x2', 'y2')],
        annotations: [title('Autocorrelação (ACF)', 1.02, 0), title('Autocorrelação parcial (PACF)', 1.02, 0.55)],
      }}
      style={{ height: 320 }}
    />
  )
}

// --- tabela de métricas por período --------------------------------------- //
const TABLE_COLS = [
  { key: 'sharpe', label: 'Sharpe', fmt: (v) => v.toFixed(2) },
  { key: 'n', label: 'Dias', fmt: (v) => v },
  { key: 'total_return', label: 'Retorno', fmt: (v) => `${(v * 100).toFixed(2)}%` },
  { key: 'ann_vol', label: 'Vol a.a.', fmt: (v) => `${(v * 100).toFixed(2)}%` },
  { key: 'sortino', label: 'Sortino', fmt: (v) => v.toFixed(2) },
  { key: 'calmar', label: 'Calmar', fmt: (v) => v.toFixed(2) },
  { key: 'max_drawdown', label: 'Max DD', fmt: (v) => `${(v * 100).toFixed(2)}%` },
  { key: 'mdd_vol', label: 'MoV', fmt: (v) => v.toFixed(2) },
  { key: 'var', label: 'VaR 95%', fmt: (v) => `${(v * 100).toFixed(2)}%` },
  { key: 'cvar', label: 'CVaR 95%', fmt: (v) => `${(v * 100).toFixed(2)}%` },
  { key: 'worst', label: 'Pior', fmt: (v) => `${(v * 100).toFixed(2)}%` },
  { key: 'hit_ratio', label: 'Hit', fmt: (v) => `${(v * 100).toFixed(1)}%` },
  { key: 'omega', label: 'Omega', fmt: (v) => (v === Infinity ? '∞' : v.toFixed(2)) },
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

// Abas de topo da documentação e sub-abas de "Métricas".
const SOBRE_TABS = [
  { id: 'metricas', label: 'Métricas' },
  { id: 'modelos', label: 'Modelos dos portfólios simulados' },
]
const METRIC_TABS = [
  { id: 'perf', label: 'Métricas de performance' },
  { id: 'risco', label: 'Métricas de risco' },
  { id: 'razoes', label: 'Razões' },
]

function AvaliacaoSobre() {
  const [tab, setTab] = useState('metricas')
  const [metricTab, setMetricTab] = useState('perf')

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
        <p className="muted small">
          Notação comum: média <Tex>{rs`\hat\mu = \frac1n\sum_i r_i`}</Tex>, desvio-padrão amostral
          <Tex>{rs`\;\hat\sigma = \sqrt{\frac{1}{n-1}\sum_i (r_i-\hat\mu)^2}`}</Tex>, equity
          <Tex>{rs`\;E_t = \prod_{i=1}^{t}(1+r_i)`}</Tex> (base 1) e anualização com
          <Tex>{rs`\;A = 252`}</Tex> dias úteis.
        </p>
      </div>

      <nav className="subtabs">
        {SOBRE_TABS.map((t) => (
          <button
            key={t.id}
            className={tab === t.id ? 'tab active' : 'tab'}
            onClick={() => setTab(t.id)}
          >
            {t.label}
          </button>
        ))}
      </nav>

      {tab === 'metricas' ? (
        <>
          <SubTabs tabs={METRIC_TABS} active={metricTab} onSelect={setMetricTab} />
          {metricTab === 'perf' && <PerfDoc />}
          {metricTab === 'risco' && <RiscoDoc />}
          {metricTab === 'razoes' && <RazoesDoc />}
        </>
      ) : (
        <ModelosDoc />
      )}
    </div>
  )
}

// --- Métricas de performance (ganho / crescimento do capital) -------------- //
function PerfDoc() {
  return (
    <div className="doc-page-body">
      <h3>Equity curve (acumulador de retorno)</h3>
      <p>Capital acumulado por capitalização composta, partindo de base 1:</p>
      <TexBlock>{rs`E_t = \prod_{i=1}^{t} (1 + r_i).`}</TexBlock>

      <h3>Retorno total</h3>
      <p>Retorno composto acumulado em toda a amostra (coluna “Retorno”):</p>
      <TexBlock>{rs`R_{\text{tot}} = E_n - 1.`}</TexBlock>

      <h3>Retorno anualizado (CAGR)</h3>
      <p>Taxa composta equivalente por ano, reescalando o horizonte de <Tex>{rs`n`}</Tex> para <Tex>{rs`A`}</Tex> dias:</p>
      <TexBlock>{rs`R_{\text{a.a.}} = E_n^{\,A/n} - 1.`}</TexBlock>

      <h3>Hit ratio</h3>
      <p>Fração de observações com retorno positivo (coluna “Hit”):</p>
      <TexBlock>{rs`\text{Hit} = \frac1n \,\#\{\, i : r_i > 0 \,\}.`}</TexBlock>
    </div>
  )
}

// --- Métricas de risco (dispersão, perdas, forma da distribuição) ---------- //
function RiscoDoc() {
  return (
    <div className="doc-page-body">
      <h3>Volatilidade</h3>
      <p>Desvio-padrão dos retornos, diário e anualizado (colunas “Vol a.a.”):</p>
      <TexBlock>{rs`\sigma_{\text{a.a.}} = \hat\sigma \sqrt{A}, \qquad \hat\sigma = \sqrt{\frac{1}{n-1}\sum_i (r_i-\hat\mu)^2}.`}</TexBlock>

      <h3>Downside deviation</h3>
      <p>Volatilidade anualizada apenas dos retornos negativos (denominador do Sortino):</p>
      <TexBlock>{rs`\sigma^{-} = \sqrt{A}\;\, \mathrm{sd}\big(\{\, r_i : r_i < 0 \,\}\big).`}</TexBlock>

      <h3>Drawdown e Max DD</h3>
      <p>Queda relativa ao pico histórico do capital até o instante <Tex>{rs`t`}</Tex> (coluna “Max DD”):</p>
      <TexBlock>{rs`\mathrm{DD}_t = \frac{E_t}{\max_{s \le t} E_s} - 1 \;\le\; 0, \qquad \mathrm{MaxDD} = \min_t \mathrm{DD}_t.`}</TexBlock>

      <h3>VaR e CVaR (histórico, <Tex>{rs`\alpha = 5\%`}</Tex>)</h3>
      <p>Value-at-Risk é o quantil-<Tex>{rs`\alpha`}</Tex> dos retornos; o CVaR (Expected Shortfall) é a média da cauda abaixo dele (colunas “VaR 95%”, “CVaR 95%”):</p>
      <TexBlock>{rs`\mathrm{VaR}_\alpha = Q_\alpha(\{r_i\}), \qquad \mathrm{CVaR}_\alpha = \mathbb{E}\!\left[\, r_i \mid r_i \le \mathrm{VaR}_\alpha \,\right].`}</TexBlock>
      <p className="muted small">
        VaR 95% corresponde ao quantil de 5% (uma perda, portanto tipicamente negativo).
      </p>

      <h3>Pior retorno</h3>
      <p>Menor retorno observado na amostra (coluna “Pior”):</p>
      <TexBlock>{rs`\text{Pior} = \min_i r_i.`}</TexBlock>

      <h3>Forma da distribuição — assimetria e curtose</h3>
      <p>Terceiro e quarto momentos padronizados (colunas “Assimetria” e “Curtose”, esta em excesso):</p>
      <TexBlock>{rs`\text{skew} = \frac{\frac1n\sum_i (r_i-\hat\mu)^3}{\hat\sigma^3}, \qquad \text{kurt}_{\text{exc}} = \frac{\frac1n\sum_i (r_i-\hat\mu)^4}{\hat\sigma^4} - 3.`}</TexBlock>
      <p className="muted small">
        A curtose é reportada em excesso (subtraindo 3): a distribuição normal tem valor 0.
      </p>
    </div>
  )
}

// --- Razões (retorno por unidade de risco / assimetria ganho-perda) -------- //
function RazoesDoc() {
  return (
    <div className="doc-page-body">
      <p>
        Índices que comparam retorno e risco. Todos usam <Tex>{rs`r_f = 0`}</Tex> e o retorno
        anualizado <Tex>{rs`R_{\text{a.a.}} = E_n^{\,A/n} - 1`}</Tex>.
      </p>

      <h3>Sharpe</h3>
      <p>Retorno anualizado por unidade de volatilidade total:</p>
      <TexBlock>{rs`\text{Sharpe} = \frac{R_{\text{a.a.}}}{\sigma_{\text{a.a.}}}.`}</TexBlock>

      <h3>Sortino</h3>
      <p>Retorno anualizado por unidade de volatilidade de downside <Tex>{rs`\sigma^{-}`}</Tex>:</p>
      <TexBlock>{rs`\text{Sortino} = \frac{R_{\text{a.a.}}}{\sigma^{-}}.`}</TexBlock>

      <h3>Calmar</h3>
      <p>Retorno anualizado por unidade de profundidade de drawdown:</p>
      <TexBlock>{rs`\text{Calmar} = \frac{R_{\text{a.a.}}}{|\mathrm{MaxDD}|}.`}</TexBlock>

      <h3>MoV (Max DD / Vol)</h3>
      <p>Profundidade do drawdown por unidade de volatilidade anualizada (coluna “MoV”):</p>
      <TexBlock>{rs`\text{MoV} = \frac{|\mathrm{MaxDD}|}{\sigma_{\text{a.a.}}}.`}</TexBlock>

      <h3>Omega</h3>
      <p>Razão entre a massa de ganhos e a massa de perdas em relação a um limiar <Tex>{rs`L`}</Tex> (aqui <Tex>{rs`L = 0`}</Tex>):</p>
      <TexBlock>{rs`\Omega(L) = \frac{\sum_{r_i > L} (r_i - L)}{\sum_{r_i < L} (L - r_i)}.`}</TexBlock>
    </div>
  )
}

// --- Modelos dos portfólios simulados -------------------------------------- //
function ModelosDoc() {
  return (
    <div className="doc-page-body">
      <p>
        Os objetos-estratégia de exemplo vêm de três processos (passo diário
        <Tex>{rs`\;\Delta t = 1/252`}</Tex>), com <Tex>{rs`Z_t \sim \mathcal{N}(0,1)`}</Tex> i.i.d.:
      </p>
      <p><b>GBM</b> — retornos i.i.d. gaussianos:</p>
      <TexBlock>{rs`r_t = \left(\mu - \tfrac12 \sigma^2\right)\Delta t + \sigma\sqrt{\Delta t}\,Z_t.`}</TexBlock>
      <p><b>Ornstein–Uhlenbeck</b> — retornos com reversão à média:</p>
      <TexBlock>{rs`r_t = r_{t-1} + \theta(\mu - r_{t-1})\Delta t + \sigma\sqrt{\Delta t}\,Z_t.`}</TexBlock>
      <p><b>Merton jump-diffusion</b> — difusão + saltos de Poisson (caudas pesadas):</p>
      <TexBlock>{rs`r_t = \left(\mu - \tfrac12\sigma^2\right)\Delta t + \sigma\sqrt{\Delta t}\,Z_t + \sum_{j=1}^{N_t} Y_j, \quad N_t \sim \text{Poisson}(\lambda\,\Delta t),\;\; Y_j \sim \mathcal{N}(\mu_J, \sigma_J^2).`}</TexBlock>
    </div>
  )
}
