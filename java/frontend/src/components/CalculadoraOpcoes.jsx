import { useEffect, useState } from 'react'
import Sobre from './Sobre.jsx'
import Insumos from './Insumos.jsx'
import CalculoVol from './CalculoVol.jsx'
import Interpolacao from './Interpolacao.jsx'
import LocalVol from './LocalVol.jsx'
import Simulacao from './Simulacao.jsx'
import Precificacao from './Precificacao.jsx'
import Greeks from './Greeks.jsx'
import Payoff from './Payoff.jsx'
import DocPage from './DocPage.jsx'

// As 8 etapas (0–7) do pipe da Calculadora de Opções.
// O `id` é o slug usado na URL: /sinais/calculadora_opcoes/<id>
// Abas com sub-menu declaram `views` (id + label) — cada view vira um segmento
// na URL: /sinais/calculadora_opcoes/<tab>/<source>/<asset>/<view>
export const TABS = [
  { id: 'sobre', label: '0 · Sobre' },
  {
    id: 'insumos',
    label: '1 · Insumos',
    // "Observações de mercado". A cadeia (preços brutos) só existe na Binance;
    // Superfície/ATM/Matriz são iguais nas duas fontes (via a superfície de cada).
    views: [
      { id: 'cadeia', label: 'Cadeia de opções', sources: ['binance'] },
      { id: 'superficie', label: 'Superfície de vol' },
      { id: 'estrutura_atm', label: 'Estrutura a termo ATM' },
      { id: 'matriz', label: 'Matriz tenor × k' },
    ],
  },
  {
    id: 'vol',
    label: '2 · Cálculo de vol',
    views: [
      { id: 'por_vencimento', label: 'Vol por vencimento' },
      { id: 'superficie', label: 'Superfície de vol' },
      { id: 'smile_por_delta', label: 'Smile por delta' },
      { id: 'precos', label: 'Preços de opções · IV por tenor' },
    ],
  },
  {
    id: 'interp',
    label: '3 · Interpolação',
    views: [
      { id: 'smile', label: 'Smile · 5 métodos' },
      { id: 'superficie', label: 'Superfície ajustada' },
      { id: 'svi_lab', label: '🧪 SVI Lab' },
    ],
  },
  { id: 'lv', label: '4 · Calculadora LV' },
  { id: 'sim', label: '5 · Simulação' },
  { id: 'preco', label: '6 · Precificação' },
  { id: 'greeks', label: '7 · Greeks' },
  { id: 'payoff', label: '8 · Estruturas' },
]

const TAB_LABEL = Object.fromEntries(TABS.map((t) => [t.id, t.label]))
const TAB_BY_ID = Object.fromEntries(TABS.map((t) => [t.id, t]))

// Fontes de dados e seus ativos. `assets` é um array (pronto p/ multi-ativo);
// hoje cada fonte expõe um ativo. `underlying` é o símbolo Binance (null p/ sim).
export const SOURCES = [
  {
    id: 'sim',
    label: 'Simulado USDBRL',
    assets: [{ id: 'usdbrl', label: 'USDBRL', underlying: null }],
  },
  {
    id: 'binance',
    label: 'Binance ao vivo',
    assets: [{ id: 'btcusdt', label: 'BTCUSDT', underlying: 'BTCUSDT' }],
  },
]

// Etapas 1–5: o pipe alimentado por dados (simulado USDBRL ou Binance ao vivo).
export const PIPE_TABS = ['insumos', 'vol', 'interp', 'lv', 'sim']

// Helpers de registro — usados aqui e no roteamento (App.jsx).
// Filtra views por fonte: uma view com `sources` só aparece nessas fontes;
// sem `sources`, vale para todas. Sem sourceId, devolve todas.
export const viewsOf = (tabId, sourceId) => {
  const views = TAB_BY_ID[tabId]?.views ?? []
  if (!sourceId) return views
  return views.filter((v) => !v.sources || v.sources.includes(sourceId))
}
export const sourceById = (id) => SOURCES.find((s) => s.id === id)
export const assetsOf = (sourceId) => sourceById(sourceId)?.assets ?? []
export const assetUnderlying = (sourceId, assetId) =>
  assetsOf(sourceId).find((a) => a.id === assetId)?.underlying ?? null

export default function CalculadoraOpcoes({ market, route, onNavigate }) {
  // Estado de precificação compartilhado entre a aba 6 (Precificação) e a 7
  // (Greeks) — as gregas são calculadas para a opção precificada na etapa 6.
  const [pricing, setPricing] = useState(null)

  const { tab, source, asset, view, sobre } = route

  // Método de ajuste (etapas 3–5), compartilhado entre as etapas. Binance começa
  // no ajuste simples (poly); simulado usa SVI. Segue a fonte da URL.
  const [method, setMethod] = useState(source === 'binance' ? 'poly' : 'svi')
  useEffect(() => {
    setMethod(source === 'binance' ? 'poly' : 'svi')
  }, [source])

  const underlying = assetUnderlying(source, asset)
  const ds = { source, asset, underlying }
  const currentViews = viewsOf(tab, source)
  const onView = (viewId) => onNavigate({ view: viewId })

  return (
    <div className="calc-opcoes">
      {/* Botão para a documentação dedicada de cada etapa (exceto a etapa 0,
          que já é a visão geral). */}
      {tab !== 'sobre' && !sobre && (
        <div className="doc-bar">
          <button className="doc-link-btn" onClick={() => onNavigate({ tab, sobre: true })}>
            📖 Sobre · documentação de “{TAB_LABEL[tab]}”
          </button>
        </div>
      )}

      {/* Seleção de fonte + ativo — refletidas na URL (.../<source>/<asset>/...) */}
      {PIPE_TABS.includes(tab) && !sobre && (
        <div className="calc-scope">
          <div className="scope-row">
            <span className="scope-label">Fonte</span>
            {SOURCES.map((s) => (
              <button
                key={s.id}
                className={source === s.id ? 'subtab active' : 'subtab'}
                onClick={() => onNavigate({ source: s.id, asset: s.assets[0].id })}
              >
                {s.label}
              </button>
            ))}
          </div>
          <div className="scope-row">
            <span className="scope-label">Ativo</span>
            {assetsOf(source).map((a) => (
              <button
                key={a.id}
                className={asset === a.id ? 'subtab active' : 'subtab'}
                onClick={() => onNavigate({ asset: a.id })}
              >
                {a.label}
              </button>
            ))}
          </div>
        </div>
      )}

      {sobre ? (
        <DocPage tab={tab} onBack={() => onNavigate({ tab, sobre: false })} />
      ) : (
        <>
          {tab === 'sobre' && <Sobre onGoTo={(id) => onNavigate({ tab: id, sobre: false })} />}
          {tab === 'insumos' && (
            <Insumos market={market} ds={ds} views={currentViews} view={view} onView={onView} />
          )}
          {tab === 'vol' && (
            <CalculoVol market={market} ds={ds} views={currentViews} view={view} onView={onView} />
          )}
          {tab === 'interp' && (
            <Interpolacao
              market={market} ds={ds} method={method} setMethod={setMethod}
              views={currentViews} view={view} onView={onView}
            />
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
            <Greeks market={market} pricing={pricing} onGoTo={(id) => onNavigate({ tab: id, sobre: false })} />
          )}
          {tab === 'payoff' && <Payoff market={market} />}
        </>
      )}
    </div>
  )
}
