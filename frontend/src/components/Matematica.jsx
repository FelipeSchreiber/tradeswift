import MatematicaFinanceira from './MatematicaFinanceira.jsx'
import SharpeSim from './SharpeSim.jsx'
import CardHub from './CardHub.jsx'

const MAT_BLOCKS = [
  { id: 'financeira', title: 'Matemática Financeira', description: 'Retornos simples, logarítmicos e de carteira' },
  { id: 'sharpe', title: 'Simulação Sharpe Ratios', description: 'Monte Carlo: Sharpe de carteira e incerteza por horizonte' },
]

export default function Matematica({ route, onNavigate }) {
  if (route.sub === 'financeira') return <MatematicaFinanceira />
  if (route.sub === 'sharpe') return <SharpeSim aba={route.aba} onNavigate={onNavigate} />
  return <CardHub title="Matemática" blocks={MAT_BLOCKS} onOpen={(sub) => onNavigate({ sub })} />
}
