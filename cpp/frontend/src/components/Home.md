# Home.jsx — Página inicial

## Propósito

A Home é uma **página de apresentação do fluxo de trabalho** do TradeSwift. Ela é
puramente informativa: mostra o título da plataforma e os 5 blocos que representam
as etapas do pipeline de análise quantitativa.

**Não carrega dados nem renderiza gráficos.** É uma landing page leve.

## Conteúdo (e somente isso)

1. **Título**
   - `TradeSwift Intelligence`
   - Subtítulo: `Fluxo: Dados → Processamento → Estratégia → Execução → Avaliação`

2. **5 blocos de fluxo** (`FlowBlock`) — são **botões clicáveis** que navegam para a
   tela correspondente. São os mesmos blocos que aparecem no header.

   | Step | id              | Título                    | Ícone | Navega para (tab) |
   |------|-----------------|---------------------------|-------|-------------------|
   | 1    | `dados`         | Coleta de Dados           | 📊    | `dados` (Dados.jsx) |
   | 2    | `processamento` | Processamento de Dados    | ⚙️    | `processamento` (Processamento.jsx) |
   | 3    | `sinais`        | Geração de Inteligências  | 🧠    | `estrategias` (Insumos/Interp/LocalVol) |
   | 4    | `execucao`      | Execução                  | 🚀    | `execucao` (Execucao.jsx) |
   | 5    | `avaliacao`     | Avaliação                 | 📈    | `hedge` (HedgeFunds.jsx) |

   O mapa de destino vive em `App.jsx` como `BLOCK_TO_TAB`. Tanto os blocos da Home
   quanto os do header chamam `navigateToBlock(id)`, que faz `setTab(BLOCK_TO_TAB[id])`.

   `Dados`, `Processamento` e `Execucao` são **telas vazias** (placeholders prontos
   para preencher).

## Props

- `highlightBlock` — id do bloco a destacar (recebe a classe `highlighted`).
- `onNavigate(id)` — callback chamado ao clicar num bloco; é o `navigateToBlock`
  do `App.jsx`.

## O que NÃO deve estar aqui

⚠️ **Não adicionar blocos de dados** (tabelas de fundos, gráficos vs CDI, AUM, etc.).
Esses componentes pertencem à aba **Avaliação** (`HedgeFunds.jsx`), não à Home.

Uma versão anterior incluía por engano:
- `Top 5 Fundos Quant` / `AUM Total`
- `📈 Top Fundos vs CDI`
- `🎯 Fundos Selecionados vs CDI`
- `🌐 Todos os Fundos Quant vs CDI`
- `🏢 Grandes Fundos da Indústria vs CDI`

Tudo isso foi **removido** — a Home deve ficar só com título + 5 blocos.

## Mapa de navegação (App.jsx)

```
header (TradeSwift + 5 FLOW_BLOCKS + abas)
└─ tab === 'home'        → <Home highlightBlock={subTab} />   ← este arquivo
└─ tab === 'estrategias' → Insumos / Interpolação / LocalVol
└─ tab === 'hedge'       → <HedgeFunds />  (dados de fundos, gráficos)
```
