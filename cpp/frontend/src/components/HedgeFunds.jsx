import { useEffect, useState } from 'react'
import { api } from '../api.js'
import Plot from './Plot.jsx'

const HEDGE_TABS = [
  { id: 'fund-table', label: 'Fund Table' },
  { id: 'top-quant', label: 'Top Quant Funds' },
  { id: 'selected-quant', label: 'Selected Quant Funds' },
  { id: 'all-quant', label: 'All Quant Funds' },
  { id: 'industry', label: 'Industry Funds' },
  { id: 'aum', label: 'AUM Time Series' }
]

export default function HedgeFunds() {
  const [tab, setTab] = useState('fund-table')

  return (
    <div>
      <h2>📊 Hedge Fund Industry Analysis</h2>
      <p className="muted">Análise quantitativa de fundos brasileiros (CDI benchmark)</p>

      <nav className="subtabs">
        {HEDGE_TABS.map((t) => (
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
        {tab === 'fund-table' && <FundTableTab />}
        {tab === 'top-quant' && <TopQuantTab />}
        {tab === 'selected-quant' && <SelectedQuantTab />}
        {tab === 'all-quant' && <AllQuantTab />}
        {tab === 'industry' && <IndustryTab />}
        {tab === 'aum' && <AumTab />}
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

function FundTableTab() {
  const { data, err, loading } = useFetchData(api.hedgeFundTable)

  if (err) return <div className="error">Erro: {err}</div>
  if (loading || !data) return <div className="muted">Carregando dados…</div>

  return (
    <div>
      <h3>{data.title || 'Fund Table'}</h3>
      {data.data && data.data.length > 0 ? (
        <div className="table-wrap">
          <table>
            <thead>
              <tr>
                <th>CNPJ</th>
                <th>Fund Name</th>
                <th>AUM (MM R$)</th>
                <th>% of Total</th>
              </tr>
            </thead>
            <tbody>
              {data.data.map((row) => (
                <tr key={row.cnpj}>
                  <td className="mono">{row.cnpj}</td>
                  <td>{row.name}</td>
                  <td className="right">{row.aum_mm.toFixed(2)}</td>
                  <td className="right">{row.pct_total.toFixed(2)}%</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : (
        <p className="muted">No data available</p>
      )}
    </div>
  )
}

function LineChartTab({ fetchFn, title }) {
  const { data, err, loading } = useFetchData(fetchFn)

  if (err) return <div className="error">Erro: {err}</div>
  if (loading || !data) return <div className="muted">Carregando dados…</div>

  const traces = []
  if (data.series) {
    for (const [name, series] of Object.entries(data.series)) {
      traces.push({
        type: 'scatter',
        mode: 'lines',
        name: name,
        x: series.dates,
        y: series.values,
        hovertemplate: `<b>${name}</b><br>%{x}<br>%{y:.4f}<extra></extra>`
      })
    }
  }

  return (
    <div>
      <h3>{data.title || title}</h3>
      {traces.length > 0 ? (
        <Plot
          data={traces}
          layout={{
            height: 600,
            hovermode: 'x unified',
            margin: { l: 60, r: 20, t: 10, b: 50 },
            xaxis: { title: 'Date' },
            yaxis: { title: 'Indexed Return' }
          }}
          style={{ height: 600 }}
        />
      ) : (
        <p className="muted">No data available</p>
      )}
    </div>
  )
}

function TopQuantTab() {
  return <LineChartTab fetchFn={api.topQuantFunds} title="Top Quant Funds Performance" />
}

function SelectedQuantTab() {
  return (
    <LineChartTab fetchFn={api.selectedQuantFunds} title="Selected Quant Funds Performance" />
  )
}

function AllQuantTab() {
  return <LineChartTab fetchFn={api.allQuantFunds} title="All Quant Funds Performance" />
}

function IndustryTab() {
  return <LineChartTab fetchFn={api.industryFunds} title="Industry Funds Performance" />
}

function AumTab() {
  const { data, err, loading } = useFetchData(api.aumTimeSeries)

  if (err) return <div className="error">Erro: {err}</div>
  if (loading || !data) return <div className="muted">Carregando dados…</div>

  const traces = []
  if (data.series && data.series.AUM) {
    traces.push({
      type: 'scatter',
      mode: 'lines',
      name: 'Quant Sector AUM',
      x: data.series.AUM.dates,
      y: data.series.AUM.values,
      hovertemplate: '<b>AUM</b><br>%{x}<br>%{y:.2f} B R$<extra></extra>'
    })
  }

  return (
    <div>
      <h3>{data.title || 'AUM Time Series'}</h3>
      {traces.length > 0 ? (
        <Plot
          data={traces}
          layout={{
            height: 500,
            hovermode: 'x unified',
            margin: { l: 60, r: 20, t: 10, b: 50 },
            xaxis: { title: 'Date' },
            yaxis: { title: 'AUM (Billion R$)' }
          }}
          style={{ height: 500 }}
        />
      ) : (
        <p className="muted">No data available</p>
      )}
    </div>
  )
}
