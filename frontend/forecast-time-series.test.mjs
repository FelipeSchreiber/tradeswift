import assert from 'node:assert/strict'
import { spawnSync } from 'node:child_process'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'

const command = process.env.JAVA_INDICATORS === '1'
  ? ['java', '-cp', 'target/classes:target/quarkus-app/lib/main/*:target/quarkus-app/lib/boot/*',
     'com.tradeswift.forecast.ForecastTimeSeries']
  : ['build/forecast-time-series']

test('calendar regression preserves the temporal split, fold scores and all forecasts', () => {
  const expected = JSON.parse(readFileSync('tests/fixtures/xgb-time-series.json'))
  const result = spawnSync(command[0], command.slice(1), {encoding: 'utf8'})
  assert.equal(result.status, 0, result.stderr)
  const {data: [actual, forecast], layout: {meta}} = JSON.parse(result.stdout)
  assert.deepEqual(actual.x, expected.dates)
  assert.deepEqual(forecast.x, expected.dates.slice(80))
  assert.equal(actual.y.length, 100)
  actual.y.forEach((value, i) => assert.ok(Math.abs(value - expected.actual[i]) < 1e-14))
  assert.deepEqual(forecast.y, expected.prediction)
  assert.equal(meta.cv.length, 5)
  meta.cv.forEach((score, i) => assert.ok(Math.abs(score - expected.cv[i]) < 1e-12))
  assert.ok(Math.abs(meta.mean_cv - expected.cv.reduce((a, b) => a + b, 0) / 5) < 1e-12)
  assert.ok(Math.abs(meta.rmse - expected.rmse) < 1e-12)
})
