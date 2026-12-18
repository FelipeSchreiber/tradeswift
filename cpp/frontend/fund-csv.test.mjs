import assert from 'node:assert/strict'
import { execFile } from 'node:child_process'
import { mkdtempSync, readFileSync, rmSync, writeFileSync, utimesSync } from 'node:fs'
import { createServer } from 'node:http'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { test } from 'node:test'
import { promisify } from 'node:util'
import { parse } from 'csv-parse/sync'

const command = process.env.JAVA_INDICATORS === '1'
  ? ['java', '-cp', 'target/classes:target/quarkus-app/lib/main/*:target/quarkus-app/lib/boot/*',
     'com.tradeswift.funds.FundCsv']
  : ['build/fund-csv']
const run = (...args) => promisify(execFile)(command[0], [...command.slice(1), ...args])

test('daily CSV cache refreshes stale data and preserves the previous file on error', async t => {
  const root = mkdtempSync(join(tmpdir(), 'ts-csv-'))
  t.after(() => rmSync(root, {recursive: true, force: true}))
  const output = join(root, 'selection.csv')
  const selector = join(root, 'ids.csv')
  const input = join(root, 'data.csv')
  const args = [input, 'CNPJ_FUNDO', selector, 'cnpj', output]
  writeFileSync(input, 'CNPJ_FUNDO,name\n001,"Fund, A"\n01,B\n001,C\n')
  writeFileSync(selector, 'cnpj\n001\n001\n')
  await run('cached-filter', ...args)
  const first = readFileSync(output)
  assert.deepEqual(parse(first), [['CNPJ_FUNDO','name'],['001','Fund, A'],['001','C']])
  writeFileSync(selector, 'cnpj\n01\n')
  await run('cached-filter', ...args)
  assert.deepEqual(first, readFileSync(output))
  utimesSync(output, 1, 1)
  await run('cached-filter', ...args)
  const last = readFileSync(output)
  assert.deepEqual(parse(last), [['CNPJ_FUNDO','name'],['01','B']])
  writeFileSync(input, 'CNPJ_FUNDO,name\n01\n')
  await assert.rejects(run('filter', ...args))
  assert.deepEqual(last, readFileSync(output))
})

test('dated CVM directory selects the newest CSV and handles a missing file', async t => {
  const root = mkdtempSync(join(tmpdir(), 'ts-cvm-'))
  const output = join(root, 'latest.csv')
  const requests = []
  const server = createServer((req, res) => {
    requests.push(req.url)
    if (req.url === '/data/') res.end('<a href="fund_2025-11-20.csv">new</a><a href="fund_2024-12-31.csv">old</a>')
    else if (req.url === '/data/fund_2025-11-20.csv') res.end('id;name\n01;"Fund; X"\n')
    else if (req.url === '/invalid/') res.end('<a href="fund_2025-02-31.csv">bad date</a>')
    else if (req.url === '/empty/') res.end('<a href="other.zip">archive</a>')
    else if (req.url === '/missing/') res.end('<a href="2025-01-01.csv">file</a>')
    else { res.writeHead(404); res.end() }
  })
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve))
  t.after(() => { server.close(); rmSync(root, {recursive: true, force: true}) })
  const base = 'http://127.0.0.1:' + server.address().port
  await run('latest', base + '/data', output)
  assert.deepEqual(requests, ['/data/', '/data/fund_2025-11-20.csv'])
  await assert.rejects(run('latest', base + '/empty/', output))
  await assert.rejects(run('latest', base + '/missing/', output))
  await assert.rejects(run('latest', base + '/invalid/', output))
  assert.ok(!requests.includes('/invalid/fund_2025-02-31.csv'))
  assert.deepEqual(parse(readFileSync(output)), [['id','name'],['01','Fund; X']])
})
