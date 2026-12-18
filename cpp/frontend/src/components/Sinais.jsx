const SIGNAL_BLOCKS = [
  {
    id: 'calculadora_opcoes',
    title: 'Calculadora de Opções',
    icon: '🧮',
    description: 'Pipe completo: insumos → vol observada → interpolação → Dupire → simulação → preço → greeks',
  },
  {
    id: 'hedge',
    title: 'Hedge Fund Industry Analysis',
    icon: '📊',
    description: 'Análise quantitativa de fundos brasileiros (CDI benchmark)',
  },
  {
    id: 'setores',
    title: 'Setores',
    icon: '🏭',
    description: 'Visões consolidadas por setor da economia — começando pela Indústria de Fundos',
  },
  {
    id: 'valuation_credito',
    title: 'Valuation e Crédito',
    icon: '💳',
    description: 'Balanços CVM das companhias abertas: estrutura de capital, composição e indicadores de crédito',
  },
  {
    id: 'ibov',
    title: 'IBOV',
    icon: '🇧🇷',
    description: 'Composição do Ibovespa ligada aos balanços CVM: concentração, setores e fundamentos do índice',
  },
]

export default function Sinais({ onOpen }) {
  return (
    <div className="home-compact">
      <section className="hero-compact">
        <h1 style={{ fontSize: '1.5rem', margin: '8px 0' }}>🧠 Sinais</h1>
        <p style={{ fontSize: '0.85rem', margin: '4px 0' }}>Central de todos os sinais e inteligências</p>
      </section>

      <section className="stage-grid">
        {SIGNAL_BLOCKS.map((block) => (
          <SignalBlock key={block.id} {...block} onOpen={onOpen} />
        ))}
      </section>
    </div>
  )
}

function SignalBlock({ id, title, icon, description, onOpen }) {
  return (
    <div className="stage-block">
      <div className="stage-header">
        <span className="stage-icon">{icon}</span>
        <h4 className="stage-title">{title}</h4>
      </div>
      <p className="stage-description">{description}</p>
      <button
        type="button"
        className="stage-button"
        onClick={() => onOpen && onOpen(id)}
      >
        Acessar →
      </button>
    </div>
  )
}
