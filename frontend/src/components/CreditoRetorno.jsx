import { useMemo, useState } from 'react'
import Plot from './Plot.jsx'
import SubTabs from './SubTabs.jsx'
import { TexBlock } from './Tex.jsx'

const r = String.raw

// Variáveis dos modelos (todas em % a.a.)
const VARS = {
  s:  { label: 's', name: 'Spread', min: 0, max: 30, step: 0.1 },
  el: { label: 'EL', name: 'Expected loss', min: 0, max: 20, step: 0.1 },
  r:  { label: 'r', name: 'Taxa de juros', min: 0, max: 30, step: 0.1 },
  fc: { label: 'FC', name: 'Funding cost', min: 0, max: 15, step: 0.1 },
  oc: { label: 'OC', name: 'Operational cost', min: 0, max: 10, step: 0.1 },
}

const NOTIONAL = { min: 100_000, max: 50_000_000, step: 100_000 }

const DEFAULTS = { s: 8, el: 2, r: 10, fc: 3, oc: 1, notional: 1_000_000 }

// Perda efetiva: EL puro (modelo 1) ou corrigido pela taxa (1+r)·EL
const lossOf = (p, withRate) => (withRate ? (1 + p.r / 100) * p.el : p.el)

// Modelos de retorno — `id` é o slug usado na URL (/credito/retorno/<unidade>/<id>)
const MODELS = [
  { id: 's_el', label: '1) s − EL', body: r`s - EL`, vars: ['s', 'el'], rate: false, fc: false, oc: false },
  { id: 's_1r_el', label: '2) s − (1+r)·EL', body: r`s - (1+r)\,EL`, vars: ['s', 'el', 'r'], rate: true, fc: false, oc: false },
  { id: 's_1r_el_fc', label: '3) s − (1+r)·EL − FC', body: r`s - (1+r)\,EL - FC`, vars: ['s', 'el', 'r', 'fc'], rate: true, fc: true, oc: false },
  { id: 's_1r_el_fc_oc', label: '4) s − (1+r)·EL − FC − OC', body: r`s - (1+r)\,EL - FC - OC`, vars: ['s', 'el', 'r', 'fc', 'oc'], rate: true, fc: true, oc: true },
]
export const MODEL_SLUGS = MODELS.map((m) => m.id)

export const UNIDADES = [
  { id: 'percentual', label: 'Percentual' },
  { id: 'financeiro', label: 'Financeiro' },
]

const retorno = (m, p) =>
  p.s - lossOf(p, m.rate) - (m.fc ? p.fc : 0) - (m.oc ? p.oc : 0)

const pct = (x) => `${x.toFixed(2)}%`
const brl = new Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'BRL' })
const brl0 = new Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'BRL', maximumFractionDigits: 0 })

