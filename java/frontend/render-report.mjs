import { decisionTree } from './decision-tree.mjs'
import { readFileSync, writeFileSync } from 'node:fs'
import { extname, resolve } from 'node:path'
import { indicatorChart } from './indicator-charts.mjs'

import { comparisonChart } from './fund-charts.mjs'
import { selectionChart } from './forecast-selection.mjs'

const pdf = process.argv[2] === '--pdf'
const [output, ...files] = process.argv.slice(pdf ? 3 : 2)
if (!output || (!pdf && extname(output).toLowerCase() !== '.html') || !files.length) {
  throw new Error('Usage: npm run report -- <report.html | --pdf directory> <figure.json | signals.csv> [...]')
}

const figures = files.map(file => {
  if (extname(file) === '.csv') return indicatorChart(file)
  if (pdf) throw new Error('PDF mode expects CSV inputs')
  const input = JSON.parse(readFileSync(file, 'utf8'))
  const figure = decisionTree(input) ?? comparisonChart(input) ?? selectionChart(input) ?? input
  if (!Array.isArray(figure?.data) || !figure.data.length ||
      !figure.layout || typeof figure.layout !== 'object' || Array.isArray(figure.layout)) {
    throw new Error('Expected Plotly data and layout in ' + file)
  }
  return figure
})

const bundle = new URL('./node_modules/plotly.js-dist-min/', import.meta.url)
const plotly = readFileSync(new URL('plotly.min.js', bundle), 'utf8')
const license = readFileSync(new URL('LICENSE', bundle), 'utf8')
function reportHtml(charts) {
  const payload = JSON.stringify(charts).replaceAll('<', '\\u003c')

  return `<!doctype html>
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
  @media print {
    header, h1 { display: none }
    main { width: 100%; margin: 0 }
    section { break-inside: avoid; margin: 0; border: 0; padding: 0 }
    .chart { height: 670px }
    .modebar { display: none }
  }
</style>
<header>Trade<span>Swift</span></header>
<main><h1>Relatório de análise</h1></main>
<script type="application/json" id="figures">${payload}</script>
<script>/* ${license.replaceAll('*/', '* /')} */
${plotly.replace(/<\/script/gi, '<\\/script')}</script>
<script>
const figures = JSON.parse(document.getElementById('figures').textContent)
window.reportReady = Promise.all(figures.map(({data, layout}, i) => {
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
  if (Number.isFinite(layout.height) && (layout.grid || data.some(trace => trace.type === 'table'))) {
    chart.style.minHeight = Math.min(3200, layout.height) + 'px'
  }
  delete layout.height
  layout.autosize = true
  return Plotly.newPlot(chart, data, layout, {responsive: true, displaylogo: false})
}))
</script>
</html>
`
}

if (!pdf) {
  writeFileSync(output, reportHtml(figures), {flag: 'wx'})
  console.log(resolve(output))
} else {
  const {chromium} = await import('playwright-core')
  const browser = await chromium.launch({executablePath: process.env.CHROME_BIN})
  try {
    for (const figure of figures) {
      const page = await browser.newPage({offline: true, viewport: {width: 1100, height: 760}})
      await page.emulateMedia({media: 'print'})
      await page.setContent(reportHtml([figure]))
      await page.evaluate(async () => {
        if (!window.reportReady) throw new Error('Plotly failed to initialize')
        await window.reportReady
        await document.fonts.ready
      })
      const path = resolve(output, figure.layout.meta.pdf)
      writeFileSync(path, await page.pdf({width: '1100px', height: '760px', printBackground: true}), {flag: 'wx'})
      await page.close()
      console.log(path)
    }
  } finally {
    await browser.close()
  }
}
