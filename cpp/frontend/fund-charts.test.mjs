import assert from 'node:assert/strict'
import { spawnSync } from 'node:child_process'
import { mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { test } from 'node:test'
import { comparisonChart, fundTable, navChart } from './fund-charts.mjs'

const command = process.env.JAVA_INDICATORS === '1'
  ? ['java', '-cp', 'target/classes:target/quarkus-app/lib/main/*:target/quarkus-app/lib/boot/*',
     'com.tradeswift.funds.FundComparison']
  : ['build/fund-comparison']

test('fund and index comparisons reproduce pandas risk, performance and information ratios', t => {
  const root = mkdtempSync(join(tmpdir(), 'ts-comparison-'))
  t.after(() => rmSync(root, {recursive: true, force: true}))
  const input = 'tests/fixtures/fund-comparison'
  const run = file => spawnSync(command[0], [...command.slice(1), file], {encoding: 'utf8'})
  const result = run(join(input, 'input.json'))
  assert.equal(result.status, 0, result.stderr)
  const report = JSON.parse(result.stdout)
  const expected = JSON.parse(readFileSync(join(input, 'expected.json')))
  assert.equal(report.metrics.length, expected.length)
  expected.forEach((metrics, i) => {
    for (const [key, value] of Object.entries(metrics)) {
      assert.ok(Math.abs(report.metrics[i][key] - value) < 1e-10, key)
    }
  })
  const {data} = comparisonChart(report)
  assert.equal(data.length, 7)
  assert.equal(data[1].x.length, 20)
  assert.equal(data[2].x.length, 19)
  assert.equal(data[5].type, 'table')
  assert.equal(data[6].cells.values[1][0], '1.86')
  report.series.length = 2
  report.metrics.length = 2
  for (const trace of comparisonChart(report).data.slice(0, 3)) assert.equal(trace.x.length, 19)
  report.cdi.shift()
  const invalid = join(root, 'missing.json')
  writeFileSync(invalid, JSON.stringify(report))
  const failed = run(invalid)
  assert.notEqual(failed.status, 0)
  assert.match(failed.stderr, /CDI/)
})

test('fund plots use the last active AUM and include the CDI curve', () => {
  const row = (name, day, aum, closed = '') => ({
    nome_fundo_simples_42000: name, DT_COMPTC: day, VL_PATRIM_LIQ: aum, liquidacao_fundo_42000: closed
  })
  const table = fundTable([row('A', '2025-01-01', 1e6), row('A', '2025-01-02', 3e6),
     row('B', '2025-01-01', 5e6), row('C', '2025-01-01', 6e6, '2025-01-02')], 'funds')
  assert.deepEqual(table.data[0].cells.values, [['B', 'A'], [5, 3], ['62%', '38%']])
  const chart = navChart([{fund_name:'ASQ Capital', DT_COMPTC:'2025-01-01', same_base_VL_QUOTA:0.15}],
    [{data_90200:'2025-01-01', same_base_indice_di_90200:0.01}], 'Performance')
  assert.deepEqual(chart.data.map(trace => trace.y), [[.01], [.15]])
})
