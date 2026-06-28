import { useState } from 'react'
import Insumos from './components/Insumos.jsx'
import Interpolacao from './components/Interpolacao.jsx'
import LocalVol from './components/LocalVol.jsx'
import HedgeFunds from './components/HedgeFunds.jsx'
import Home from './components/Home.jsx'

const TABS = [
  { id: 'home', label: '🏠 Home' },
  { id: 'estrategias', label: '🎯 Pesquisa de Estratégias', submenu: true },
  { id: 'hedge', label: '📊 Avaliação' }
]

const ESTRATEGIA_TABS = [
  { id: 'insumos', label: '🧮 Insumos' },
  { id: 'interp', label: '🧩 Interpolação' },
  { id: 'lv', label: '🌋 Local Volatility' }
]

const DEFAULT_MARKET = {
  spot: 5.4,
  rd: 0.105,
  rf: 0.05,
  seed: 42,
  noise_bps: 15
}

const FLOW_BLOCKS = [
  { id: 'dados', label: 'Dados', icon: '📊' },
  { id: 'processamento', label: 'Processamento', icon: '⚙️' },
  { id: 'sinais', label: 'Sinais', icon: '🧠' },
  { id: 'execucao', label: 'Execução', icon: '🚀' },
  { id: 'avaliacao', label: 'Avaliação', icon: '📈' }
]

export default function App() {
  const [market, setMarket] = useState(DEFAULT_MARKET)
  const [tab, setTab] = useState('home')
  const [subTab, setSubTab] = useState('insumos')

  const navigateToBlock = (blockId) => {
    setTab('home')
    setSubTab(blockId)
  }

  return (
    <div className="app">
      <header className="header">
        <button className="logo" onClick={() => setTab('home')}>TradeSwift</button>
        <div className="header-blocks">
          {FLOW_BLOCKS.map((block) => (
            <button
              key={block.id}
              className="header-block"
              onClick={() => navigateToBlock(block.id)}
              title={block.label}
            >
              <span className="block-icon">{block.icon}</span>
              <span className="block-label">{block.label}</span>
            </button>
          ))}
        </div>
        <nav className="tabs">
          {TABS.filter(t => t.id !== 'home').map((t) => (
            <button
              key={t.id}
              className={tab === t.id ? 'tab active' : 'tab'}
              onClick={() => setTab(t.id)}
            >
              {t.label}
            </button>
          ))}
        </nav>
      </header>
      <main className="content">

        {tab === 'estrategias' && (
          <nav className="subtabs">
            {ESTRATEGIA_TABS.map((t) => (
              <button
                key={t.id}
                className={subTab === t.id ? 'subtab active' : 'subtab'}
                onClick={() => setSubTab(t.id)}
              >
                {t.label}
              </button>
            ))}
          </nav>
        )}

        <section className="panel" onClick={() => tab !== 'home' && setSubTab('insumos')}>
          {tab === 'home' && <Home highlightBlock={subTab} />}
          {tab === 'estrategias' && (
            <>
              {subTab === 'insumos' && <Insumos market={market} />}
              {subTab === 'interp' && <Interpolacao market={market} />}
              {subTab === 'lv' && <LocalVol market={market} />}
            </>
          )}
          {tab === 'hedge' && <HedgeFunds />}
        </section>
      </main>
    </div>
  )
}
