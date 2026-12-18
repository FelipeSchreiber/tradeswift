const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const os = require('node:os')
const {spawnSync} = require('node:child_process')
const input = 'tests/fixtures/forecast-side'
const output = fs.mkdtempSync(path.join(os.tmpdir(), 'ts-forecast-'))
try {
  const run = spawnSync(process.argv[2], [input, output, 'di'], {encoding:'utf8', env:{...process.env,OMP_NUM_THREADS:'1'}})
  assert.equal(run.status, 0, run.stderr)
  assert.deepEqual(JSON.parse(run.stdout).di, JSON.parse(fs.readFileSync(input+'/expected/scores.json')))
  const name = '/market_forecast_di.csv'
  assert.equal(fs.readFileSync(output+name, 'utf8'), fs.readFileSync(input+'/expected'+name, 'utf8'))
  assert.ok(fs.statSync(output+'/model_di.ubj').size > 0)
  fs.mkdirSync(output+'/gathered_data')
  fs.mkdirSync(output+'/price_data')
  fs.writeFileSync(output+'/gathered_data/di_x_data.csv', 'date,x\nA,1\nB,1\nC,1\n')
  fs.writeFileSync(output+'/price_data/returns_data_di.csv', 'date,return\nA,1\nB,1\nC,-1\n')
  const invalid = spawnSync(process.argv[2], [output, output, 'di'], {encoding:'utf8'})
  assert.equal(invalid.status, 2)
  assert.match(invalid.stderr, /constant feature/)
  console.log('Forecast 5/10-fold scores, holdout and 71 out-of-fold signals match sklearn and XGBoost')
} finally {
  fs.rmSync(output,{recursive:true,force:true})
}
