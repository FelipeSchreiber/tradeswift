import { useState, useEffect } from 'react'
import CalculadoraOpcoes, { TABS as CALC_TABS_LIST } from './components/CalculadoraOpcoes.jsx'
import HedgeFunds from './components/HedgeFunds.jsx'
import Home from './components/Home.jsx'
import Sinais from './components/Sinais.jsx'
import Dados from './components/Dados.jsx'
import Processamento from './components/Processamento.jsx'
import Backtest from './components/Backtest.jsx'
import Execucao from './components/Execucao.jsx'
import Avaliacao from './components/Avaliacao.jsx'

const DEFAULT_MARKET = {
  spot: 5.4,
  rd: 0.105,
  rf: 0.05,
  seed: 42,
  noise_bps: 15
}

const FLOW_BLOCKS = [
  { id: 'dados', label: 'Get Data', icon: '📊' },
  { id: 'processamento', label: 'View & Process', icon: '⚙️' },
  { id: 'sinais', label: 'Sinais', icon: '🧠' },
  { id: 'backtest', label: 'Backtest', icon: '🔁' },
  { id: 'execucao', label: 'Execução', icon: '🚀' },
  { id: 'avaliacao', label: 'Avaliação', icon: '📈' }
]

// Tipos de avaliação exibidos na barra abaixo do header (somente em /avaliacao)
const AVALIACAO_TYPES = [
  { id: 'one', label: '1 Estratégia' },
  { id: 'two', label: '2 Estratégias' },
  { id: 'period', label: 'Período' },
  { id: 'optim', label: '🧮 Otimização' },
  { id: 'sobre', label: 'Sobre' }
]

// Slug de cada tipo de avaliação na URL: /avaliacao/<slug>
const EVAL_TYPE_TO_SLUG = {
  one: '1_estrategia',
  two: '2_estrategias',
  period: 'periodo',
  optim: 'otimizacao',
  sobre: 'sobre'
}
const SLUG_TO_EVAL_TYPE = Object.fromEntries(
  Object.entries(EVAL_TYPE_TO_SLUG).map(([t, s]) => [s, t])
)

// Sub-views de View & Process exibidas na barra abaixo do header
const PROCESSAMENTO_VIEWS = [
  { id: 'price', label: 'Price' },
  { id: 'other', label: 'Other data' },
  { id: 'pipe', label: 'Pipe' }
]
const PROC_VIEW_TO_SLUG = { price: 'price', other: 'other_data', pipe: 'pipe' }
const SLUG_TO_PROC_VIEW = Object.fromEntries(
  Object.entries(PROC_VIEW_TO_SLUG).map(([t, s]) => [s, t])
)

// Tipos de dados exibidos na barra abaixo do header (somente em /dados)
const DADOS_TYPES = [
  { id: 'history', label: 'Market Data History' },
  { id: 'stream', label: 'Market Data Stream' }
]
const DADOS_TYPE_TO_SLUG = { history: 'market_data_history', stream: 'market_data_stream' }
const SLUG_TO_DADOS_TYPE = Object.fromEntries(
  Object.entries(DADOS_TYPE_TO_SLUG).map(([t, s]) => [s, t])
)

// Sub-views de Market Data Stream: /dados/market_data_stream/<view>
const DADOS_STREAM_VIEWS = [
  { id: 'price', label: 'Price data' },
  { id: 'options', label: 'Options data' },
  { id: 'status', label: 'Status Page' }
]
const STREAM_VIEW_IDS = DADOS_STREAM_VIEWS.map((v) => v.id)

// Destino de cada bloco do fluxo ao ser clicado (Home ou header)
const BLOCK_TO_TAB = {
  dados: 'dados',
  processamento: 'processamento',
  sinais: 'estrategias',
  backtest: 'backtest',
  execucao: 'execucao',
  avaliacao: 'avaliacao'
}

