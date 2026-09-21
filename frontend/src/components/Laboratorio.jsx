import Matematica from './Matematica.jsx'

export default function Laboratorio({ page }) {
  if (page === 'matematica') return <Matematica />
  return null
}
