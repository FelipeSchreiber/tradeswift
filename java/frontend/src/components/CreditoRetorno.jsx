import { useMemo, useState } from 'react'
import Plot from './Plot.jsx'
import SubTabs from './SubTabs.jsx'
import { TexBlock } from './Tex.jsx'

const r = String.raw

// Variáveis dos modelos (todas em % a.a.)
const VARS = {
  s:  { label: 's', name: 'Spread', min: 0, max: 30, step: 0.1 },
  el: { label: 'EL', name: 'Expected loss', min: 0, max: 20, step: 0.1 },
  pd: { label: 'PD', name: 'Probability of default', min: 0, max: 100, step: 0.1 },
  lgd: { label: 'LGD', name: 'Loss given default', min: 0, max: 100, step: 0.1 },
  ead: { label: 'EAD', name: 'Exposure at default', min: 0, max: 100, step: 0.1 },
  r:  { label: 'r', name: 'Taxa de juros', min: 0, max: 30, step: 0.1 },
  fc: { label: 'FC', name: 'Funding cost', min: -2, max: 2, step: 0.1 },
  oc: { label: 'OC', name: 'Operational cost', min: 0, max: 10, step: 0.1 },
}


const DEFAULTS = { s: 8, el: 2, pd: 2, lgd: 66, ead: 100, r: 10, fc: 0, oc: 1, notional: 1_000_000 }

// Perda esperada do modelo: EL direto, PD·LGD ou PD·LGD·EAD (todos em %)
const elOf = (m, p) =>
  m.pdlgd ? ((p.pd * p.lgd) / 100) * (m.ead ? p.ead / 100 : 1) : p.el

// Perda efetiva: EL puro (modelo 1) ou corrigido pela taxa (1+r)·EL
const lossOf = (m, p) => (m.rate ? (1 + p.r / 100) : 1) * elOf(m, p)

// Modelos de retorno — `id` é o slug usado na URL (/credito/retorno/<unidade>/<id>)
const MODELS = [
  { id: 's_el', label: '1) s − EL', body: r`s - EL`, vars: ['s', 'el'], rate: false, fc: false, oc: false },
  { id: 's_1r_el', label: '2) s − (1+r)·EL', body: r`s - (1+r)\,EL`, vars: ['s', 'el', 'r'], rate: true, fc: false, oc: false },
  { id: 's_1r_el_fc', label: '3) s − (1+r)·EL − FC', body: r`s - (1+r)\,EL - FC`, vars: ['s', 'el', 'r', 'fc'], rate: true, fc: true, oc: false },
  { id: 's_1r_el_fc_oc', label: '4) s − (1+r)·EL − FC − OC', body: r`s - (1+r)\,EL - FC - OC`, vars: ['s', 'el', 'r', 'fc', 'oc'], rate: true, fc: true, oc: true },
  { id: 's_1r_pd_lgd_fc_oc', label: '5) s − (1+r)·PD·LGD − FC − OC', body: r`s - (1+r)\,PD \cdot LGD - FC - OC`, vars: ['s', 'pd', 'lgd', 'r', 'fc', 'oc'], rate: true, fc: true, oc: true, pdlgd: true },
  { id: 's_1r_pd_lgd_ead_fc_oc', label: '6) s − (1+r)·PD·LGD·EAD − FC − OC', body: r`s - (1+r)\,PD \cdot LGD \cdot EAD - FC - OC`, vars: ['s', 'pd', 'lgd', 'ead', 'r', 'fc', 'oc'], rate: true, fc: true, oc: true, pdlgd: true, ead: true },
]
export const MODEL_SLUGS = MODELS.map((m) => m.id)

export const UNIDADES = [
  { id: 'percentual', label: 'Percentual' },
  { id: 'financeiro', label: 'Financeiro' },
]

const retorno = (m, p) =>
  p.s - lossOf(m, p) - (m.fc ? p.fc : 0) - (m.oc ? p.oc : 0)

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
  // Spread de break-even: o s que zera o retorno (R é linear em s com coeficiente 1)
  const sMin = params.s - Rpct

  // Cascata: spread → deduções → retorno final
  const waterfall = useMemo(() => {
    const steps = [
      { x: `Spread${unit}`, y: params.s * k, measure: 'relative' },
      { x: `${model.rate ? '−(1+r)·' : '−'}${model.ead ? 'PD·LGD·EAD' : model.pdlgd ? 'PD·LGD' : 'EL'}${unit}`, y: -lossOf(model, params) * k, measure: 'relative' },
    ]
    if (model.fc) steps.push({ x: `−FC${unit}`, y: -params.fc * k, measure: 'relative' })
    if (model.oc) steps.push({ x: `−OC${unit}`, y: -params.oc * k, measure: 'relative' })
    steps.push({ x: fin ? 'Ganho final (R$)' : 'Retorno final', y: 0, measure: 'total' })
    return steps
  }, [model, params, k, unit, fin])

  // Sensibilidade do retorno final à perda: varre EL, ou PD no modelo PD·LGD
  const sensKey = model.pdlgd ? 'pd' : 'el'
  const sens = useMemo(() => {
    const xs = Array.from({ length: 201 }, (_, i) => (i * VARS[sensKey].max) / 200)
    return { xs, rs: xs.map((x) => retorno(model, { ...params, [sensKey]: x }) * k) }
  }, [model, params, k, sensKey])

  const tex = fin ? r`R_{\$} = N\,\left(${model.body}\right)` : r`R = ${model.body}`
  const yTitle = fin ? 'R$/ano' : '% a.a.'

  return (
    <div className="doc-page credito-page">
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
      </div>

      {fin && (
        <label className="credito-notional">
          <span><code>N</code> Notional</span>
          <input
            type="text"
            inputMode="numeric"
            value={brl0.format(params.notional)}
            onChange={(e) => setParams((p) => ({ ...p, notional: Number(e.target.value.replace(/\D/g, '')) }))}
          />
        </label>
      )}

      <div className="credito-stats">
        <div className="block-stat">
          <span className="stat-label">{fin ? 'Ganho financeiro / ano' : 'Retorno final'}</span>
          <span className="stat-value" style={{ color: R >= 0 ? '#16a34a' : '#dc2626' }}>
            {fmt(R)}
            {fin && <span className="stat-sub">({pct(Rpct)} a.a.)</span>}
          </span>
        </div>
        <div className="block-stat">
          <span className="stat-label">Spread mínimo</span>
          <span className="stat-value">
            {pct(sMin)}
            {fin && <span className="stat-sub">({brl.format(sMin * k)} / ano)</span>}
          </span>
        </div>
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
            x: sens.xs, y: sens.rs,
            line: { color: '#4e79a7', width: 3 },
          },
          {
            type: 'scatter', mode: 'markers', name: `${VARS[sensKey].label} atual`,
            x: [params[sensKey]], y: [R],
            marker: { size: 11, color: '#f28e2b' },
          },
        ]}
        layout={{
          height: 380,
          title: `${fin ? 'Ganho financeiro' : 'Retorno final'} vs ${VARS[sensKey].name.toLowerCase()}`,
          margin: { l: fin ? 90 : 55, r: 10, t: 40, b: 45 },
          xaxis: { title: `${VARS[sensKey].label} (%)` },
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
