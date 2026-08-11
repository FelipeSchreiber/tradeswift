// Painel lateral de parametros de mercado (compartilhado entre as abas).
function Field({ label, value, step, onChange, fmt }) {
  return (
    <label className="field">
      <span>{label}</span>
      <input
        type="number"
        step={step}
        value={value}
        onChange={(e) => onChange(parseFloat(e.target.value))}
      />
      {fmt && <small className="muted">{fmt(value)}</small>}
    </label>
  )
}

export default function MarketControls({ market, onChange }) {
  const set = (k) => (v) => onChange({ ...market, [k]: Number.isNaN(v) ? 0 : v })
  const pct = (v) => `${(v * 100).toFixed(2)}%`

  return (
    <div className="controls">
      <h3>Mercado</h3>
      <Field label="Spot USDBRL" value={market.spot} step={0.01} onChange={set('spot')} />
      <Field label="Juros BRL (rd)" value={market.rd} step={0.005} onChange={set('rd')} fmt={pct} />
      <Field label="Juros USD (rf)" value={market.rf} step={0.005} onChange={set('rf')} fmt={pct} />
      <Field label="Ruido vol (bps)" value={market.noise_bps} step={1} onChange={set('noise_bps')} />
      <Field label="Seed" value={market.seed} step={1} onChange={set('seed')} />
    </div>
  )
}
