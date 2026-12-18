import { useEffect, useMemo, useState } from 'react'
import { api } from '../api.js'
import Plot from './Plot.jsx'
import { STRUCTURES, structureCurves, TENORS, DEFAULT_TENOR } from '../lib/optionStructures.js'

// Interpolação linear com clamp nas pontas (para σ(K) do skew).
function interp(x, xs, ys) {
  if (!xs.length) return 0
  if (x <= xs[0]) return ys[0]
  if (x >= xs[xs.length - 1]) return ys[ys.length - 1]
  let i = 1
  while (i < xs.length && xs[i] < x) i++
  const t = (x - xs[i - 1]) / (xs[i] - xs[i - 1])
  return ys[i - 1] + t * (ys[i] - ys[i - 1])
}

const STRICT = (n, d = 4) => (Number.isFinite(n) ? n.toFixed(d) : '—')
const round2 = (n) => (n > 100 ? Math.round(n) : Math.round(n * 100) / 100)

let _legSeq = 1e6 // ids de pernas criadas manualmente (evita colisão com os presets)
const nextLegId = () => ++_legSeq

// Etapa 8 — construtor de estruturas de opções (multi-perna, vencimentos por
// perna) + presets. P&L no vencimento vs. hoje (BS). σ único ou skew do mercado.
export default function Payoff({ market }) {
  const [presetId, setPresetId] = useState('bull_call')
  const [S0, setS0] = useState(market.spot)
  const [legs, setLegs] = useState(() => STRUCTURES[0].build(market.spot))

  const [sigma, setSigma] = useState(0.15)
  const [cashRate, setCashRate] = useState(0.14) // juros a.a. p/ remunerar o caixa (mock)
  const [useSkew, setUseSkew] = useState(false)
  const [skewSource, setSkewSource] = useState('sim')
  const [skewData, setSkewData] = useState(null)
  const [skewErr, setSkewErr] = useState(null)

  const preset = STRUCTURES.find((s) => s.id === presetId)

  const choosePreset = (id, spotRef = S0) => {
    const s = STRUCTURES.find((x) => x.id === id)
    setPresetId(id)
    if (s) setLegs(s.build(spotRef))
  }

  // Busca o smile quando o skew está ligado. Binance rebaseia o spot de referência.
  useEffect(() => {
    if (!useSkew) return
    let alive = true
    setSkewErr(null)
    const req = skewSource === 'binance'
      ? api.binanceObservedSurface('BTCUSDT')
      : api.observedVol(market)
    req
      .then((d) => {
        if (!alive) return
        setSkewData(d)
        if (skewSource === 'binance' && d.spot) {
          setS0(d.spot)
          choosePreset(presetId, d.spot)
        }
      })
      .catch((e) => alive && setSkewErr(e.message))
    return () => { alive = false }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [useSkew, skewSource])

  // Rates: contexto Binance usa r=0 (cripto), senão as taxas do mercado sim.
  const binanceCtx = useSkew && skewSource === 'binance'
  const rd = binanceCtx ? 0 : market.rd
  const rf = binanceCtx ? 0 : market.rf

  // Vencimentos disponíveis p/ as pernas: do smile (skew) ou a lista padrão.
  const availableTenors = useMemo(() => {
    if (useSkew && skewData) {
      return skewData.tenors.map((label) => {
        const p = skewData.points.find((pt) => pt.tenor === label)
        return { label, T: p?.T ?? 0.5 }
      })
    }
    return TENORS
  }, [useSkew, skewData])

  const tenorT = useMemo(
    () => Object.fromEntries(availableTenors.map((t) => [t.label, t.T])),
    [availableTenors]
  )
  const fallbackTenor = tenorT[DEFAULT_TENOR] != null ? DEFAULT_TENOR : availableTenors[0]?.label

  // σ(K) por tenor a partir do smile (quando skew ligado).
  const skewByTenor = useMemo(() => {
    if (!(useSkew && skewData)) return null
    const m = {}
    skewData.points.forEach((p) => { (m[p.tenor] = m[p.tenor] || []).push(p) })
    Object.values(m).forEach((arr) => arr.sort((a, b) => a.K - b.K))
    return m
  }, [useSkew, skewData])

  // Reajusta tenores de pernas que não existem na lista atual (troca de fonte).
  useEffect(() => {
    const labels = new Set(availableTenors.map((t) => t.label))
    setLegs((ls) => {
      if (ls.every((l) => l.kind === 'spot' || labels.has(l.tenor))) return ls
      return ls.map((l) => (l.kind === 'spot' || labels.has(l.tenor) ? l : { ...l, tenor: fallbackTenor }))
    })
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [availableTenors])

  const legT = (label) => tenorT[label] ?? availableTenors[0]?.T ?? 0.5
  const legSigmaFn = (l) => {
    const pts = skewByTenor?.[l.tenor]
    if (pts) {
      const Ks = pts.map((p) => p.K)
      const IVs = pts.map((p) => p.iv)
      return (K) => interp(K, Ks, IVs)
    }
    return () => sigma
  }
  // Pernas de ativo (sem vencimento) são carregadas ao horizonte da estrutura
  // (maior vencimento das opções) para fins de remuneração do caixa.
  const optionTs = legs.filter((l) => l.kind === 'option').map((l) => legT(l.tenor))
  const horizon = optionTs.length ? Math.max(...optionTs) : 1
  const legCtx = legs.map((l) => ({
    T: l.kind === 'spot' ? horizon : legT(l.tenor),
    sigmaFn: legSigmaFn(l),
  }))

  const Sgrid = useMemo(() => {
    const lo = S0 * 0.6
    const hi = S0 * 1.4
    return Array.from({ length: 161 }, (_, i) => lo + ((hi - lo) * i) / 160)
  }, [S0])

  const { atExpiry, now, netCost, cashInterest, breakevens } = structureCurves(
    legs, Sgrid, { spot: S0, rd, rf, cashRate }, legCtx
  )

  const updateLeg = (id, patch) =>
    setLegs((ls) => ls.map((l) => (l.id === id ? { ...l, ...patch } : l)))
  const removeLeg = (id) => setLegs((ls) => ls.filter((l) => l.id !== id))
  const addOption = () =>
    setLegs((ls) => [...ls, { id: nextLegId(), kind: 'option', type: 'call', side: 1, qty: 1, K: round2(S0), tenor: fallbackTenor }])
  const addSpot = () =>
    setLegs((ls) => [...ls, { id: nextLegId(), kind: 'spot', type: null, side: 1, qty: 1, K: null, tenor: null }])

  const optionStrikes = [...new Set(legs.filter((l) => l.kind === 'option').map((l) => l.K))]
  const groups = [...new Set(STRUCTURES.map((s) => s.group))]

  return (
    <div className="payoff-compact">
      <h2>Estruturas de opções · payoff & P&amp;L</h2>
      <p className="muted">
        Monte a estrutura (pernas com vencimentos próprios) ou escolha uma pronta. P&amp;L no
        vencimento (intrínseco) e hoje (BS); o prêmio líquido de entrada é descontado.
      </p>

      <div className="toolbar">
        <label className="field inline">
          <span>Estrutura pronta</span>
          <select value={presetId} onChange={(e) => choosePreset(e.target.value)}>
            {groups.map((g) => (
              <optgroup key={g} label={g}>
                {STRUCTURES.filter((s) => s.group === g).map((s) => (
                  <option key={s.id} value={s.id}>{s.name}</option>
                ))}
              </optgroup>
            ))}
          </select>
        </label>

        <label className="field inline">
          <span>Usar skew do mercado</span>
          <input type="checkbox" checked={useSkew} onChange={(e) => setUseSkew(e.target.checked)} />
        </label>

        {useSkew ? (
          <label className="field inline">
            <span>Fonte do smile</span>
            <select value={skewSource} onChange={(e) => setSkewSource(e.target.value)}>
              <option value="sim">Simulado USDBRL</option>
              <option value="binance">Binance BTCUSDT</option>
            </select>
          </label>
        ) : (
          <label className="field inline">
            <span>Vol σ: {(sigma * 100).toFixed(1)}%</span>
            <input type="range" min="0.02" max="1" step="0.01"
              value={sigma} onChange={(e) => setSigma(parseFloat(e.target.value))} />
          </label>
        )}

        <label className="field inline">
          <span>Juros caixa (a.a.): {(cashRate * 100).toFixed(1)}%</span>
          <input type="range" min="0" max="0.3" step="0.005"
            value={cashRate} onChange={(e) => setCashRate(parseFloat(e.target.value))} />
        </label>
      </div>
      {skewErr && <div className="error">Skew: {skewErr}</div>}

      {preset && <p className="muted"><b>{preset.name}.</b> {preset.desc}</p>}

      <div className="metrics">
        <Metric label="Spot ref." value={STRICT(S0, S0 > 100 ? 2 : 4)} />
        <Metric
          label={netCost >= 0 ? 'Débito (custo)' : 'Crédito (recebe)'}
          value={STRICT(Math.abs(netCost), 4)}
        />
        <Metric
          label="Remuneração caixa"
          value={(cashInterest >= 0 ? '+' : '') + STRICT(cashInterest, 4)}
        />
        <Metric label="Breakevens" value={breakevens.length ? breakevens.map((b) => STRICT(b, b > 100 ? 0 : 4)).join(' · ') : '—'} />
        <Metric label="Pernas" value={legs.length} />
      </div>

      {/* Editor de pernas — cada perna tem tipo, posição, qtd, strike e vencimento */}
      <div className="table-wrap" style={{ maxWidth: 680, marginBottom: 8 }}>
        <table>
          <thead>
            <tr><th>tipo</th><th>posição</th><th>qtd</th><th>strike</th><th>venc.</th><th></th></tr>
          </thead>
          <tbody>
            {legs.map((l) => (
              <tr key={l.id}>
                <td>
                  {l.kind === 'spot' ? (
                    <span className="muted">ativo</span>
                  ) : (
                    <select value={l.type} onChange={(e) => updateLeg(l.id, { type: e.target.value })}>
                      <option value="call">call</option>
                      <option value="put">put</option>
                    </select>
                  )}
                </td>
                <td>
                  <select value={l.side} onChange={(e) => updateLeg(l.id, { side: Number(e.target.value) })}>
                    <option value={1}>Long</option>
                    <option value={-1}>Short</option>
                  </select>
                </td>
                <td>
                  <input type="number" min="1" step="1" style={{ width: 48 }}
                    value={l.qty} onChange={(e) => updateLeg(l.id, { qty: Math.max(1, Number(e.target.value) || 1) })} />
                </td>
                <td>
                  {l.kind === 'spot' ? (
                    <span className="muted">—</span>
                  ) : (
                    <input type="number" step={S0 > 100 ? 100 : 0.01} style={{ width: 92 }}
                      value={l.K} onChange={(e) => updateLeg(l.id, { K: Number(e.target.value) })} />
                  )}
                </td>
                <td>
                  {l.kind === 'spot' ? (
                    <span className="muted">—</span>
                  ) : (
                    <select value={l.tenor} onChange={(e) => updateLeg(l.id, { tenor: e.target.value })}>
                      {availableTenors.map((t) => <option key={t.label} value={t.label}>{t.label}</option>)}
                    </select>
                  )}
                </td>
                <td>
                  <button className="btn-small" onClick={() => removeLeg(l.id)}>✕</button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <div style={{ display: 'flex', gap: 6 }}>
        <button className="btn-small" onClick={addOption}>+ opção</button>
        <button className="btn-small" onClick={addSpot}>+ ativo (comprar/vender)</button>
      </div>

      <Plot
        data={[
          { type: 'scatter', mode: 'lines', name: 'No vencimento', x: Sgrid, y: atExpiry, line: { color: '#4e79a7', width: 3 } },
          { type: 'scatter', mode: 'lines', name: 'Hoje (BS)', x: Sgrid, y: now, line: { color: '#f28e2b' } },
          breakevens.length && {
            type: 'scatter', mode: 'markers', name: 'breakeven',
            x: breakevens, y: breakevens.map(() => 0),
            marker: { size: 9, color: '#59a14f', symbol: 'diamond' },
          },
        ].filter(Boolean)}
        layout={{
          height: 460, margin: { l: 60, r: 10, t: 6, b: 42 },
          xaxis: { title: 'spot S' },
          yaxis: { title: 'P&L da estrutura' },
          shapes: [
            { type: 'line', xref: 'paper', x0: 0, x1: 1, y0: 0, y1: 0, line: { color: '#999', width: 1 } },
            { type: 'line', x0: S0, x1: S0, yref: 'paper', y0: 0, y1: 1, line: { color: '#888', dash: 'dot' } },
            ...optionStrikes.map((K) => ({
              type: 'line', x0: K, x1: K, yref: 'paper', y0: 0, y1: 1, line: { color: '#ddd', dash: 'dash' },
            })),
          ],
          annotations: [
            { x: S0, y: 1, yref: 'paper', text: 'spot', showarrow: false, font: { size: 10, color: '#888' } },
          ],
        }}
        style={{ height: 460 }}
      />
    </div>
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
