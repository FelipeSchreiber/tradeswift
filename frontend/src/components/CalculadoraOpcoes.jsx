import { useState } from 'react'
import Sobre from './Sobre.jsx'
import Insumos from './Insumos.jsx'
import CalculoVol from './CalculoVol.jsx'
import Interpolacao from './Interpolacao.jsx'
import LocalVol from './LocalVol.jsx'
import Simulacao from './Simulacao.jsx'
import Precificacao from './Precificacao.jsx'
import Greeks from './Greeks.jsx'

// As 8 etapas (0–7) do pipe da Calculadora de Opções.
const TABS = [
  { id: 'sobre', label: '0 · Sobre' },
  { id: 'insumos', label: '1 · Insumos' },
  { id: 'vol', label: '2 · Cálculo de vol' },
  { id: 'interp', label: '3 · Interpolação' },
  { id: 'lv', label: '4 · Calculadora LV' },
  { id: 'sim', label: '5 · Simulação' },
  { id: 'preco', label: '6 · Precificação' },
  { id: 'greeks', label: '7 · Greeks' },
]

export default function CalculadoraOpcoes({ market }) {
  const [tab, setTab] = useState('sobre')
  // Estado de precificação compartilhado entre a aba 6 (Precificação) e a 7
  // (Greeks) — as gregas são calculadas para a opção precificada na etapa 6.
  const [pricing, setPricing] = useState(null)

  return (
    <div className="calc-opcoes">
      <nav className="subtabs wrap">
        {TABS.map((t) => (
          <button
            key={t.id}
            className={tab === t.id ? 'subtab active' : 'subtab'}
            onClick={() => setTab(t.id)}
          >
            {t.label}
          </button>
        ))}
      </nav>

      {tab === 'sobre' && <Sobre onGoTo={setTab} />}
      {tab === 'insumos' && <Insumos market={market} />}
      {tab === 'vol' && <CalculoVol market={market} />}
      {tab === 'interp' && <Interpolacao market={market} />}
      {tab === 'lv' && <LocalVol market={market} />}
      {tab === 'sim' && <Simulacao market={market} />}
      {tab === 'preco' && (
        <Precificacao market={market} pricing={pricing} setPricing={setPricing} />
      )}
      {tab === 'greeks' && (
        <Greeks market={market} pricing={pricing} onGoTo={setTab} />
      )}
    </div>
  )
}