// URL de cada aba — clicar em Sinais leva o endpoint a /sinais, etc.
const TAB_TO_PATH = {
  home: '/',
  dados: '/dados',
  processamento: '/view_and_process',
  estrategias: '/sinais',
  backtest: '/backtest',
  execucao: '/execucao',
  avaliacao: '/avaliacao'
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

// Lê a rota atual e devolve { tab, sinaisView, calc, evalType }
const routeFromPath = () => {
  const path = window.location.pathname
  const base = { sinaisView: 'hub', calc: DEFAULT_CALC, evalType: 'one', dadosType: 'history', dadosView: 'price', procView: 'price' }
  // Compatibilidade com o link antigo /sinais/calculadora
  if (path === '/sinais/calculadora') {
    return { ...base, tab: 'estrategias', sinaisView: 'calculadora_opcoes' }
  }
  if (path === CALC_BASE || path.startsWith(CALC_BASE + '/')) {
    const rest = path.slice(CALC_BASE.length).split('/').filter(Boolean)
    const tab = CALC_TABS.includes(rest[0]) ? rest[0] : 'sobre'
    const sobre = rest[1] === 'sobre' && tab !== 'sobre'
    return { ...base, tab: 'estrategias', sinaisView: 'calculadora_opcoes', calc: { tab, sobre } }
  }
  // Tipos de avaliação: /avaliacao/<slug>
  if (path === '/avaliacao' || path.startsWith('/avaliacao/')) {
    const rest = path.slice('/avaliacao'.length).split('/').filter(Boolean)
    return { ...base, tab: 'avaliacao', evalType: SLUG_TO_EVAL_TYPE[rest[0]] ?? 'one' }
  }
  // Sub-views de View & Process: /view_and_process/<slug>
  if (path === '/view_and_process' || path.startsWith('/view_and_process/')) {
    const rest = path.slice('/view_and_process'.length).split('/').filter(Boolean)
    return { ...base, tab: 'processamento', procView: SLUG_TO_PROC_VIEW[rest[0]] ?? 'price' }
  }
  // Tipos de dados: /dados/<slug>[/<view>]
  if (path === '/dados' || path.startsWith('/dados/')) {
    const rest = path.slice('/dados'.length).split('/').filter(Boolean)
    const dadosType = SLUG_TO_DADOS_TYPE[rest[0]] ?? 'history'
    const dadosView = STREAM_VIEW_IDS.includes(rest[1]) ? rest[1] : 'price'
    return { ...base, tab: 'dados', dadosType, dadosView }
  }
  if (path in PATH_TO_SINAIS_VIEW) {
    return { ...base, tab: 'estrategias', sinaisView: PATH_TO_SINAIS_VIEW[path] }
  }
  return { ...base, tab: PATH_TO_TAB[path] ?? 'home' }
}

export default function App() {
  const [market, setMarket] = useState(DEFAULT_MARKET)
  const initialRoute = routeFromPath()
  const [tab, setTab] = useState(initialRoute.tab)
  const [sinaisView, setSinaisView] = useState(initialRoute.sinaisView)
  const [calc, setCalc] = useState(initialRoute.calc)
  const [evalType, setEvalType] = useState(initialRoute.evalType)
  const [dadosType, setDadosType] = useState(initialRoute.dadosType)
  const [dadosView, setDadosView] = useState(initialRoute.dadosView)
  const [procView, setProcView] = useState(initialRoute.procView)
  const [dark, setDark] = useState(true)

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
      setEvalType(r.evalType)
      setDadosType(r.dadosType)
      setDadosView(r.dadosView)
      setProcView(r.procView)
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

  // Seleciona o tipo de avaliação e reflete no endpoint (/avaliacao/<slug>)
  const goToEvalType = (type) => {
    setTab('avaliacao')
    setEvalType(type)
    pushPath(`/avaliacao/${EVAL_TYPE_TO_SLUG[type]}`)
  }

  // Seleciona o tipo de dados e reflete no endpoint (/dados/<slug>[/<view>])
  const goToDadosType = (type) => {
    setTab('dados')
    setDadosType(type)
    if (type === 'stream') {
      setDadosView('price')
      pushPath('/dados/market_data_stream/price')
    } else {
      pushPath(`/dados/${DADOS_TYPE_TO_SLUG[type]}`)
    }
  }

  // Seleciona a sub-view de View & Process (/view_and_process/<slug>)
  const goToProcView = (view) => {
    setTab('processamento')
    setProcView(view)
    pushPath(`/view_and_process/${PROC_VIEW_TO_SLUG[view]}`)
  }

  // Seleciona a sub-view do stream (/dados/market_data_stream/<view>)
  const goToDadosView = (view) => {
    setTab('dados')
    setDadosType('stream')
    setDadosView(view)
    pushPath(`/dados/market_data_stream/${view}`)
  }

  return (
    <div className="app">
      <header className="header">
        <button className="logo" onClick={() => goToTab('home')}>TradeSwift</button>
        <div className="header-blocks">
          {FLOW_BLOCKS.map((block) => (
            <button
              key={block.id}
              className={BLOCK_TO_TAB[block.id] === tab ? 'header-block active' : 'header-block'}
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

      {/* Barra de tipos de avaliação — abaixo do header, mesmo estilo */}
      {tab === 'avaliacao' && (
        <nav className="subheader">
          {AVALIACAO_TYPES.map((t) => (
            <button
              key={t.id}
              className={evalType === t.id ? 'header-block active' : 'header-block'}
              onClick={() => goToEvalType(t.id)}
            >
              {t.label}
            </button>
          ))}
        </nav>
      )}

      {/* Barra de sub-views de View & Process — Price | Other data | Pipe */}
      {tab === 'processamento' && (
        <nav className="subheader">
          {PROCESSAMENTO_VIEWS.map((v) => (
            <button
              key={v.id}
              className={procView === v.id ? 'header-block active' : 'header-block'}
              onClick={() => goToProcView(v.id)}
            >
              {v.label}
            </button>
          ))}
        </nav>
      )}

      {/* Barra de seleção de Sinais — Calculadora Derivativos | Hedge Fund */}
      {tab === 'estrategias' && (
        <nav className="subheader">
          <button
            className={sinaisView === 'calculadora_opcoes' ? 'header-block active' : 'header-block'}
            onClick={() => goToSinaisView('calculadora_opcoes')}
          >
            🧮 Calculadora Derivativos
          </button>
          <button
            className={sinaisView === 'hedge' ? 'header-block active' : 'header-block'}
            onClick={() => goToSinaisView('hedge')}
          >
            📊 Hedge Fund Industry
          </button>
        </nav>
      )}

      {/* 2ª barra — etapas 0–7 da Calculadora de Opções */}
      {tab === 'estrategias' && sinaisView === 'calculadora_opcoes' && (
        <nav className="subheader subheader-2">
          {CALC_TABS_LIST.map((t) => (
            <button
              key={t.id}
              className={calc.tab === t.id ? 'header-block active' : 'header-block'}
              onClick={() => goToCalc(t.id)}
            >
              {t.label}
            </button>
          ))}
        </nav>
      )}

      {/* Barra de tipos de dados — abaixo do header, mesmo estilo */}
      {tab === 'dados' && (
        <nav className="subheader">
          {DADOS_TYPES.map((t) => (
            <button
              key={t.id}
              className={dadosType === t.id ? 'header-block active' : 'header-block'}
              onClick={() => goToDadosType(t.id)}
            >
              {t.label}
            </button>
          ))}
        </nav>
      )}

      {/* 3ª barra — sub-views do Market Data Stream */}
      {tab === 'dados' && dadosType === 'stream' && (
        <nav className="subheader subheader-2">
          {DADOS_STREAM_VIEWS.map((v) => (
            <button
              key={v.id}
              className={dadosView === v.id ? 'header-block active' : 'header-block'}
              onClick={() => goToDadosView(v.id)}
            >
              {v.label}
            </button>
          ))}
        </nav>
      )}

      <main className={tab === 'avaliacao' ? 'content full' : 'content'}>
        {tab === 'avaliacao' ? (
          <Avaliacao evalType={evalType} />
        ) : (
          <section className="panel">
            {tab === 'home' && <Home onNavigate={navigateToBlock} />}
            {tab === 'estrategias' && sinaisView === 'hub' && <Sinais onOpen={goToSinaisView} />}
            {tab === 'estrategias' && sinaisView === 'calculadora_opcoes' && (
              <CalculadoraOpcoes market={market} route={calc} onNavigate={goToCalc} />
            )}
            {tab === 'estrategias' && sinaisView === 'hedge' && <HedgeFunds />}
            {tab === 'dados' && <Dados dadosType={dadosType} dadosView={dadosView} />}
            {tab === 'processamento' && <Processamento view={procView} />}
            {tab === 'backtest' && <Backtest />}
            {tab === 'execucao' && <Execucao />}
          </section>
        )}
      </main>
    </div>
  )
}
