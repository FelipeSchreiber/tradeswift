import assert from 'node:assert/strict'
import { spawnSync } from 'node:child_process'
import { mkdtempSync, readFileSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { test } from 'node:test'
import { parse } from 'csv-parse/sync'
import { indicatorChart } from './indicator-charts.mjs'

const fixture = 'tests/fixtures/indicator-signals'
const read = file => parse(readFileSync(file), {columns: true})
const command = process.env.JAVA_INDICATORS === '1'
  ? ['java', '-cp', 'target/classes:target/quarkus-app/lib/main/*:target/quarkus-app/lib/boot/*',
     'com.tradeswift.indicators.IndicatorSignals']
  : ['build/indicator-signals']

test('all nine CLI outputs match pandas and chart the last 84 dates', t => {
  const dir = mkdtempSync(join(tmpdir(), 'tradeswift-signals-'))
  t.after(() => rmSync(dir, {recursive: true, force: true}))
  const output = join(dir, 'results')
  const run = asset => spawnSync(command[0], [...command.slice(1), asset, fixture + '/prices.csv', output],
    {encoding: 'utf8'})
  assert.notEqual(run('../bad').status, 0)
  const result = run('di')
  assert.equal(result.status, 0, result.stderr)
  assert.notEqual(run('di').status, 0, 'will not overwrite a previous batch')

  const reference = read(fixture + '/signals.csv')
  const dates = read(fixture + '/prices.csv').map(row => row.date)
  const returns = read(fixture + '/returns.csv')
  assert.equal(returns.length, 340)
  const charts = {}
  assert.equal(Object.keys(reference[0]).length, 9)
  for (const kind of Object.keys(reference[0])) {
    const file = join(output, 'di_' + kind + '_signals.csv')
    const rows = read(file)
    assert.deepEqual(rows.map(row => row.date), dates)
    assert.deepEqual(rows.map(row => row.signal === '' ? null : Number(row.signal)),
      reference.map(row => row[kind] === '' ? null : Number(row[kind])), kind)
    const indicator = kind === 'ma_slow' ? 'ma_cross' : kind
    const name = 'di_' + indicator
    const strategy = JSON.parse(readFileSync(join(output, 'objetos_portfolio', name + '_strategy.json')))
    assert.equal(strategy.name, name)
    assert.equal(strategy.indicator, indicator)
    assert.equal(strategy.asset, 'di')
    assert.deepEqual(strategy.params, {})
    assert.deepEqual(strategy.portfolio.metadata, {asset: 'di', indicator})
    assert.equal(strategy.portfolio.name, name)
    assert.equal(strategy.portfolio.data.length, returns.length)
    assert.equal(strategy.signals.length, returns.length)
    for (const [i, point] of strategy.portfolio.data.entries()) {
      assert.equal(point.date, returns[i].date)
      assert.ok(Number.isFinite(point.returns) && Math.abs(point.returns - Number(returns[i][kind])) < 1e-12)
      assert.equal(strategy.signals[i].date, point.date)
      assert.equal(strategy.signals[i].C, Number(rows[i].C))
      assert.equal(strategy.signals[i].signal, rows[i].signal === '' ? null : Number(rows[i].signal))
    }
    const chart = charts[kind] = indicatorChart(file)
    assert.equal(chart.data[0].type, 'candlestick')
    assert.deepEqual(chart.data[0].x, dates.slice(-84))
    assert.deepEqual(chart.data[0].close, rows.slice(-84).map(row => Number(row.C)))
    for (const trace of chart.data.slice(1)) assert.equal(trace.y.length, 84)
  }
  assert.equal(charts.macd.data.at(-1).type, 'bar')
  assert.equal(charts.bb.data.at(-1).y.at(-1),
    Number(read(join(output, 'di_bb_signals.csv')).at(-1).bb_signal) * 100)
  assert.deepEqual(charts.rsi.layout.shapes.map(line => line.y0), [70, 30, 50])
  assert.deepEqual(charts.cci.layout.shapes.map(line => line.y0), [100, -100])
  assert.equal(charts.ichimoku.data[5].fill, 'tonexty')
  assert.equal(charts.stoch.data.at(-1).yaxis, 'y3')
  assert.equal(charts.adx.data.at(-1).yaxis, 'y3')
  assert.equal(charts.ma_slow.data[4].name, 'MM 200')
  for (let i = 0; i < 84; ++i) {
    const [up, down] = charts.psar.data.slice(1, 3)
    assert.notEqual(up.y[i] === null, down.y[i] === null)
  }
})

test('standalone price, correlation and determinant charts preserve full history and gaps', () => {
  assert.equal(indicatorChart(fixture + '/prices.csv').data[0].x.length, 340)
  const det = indicatorChart('tests/fixtures/determinant-workflow/rolling_determinant-reference.csv')
  assert.equal(det.data[0].y[0], null)
  const corr = indicatorChart('tests/fixtures/ewma-correlation-workflow/reference.csv')
  assert.equal(corr.data[0].type, 'scatter')
  assert.deepEqual(corr.data[2].y.slice(0, 3), [null, 0, 0.1987990147632374])
  assert.equal(corr.data[1].y[0], corr.data[0].y.reduce((a, b) => a + b, 0) / corr.data[0].y.length)
  assert.deepEqual(corr.layout.shapes.map(line => line.yref), ['y', 'y2'])
})
