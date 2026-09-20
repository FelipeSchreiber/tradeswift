const STAGES = [
  {
    step: 1,
    id: 'dados',
    title: 'Get Data',
    icon: '📊',
    description: 'Fundos, séries históricas e ativos',
  },
  {
    step: 2,
    id: 'processamento',
    title: 'Data Process',
    icon: '⚙️',
    description: 'Limpeza, normalização, estatísticos',
  },
  {
    step: 3,
    id: 'sinais',
    title: 'Geração de Inteligências',
    icon: '🧠',
    description: 'Precificação, análise CVM, sinais',
  },
  {
    step: 4,
    id: 'backtest',
    title: 'Backtest',
    icon: '🔁',
    description: 'Validação histórica de estratégias',
  },
  {
    step: 5,
    id: 'execucao',
    title: 'Execução',
    icon: '🚀',
    description: 'Implementação de trades',
  },
  {
    step: 6,
    id: 'avaliacao',
    title: 'Avaliação',
    icon: '📈',
    description: 'Performance, risco, retorno',
  },
]

export default function Home({ highlightBlock, onNavigate }) {
  return (
    <div className="home-compact">
      <section className="hero-compact">
        <h1 style={{ fontSize: '1.5rem', margin: '8px 0' }}>TradeSwift Intelligence</h1>
        <p style={{ fontSize: '0.85rem', margin: '4px 0' }}>Fluxo: Get Data → Data Process → Estratégia → Backtest → Execução → Avaliação</p>
      </section>

      <section className="stage-grid">
        {STAGES.map((stage) => (
          <StageBlock
            key={stage.id}
            {...stage}
            isHighlighted={highlightBlock === stage.id}
            onNavigate={onNavigate}
          />
        ))}
      </section>

      <section style={{ marginTop: '32px' }}>
        <h3 style={{ fontSize: '1rem', fontWeight: 600, marginBottom: '12px', color: 'var(--text-muted, #666)' }}>
          Laboratório
        </h3>
        <div className="stage-grid" style={{ gridTemplateColumns: 'minmax(240px, 320px)' }}>
          <StageBlock
            id="laboratorio"
            icon="🔬"
            title="Laboratório"
            description="Ferramentas experimentais e análises matemáticas"
            isHighlighted={false}
            onNavigate={onNavigate}
          />
        </div>
      </section>
    </div>
  )
}

function StageBlock({ step, id, title, icon, description, isHighlighted, onNavigate }) {
  return (
    <div className={`stage-block ${isHighlighted ? 'highlighted' : ''}`}>
      <div className="stage-header">
        <span className="stage-step">{step}</span>
        <span className="stage-icon">{icon}</span>
        <h4 className="stage-title">{title}</h4>
      </div>
      <p className="stage-description">{description}</p>
      <button
        type="button"
        className="stage-button"
        onClick={() => onNavigate && onNavigate(id)}
      >
        Acessar →
      </button>
    </div>
  )
}
