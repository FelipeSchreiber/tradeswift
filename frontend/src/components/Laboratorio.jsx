import Matematica from './Matematica.jsx'
import Credito from './Credito.jsx'

export default function Laboratorio({ page, credito, onNavigateCredito }) {
  if (page === 'matematica') return <Matematica />
  if (page === 'credito') return <Credito route={credito} onNavigate={onNavigateCredito} />
  return null
}
