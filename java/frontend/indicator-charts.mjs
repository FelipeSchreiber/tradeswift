import { fundTable, navChart } from './fund-charts.mjs'
import { parse } from 'csv-parse/sync'
import { basename } from 'node:path'
import { readFileSync } from 'node:fs'

// Identify each workflow from its computed columns, including custom moving windows.
const definitions = [
  ['MAcd_difference', 'MACD', 'macd'],
  ['RSI_signal', 'RSI', 'rsi'],
  ['bb_signal', 'Bandas de Bollinger', 'bolband'],
  ['stoch_signal', 'Oscilador estocástico', 'stochastic_oscilator'],
  ['CCI_signal', 'CCI', 'cci'],
  ['fast_ma_signal', 'Médias móveis', 'moving_average'],
  ['ADX_signal', 'ADX', 'adx'],
  ['psar_signal', 'SAR parabólico', 'parabolic_sar'],
  ['ichimoku_signal', 'Nuvem de Ichimoku', 'ichimoku'],
  ['Rolling_Determinant', 'Determinante da matriz de correlação', 'determinant'],
  ['Correlation', 'Correlação EWMA', 'correlation'],
  ['correlation', 'Correlação entre ativos', 'correlation'],
  ['determinant', 'Determinante da matriz de correlação', 'determinant'],
  ['mahalanobis', 'Distância de Mahalanobis', 'mahalanobis'],
  ['sum', 'Soma das previsões', 'consensus'],
  ['O', 'Preços OHLC', 'ohlc'],
  ['signal', 'Sinal', 'signal'],
  ['EquityCurve', 'Curva de capital', 'equity'],
]

