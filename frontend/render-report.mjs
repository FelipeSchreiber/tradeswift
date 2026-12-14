import { readFileSync, writeFileSync } from 'node:fs'
import { extname, resolve } from 'node:path'

const [output, ...files] = process.argv.slice(2)
if (!output || extname(output).toLowerCase() !== '.html' || !files.length) {
  throw new Error('Usage: npm run report -- report.html figure.plotly.json [...]')
}

const figures = files.map(file => {
  const figure = JSON.parse(readFileSync(file, 'utf8'))
  if (!Array.isArray(figure?.data) || !figure.data.length ||
      !figure.layout || typeof figure.layout !== 'object' || Array.isArray(figure.layout)) {
    throw new Error('Expected Plotly data and layout in ' + file)
  }
  return figure
})

const bundle = new URL('./node_modules/plotly.js-dist-min/', import.meta.url)
const plotly = readFileSync(new URL('plotly.min.js', bundle), 'utf8')
const license = readFileSync(new URL('LICENSE', bundle), 'utf8')
const payload = JSON.stringify(figures).replaceAll('<', '\\u003c')

writeFileSync(output, `<!doctype html>
<html lang="pt-BR">
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data: blob:">
<title>TradeSwift · Relatório</title>
<style>
  * { box-sizing: border-box }
  body { margin: 0; background: #f1f5f8; color: #122940; font: 1rem system-ui, sans-serif }
  header { background: #122940; color: white; padding: 22px 5%; font-weight: 700; font-size: 1.4rem }
  header span { color: #61e3bf }
  main { width: min(1100px, 96%); margin: 2rem auto }
  section { margin: 0 0 1.6rem; padding: 2%; background: white; border: 1px solid #dce5ed; border-radius: 12px }
  h1 { margin: .4rem 0 1.4rem; font-size: 1.4rem }
  h2 { font-size: 1.05rem; margin: 0; overflow-wrap: anywhere }
  .heading { display: flex; align-items: center; flex-wrap: wrap; gap: .75rem; padding: .75rem }
  strong { background: #d9f7ef; color: #005947; border-radius: 5px; padding: .35rem .6rem }
  .chart { height: clamp(380px, 60vh, 640px) }
  @media print { section { break-inside: avoid } }
</style>
<header>Trade<span>Swift</span></header>
<main><h1>Relatório de análise</h1></main>
<script type="application/json" id="figures">${payload}</script>
<script>/* ${license.replaceAll('*/', '* /')} */
${plotly.replace(/<\/script/gi, '<\\/script')}</script>
<script>
const figures = JSON.parse(document.getElementById('figures').textContent)
figures.forEach(({data, layout}, i) => {
  const card = document.createElement('section')
  document.querySelector('main').append(card)
  const heading = document.createElement('div')
  heading.className = 'heading'
  const title = document.createElement('h2')
  title.textContent = layout.title?.text || (typeof layout.title === 'string' && layout.title) || 'Gráfico ' + (i + 1)
  heading.append(title)
  if (layout.meta && Object.hasOwn(layout.meta, 'auc')) {
    const metric = document.createElement('strong')
    const auc = layout.meta.auc
    metric.textContent = 'AUC ' + (Number.isFinite(auc) ? auc.toFixed(4) : 'indefinida')
    heading.append(metric)
    layout.legend = {orientation: 'h', x: 0, y: -0.22}
    layout.margin = {l: 62, r: 24, b: 100, t: 36}
  }
  const chart = document.createElement('div')
  chart.className = 'chart'
  card.append(heading, chart)
  delete layout.title
  delete layout.width
  delete layout.height
  layout.autosize = true
  Plotly.newPlot(chart, data, layout, {responsive: true, displaylogo: false})
})
</script>
</html>
`, {flag: 'wx'})
console.log(resolve(output))
