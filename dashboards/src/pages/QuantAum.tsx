import { useEffect, useMemo, useState } from 'react'
import Plotly from 'plotly.js-dist-min'
import createPlotlyComponent from 'react-plotly.js/factory'
import { useTheme, useChartPalette } from '../theme/ThemeContext'

const Plot = createPlotlyComponent(Plotly)

interface AumPoint {
  date: string
  total_aum: number
}

function formatFullCurrency(value: number): string {
  return new Intl.NumberFormat('pt-BR', {
    style: 'currency',
    currency: 'BRL',
    maximumFractionDigits: 0,
  }).format(value)
}

export default function QuantAum() {
  const { theme } = useTheme()
  const palette = useChartPalette()
  const [data, setData] = useState<AumPoint[]>([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    let cancelled = false
    setLoading(true)
    fetch('/data/quant_aum_total.json')
      .then((res) => {
        if (!res.ok) throw new Error(`HTTP ${res.status}`)
        return res.json() as Promise<AumPoint[]>
      })
      .then((json) => {
        if (cancelled) return
        setData(json)
        setError(null)
      })
      .catch((err: unknown) => {
        if (cancelled) return
        const msg = err instanceof Error ? err.message : String(err)
        setError(msg)
      })
      .finally(() => {
        if (!cancelled) setLoading(false)
      })
    return () => {
      cancelled = true
    }
  }, [])

  const last = useMemo(() => (data.length ? data[data.length - 1] : null), [data])

  const trace = useMemo<Partial<Plotly.ScatterData>>(
    () => ({
      type: 'scatter',
      mode: 'lines',
      x: data.map((p) => p.date),
      y: data.map((p) => p.total_aum / 1e9),
      name: 'AUM total',
      line: { color: '#3b82f6', width: 2 },
      hovertemplate:
        '<b>%{x|%d/%m/%Y}</b><br>R$ %{y:,.2f} B<extra></extra>',
    }),
    [data],
  )

  const layout = useMemo<Partial<Plotly.Layout>>(
    () => ({
      autosize: true,
      paper_bgcolor: 'rgba(0,0,0,0)',
      plot_bgcolor: 'rgba(0,0,0,0)',
      font: { color: theme === 'dark' ? '#e5e7eb' : '#111827' },
      margin: { l: 70, r: 24, t: 16, b: 48 },
      xaxis: {
        type: 'date',
        gridcolor: palette.grid,
        linecolor: palette.axis,
        tickcolor: palette.axis,
        tickfont: { color: palette.axis },
      },
      yaxis: {
        title: { text: 'R$ (bilhões)', font: { size: 12, color: palette.axis } },
        gridcolor: palette.grid,
        linecolor: palette.axis,
        tickcolor: palette.axis,
        tickfont: { color: palette.axis },
        tickprefix: 'R$ ',
        tickformat: ',.2f',
        ticksuffix: ' B',
      },
      hovermode: 'x unified',
      hoverlabel: {
        bgcolor: palette.tooltipBg,
        bordercolor: palette.tooltipBorder,
        font: { color: palette.tooltipLabel },
      },
      showlegend: false,
    }),
    [palette, theme],
  )

  const config = useMemo<Partial<Plotly.Config>>(
    () => ({
      responsive: true,
      displaylogo: false,
      modeBarButtonsToRemove: [
        'lasso2d',
        'select2d',
        'autoScale2d',
      ],
    }),
    [],
  )

  return (
    <div className="p-8 max-w-6xl mx-auto">
      <header className="mb-6">
        <h2 className="text-2xl font-bold tracking-tight text-gray-900 dark:text-white">
          AUM total das gestoras quants
        </h2>
        <p className="mt-1 text-sm text-gray-500 dark:text-gray-400">
          Soma diaria do patrimonio liquido de todos os fundos brasileiros sinalizados
          como quantitativos em <code>funds_csv.csv</code>.
        </p>
        {last && (
          <div className="mt-4 flex flex-wrap gap-6 text-sm">
            <div>
              <p className="text-gray-500 dark:text-gray-400">Ultima data</p>
              <p className="font-mono text-gray-900 dark:text-gray-100">{last.date}</p>
            </div>
            <div>
              <p className="text-gray-500 dark:text-gray-400">AUM total</p>
              <p className="font-mono text-gray-900 dark:text-gray-100">
                {formatFullCurrency(last.total_aum)}
              </p>
            </div>
            <div>
              <p className="text-gray-500 dark:text-gray-400">Pontos na serie</p>
              <p className="font-mono text-gray-900 dark:text-gray-100">{data.length}</p>
            </div>
          </div>
        )}
      </header>

      <section className="rounded-xl border border-gray-200 bg-white p-4 dark:border-gray-800 dark:bg-gray-900">
        {loading && (
          <p className="text-sm text-gray-500 dark:text-gray-400">Carregando dados...</p>
        )}
        {error && (
          <div className="text-sm text-red-600 dark:text-red-400">
            <p>Erro ao carregar /data/quant_aum_total.json: {error}</p>
            <p className="mt-2 text-gray-500 dark:text-gray-400">
              Rode primeiro o pipeline:{' '}
              <code>python etl/get_or_generate_data/quant_aum/quant_aum.py</code>
            </p>
          </div>
        )}
        {!loading && !error && data.length > 0 && (
          <div className="h-[480px]">
            <Plot
              data={[trace]}
              layout={layout}
              config={config}
              style={{ width: '100%', height: '100%' }}
              useResizeHandler
            />
          </div>
        )}
      </section>
    </div>
  )
}
