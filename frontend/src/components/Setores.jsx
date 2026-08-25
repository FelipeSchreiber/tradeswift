import { useEffect, useState } from 'react'
import { api } from '../api.js'
import Plot from './Plot.jsx'

const SETORES_TABS = [
  { id: 'industria-fundos', label: 'Indústria de Fundos' }
]

export default function Setores() {
  const [tab, setTab] = useState('industria-fundos')

  return (
    <div>
      <h2>🏭 Setores</h2>
      <p className="muted">Visões consolidadas por setor da economia</p>

      <nav className="subtabs">
        {SETORES_TABS.map((t) => (
          <button
            key={t.id}
            className={tab === t.id ? 'tab active' : 'tab'}
            onClick={() => setTab(t.id)}
          >
            {t.label}
          </button>
        ))}
      </nav>

      <section className="panel">
        {tab === 'industria-fundos' && <IndustriaFundosTab />}
      </section>
    </div>
  )
}

function useFetchData(fetchFn) {
  const [data, setData] = useState(null)
  const [err, setErr] = useState(null)
  const [loading, setLoading] = useState(false)

  useEffect(() => {
    let alive = true
    setLoading(true)
    setErr(null)
    fetchFn()
      .then((d) => alive && setData(d))
      .catch((e) => alive && setErr(e.message))
      .finally(() => alive && setLoading(false))
    return () => {
      alive = false
    }
  }, [])

  return { data, err, loading }
}

function IndustriaFundosTab() {
  const { data, err, loading } = useFetchData(api.setoresAumPorCategoria)

  if (err) return <div className="error">Erro: {err}</div>
  if (loading || !data) return <div className="muted">Carregando dados…</div>

  const traces = []
  if (data.series) {
    for (const [categoria, series] of Object.entries(data.series)) {
      traces.push({
        type: 'scatter',
        mode: 'lines',
        name: categoria,
        x: series.dates,
        y: series.values,
        stackgroup: 'aum',
        hovertemplate: `<b>${categoria}</b><br>%{x}<br>R$ %{y:.2f} bi<extra></extra>`
      })
    }
  }

  // Linha de referência: AUM total incluindo DESCONHECIDO — não fica empilhada com as
  // categorias (mesmo motivo do gráfico de contagem: DESCONHECIDO não sabe entrar em
  // categoria nenhuma). A distância entre o topo da pilha colorida e essa linha é
  // exatamente o AUM dos fundos ainda desconhecidos.
  if (data.total && data.total.dates && data.total.dates.length > 0) {
    traces.push({
      type: 'scatter',
      mode: 'lines',
      name: 'AUM total (incl. desconhecidos)',
      x: data.total.dates,
      y: data.total.values,
      line: { dash: 'dot', color: '#6b7280', width: 2 },
      customdata: data.total.unknown_pct,
      hovertemplate:
        '<b>AUM total (incl. desconhecidos)</b><br>%{x}<br>R$ %{y:.2f} bi' +
        '<br>desconhecido: %{customdata:.1f}%<extra></extra>'
    })
  }

  return (
    <div>
      <h3>{data.title || 'AUM da Indústria de Fundos por Categoria'}</h3>
      <p className="muted">
        Só conta fundos Master e Principal — Feeders são excluídos da soma pra não
        contar o mesmo dinheiro duas vezes numa cadeia master-feeder. A linha tracejada
        cinza mostra o AUM total incluindo fundos ainda <code>DESCONHECIDOS</code> no
        tipo — a distância entre o topo da pilha colorida e essa linha é o quanto de
        AUM ainda não está classificado por categoria (maior antes de 2019).
      </p>
      <p className="warn">
        ⚠️ <b>FIDC, FII, FIP e outros fundos estruturados reportam em sistemas separados
        da CVM, não incluídos nesta base.</b> As poucas linhas desses tipos aqui são um
        resíduo raro (recuperado via cadastro para o buraco de dados 2005-2018) e caem a
        zero por volta de set/2019 — isso reflete o fim da cobertura da nossa fonte, NÃO
        o fechamento desses mercados. Não use os valores dessas categorias como o tamanho
        real da indústria de FIDC/FII/FIP.
      </p>
      {traces.length > 0 ? (
        <Plot
          data={traces}
          layout={{
            height: 600,
            hovermode: 'x unified',
            margin: { l: 60, r: 20, t: 10, b: 50 },
            xaxis: { title: 'Mês' },
            yaxis: { title: 'AUM (R$ bilhões)' }
          }}
          style={{ height: 600 }}
        />
      ) : (
        <p className="muted">No data available</p>
      )}
    </div>
  )
}
