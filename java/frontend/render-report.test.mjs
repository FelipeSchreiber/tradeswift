import assert from 'node:assert/strict'
import { spawnSync } from 'node:child_process'
import { mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { test } from 'node:test'
import { fileURLToPath } from 'node:url'

test('offline report preserves figures, escapes markup and protects existing files', t => {
  const dir = mkdtempSync(join(tmpdir(), 'tradeswift-report-'))
  t.after(() => rmSync(dir, {recursive: true, force: true}))
  const input = join(dir, 'roc.json')
  const output = join(dir, 'report.html')
  const render = () => spawnSync(process.execPath, [
    fileURLToPath(new URL('./render-report.mjs', import.meta.url)), output, input, input,
  ], {encoding: 'utf8'})
  writeFileSync(input, '{}')
  assert.match(render().stderr, /Expected Plotly/)
  const figure = {
    data: [{x: [0, 1], y: [0, 1]}],
    layout: {title: '</script><b>DI</b>', meta: {auc: 0.5}},
  }
  writeFileSync(input, JSON.stringify(figure))
  const result = render()
  assert.equal(result.status, 0, result.stderr)
  const html = readFileSync(output, 'utf8')
  assert.doesNotMatch(html, /<script src=|<b>DI<\/b>/)
  const payload = html.match(/id="figures">(.+?)<\/script>/)[1]
  assert.deepEqual(JSON.parse(payload), [figure, figure])
  assert.match(render().stderr, /EEXIST/)
})
