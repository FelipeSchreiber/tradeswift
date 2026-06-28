export default function Home({ highlightBlock }) {
  return (
    <div className="home-compact">
      <section className="hero-compact">
        <h1 style={{ fontSize: '1.5rem', margin: '8px 0' }}>TradeSwift Intelligence</h1>
        <p style={{ fontSize: '0.85rem', margin: '4px 0' }}>Fluxo: Dados → Processamento → Estratégia → Execução → Avaliação</p>
      </section>

      <section className="workflow-compact">
        <FlowBlock
          step={1}
          id="dados"
          title="Coleta de Dados"
          icon="📊"
          description="Fundos, séries históricas e ativos"
          isHighlighted={highlightBlock === 'dados'}
        />

        <FlowBlock
          step={2}
          id="processamento"
          title="Processamento de Dados"
          icon="⚙️"
          description="Limpeza, normalização, estatísticos"
          isHighlighted={highlightBlock === 'processamento'}
        />

        <FlowBlock
          step={3}
          id="sinais"
          title="Geração de Inteligências"
          icon="🧠"
          description="Precificação, análise CVM, sinais"
          isHighlighted={highlightBlock === 'sinais'}
        />

        <FlowBlock
          step={4}
          id="execucao"
          title="Execução"
          icon="🚀"
          description="Implementação de trades"
          isHighlighted={highlightBlock === 'execucao'}
        />

        <FlowBlock
          step={5}
          id="avaliacao"
          title="Avaliação"
          icon="📈"
          description="Performance, risco, retorno"
          isHighlighted={highlightBlock === 'avaliacao'}
        />
      </section>
    </div>
  )
}

function FlowBlock({ step, id, title, icon, description, isHighlighted }) {
  return (
    <div className={`flow-block-compact ${isHighlighted ? 'highlighted' : ''}`} style={{ padding: '8px' }}>
      <div style={{ display: 'flex', alignItems: 'center', gap: '6px', marginBottom: '4px' }}>
        <span style={{ fontSize: '0.75rem', fontWeight: 'bold', minWidth: '20px' }}>{step}</span>
        <h4 style={{ margin: 0, fontSize: '0.9rem' }}>{icon} {title}</h4>
      </div>
      <p style={{ margin: 0, fontSize: '0.75rem', color: '#666' }}>{description}</p>
    </div>
  )
}
