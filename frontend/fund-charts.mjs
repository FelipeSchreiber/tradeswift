function table(headers, columns, y) {
  return {
    type: 'table', domain: {x: [0, 1], y},
    header: {values: headers, align: 'center', fill: {color: '#e3ebf4'}, height: 28},
    cells: {values: columns, align: 'center', fill: {color: 'white'}, height: 24}
  }
}

function curves(series, cdi, common) {
  const colors = ['blue', 'green', 'red', 'orange', 'cyan', 'brown', 'magenta', 'purple', 'teal']
  function line(name, rows, color) {
    const points = rows.filter(r => !common || common.has(r.date))
    return {type: 'scatter', mode: 'lines', name, line: {color},
            x: points.map(r => r.date), y: points.map(r => r.level)}
  }
  return [line('CDI', cdi, 'black'), ...series.map(({name, rows}, i) =>
    line(name, rows, name === 'ASQ Capital' ? 'blue' : colors[i % colors.length]))]
}

export function comparisonChart({series, metrics, cdi} = {}) {
  if (!Array.isArray(series) || !Array.isArray(metrics) || !Array.isArray(cdi)) return null
  const names = series.map(s => s.name)
  const dates = new Set(series[0].rows.map(row => row.date))
  if (series.length === 2) {
    for (const rows of [series[1].rows, cdi]) {
      const observed = new Set(rows.map(row => row.date))
      for (const date of dates) if (!observed.has(date)) dates.delete(date)
    }
  }
  function format(value, scale = 1, digits = 2) {
    return Number.isFinite(value) ? (scale * value).toFixed(digits) + (scale === 100 ? '%' : '') : '—'
  }
  const column = (key, scale, digits) => metrics.map(row => format(row[key], scale, digits))
  const data = curves(series, cdi, dates)
  data.push(table(['Fund', 'Return', 'Vol', 'Sortino'],
    [names, column('performance', 100, 1), column('volatility', 100, series.length === 2 ? 2 : 1),
     column('sortino', 1, 1)], [0.77, 1]))
  data.push(table(['Benchmark', 'IR', 'IR on IBOV loss', 'Correlation'],
    [names.slice(1), column('ir').slice(1), column('ibov_down').slice(1),
     column('correlation', 100, 0).slice(1)], [0.55, 0.75]))
  return {data, layout: {title: {text: 'Cumulative performance since ' + series[0].rows[0].date},
          yaxis: {domain: [0, 0.49], tickformat: '.1%'}, height: Math.max(760, 145 * (names.length + 1)),
          hovermode: 'x unified', legend: {orientation: 'h'}}}
}

export function navChart(rows, cdi, title) {
  const byName = new Map()
  for (const row of rows) {
    const points = byName.get(row.fund_name) ?? []
    points.push({date: row.DT_COMPTC, level: row.same_base_VL_QUOTA === '' ? null : Number(row.same_base_VL_QUOTA)})
    byName.set(row.fund_name, points)
  }
  const series = Array.from(byName, ([name, rows]) => ({name, rows}))
  const benchmark = cdi.map(r => ({date: r.data_90200, level: Number(r.same_base_indice_di_90200)}))
  const data = curves(series, benchmark)
  return {data: benchmark.length ? data : data.slice(1), layout: {title: {text: title}, hovermode: 'x unified'}}
}

export function fundTable(rows, name) {
  const active = rows.filter(row => !row.liquidacao_fundo_42000)
  const lastDate = new Map()
  for (const row of active) {
    const key = row.nome_fundo_simples_42000
    if (!lastDate.has(key) || row.DT_COMPTC > lastDate.get(key)) lastDate.set(key, row.DT_COMPTC)
  }
  const latest = active.filter(r => r.DT_COMPTC === lastDate.get(r.nome_fundo_simples_42000))
  const millions = r => Math.trunc(Number(r.VL_PATRIM_LIQ) / 1e6)
  latest.sort((a, b) => millions(b) - millions(a))
  const total = latest.reduce((sum, r) => sum + Number(r.VL_PATRIM_LIQ), 0)
  if (!Number.isFinite(total) || total === 0) throw new Error('Expected nonzero total AUM')
  function share(row) {
    const value = Number(row.VL_PATRIM_LIQ) / total * 100
    const floor = Math.floor(value)
    return (value - floor === .5 ? floor + (floor % 2 !== 0 ? 1 : 0) : Math.round(value)) + '%'
  }
  return {data: [table(['Fundo', '(AUM) (in MM R$)', 'Percentage of Total'],
    [latest.map(r => r.nome_fundo_simples_42000), latest.map(millions), latest.map(share)], [0, 1])],
    layout: {height: 600, meta: {pdf: name + '.pdf'}}}
}
