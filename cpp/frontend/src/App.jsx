import { useState, useEffect } from 'react'
import CalculadoraOpcoes, {
  TABS as CALC_TABS_LIST,
  PIPE_TABS as CALC_PIPE_TABS,
  viewsOf,
  sourceById,
  assetsOf,
} from './components/CalculadoraOpcoes.jsx'
import HedgeFunds from './components/HedgeFunds.jsx'
import Setores from './components/Setores.jsx'
import ValuationCredito from './components/ValuationCredito.jsx'
import Home from './components/Home.jsx'
import Sinais from './components/Sinais.jsx'
import Ibov from './components/Ibov.jsx'
import Dados from './components/Dados.jsx'
import Processamento from './components/Processamento.jsx'
import Backtest from './components/Backtest.jsx'
import Execucao from './components/Execucao.jsx'
import Avaliacao from './components/Avaliacao.jsx'
import Laboratorio from './components/Laboratorio.jsx'
import { SHARPE_ABAS } from './components/SharpeSim.jsx'
import {
  MODEL_SLUGS as CREDITO_MODEL_SLUGS,
  UNIDADES as CREDITO_UNIDADES,
} from './components/CreditoRetorno.jsx'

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
  { id: 'avaliacao', label: 'Avaliação', icon: '📈' },
  { id: 'laboratorio', label: 'Laboratório', icon: '🔬' }
]

// Tipos de avaliação exibidos na barra abaixo do header (somente em /avaliacao)
const AVALIACAO_TYPES = [
  { id: 'one', label: '1 Estratégia' },
  { id: 'two', label: '2 Estratégias' },
  { id: 'period', label: 'Período' },
  { id: 'optim', label: '🧮 Otimização' },
  { id: 'sobre', label: 'Sobre' }
]

// Sub-páginas do Laboratório
const LAB_PAGES = [
  { id: 'matematica', label: 'Matemática' },
  { id: 'credito', label: 'Crédito' }
]
const LAB_PAGE_TO_SLUG = { matematica: 'matematica', credito: 'credito' }
const SLUG_TO_LAB_PAGE = Object.fromEntries(
  Object.entries(LAB_PAGE_TO_SLUG).map(([p, s]) => [s, p])
)

// Sub-páginas de Laboratório › Crédito: /laboratorio/credito/<sub>/<unidade>/<modelo>
const LAB_CREDITO_PAGES = [
  { id: 'retorno', label: 'Retorno' }
]
const LAB_CREDITO_IDS = LAB_CREDITO_PAGES.map((p) => p.id)
const UNIDADE_IDS = CREDITO_UNIDADES.map((u) => u.id)

// Preenche/valida uma rota parcial do Crédito ({sub?, unidade?, modelo?})
const normalizeCredito = (c = {}) => ({
  sub: LAB_CREDITO_IDS.includes(c.sub) ? c.sub : 'retorno',
  unidade: UNIDADE_IDS.includes(c.unidade) ? c.unidade : 'percentual',
  modelo: CREDITO_MODEL_SLUGS.includes(c.modelo) ? c.modelo : CREDITO_MODEL_SLUGS[0],
})
const DEFAULT_CREDITO = normalizeCredito()

// Sub-páginas de Laboratório › Matemática: /laboratorio/matematica[/<sub>[/<aba>]]
const LAB_MAT_PAGES = [
  { id: 'financeira', label: 'Matemática Financeira' },
  { id: 'sharpe', label: 'Simulação Sharpe Ratios' }
]
const LAB_MAT_IDS = LAB_MAT_PAGES.map((p) => p.id)
const SHARPE_ABA_IDS = SHARPE_ABAS.map((a) => a.id)

const normalizeMat = (m = {}) => ({
  sub: LAB_MAT_IDS.includes(m.sub) ? m.sub : 'hub',
  aba: SHARPE_ABA_IDS.includes(m.aba) ? m.aba : SHARPE_ABA_IDS[0],
})
const DEFAULT_MAT = normalizeMat()

const matPath = (m) =>
  m.sub === 'hub'
    ? `/laboratorio/${LAB_PAGE_TO_SLUG.matematica}`
    : m.sub === 'sharpe'
      ? `/laboratorio/${LAB_PAGE_TO_SLUG.matematica}/sharpe/${m.aba}`
      : `/laboratorio/${LAB_PAGE_TO_SLUG.matematica}/${m.sub}`

