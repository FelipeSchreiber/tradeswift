import assert from 'node:assert/strict'
import { spawnSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import { readFileSync, mkdtempSync, rmSync, statSync, mkdirSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { test } from 'node:test'
import { selectionChart } from './forecast-selection.mjs'

const command = process.env.JAVA_INDICATORS === '1'
  ? ['java', '-Xmx512m', '-cp', 'target/classes:target/quarkus-app/lib/main/*:target/quarkus-app/lib/boot/*',
     'com.tradeswift.forecast.ForecastSide']
  : ['build/forecast-side']

function close(actual, expected, tolerance = 1e-7) {
  assert.equal(actual.length, expected.length)
  expected.forEach((v, i) => assert.ok(Math.abs(actual[i] - v) <= tolerance, i + ': ' + actual[i] + ' vs ' + v))
}

for (const mode of ['regression', 'grid-sample', 'grid']) {
  test('XGBoost ' + mode + ' matches the Python direction model', t => {
    const input = 'tests/fixtures/forecast-side'
    const output = mkdtempSync(join(tmpdir(), 'model-selection-'))
    t.after(() => rmSync(output, {recursive: true, force: true}))
    const expected = JSON.parse(readFileSync(input + '/expected/' + mode + '.json'))
    const run = spawnSync(command[0], [...command.slice(1), input, output, 'di', mode], {
      env: {...process.env, OMP_NUM_THREADS: '1'}, encoding: 'utf8', maxBuffer: 4 * 1024 * 1024
    })
    assert.equal(run.status, 0, run.stderr)
    const report = JSON.parse(run.stdout)
    const result = report.di
    const chart = selectionChart(report)
    assert.ok(statSync(join(output, 'model_di.ubj')).size > 0)
    close(result.holdout, expected.holdout)
    if (mode === 'regression') {
      for (const name of ['5', '10', 'signals', 'test_rows']) close(result[name], expected[name])
      close([result.mse], [expected.mse], 1e-6)
      const csv = readFileSync(join(output, 'market_forecast_di.csv'), 'utf8').trim().split('\n')
      assert.equal(csv.shift(), 'date,signal')
      close(csv.map(row => Number(row.split(',')[1])), expected.signals)
      close(chart.data[2].y, expected.line)
    } else {
      assert.deepEqual(result.best, expected.best)
      assert.equal(result.rounds, expected.rounds)
      close(result.depth_scores, expected.depth_scores)
      assert.equal(result.params.length, result.scores.length)
      assert.equal(chart.data.length, 4)
      if (mode === 'grid-sample') close(result.scores, expected.scores, 1e-12)
      else {
        assert.equal(result.scores.length, 8000)
        close(result.scores.filter((_, i) => i % 250 === 0), expected.checked_scores, 1e-12)
        close([result.scores.reduce((a, b) => a + b)], [expected.score_sum], 1e-8)
        // Five folds contain 9 or 10 binary observations, so all mean losses are multiples of 1/450.
        const losses = result.scores.map(s => Math.round(-450 * s)).join(',')
        assert.equal(createHash('sha256').update(losses).digest('hex'), expected.sha256)
        assert.deepEqual(chart.data.map(trace => trace.y.length), [20, 5, 10, 8])
      }
    }
  })
}

test('grid rejects a constant sign even when all raw returns are distinct', t => {
  const root = mkdtempSync(join(tmpdir(), 'ts-invalid-grid-'))
  t.after(() => rmSync(root, {recursive: true, force: true}))
  for (const directory of ['gathered_data','price_data']) mkdirSync(join(root, directory))
  const rows = Array.from({length: 32}, (_, i) => 'day' + i + ',' + (i + 1)).join('\n')
  writeFileSync(join(root, 'gathered_data/di_x_data.csv'), 'date,x\n' + rows)
  writeFileSync(join(root, 'price_data/returns_data_di.csv'), 'date,return\n' + rows)
  const run = spawnSync(command[0], [...command.slice(1), root, root, 'di', 'grid-sample'], {encoding:'utf8'})
  assert.notEqual(run.status, 0)
  assert.match(run.stderr, /constant training target in fold 1/)
})
