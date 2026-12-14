import assert from 'node:assert/strict'
import { spawnSync } from 'node:child_process'
import { mkdtempSync, readFileSync, rmSync, writeFileSync, cpSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { test } from 'node:test'
import { indicatorChart } from './indicator-charts.mjs'

const command = process.env.JAVA_INDICATORS === '1'
  ? ['java', '-cp', 'target/classes:target/quarkus-app/lib/main/*:target/quarkus-app/lib/boot/*',
     'com.tradeswift.indicators.CorrelationReport']
  : ['build/correlation-report']

test('correlation report matches Python across holidays, missing closes and duplicate dates', t => {
  const root = mkdtempSync(join(tmpdir(), 'ts-correlation-'))
  t.after(() => rmSync(root, {recursive: true, force: true}))
  const input = join(root, 'input')
  cpSync('tests/fixtures/correlation-report', input, {recursive: true})
  const run = () => spawnSync(command[0], [...command.slice(1), input, root], {encoding: 'utf8'})
  const result = run()
  assert.equal(result.status, 0, result.stderr)
  const reference = JSON.parse(readFileSync(join(input, 'expected.json')))
  for (const [file, rows] of Object.entries(reference)) {
    const {data} = indicatorChart(join(root, file))
    assert.equal(data[0].x.length, rows.length)
    rows.forEach(([date, ...values], i) => {
      assert.equal(data[0].x[i], date)
      values.forEach((v, col) => {
        const actual = data[col].y[i]
        if (v === null) assert.equal(actual, null)
        else assert.ok(Number.isFinite(actual) && Math.abs(v - actual) < 1e-11, file + ' ' + date)
      })
    })
  }
  writeFileSync(join(input, 'price_data_di.csv'), 'date,C\n2025-02-31,100\n')
  assert.notEqual(run().status, 0)
  for (const [key, title] of [['signal','Sinal'], ['EquityCurve','Curva de capital']]) {
    const path = join(root, key + '.csv')
    writeFileSync(path, 'date,' + key + '\n2025-02-28,1\n2025-03-03,2\n')
    const {data} = indicatorChart(path)
    assert.equal(data[0].name, title)
    assert.deepEqual(data[0].y, [1, 2])
  }
})