const labPath = (page, c = DEFAULT_CREDITO, m = DEFAULT_MAT) =>
  page === 'credito'
    ? `/laboratorio/${LAB_PAGE_TO_SLUG.credito}/${c.sub}/${c.unidade}/${c.modelo}`
    : page === 'matematica'
      ? matPath(m)
      : page in LAB_PAGE_TO_SLUG
        ? `/laboratorio/${LAB_PAGE_TO_SLUG[page]}`
        : '/laboratorio'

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
  { id: 'stream', label: 'Market Data Stream' },
  { id: 'other', label: 'Other Data' }
]
const DADOS_TYPE_TO_SLUG = {
  history: 'market_data_history',
  stream: 'market_data_stream',
  other: 'other_data'
}
const SLUG_TO_DADOS_TYPE = Object.fromEntries(
  Object.entries(DADOS_TYPE_TO_SLUG).map(([t, s]) => [s, t])
)

// Sub-views de Market Data Stream: /dados/market_data_stream/<view>
const DADOS_STREAM_VIEWS = [
  { id: 'price', label: 'Price data' },
  { id: 'options', label: 'Options data' },
  { id: 'status', label: 'Status Page' }
]

// Sub-views de Other Data: /dados/other_data/<view>
const DADOS_OTHER_VIEWS = [
  { id: 'cvm_balance_sheet', label: 'CVM Balance sheet data' }
]

// Tipos de dados que têm 3ª barra de sub-views (/dados/<slug>/<view>)
const DADOS_VIEWS = { stream: DADOS_STREAM_VIEWS, other: DADOS_OTHER_VIEWS }
const normalizeDadosView = (type, view) => {
  const views = DADOS_VIEWS[type] ?? DADOS_STREAM_VIEWS
  return views.some((v) => v.id === view) ? view : views[0].id
}

// Destino de cada bloco do fluxo ao ser clicado (Home ou header)
const BLOCK_TO_TAB = {
  dados: 'dados',
  processamento: 'processamento',
  sinais: 'estrategias',
  backtest: 'backtest',
  execucao: 'execucao',
  avaliacao: 'avaliacao',
  laboratorio: 'laboratorio'
}

// URL de cada aba — clicar em Sinais leva o endpoint a /sinais, etc.
const TAB_TO_PATH = {
  home: '/',
  dados: '/dados',
  processamento: '/view_and_process',
  estrategias: '/sinais',
  backtest: '/backtest',
  execucao: '/execucao',
  avaliacao: '/avaliacao',
  laboratorio: '/laboratorio'
}

const PATH_TO_TAB = Object.fromEntries(
  Object.entries(TAB_TO_PATH).map(([t, p]) => [p, t])
)

// Sub-páginas dentro de Sinais — a URL ganha o sufixo após /sinais
const SINAIS_VIEWS = {
  hub: '/sinais',
  calculadora_opcoes: '/sinais/calculadora_opcoes',
  hedge: '/sinais/hedge',
  setores: '/sinais/setores',
  valuation_credito: '/sinais/valuation_credito',
  ibov: '/sinais/ibov'
}

const PATH_TO_SINAIS_VIEW = Object.fromEntries(
  Object.entries(SINAIS_VIEWS).map(([v, p]) => [p, v])
)

// Rotas profundas da Calculadora de Opções:
//   /sinais/calculadora_opcoes/<tab>                          -> conteúdo da etapa
//   /sinais/calculadora_opcoes/<tab>/sobre                    -> documentação da etapa
//   /sinais/calculadora_opcoes/<tab>/<source>/<asset>         -> etapa do pipe (fonte+ativo)
//   /sinais/calculadora_opcoes/<tab>/<source>/<asset>/<view>  -> sub-view específica
const CALC_BASE = '/sinais/calculadora_opcoes'
const CALC_TABS = CALC_TABS_LIST.map((t) => t.id)
const DEFAULT_SOURCE = 'sim'

const defaultAsset = (sourceId) => assetsOf(sourceId)[0]?.id ?? null
const defaultView = (tabId, sourceId) => viewsOf(tabId, sourceId)[0]?.id ?? null

// Preenche/valida um objeto de rota parcial contra os registros (TABS/SOURCES).
// A view é validada contra as views DISPONÍVEIS para a fonte (viewsOf(tab, source)).
const normalizeCalc = (c = {}) => {
  const tab = CALC_TABS.includes(c.tab) ? c.tab : 'sobre'
  const source = sourceById(c.source) ? c.source : DEFAULT_SOURCE
  const asset = assetsOf(source).some((a) => a.id === c.asset)
    ? c.asset
    : defaultAsset(source)
  const view = viewsOf(tab, source).some((v) => v.id === c.view)
    ? c.view
    : defaultView(tab, source)
  const sobre = !!c.sobre && tab !== 'sobre'
  return { tab, source, asset, view, sobre }
}

const DEFAULT_CALC = normalizeCalc({ tab: 'sobre' })