export function indicatorChart(file) {
  const name = basename(file, '.csv')
  const asset = name.replace(/_(?:ma_slow|[a-z]+)_signals$/i, '')
  const records = parse(readFileSync(file), {bom: true, columns: true, skip_empty_lines: true})
  if (records[0]?.DT_COMPTC && 'fund_name' in records[0] && 'same_base_VL_QUOTA' in records[0]) {
    const chart = navChart(records, [], name)
    chart.layout.meta = {pdf: name + '.pdf'}
    return chart
  }
  if (records[0]?.DT_COMPTC && 'nome_fundo_simples_42000' in records[0] && 'VL_PATRIM_LIQ' in records[0]) {
    return fundTable(records, name)
  }
  if (records[0]?.DT_COMPTC && 'Total_AUM' in records[0]) {
    return {
      data: [{type: 'scatter', mode: 'lines', name: 'Total AUM', line: {color: 'blue'},
              x: records.map(r => r.DT_COMPTC), y: records.map(r => Number(r.Total_AUM))}],
      layout: {title: {text: 'Patrimônio dos fundos quantitativos'}, hovermode: 'x unified',
               yaxis: {title: {text: 'Patrimônio (R$)'}}, meta: {pdf: name + '.pdf'}}
    }
  }
  if (records[0]?.CNPJ_FUNDO && 'Unique_Days' in records[0]) {
    return {
      data: [{type: 'bar', x: records.map(r => r.CNPJ_FUNDO), y: records.map(r => Number(r.Unique_Days)),
              marker: {color: 'skyblue'}, name: 'Dias com dados'}],
      layout: {title: {text: 'Dias por fundo'}, xaxis: {type: 'category', tickangle: 45},
               yaxis: {title: {text: 'Dias distintos'}}, meta: {pdf: name + '.pdf'}}
    }
  }
  if (!records.length || !records[0].date) throw new Error('Expected dated rows in ' + file)
  const columns = Object.keys(records[0])
  const definition = definitions.find(([key]) => columns.includes(key))
  if (!definition) throw new Error('Unknown signal columns in ' + file)
  const [key, title, suffix] = definition
  const series = ['Rolling_Determinant', 'Correlation', 'sum', 'determinant', 'correlation', 'mahalanobis', 'EquityCurve', 'signal'].includes(key)
  const rows = series || key === 'O' ? records : records.slice(-84)
  const x = rows.map(row => row.date.split(/[ T]/)[0])
  function values(column) {
    if (!columns.includes(column)) throw new Error('Missing ' + column + ' in ' + file)
    return rows.map(row => {
      const text = row[column].trim()
      if (!text || /^(?:nan|[-+]?inf(?:inity)?)$/i.test(text)) return null
      if (!Number.isFinite(Number(text))) throw new Error('Invalid ' + column + ' in ' + file)
      return Number(text)
    })
  }
  const data = []
  const layout = {
    title: {text: asset + ' · ' + title},
    meta: {pdf: asset + '_tech_' + suffix + '.pdf'},
    hovermode: 'x unified',
    margin: {t: 30, b: 90, l: 65, r: 28},
    legend: {orientation: 'h', y: -0.19},
    xaxis: {rangeslider: {visible: false}},
    yaxis: {automargin: true},
    shapes: [],
  }
  function line(column, name, yaxis, color, dash = 'solid') {
    const trace = {type: 'scatter', mode: 'lines', x, y: values(column), name, yaxis, line: {color, dash}}
    data.push(trace)
    return trace
  }
  function threshold(y0, yref = 'y2', dash = 'dash') {
    layout.shapes.push({type: 'line', xref: 'paper', x0: 0, x1: 1, yref, y0, y1: y0,
      line: {color: '#586576', dash, width: 1}})
  }
  if (series) {
    const trace = line(key, title, 'y', '#1255a0')
    if (key === 'mahalanobis') line('moving_average', 'Média móvel de 21 dias', 'y', 'red')
    if (key === 'Correlation') {
      const finite = trace.y.filter(Number.isFinite)
      if (finite.length) {
        const mean = finite.reduce((a, b) => a + b, 0) / finite.length
        data.push({type: 'scatter', mode: 'lines', name: 'Média', x: [x[0], x.at(-1)], y: [mean, mean],
          line: {dash: 'dash', color: 'red'}})
      }
      const diff = trace.y.map((v, i, values) => i && v !== null && values[i - 1] !== null ? v - values[i - 1] : null)
      data.push({type: 'scatter', mode: 'lines', name: 'Variação', x, y: diff, yaxis: 'y2',
        line: {color: '#09845d'}})
      layout.yaxis.domain = [0.42, 1]
      layout.yaxis2 = {domain: [0, 0.32], title: {text: 'Variação'}, automargin: true}
      layout.xaxis.anchor = 'y2'
      threshold(0, 'y')
      threshold(0)
    }
    layout.xaxis.title = {text: 'Data'}
    layout.yaxis.title = {text: title}
    return {data, layout}
  }
  data.push({type: 'candlestick', x, open: values('O'), high: values('H'), low: values('L'),
    close: values('C'), name: 'OHLC', increasing: {line: {color: '#09845d'}},
    decreasing: {line: {color: '#c73c4d'}}})
  if (key === 'O') return {data, layout}

  const three = key === 'ADX_signal' || key === 'stoch_signal'
  Object.assign(layout.xaxis, {type: 'category', anchor: three ? 'y3' : 'y2', tickangle: -45,
    tickmode: 'array', tickvals: x.filter((_, i) => i % 7 === 0)})
  layout.yaxis.domain = [three ? 0.5 : 0.34, 1]
  layout.yaxis2 = {domain: three ? [0.25, 0.45] : [0, 0.28], automargin: true}
  if (three) layout.yaxis3 = {domain: [0, 0.2], automargin: true}
  switch (key) {
    case 'MAcd_difference':
      line('eMA_12', 'EMA 12', 'y', 'royalblue')
      line('eMA_26', 'EMA 26', 'y', 'orange')
      line(key, 'MACD', 'y2', 'royalblue')
      line('signal_trend', 'Sinal', 'y2', 'orange')
      data.push({type: 'bar', x, y: values('MAcd_signal'), name: 'Histograma', marker: {color: 'gray'}, yaxis: 'y2'})
      threshold(0, 'y2', 'solid')
      break
    case 'RSI_signal':
      line(key, 'RSI', 'y2', 'blue')
      layout.yaxis2.range = [0, 100]
      threshold(70)
      threshold(30)
      threshold(50, 'y2', 'solid')
      break
    case 'bb_signal': {
      line('Middle Banda', 'Média', 'y', 'blue')
      for (const field of columns.filter(field => /^Banda (Superior|Inferior)/.test(field))) {
        line(field, field.replace('_', ' '), 'y', field.includes('Superior') ? 'green' : 'red',
          field.includes('_') ? 'dot' : 'solid')
      }
      const signal = line(key, 'BB (%)', 'y2', 'purple')
      signal.y = signal.y.map(v => v === null ? null : v * 100)
      for (const level of [-100, 0, 100]) threshold(level, 'y2', level === 0 ? 'dot' : 'solid')
      break
    }
    case 'stoch_signal':
      line('%K', '%K', 'y2', 'blue')
      line('%d', '%D', 'y2', 'orange')
      threshold(80)
      threshold(20)
      line(key, 'Sinal', 'y3', 'green')
      threshold(0, 'y3')
      break
    case 'CCI_signal':
      line(key, 'CCI', 'y2', 'blue')
      threshold(100)
      threshold(-100)
      break
    case 'fast_ma_signal':
      for (const field of columns.filter(field => /^(fast|slow)_MA_\d+$/.test(field))) {
        line(field, 'MM ' + field.split('_')[2], 'y')
      }
      line(key, 'Sinal rápido', 'y2', 'black')
      line('slow_ma_signal', 'Sinal lento', 'y2', 'red')
      threshold(0)
      break
    case 'ADX_signal':
      line('adx', 'ADX', 'y2', 'blue')
      line('plus_di', '+DI', 'y2', 'green')
      line('minus_di', '-DI', 'y2', 'red')
      line(key, 'Sinal ADX', 'y3', 'black')
      threshold(0, 'y3')
      break
    case 'psar_signal': {
      const trend = values('Trend')
      const sar = values('PSAR')
      for (const direction of [1, -1]) {
        const up = direction === 1
        data.push({type: 'scatter', mode: 'markers', name: up ? 'SAR alta' : 'SAR baixa',
          marker: {color: up ? 'green' : 'red'}, x, y: sar.map((v, i) => trend[i] === direction ? v : null)})
      }
      line(key, 'Sinal SAR', 'y2', 'blue')
      threshold(0)
      break
    }
    case 'ichimoku_signal': {
      line('Tenkan-sen', 'Tenkan-sen', 'y', 'blue')
      line('Kijun-sen', 'Kijun-sen', 'y', 'red')
      line('chikou_span', 'Chikou Span', 'y', 'green')
      line('senkou_span_a', 'Senkou Span A', 'y', 'orange')
      const cloud = line('senkou_span_b', 'Senkou Span B', 'y', 'purple')
      cloud.fill = 'tonexty'
      cloud.fillcolor = 'rgba(160,150,220,0.3)'
      line(key, 'Sinal Ichimoku', 'y2', 'black')
      line('S1', 'S1', 'y2', 'black', 'dash')
      line('S2', 'S2', 'y2', 'black', 'dot')
      line('S3', 'S3', 'y2', 'black', 'dashdot')
      break
    }
  }
  return {data, layout}
}
