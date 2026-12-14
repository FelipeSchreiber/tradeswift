import assert from 'node:assert/strict'
import { chromium } from 'playwright-core'

assert.match(process.env.WEB_PORT || '', /^\d+$/, 'Set WEB_PORT to the local Compose proxy port')
const baseURL = 'http://127.0.0.1:' + process.env.WEB_PORT
const options = '/sinais/calculadora_opcoes/'
const journeys = [
  ['/'],
  ['/avaliacao/1_estrategia', '/api/evaluation/evaluate', '.eval-run-bar button'],
  [options + 'insumos/sim/usdbrl/matriz', '/api/surface'],
  [options + 'interp/sim/usdbrl/smile', '/api/interpolation'],
  [options + 'vol/sim/usdbrl/smile_por_delta', '/api/observed-vol'],
  [options + 'lv/sim/usdbrl', '/api/localvol/surface'],
  [options + 'sim/sim/usdbrl', '/api/simulate', 'button.primary'],
  [options + 'preco', '/api/price', 'button.primary'],
  ['/avaliacao/otimizacao', '/api/portfolio-opt/optimize']
]

const browser = await chromium.launch({executablePath: process.env.CHROME_BIN || undefined, headless: true})
try {
  const page = await browser.newPage({baseURL})
  const errors = []
  page.on('pageerror', e => errors.push(e.message))
  page.on('response', r => {
    if (r.status() >= 400) errors.push(r.status() + ' ' + r.url())
  })
  for (const [route, endpoint, selector] of journeys) {
    const [document, response] = await Promise.all([
      (async () => {
        const document = await page.goto(route, {waitUntil:'domcontentloaded'})
        if (selector) await page.locator(selector).first().click()
        return document
      })(),
      endpoint && page.waitForResponse(r => {
        const url = new URL(r.url())
        return url.origin === baseURL && url.pathname === endpoint
      }, {timeout: 45000})
    ])
    assert.equal(document.status(), 200, route)
    if (endpoint) {
      assert.equal(response.status(), 200, endpoint)
      assert.ok(await response.json(), endpoint)
    }
    await page.waitForFunction(() => document.querySelector('#root')?.innerText.trim().length > 200)
    await page.waitForLoadState('networkidle')
    assert.deepEqual(errors, [], route)
    console.log('Passed', route)
  }
  console.log('Passed', journeys.length, 'browser journeys via', baseURL)
} finally {
  await browser.close()
}
