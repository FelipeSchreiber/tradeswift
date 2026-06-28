import { useState, useEffect } from 'react'
import CalculadoraOpcoes from './components/CalculadoraOpcoes.jsx'
import HedgeFunds from './components/HedgeFunds.jsx'
import Home from './components/Home.jsx'
import Sinais from './components/Sinais.jsx'
import Dados from './components/Dados.jsx'
import Processamento from './components/Processamento.jsx'
import Execucao from './components/Execucao.jsx'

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

// Sub-páginas dentro de Sinais — a URL ganha o sufixo após /sinais
const SINAIS_VIEWS = {
  hub: '/sinais',
  calculadora_opcoes: '/sinais/calculadora_opcoes',
  hedge: '/sinais/hedge'
}

const PATH_TO_SINAIS_VIEW = Object.fromEntries(
  Object.entries(SINAIS_VIEWS).map(([v, p]) => [p, v])
)
// Compatibilidade com o link antigo /sinais/calculadora
PATH_TO_SINAIS_VIEW['/sinais/calculadora'] = 'calculadora_opcoes'

// Lê a rota atual e devolve { tab, sinaisView }
const routeFromPath = () => {
  const path = window.location.pathname
  if (path in PATH_TO_SINAIS_VIEW) {
    return { tab: 'estrategias', sinaisView: PATH_TO_SINAIS_VIEW[path] }
  }
  return { tab: PATH_TO_TAB[path] ?? 'home', sinaisView: 'hub' }
}

export default function App() {
  const [market, setMarket] = useState(DEFAULT_MARKET)
  const initialRoute = routeFromPath()
  const [tab, setTab] = useState(initialRoute.tab)
  const [sinaisView, setSinaisView] = useState(initialRoute.sinaisView)
  const [dark, setDark] = useState(false)

  useEffect(() => {
    document.body.classList.toggle('dark', dark)
  }, [dark])

  // Sincroniza a rota com os botões voltar/avançar do navegador
  useEffect(() => {
    const onPopState = () => {
      const r = routeFromPath()
      setTab(r.tab)
      setSinaisView(r.sinaisView)
    }
    window.addEventListener('popstate', onPopState)
    return () => window.removeEventListener('popstate', onPopState)
  }, [])

  const pushPath = (path) => {
    if (path !== window.location.pathname) {
      window.history.pushState({}, '', path)
    }
  }

  const goToTab = (nextTab) => {
    setTab(nextTab)
    setSinaisView('hub')
    pushPath(TAB_TO_PATH[nextTab] ?? '/')
  }

  // Abre uma sub-página de Sinais, anexando-a depois de /sinais
  const goToSinaisView = (view) => {
    setTab('estrategias')
    setSinaisView(view)
    pushPath(SINAIS_VIEWS[view] ?? SINAIS_VIEWS.hub)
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

        {tab === 'estrategias' && sinaisView !== 'hub' && (
          <button className="back-link" onClick={() => goToSinaisView('hub')}>
            ← Sinais
          </button>
        )}

        <section className="panel">
          {tab === 'home' && <Home onNavigate={navigateToBlock} />}
          {tab === 'estrategias' && sinaisView === 'hub' && <Sinais onOpen={goToSinaisView} />}
          {tab === 'estrategias' && sinaisView === 'calculadora_opcoes' && (
            <CalculadoraOpcoes market={market} />
          )}
          {tab === 'estrategias' && sinaisView === 'hedge' && <HedgeFunds />}
          {tab === 'dados' && <Dados />}
          {tab === 'processamento' && <Processamento />}
          {tab === 'execucao' && <Execucao />}
          {tab === 'hedge' && <HedgeFunds />}
        </section>
      </main>
    </div>
  )
}
