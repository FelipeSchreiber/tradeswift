import { useEffect, useState } from 'react'
import { api } from '../api.js'
import Plot from './Plot.jsx'

// Arquitetura genérica de avaliação de estratégias.
// Uma "estratégia" é qualquer objeto com uma tabela de retornos {date, return}.
// O usuário seleciona o objeto-estratégia à esquerda e, ao rodar, geram-se
// equity curve, drawdown e a distribuição dos retornos.
export default function Avaliacao() {
  const [strategies, setStrategies] = useState([])
  const [selectedId, setSelectedId] = useState(null)
  const [result, setResult] = useState(null)
  const [err, setErr] = useState(null)
  const [loadingList, setLoadingList] = useState(true)
  const [running, setRunning] = useState(false)

  useEffect(() => {
    let alive = true
    api
      .evaluationStrategies()
      .then((d) => {
        if (!alive) return
        setStrategies(d.strategies)
        setSelectedId(d.strategies[0]?.id ?? null)
      })
      .catch((e) => alive && setErr(e.message))
      .finally(() => alive && setLoadingList(false))
    return () => { alive = false }
  }, [])

  const selected = strategies.find((s) => s.id === selectedId) ?? null

  const run = async () => {
    if (!selected) return
    setRunning(true)
    setErr(null)
    try {
      const res = await api.evaluateStrategy(selected)
      setResult(res)
    } catch (e) {
      setErr(e.message)
    } finally {
      setRunning(false)
    }
  }

  return (
    <div>
      <h2>📈 Avaliação de Estratégias</h2>
      <p className="muted">
        Arquitetura genérica: qualquer objeto-estratégia com uma tabela de retornos
        (<code>date</code>, <code>return</code>) pode ser avaliado. Os objetos abaixo são
        portfólios simulados por três modelos estocásticos.
      </p>

      <div className="eval-layout">
        {/* Lado esquerdo — seleção do objeto-estratégia */}
        <aside className="eval-sidebar">
          <h4>Objeto-estratégia</h4>
          {loadingList ? (
            <div className="muted">Carregando…</div>
          ) : (
            <div className="eval-strat-list">
              {strategies.map((s) => (
                <button
                  key={s.id}
                  className={s.id === selectedId ? 'eval-strat active' : 'eval-strat'}
                  onClick={() => setSelectedId(s.id)}
                >
                  <span className="eval-strat-name">{s.name}</span>
                  <span className="eval-strat-model muted small">{s.model}</span>
                </button>
              ))}
            </div>
          )}

          {selected && (
            <div className="eval-strat-meta">
              <p className="muted small">{selected.description}</p>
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

          <button className="primary" onClick={run} disabled={!selected || running}>
            {running ? 'Avaliando…' : '▶ Avaliar estratégia'}
          </button>
        </aside>

        {/* Lado direito — resultados */}
        <section className="eval-main">
          {err && <div className="error">Erro: {err}</div>}

          {!result ? (
            <div className="muted">Selecione um objeto-estratégia e clique em “Avaliar”.</div>
          ) : (
            <>
              <Metrics m={result.metrics} name={result.name} />

              <h3>Equity curve (acumulador de retorno)</h3>
              <Plot
                data={[{
                  type: 'scatter', mode: 'lines', name: 'equity',
                  x: result.dates, y: result.equity, line: { color: '#4e79a7' },
                }]}
                layout={{
                  height: 360, margin: { l: 55, r: 10, t: 10, b: 40 },
                  xaxis: { title: 'data' }, yaxis: { title: 'capital (base 1.0)' },
                }}
                style={{ height: 360 }}
              />

              <h3>Drawdown</h3>
              <Plot
                data={[{
                  type: 'scatter', mode: 'lines', name: 'drawdown',
                  x: result.dates, y: result.drawdown.map((v) => v * 100),
                  fill: 'tozeroy', line: { color: '#e15759' },
                }]}
                layout={{
                  height: 300, margin: { l: 55, r: 10, t: 10, b: 40 },
                  xaxis: { title: 'data' }, yaxis: { title: 'drawdown (%)' },
                }}
                style={{ height: 300 }}
              />

              <h3>Distribuição dos retornos</h3>
              <Plot
                data={[{
                  type: 'bar', name: 'densidade',
                  x: result.hist.x.map((v) => v * 100), y: result.hist.density,
                  marker: { color: 'rgba(89,161,79,0.6)' },
                }]}
                layout={{
                  height: 320, margin: { l: 55, r: 10, t: 10, b: 40 },
                  bargap: 0.02,
                  xaxis: { title: 'retorno diário (%)' }, yaxis: { title: 'densidade' },
                }}
                style={{ height: 320 }}
              />
            </>
          )}
        </section>
      </div>
    </div>
  )
}

function Metrics({ m, name }) {
  const pct = (x) => `${(x * 100).toFixed(2)}%`
  return (
    <>
      <h3 style={{ marginTop: 0 }}>{name}</h3>
      <div className="metrics">
        <Metric label="Retorno total" value={pct(m.total_return)} />
        <Metric label="Retorno a.a." value={pct(m.ann_return)} />
        <Metric label="Vol a.a." value={pct(m.ann_vol)} />
        <Metric label="Sharpe" value={m.sharpe.toFixed(2)} />
        <Metric label="Sortino" value={m.sortino.toFixed(2)} />
        <Metric label="Max drawdown" value={pct(m.max_drawdown)} />
        <Metric label="Hit ratio" value={pct(m.hit_ratio)} />
        <Metric label="Assimetria" value={m.skew.toFixed(2)} />
        <Metric label="Curtose (exc.)" value={m.kurtosis.toFixed(2)} />
      </div>
    </>
  )
}

function Metric({ label, value }) {
  return (
    <div className="metric">
      <span className="metric-label">{label}</span>
      <span className="metric-value">{value}</span>
    </div>
  )
}
