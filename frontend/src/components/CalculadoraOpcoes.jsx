import { useState } from 'react'
import Sobre from './Sobre.jsx'
import Insumos from './Insumos.jsx'
import CalculoVol from './CalculoVol.jsx'
import Interpolacao from './Interpolacao.jsx'
import LocalVol from './LocalVol.jsx'
import Simulacao from './Simulacao.jsx'
import Precificacao from './Precificacao.jsx'
import Greeks from './Greeks.jsx'
import DocPage from './DocPage.jsx'

// As 8 etapas (0–7) do pipe da Calculadora de Opções.
// O `id` é o slug usado na URL: /sinais/calculadora_opcoes/<id>
export const TABS = [
  { id: 'sobre', label: '0 · Sobre' },
  { id: 'insumos', label: '1 · Insumos' },
  { id: 'vol', label: '2 · Cálculo de vol' },
  { id: 'interp', label: '3 · Interpolação' },
  { id: 'lv', label: '4 · Calculadora LV' },
  { id: 'sim', label: '5 · Simulação' },
  { id: 'preco', label: '6 · Precificação' },
  { id: 'greeks', label: '7 · Greeks' },
]

const TAB_LABEL = Object.fromEntries(TABS.map((t) => [t.id, t.label]))

export default function CalculadoraOpcoes({ market, route, onNavigate }) {
  // Estado de precificação compartilhado entre a aba 6 (Precificação) e a 7
  // (Greeks) — as gregas são calculadas para a opção precificada na etapa 6.
  const [pricing, setPricing] = useState(null)

  const { tab, sobre } = route

  return (
    <div className="calc-opcoes">
      <nav className="subtabs wrap">
        {TABS.map((t) => (
          <button
            key={t.id}
            className={tab === t.id ? 'subtab active' : 'subtab'}
            onClick={() => onNavigate(t.id, false)}
          >
            {t.label}
          </button>
        ))}
      </nav>

      {/* Botão para a documentação dedicada de cada etapa (exceto a etapa 0,
          que já é a visão geral). */}
      {tab !== 'sobre' && !sobre && (
        <div className="doc-bar">
          <button className="doc-link-btn" onClick={() => onNavigate(tab, true)}>
            📖 Sobre · documentação de “{TAB_LABEL[tab]}”
          </button>
        </div>
      )}

      {sobre ? (
        <DocPage tab={tab} onBack={() => onNavigate(tab, false)} />
      ) : (
        <>
          {tab === 'sobre' && <Sobre onGoTo={(id) => onNavigate(id, false)} />}
          {tab === 'insumos' && <Insumos market={market} />}
          {tab === 'vol' && <CalculoVol market={market} />}
          {tab === 'interp' && <Interpolacao market={market} />}
          {tab === 'lv' && <LocalVol market={market} />}
          {tab === 'sim' && <Simulacao market={market} />}
          {tab === 'preco' && (
            <Precificacao market={market} pricing={pricing} setPricing={setPricing} />
          )}
          {tab === 'greeks' && (
            <Greeks market={market} pricing={pricing} onGoTo={(id) => onNavigate(id, false)} />
          )}
        </>
      )}
    </div>
  )
}
