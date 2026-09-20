import Placeholder from './Placeholder.jsx'

export default function Laboratorio({ page }) {
  if (page === 'matematica') {
    return <Placeholder title="Matemática" icon="📐" />
  }
  return <Placeholder title="Laboratório" icon="🔬" />
}
