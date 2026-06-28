import { useState, useEffect } from 'react'
import CalculadoraOpcoes from './components/CalculadoraOpcoes.jsx'
import HedgeFunds from './components/HedgeFunds.jsx'
import Home from './components/Home.jsx'
import Sinais from './components/Sinais.jsx'
import Dados from './components/Dados.jsx'
import Processamento from './components/Processamento.jsx'
import Backtest from './components/Backtest.jsx'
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
  { id: 'backtest', label: 'Backtest', icon: '🔁' },
  { id: 'execucao', label: 'Execução', icon: '🚀' },
  { id: 'avaliacao', label: 'Avaliação', icon: '📈' }
]

// Destino de cada bloco do fluxo ao ser clicado (Home ou header)
const BLOCK_TO_TAB = {
  dados: 'dados',
  processamento: 'processamento',
  sinais: 'estrategias',
  backtest: 'backtest',
  execucao: 'execucao',
  avaliacao: 'hedge'
}

// URL de cada aba — clicar em Sinais leva o endpoint a /sinais, etc.
const TAB_TO_PATH = {
  home: '/',
  dados: '/dados',
  processamento: '/processamento',
  estrategias: '/sinais',
  backtest: '/backtest',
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

// Rotas profundas da Calculadora de Opções:
//   /sinais/calculadora_opcoes/<etapa>            -> conteúdo da etapa
//   /sinais/calculadora_opcoes/<etapa>/sobre      -> documentação da etapa
const CALC_BASE = '/sinais/calculadora_opcoes'
const CALC_TABS = ['sobre', 'insumos', 'vol', 'interp', 'lv', 'sim', 'preco', 'greeks']
const DEFAULT_CALC = { tab: 'sobre', sobre: false }

const calcPath = ({ tab, sobre }) =>
  `${CALC_BASE}/${tab}${sobre ? '/sobre' : ''}`

// Lê a rota atual e devolve { tab, sinaisView, calc }
const routeFromPath = () => {
  const path = window.location.pathname
  // Compatibilidade com o link antigo /sinais/calculadora
  if (path === '/sinais/calculadora') {
    return { tab: 'estrategias', sinaisView: 'calculadora_opcoes', calc: DEFAULT_CALC }
  }
  if (path === CALC_BASE || path.startsWith(CALC_BASE + '/')) {
    const rest = path.slice(CALC_BASE.length).split('/').filter(Boolean)
    const tab = CALC_TABS.includes(rest[0]) ? rest[0] : 'sobre'
    const sobre = rest[1] === 'sobre' && tab !== 'sobre'
    return { tab: 'estrategias', sinaisView: 'calculadora_opcoes', calc: { tab, sobre } }
  }
  if (path in PATH_TO_SINAIS_VIEW) {
    return { tab: 'estrategias', sinaisView: PATH_TO_SINAIS_VIEW[path], calc: DEFAULT_CALC }
  }
  return { tab: PATH_TO_TAB[path] ?? 'home', sinaisView: 'hub', calc: DEFAULT_CALC }
}

export default function App() {
  const [market, setMarket] = useState(DEFAULT_MARKET)
  const initialRoute = routeFromPath()
  const [tab, setTab] = useState(initialRoute.tab)
  const [sinaisView, setSinaisView] = useState(initialRoute.sinaisView)
  const [calc, setCalc] = useState(initialRoute.calc)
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
      setCalc(r.calc)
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
    if (view === 'calculadora_opcoes') {
      setCalc(DEFAULT_CALC)
      pushPath(calcPath(DEFAULT_CALC))
    } else {
      pushPath(SINAIS_VIEWS[view] ?? SINAIS_VIEWS.hub)
    }
  }

  // Navega entre etapas da Calculadora de Opções (e suas páginas "sobre")
  const goToCalc = (nextTab, sobre = false) => {
    const next = { tab: nextTab, sobre }
    setTab('estrategias')
    setSinaisView('calculadora_opcoes')
    setCalc(next)
    pushPath(calcPath(next))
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
            <CalculadoraOpcoes market={market} route={calc} onNavigate={goToCalc} />
          )}
          {tab === 'estrategias' && sinaisView === 'hedge' && <HedgeFunds />}
          {tab === 'dados' && <Dados />}
          {tab === 'processamento' && <Processamento />}
          {tab === 'backtest' && <Backtest />}
          {tab === 'execucao' && <Execucao />}
          {tab === 'hedge' && <HedgeFunds />}
        </section>
      </main>
    </div>
  )
}
