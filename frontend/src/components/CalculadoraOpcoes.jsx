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

// Etapas 1–5: o pipe alimentado por dados (simulado USDBRL ou Binance ao vivo).
const PIPE_TABS = ['insumos', 'vol', 'interp', 'lv', 'sim']

export default function CalculadoraOpcoes({ market, route, onNavigate }) {
  // Estado de precificação compartilhado entre a aba 6 (Precificação) e a 7
  // (Greeks) — as gregas são calculadas para a opção precificada na etapa 6.
  const [pricing, setPricing] = useState(null)

  // Fonte de dados do pipe (etapas 1–5) e método de ajuste, compartilhados
  // entre as etapas para que cada uma consuma a anterior ("conexão do pipe").
  const [source, setSource] = useState('sim') // 'sim' | 'binance'
  const [underlying] = useState('BTCUSDT')
  const [method, setMethod] = useState('svi') // método de interpolação (etapas 3–5)

  const chooseSource = (s) => {
    setSource(s)
    setMethod(s === 'binance' ? 'poly' : 'svi') // Binance: começa no ajuste simples
  }

  const { tab, sobre } = route
  const ds = { source, underlying }

  return (
    <div className="calc-opcoes">
      {/* Botão para a documentação dedicada de cada etapa (exceto a etapa 0,
          que já é a visão geral). */}
      {tab !== 'sobre' && !sobre && (
        <div className="doc-bar">
          <button className="doc-link-btn" onClick={() => onNavigate(tab, true)}>
            📖 Sobre · documentação de “{TAB_LABEL[tab]}”
          </button>
        </div>
      )}

      {/* Seleção da fonte de dados — abaixo do header, p/ o usuário escolher */}
      {PIPE_TABS.includes(tab) && !sobre && (
        <div className="toolbar source-bar">
          <label className="field inline">
            <span>Fonte de dados</span>
            <select value={source} onChange={(e) => chooseSource(e.target.value)}>
              <option value="sim">Simulado USDBRL</option>
              <option value="binance">Binance ao vivo</option>
            </select>
          </label>
          {source === 'binance' && (
            <label className="field inline">
              <span>Underlying</span>
              <select value={underlying} disabled>
                <option value={underlying}>{underlying}</option>
              </select>
            </label>
          )}
        </div>
      )}

      {sobre ? (
        <DocPage tab={tab} onBack={() => onNavigate(tab, false)} />
      ) : (
        <>
          {tab === 'sobre' && <Sobre onGoTo={(id) => onNavigate(id, false)} />}
          {tab === 'insumos' && <Insumos market={market} ds={ds} />}
          {tab === 'vol' && <CalculoVol market={market} ds={ds} />}
          {tab === 'interp' && (
            <Interpolacao market={market} ds={ds} method={method} setMethod={setMethod} />
          )}
          {tab === 'lv' && (
            <LocalVol market={market} ds={ds} method={method} setMethod={setMethod} />
          )}
          {tab === 'sim' && (
            <Simulacao market={market} ds={ds} method={method} setMethod={setMethod} />
          )}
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
