import CreditoRetorno from './CreditoRetorno.jsx'

export default function Credito({ route, onNavigate }) {
  if (route.sub === 'retorno') return <CreditoRetorno route={route} onNavigate={onNavigate} />
  return null
}
