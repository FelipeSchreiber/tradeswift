import { useState, useEffect } from 'react'
import Insumos from './components/Insumos.jsx'
import Interpolacao from './components/Interpolacao.jsx'
import LocalVol from './components/LocalVol.jsx'
import HedgeFunds from './components/HedgeFunds.jsx'
import Home from './components/Home.jsx'
import Dados from './components/Dados.jsx'
import Processamento from './components/Processamento.jsx'
import Execucao from './components/Execucao.jsx'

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

// Destino de cada bloco do fluxo ao ser clicado (Home ou header)
const BLOCK_TO_TAB = {
  dados: 'dados',
  processamento: 'processamento',
  sinais: 'estrategias',
  execucao: 'execucao',
  avaliacao: 'hedge'
}

// URL de cada aba — clicar em Sinais leva o endpoint a /sinais, etc.
const TAB_TO_PATH = {
  home: '/',
  dados: '/dados',
  processamento: '/processamento',
  estrategias: '/sinais',
  execucao: '/execucao',
  hedge: '/avaliacao'
}

const PATH_TO_TAB = Object.fromEntries(
  Object.entries(TAB_TO_PATH).map(([t, p]) => [p, t])
)

const tabFromPath = () => PATH_TO_TAB[window.location.pathname] ?? 'home'

export default function App() {
  const [market, setMarket] = useState(DEFAULT_MARKET)
  const [tab, setTab] = useState(tabFromPath)
  const [subTab, setSubTab] = useState('insumos')
  const [dark, setDark] = useState(false)

  useEffect(() => {
    document.body.classList.toggle('dark', dark)
  }, [dark])

  // Sincroniza o tab com os botões voltar/avançar do navegador
  useEffect(() => {
    const onPopState = () => setTab(tabFromPath())
    window.addEventListener('popstate', onPopState)
    return () => window.removeEventListener('popstate', onPopState)
  }, [])

  const goToTab = (nextTab) => {
    setTab(nextTab)
    const path = TAB_TO_PATH[nextTab] ?? '/'
    if (path !== window.location.pathname) {
      window.history.pushState({}, '', path)
    }
  }

  const navigateToBlock = (blockId) => {
    goToTab(BLOCK_TO_TAB[blockId] ?? 'home')
  }

  return (
    <div className="app">
      <header className="header">
        <button className="logo" onClick={() => goToTab('home')}>TradeSwift</button>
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
        <button
          className="theme-toggle"
          onClick={() => setDark((d) => !d)}
          title={dark ? 'Tema claro' : 'Tema escuro'}
        >
          {dark ? '☀️ Claro' : '🌙 Escuro'}
        </button>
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

        <section className="panel">
          {tab === 'home' && <Home highlightBlock={subTab} onNavigate={navigateToBlock} />}
          {tab === 'estrategias' && (
            <>
              {subTab === 'insumos' && <Insumos market={market} />}
              {subTab === 'interp' && <Interpolacao market={market} />}
              {subTab === 'lv' && <LocalVol market={market} />}
            </>
          )}
          {tab === 'dados' && <Dados />}
          {tab === 'processamento' && <Processamento />}
          {tab === 'execucao' && <Execucao />}
          {tab === 'hedge' && <HedgeFunds />}
        </section>
      </main>
    </div>
  )
}
