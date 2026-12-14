import assert from 'node:assert/strict'
import { spawnSync } from 'node:child_process'
import { mkdtempSync, readFileSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { test } from 'node:test'
import { parse } from 'csv-parse/sync'
import { indicatorChart } from './indicator-charts.mjs'

const command = process.env.JAVA_INDICATORS === '1'
  ? ['java', '-cp', 'target/classes:target/quarkus-app/lib/main/*:target/quarkus-app/lib/boot/*',
     'com.tradeswift.funds.QuantAumReport']
  : ['build/quant-aum-report']

test('all-benchmark AUM preserves fund IDs and cuts off at liquidation, including cached input', t => {
  const root = mkdtempSync(join(tmpdir(), 'ts-aum-'))
  t.after(() => rmSync(root, {recursive: true, force: true}))
  const input = 'tests/fixtures/aum-report'
  const run = (...args) => spawnSync(command[0], [...command.slice(1), ...args], {encoding: 'utf8'})
  const first = run(join(input, 'combined.csv'), root, join(input, 'registry.csv'))
  assert.equal(first.status, 0, first.stderr)
  const cache = join(root, 'all_quant_funds_aum.csv')
  assert.equal(parse(readFileSync(cache)).length, 9)
  const replay = run(cache, join(root, 'replay'))
  assert.equal(replay.status, 0, replay.stderr)
  for (const file of ['quant_hedge_funds_aum.csv', 'quant_hedge_funds_aum_by_fund.csv']) {
    const read = path => parse(readFileSync(join(path, file)), {columns: true})
    const expected = read(join(input, 'expected'))
    const actual = read(root)
    assert.deepEqual(actual, read(join(root, 'replay')))
    assert.equal(actual.length, expected.length)
    expected.forEach((row, i) => {
      for (const [key, text] of Object.entries(row)) {
        const value = actual[i][key]
        if (key === 'CNPJ_FUNDO' || !text || !Number.isFinite(Number(text))) assert.equal(value, text)
        else assert.ok(value !== '' && Math.abs(Number(value) - Number(text)) < 1e-7, key)
      }
    })
    const trace = indicatorChart(join(root, file)).data[0]
    assert.deepEqual(trace.y, expected.map(row => Number(row.Total_AUM ?? row.Unique_Days)))
  }
  const original = readFileSync(cache)
  assert.notEqual(run(cache, root, join(input, 'registry.csv')).status, 0)
  assert.deepEqual(readFileSync(cache), original)
})
