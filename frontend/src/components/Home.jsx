// Ícones de linha (24×24, stroke = currentColor)
const ICONS = {
  dados: <><ellipse cx="12" cy="5" rx="8" ry="3" /><path d="M4 5v6c0 1.7 3.6 3 8 3s8-1.3 8-3V5" /><path d="M4 11v6c0 1.7 3.6 3 8 3s8-1.3 8-3v-6" /></>,
  processamento: <><path d="M4 6h10M18 6h2M4 12h4M12 12h8M4 18h12M20 18h0" /><circle cx="16" cy="6" r="2" /><circle cx="10" cy="12" r="2" /><circle cx="18" cy="18" r="2" /></>,
  sinais: <><path d="M3 12h4l3-8 4 16 3-8h4" /></>,
  backtest: <><path d="M3 12a9 9 0 1 0 3-6.7" /><path d="M3 4v5h5" /><path d="M12 8v4l3 2" /></>,
  execucao: <><path d="M5 12h14" /><path d="M13 6l6 6-6 6" /></>,
  avaliacao: <><path d="M4 20V10M10 20V4M16 20v-7M22 20H2" /></>,
  matematica: <><path d="M18 4H6l6 8-6 8h12" /></>,
  financeira: <><path d="M19 5L5 19" /><circle cx="7" cy="7" r="2.5" /><circle cx="17" cy="17" r="2.5" /></>,
  sharpe: <><path d="M2 20h20" /><path d="M3 19c3 0 4-13 9-13s6 13 9 13" /><path d="M12 6v13" /></>,
  credito: <><rect x="2" y="5" width="20" height="14" rx="2" /><path d="M2 10h20M6 15h4" /></>,
  laboratorio: <><path d="M9 3h6M10 3v6L4.5 18.5A1.7 1.7 0 0 0 6 21h12a1.7 1.7 0 0 0 1.5-2.5L14 9V3" /><path d="M7 15h10" /></>,
}

const STAGES = [
  { id: 'dados', title: 'Get Data', description: 'Fundos, séries históricas e ativos' },
  { id: 'processamento', title: 'Data Process', description: 'Limpeza, normalização e estatísticas' },
  { id: 'sinais', title: 'Geração de Inteligências', description: 'Precificação, análise CVM e sinais' },
  { id: 'backtest', title: 'Backtest', description: 'Validação histórica de estratégias' },
  { id: 'execucao', title: 'Execução', description: 'Implementação de trades' },
  { id: 'avaliacao', title: 'Avaliação', description: 'Performance, risco e retorno' },
]

export default function Home({ highlightBlock, onNavigate }) {
  const go = (id) => onNavigate && onNavigate(id)

  return (
    <div className="home home-pro">
      <section>
        <div className="home-section-head">
          <h2>Fluxo de trabalho</h2>
          <span>{STAGES.length} etapas</span>
        </div>
        <ol className="home-grid">
          {STAGES.map((s, i) => (
            <li key={s.id}>
              <button
                type="button"
                className={`home-card${highlightBlock === s.id ? ' highlighted' : ''}`}
                onClick={() => go(s.id)}
              >
                <div className="home-card-top">
                  <span className="home-card-icon"><Icon id={s.id} /></span>
                  <span className="home-card-step">{String(i + 1).padStart(2, '0')}</span>
                </div>
                <h3>{s.title}</h3>
                <p>{s.description}</p>
              </button>
            </li>
          ))}
        </ol>
      </section>

      <section>
        <div className="home-section-head">
          <h2>Laboratório</h2>
          <span>Experimental</span>
        </div>
        <button type="button" className="home-card home-card-wide" onClick={() => go('laboratorio')}>
          <span className="home-card-icon"><Icon id="laboratorio" /></span>
          <div>
            <h3>Laboratório</h3>
            <p>Ferramentas experimentais: matemática financeira e modelos de crédito</p>
          </div>
        </button>
      </section>
    </div>
  )
}

export function Icon({ id }) {
  return (
    <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor"
      strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
      {ICONS[id]}
    </svg>
  )
}
