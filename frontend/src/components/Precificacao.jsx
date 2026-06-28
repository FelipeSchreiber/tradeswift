import { useState } from 'react'
import { api } from '../api.js'
import Doc from './Doc.jsx'

const METHOD_ORDER = ['linear', 'spline', 'poly', 'svi', 'sabr']
const METHOD_LABELS = {
  linear: 'Linear por partes', spline: 'Spline cúbico', poly: 'Polinomial (grau 2)',
  svi: 'SVI (Gatheral)', sabr: 'SABR (Hagan)',
}

// Aba 6 — precificação de opção europeia (MC) ou americana (Longstaff-Schwartz).
// O resultado (e os inputs) é elevado para o container para alimentar a aba 7.
export default function Precificacao({ market, pricing, setPricing }) {
  const [option, setOption] = useState('put')
  const [style, setStyle] = useState('european')
  const [T, setT] = useState(0.5)
  const [K, setK] = useState(5.6)
  const [nPaths, setNPaths] = useState(40000)
  const [method, setMethod] = useState('svi')
  const [err, setErr] = useState(null)
  const [busy, setBusy] = useState(false)

  const quote = pricing?.quote ?? null

  const run = async () => {
    setBusy(true)
    setErr(null)
    try {
      const q = await api.price(market, option, style, T, K, nPaths, method)
      setPricing({ inputs: { option, style, T, K, method }, quote: q })
    } catch (e) {
      setErr(e.message)
    } finally {
      setBusy(false)
    }
  }

  return (
    <div>
      <h2>Precificação · europeia ou americana</h2>
      <Doc title="Sobre · Etapa 6: Precificação">
        <p>
          Precificamos a opção sob a vol local da etapa 4. Escolha o estilo de exercício:
        </p>
        <ul className="muted">
          <li><b>Europeia</b> — Monte Carlo do payoff terminal; referência fechada Garman-Kohlhagen.</li>
          <li>
            <b>Americana</b> — <b>Longstaff-Schwartz (LSM)</b>: regressão do valor de continuação
            (base 1, S, S²) a cada passo, exercendo quando o valor intrínseco o supera. O excedente
            sobre a europeia é o <b>prêmio de exercício antecipado</b>.
          </li>
        </ul>
        <p className="muted small">
          Os parâmetros aqui definidos são reutilizados na etapa 7 (Greeks).
        </p>
      </Doc>

      <div className="toolbar">
        <label className="field inline">
          <span>Tipo</span>
          <select value={option} onChange={(e) => setOption(e.target.value)}>
            <option value="call">call</option>
            <option value="put">put</option>
          </select>
        </label>
        <label className="field inline">
          <span>Estilo</span>
          <select value={style} onChange={(e) => setStyle(e.target.value)}>
            <option value="european">europeia</option>
            <option value="american">americana</option>
          </select>
        </label>
        <label className="field inline">
          <span>T (anos)</span>
          <input type="number" step="0.05" min="0.05" max="1"
            value={T} onChange={(e) => setT(parseFloat(e.target.value))} />
        </label>
        <label className="field inline">
          <span>Strike K</span>
          <input type="number" step="0.05"
            value={K} onChange={(e) => setK(parseFloat(e.target.value))} />
        </label>
        <label className="field inline">
          <span>Interpolação</span>
          <select value={method} onChange={(e) => setMethod(e.target.value)}>
            {METHOD_ORDER.map((m) => <option key={m} value={m}>{METHOD_LABELS[m]}</option>)}
          </select>
        </label>
        <label className="field inline">
          <span>Caminhos MC</span>
          <select value={nPaths} onChange={(e) => setNPaths(parseInt(e.target.value))}>
            {[10000, 20000, 40000, 80000].map((n) => (
              <option key={n} value={n}>{n.toLocaleString()}</option>
            ))}
          </select>
        </label>
        <button className="primary" onClick={run} disabled={busy}>
          {busy ? 'Precificando…' : 'Precificar'}
        </button>
      </div>

      {err && <div className="error">Erro: {err}</div>}

      {quote && (
        <div>
          <div className="metrics">
            <Metric label={`Preço ${quote.style === 'american' ? 'LSM' : 'MC'}`}
              value={quote.price.toFixed(5)} sub={`± ${quote.stderr.toFixed(5)}`} />
            <Metric label="Europeia (MC)" value={quote.european_mc.toFixed(5)} />
            <Metric label="Referência BS" value={quote.bs.toFixed(5)} />
            <Metric label="Vol implícita" value={`${(quote.iv * 100).toFixed(2)}%`} />
          </div>
          {quote.style === 'american' && (
            <div className={quote.early_exercise > 0 ? 'ok' : 'warn'}>
              Prêmio de exercício antecipado: <b>{(quote.early_exercise >= 0 ? '+' : '')}
              {quote.early_exercise.toFixed(5)}</b> (americana − europeia).
            </div>
          )}
          <p className="muted small">
            F(T) = {quote.F.toFixed(4)} · k = ln(K/F) = {quote.k.toFixed(4)} ·
            vol local em (K,T) = {(quote.local_vol * 100).toFixed(2)}% ·
            método {METHOD_LABELS[quote.method] ?? quote.method}.
          </p>
          <p className="muted small">→ Abra a etapa 7 (Greeks) para as sensibilidades desta opção.</p>
        </div>
      )}
    </div>
  )
}

function Metric({ label, value, sub }) {
  return (
    <div className="metric">
      <span className="metric-label">{label}</span>
      <span className="metric-value">{value}</span>
      {sub && <span className="metric-sub muted">{sub}</span>}
    </div>
  )
}