export default function CreditoRetorno({ route, onNavigate }) {
  const [params, setParams] = useState(DEFAULTS)
  const model = MODELS.find((m) => m.id === route.modelo) ?? MODELS[0]
  const fin = route.unidade === 'financeiro'

  // Percentual: termos em % a.a. Financeiro: termo% × notional → R$/ano.
  const k = fin ? params.notional / 100 : 1
  const fmt = fin ? (x) => brl.format(x) : pct
  const unit = fin ? ' (R$)' : ''
  const Rpct = retorno(model, params)
  const R = Rpct * k

  // Cascata: spread → deduções → retorno final
  const waterfall = useMemo(() => {
    const steps = [
      { x: `Spread${unit}`, y: params.s * k, measure: 'relative' },
      { x: `${model.rate ? '−(1+r)·EL' : '−EL'}${unit}`, y: -lossOf(params, model.rate) * k, measure: 'relative' },
    ]
    if (model.fc) steps.push({ x: `−FC${unit}`, y: -params.fc * k, measure: 'relative' })
    if (model.oc) steps.push({ x: `−OC${unit}`, y: -params.oc * k, measure: 'relative' })
    steps.push({ x: fin ? 'Ganho final (R$)' : 'Retorno final', y: 0, measure: 'total' })
    return steps
  }, [model, params, k, unit, fin])

  // Sensibilidade do retorno final à perda esperada
  const sens = useMemo(() => {
    const els = Array.from({ length: 201 }, (_, i) => (i * VARS.el.max) / 200)
    return { els, rs: els.map((el) => retorno(model, { ...params, el }) * k) }
  }, [model, params, k])

  const tex = fin ? r`R_{\$} = N\,\left(${model.body}\right)` : r`R = ${model.body}`
  const yTitle = fin ? 'R$/ano' : '% a.a.'

  return (
    <div className="doc-page">
      <h2>💳 Crédito · Retorno</h2>

      <SubTabs tabs={UNIDADES} active={route.unidade} onSelect={(unidade) => onNavigate({ unidade })} />
      <SubTabs tabs={MODELS} active={model.id} onSelect={(modelo) => onNavigate({ modelo })} />

      <TexBlock>{tex}</TexBlock>

      <div className="svi-params">
        {model.vars.map((key) => {
          const v = VARS[key]
          return (
            <label key={key} className="svi-param">
              <span className="svi-param-head">
                <span><code>{v.label}</code> {v.name}</span>
                <span>{pct(params[key])}</span>
              </span>
              <input
                type="range"
                min={v.min} max={v.max} step={v.step}
                value={params[key]}
                onChange={(e) => setParams((p) => ({ ...p, [key]: parseFloat(e.target.value) }))}
              />
            </label>
          )
        })}
        {fin && (
          <label className="svi-param">
            <span className="svi-param-head">
              <span><code>N</code> Notional</span>
              <span>{brl0.format(params.notional)}</span>
            </span>
            <input
              type="range"
              min={NOTIONAL.min} max={NOTIONAL.max} step={NOTIONAL.step}
              value={params.notional}
              onChange={(e) => setParams((p) => ({ ...p, notional: parseFloat(e.target.value) }))}
            />
          </label>
        )}
      </div>

      <div className="block-stat">
        <span className="stat-label">{fin ? 'Ganho financeiro / ano' : 'Retorno final'}</span>
        <span className="stat-value" style={{ color: R >= 0 ? '#16a34a' : '#dc2626' }}>
          {fmt(R)}
          {fin && <span style={{ fontSize: 16, fontWeight: 500, marginLeft: 10 }}>({pct(Rpct)} a.a.)</span>}
        </span>
      </div>

      <Plot
        data={[
          {
            type: 'waterfall',
            orientation: 'v',
            x: waterfall.map((w) => w.x),
            y: waterfall.map((w) => w.y),
            measure: waterfall.map((w) => w.measure),
            text: waterfall.map((w) => fmt(w.measure === 'total' ? R : w.y)),
            textposition: 'outside',
            increasing: { marker: { color: '#4e79a7' } },
            decreasing: { marker: { color: '#e15759' } },
            totals: { marker: { color: R >= 0 ? '#59a14f' : '#b91c1c' } },
            connector: { line: { color: '#999', dash: 'dot' } },
          },
        ]}
        layout={{
          height: 400,
          title: fin ? 'Decomposição do ganho financeiro' : 'Decomposição do retorno',
          margin: { l: fin ? 90 : 55, r: 10, t: 40, b: 40 },
          yaxis: { title: yTitle, zeroline: true },
          showlegend: false,
        }}
        style={{ height: 400 }}
      />

      <Plot
        data={[
          {
            type: 'scatter', mode: 'lines', name: fin ? 'Ganho final' : 'Retorno final',
            x: sens.els, y: sens.rs,
            line: { color: '#4e79a7', width: 3 },
          },
          {
            type: 'scatter', mode: 'markers', name: 'EL atual',
            x: [params.el], y: [R],
            marker: { size: 11, color: '#f28e2b' },
          },
        ]}
        layout={{
          height: 380,
          title: fin ? 'Ganho financeiro vs expected loss' : 'Retorno final vs expected loss',
          margin: { l: fin ? 90 : 55, r: 10, t: 40, b: 45 },
          xaxis: { title: 'EL (%)' },
          yaxis: { title: fin ? 'Ganho final (R$/ano)' : 'Retorno final (%)' },
          shapes: [
            { type: 'line', xref: 'paper', x0: 0, x1: 1, y0: 0, y1: 0, line: { color: '#999', width: 1 } },
          ],
        }}
        style={{ height: 380 }}
      />
    </div>
  )
}
