// Aba 0 — visão geral do pipe completo da Calculadora de Opções.
const STEPS = [
  { id: 'insumos', n: 1, icon: '🧮', title: 'Insumos',
    desc: 'Superfície de vol implícita de partida (dados simulados, USDBRL).' },
  { id: 'vol', n: 2, icon: '💱', title: 'Cálculo de vol',
    desc: 'Preços de opções → inversão Black-Scholes/Garman-Kohlhagen → superfície observada.' },
  { id: 'interp', n: 3, icon: '🧩', title: 'Interpolação',
    desc: '5 métodos de smile: Linear, Spline, Polinomial, SVI, SABR.' },
  { id: 'lv', n: 4, icon: '🌋', title: 'Calculadora LV',
    desc: 'Vol local de Dupire derivada da interpolação (fórmula de Gatheral).' },
  { id: 'sim', n: 5, icon: '🎲', title: 'Simulação',
    desc: 'Monte Carlo sob vol local: paths e densidade de S_T no vencimento.' },
  { id: 'preco', n: 6, icon: '🏷️', title: 'Precificação',
    desc: 'Opção europeia (MC) ou americana (Longstaff-Schwartz).' },
  { id: 'greeks', n: 7, icon: '📐', title: 'Greeks',
    desc: 'Δ, Γ, Vega, Θ, ρ da opção precificada na etapa 6.' },
]

export default function Sobre({ onGoTo }) {
  return (
    <div className="sobre">
      <h2>📚 Sobre o pipe da Calculadora de Opções</h2>
      <p className="muted">
        Um fluxo ponta-a-ponta de modelagem de volatilidade para opções de câmbio
        <b> USDBRL</b> (spot <i>S</i> em BRL por USD; <i>r<sub>d</sub></i> = taxa BRL/CDI,
        <i> r<sub>f</sub></i> = taxa USD/SOFR; forward <i>F = S·e<sup>(r<sub>d</sub>−r<sub>f</sub>)T</sup></i>).
        Cada etapa consome o resultado da anterior, dos insumos de mercado até as gregas.
      </p>

      <div className="formula">
        Insumos → Vol observada → Interpolação → Vol local (Dupire) → Simulação → Preço → Greeks
      </div>

      <div className="stage-grid">
        {STEPS.map((s) => (
          <div key={s.id} className="stage-block">
            <div className="stage-header">
              <span className="stage-icon">{s.icon}</span>
              <h4 className="stage-title">{s.n}. {s.title}</h4>
            </div>
            <p className="stage-description">{s.desc}</p>
            <button type="button" className="stage-button" onClick={() => onGoTo(s.id)}>
              Abrir etapa →
            </button>
          </div>
        ))}
      </div>

      <h3>Convenções e referências</h3>
      <ul className="muted">
        <li>Coordenada de moneyness: <b>k = ln(K/F)</b>; variância total <b>w = σ²T</b>.</li>
        <li>Vol local de <b>Dupire</b> via parametrização de <b>Gatheral</b> (eq. 1.10).</li>
        <li>Smile paramétrico: <b>SVI</b> (Gatheral) e <b>SABR</b> (Hagan et al., 2002).</li>
        <li>Opção americana por <b>Longstaff-Schwartz</b> (regressão de Monte Carlo, 2001).</li>
        <li>Todos os dados são <b>simulados e determinísticos</b> pela seed de mercado.</li>
      </ul>
    </div>
  )
}