const calcPath = ({ tab, source, asset, view, sobre }) => {
  if (sobre) return `${CALC_BASE}/${tab}/sobre`
  let p = `${CALC_BASE}/${tab}`
  if (CALC_PIPE_TABS.includes(tab)) {
    p += `/${source}/${asset}`
    if (view) p += `/${view}`
  }
  return p
}

// Lê a rota atual e devolve { tab, sinaisView, calc, evalType }
const routeFromPath = () => {
  const path = window.location.pathname
  const base = { sinaisView: 'hub', calc: DEFAULT_CALC, evalType: 'one', dadosType: 'history', dadosView: 'price', procView: 'price', labPage: 'hub', labCredito: DEFAULT_CREDITO, labMat: DEFAULT_MAT }
  // Compatibilidade com o link antigo /sinais/calculadora
  if (path === '/sinais/calculadora') {
    return { ...base, tab: 'estrategias', sinaisView: 'calculadora_opcoes' }
  }
  if (path === CALC_BASE || path.startsWith(CALC_BASE + '/')) {
    const rest = path.slice(CALC_BASE.length).split('/').filter(Boolean)
    const tab = CALC_TABS.includes(rest[0]) ? rest[0] : 'sobre'
    let seg = rest.slice(1)
    let sobre = false
    if (seg[seg.length - 1] === 'sobre') {
      sobre = true
      seg = seg.slice(0, -1)
    }
    // seg pode ser [source, asset, view] ou apenas [view] (compat. links antigos)
    let source, asset, view
    if (seg.length && sourceById(seg[0])) {
      source = seg[0]
      asset = seg[1]
      view = seg[2]
    } else {
      view = seg[0]
    }
    const calc = normalizeCalc({ tab, source, asset, view, sobre })
    return { ...base, tab: 'estrategias', sinaisView: 'calculadora_opcoes', calc }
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
    const dadosView = normalizeDadosView(dadosType, rest[1])
    return { ...base, tab: 'dados', dadosType, dadosView }
  }
  if (path in PATH_TO_SINAIS_VIEW) {
    return { ...base, tab: 'estrategias', sinaisView: PATH_TO_SINAIS_VIEW[path] }
  }
  if (path === '/laboratorio' || path.startsWith('/laboratorio/')) {
    const rest = path.slice('/laboratorio'.length).split('/').filter(Boolean)
    const labPage = SLUG_TO_LAB_PAGE[rest[0]] ?? 'hub'
    const labCredito = labPage === 'credito'
      ? normalizeCredito({ sub: rest[1], unidade: rest[2], modelo: rest[3] })
      : DEFAULT_CREDITO
    const labMat = labPage === 'matematica' ? normalizeMat({ sub: rest[1], aba: rest[2] }) : DEFAULT_MAT
    return { ...base, tab: 'laboratorio', labPage, labCredito, labMat }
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
  const [labPage, setLabPage] = useState(initialRoute.labPage)
  const [labCredito, setLabCredito] = useState(initialRoute.labCredito)
  const [labMat, setLabMat] = useState(initialRoute.labMat)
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
      setLabPage(r.labPage)
      setLabCredito(r.labCredito)
      setLabMat(r.labMat)
    }
    window.addEventListener('popstate', onPopState)
    return () => window.removeEventListener('popstate', onPopState)
  }, [])

  // Links curtos (/laboratorio/credito) são reescritos para a rota completa
  useEffect(() => {
    if (tab === 'laboratorio' && labPage === 'credito') {
      const full = labPath('credito', labCredito)
      if (full !== window.location.pathname) window.history.replaceState({}, '', full)
    }
    // /laboratorio/matematica/sharpe → /laboratorio/matematica/sharpe/<aba>
    if (tab === 'laboratorio' && labPage === 'matematica') {
      const full = matPath(labMat)
      if (full !== window.location.pathname) window.history.replaceState({}, '', full)
    }
  }, [tab, labPage, labCredito, labMat])

  const pushPath = (path) => {
    if (path !== window.location.pathname) {
      window.history.pushState({}, '', path)
    }
  }

  const goToTab = (nextTab) => {
    setTab(nextTab)
    setSinaisView('hub')
    // Avaliação abre já na sub-aba default (/avaliacao/1_estrategia), não no /avaliacao pelado.
    if (nextTab === 'avaliacao') {
      setEvalType('one')
      pushPath(`/avaliacao/${EVAL_TYPE_TO_SLUG.one}`)
      return
    }
    if (nextTab === 'laboratorio') {
      setLabPage('hub')
      pushPath('/laboratorio')
      return
    }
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

  // Navega na Calculadora de Opções. Recebe uma rota PARCIAL ({tab?, source?,
  // asset?, view?, sobre?}) que é mesclada com a rota atual e normalizada.
  const goToCalc = (partial = {}) => {
    const next = normalizeCalc({ ...calc, ...partial })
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
    if (type in DADOS_VIEWS) {
      const view = normalizeDadosView(type)
      setDadosView(view)
      pushPath(`/dados/${DADOS_TYPE_TO_SLUG[type]}/${view}`)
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

  const goToLabPage = (page) => {
    setTab('laboratorio')
    setLabPage(page)
    // Matemática sempre abre no hub de cartões
    setLabMat(DEFAULT_MAT)
    pushPath(labPath(page, labCredito, DEFAULT_MAT))
  }

  // Navega em Laboratório › Matemática mesclando uma rota parcial com a atual
  const goToLabMat = (partial = {}) => {
    const next = normalizeMat({ ...labMat, ...partial })
    setTab('laboratorio')
    setLabPage('matematica')
    setLabMat(next)
    pushPath(matPath(next))
  }

  // Navega em Laboratório › Crédito mesclando uma rota parcial com a atual
  const goToLabCredito = (partial = {}) => {
    const next = normalizeCredito({ ...labCredito, ...partial })
    setTab('laboratorio')
    setLabPage('credito')
    setLabCredito(next)
    pushPath(labPath('credito', next))
  }

  // Seleciona a sub-view de um tipo de dados (/dados/<slug>/<view>)
  const goToDadosView = (view, type = dadosType) => {
    setTab('dados')
    setDadosType(type)
    setDadosView(view)
    pushPath(`/dados/${DADOS_TYPE_TO_SLUG[type]}/${view}`)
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
          <button
            className={sinaisView === 'setores' ? 'header-block active' : 'header-block'}
            onClick={() => goToSinaisView('setores')}
          >
            🏭 Setores
          </button>
          <button
            className={sinaisView === 'valuation_credito' ? 'header-block active' : 'header-block'}
            onClick={() => goToSinaisView('valuation_credito')}
          >
            💳 Valuation e Crédito
          </button>
          <button
            className={sinaisView === 'ibov' ? 'header-block active' : 'header-block'}
            onClick={() => goToSinaisView('ibov')}
          >
            🇧🇷 IBOV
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
              onClick={() => goToCalc({ tab: t.id })}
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

      {/* 3ª barra — sub-views do Market Data Stream / Other Data */}
      {tab === 'dados' && dadosType in DADOS_VIEWS && (
        <nav className="subheader subheader-2">
          {DADOS_VIEWS[dadosType].map((v) => (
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

      {/* Barra de sub-páginas do Laboratório */}
      {tab === 'laboratorio' && labPage !== 'hub' && (
        <nav className="subheader">
          {LAB_PAGES.map((p) => (
            <button
              key={p.id}
              className={labPage === p.id ? 'header-block active' : 'header-block'}
              onClick={() => goToLabPage(p.id)}
            >
              {p.label}
            </button>
          ))}
        </nav>
      )}

      {/* 2ª barra — sub-páginas de Laboratório › Crédito */}
      {tab === 'laboratorio' && labPage === 'credito' && (
        <nav className="subheader subheader-2">
          {LAB_CREDITO_PAGES.map((p) => (
            <button
              key={p.id}
              className={labCredito.sub === p.id ? 'header-block active' : 'header-block'}
              onClick={() => goToLabCredito({ sub: p.id })}
            >
              {p.label}
            </button>
          ))}
        </nav>
      )}

      {/* 2ª barra — sub-páginas de Laboratório › Matemática */}
      {tab === 'laboratorio' && labPage === 'matematica' && labMat.sub !== 'hub' && (
        <nav className="subheader subheader-2">
          {LAB_MAT_PAGES.map((p) => (
            <button
              key={p.id}
              className={labMat.sub === p.id ? 'header-block active' : 'header-block'}
              onClick={() => goToLabMat({ sub: p.id })}
            >
              {p.label}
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
            {tab === 'estrategias' && sinaisView === 'setores' && <Setores />}
            {tab === 'estrategias' && sinaisView === 'valuation_credito' && <ValuationCredito />}
            {tab === 'estrategias' && sinaisView === 'ibov' && <Ibov />}
            {tab === 'dados' && <Dados dadosType={dadosType} dadosView={dadosView} />}
            {tab === 'processamento' && <Processamento view={procView} />}
            {tab === 'backtest' && <Backtest />}
            {tab === 'execucao' && <Execucao />}
            {tab === 'laboratorio' && <Laboratorio page={labPage} onOpen={goToLabPage} credito={labCredito} onNavigateCredito={goToLabCredito} mat={labMat} onNavigateMat={goToLabMat} />}
          </section>
        )}
      </main>
    </div>
  )
}
