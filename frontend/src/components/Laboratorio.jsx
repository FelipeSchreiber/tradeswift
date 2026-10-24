import Matematica from './Matematica.jsx'
import Credito from './Credito.jsx'
import CardHub from './CardHub.jsx'

const LAB_BLOCKS = [
  { id: 'matematica', title: 'Matemática', description: 'Matemática financeira e simulações de Sharpe Ratio' },
  { id: 'credito', title: 'Crédito', description: 'Modelos de retorno de crédito: percentual e financeiro' },
]

export default function Laboratorio({ page, onOpen, credito, onNavigateCredito, mat, onNavigateMat }) {
  if (page === 'matematica') return <Matematica route={mat} onNavigate={onNavigateMat} />
  if (page === 'credito') return <Credito route={credito} onNavigate={onNavigateCredito} />
  return <CardHub title="Laboratório" blocks={LAB_BLOCKS} onOpen={onOpen} />
}
