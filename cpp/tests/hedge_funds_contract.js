const assert = require('node:assert/strict');
const {spawn} = require('node:child_process');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');

const root = fs.mkdtempSync(path.join(os.tmpdir(), 'tradeswift-aum-'));
const data = path.join(root, 'data');
const processors = path.join(data, 'processors');
const funds = path.join(processors, 'funds');
const csv = path.join(funds, 'index_master_aum_weighted_pct.csv');
fs.mkdirSync(funds, {recursive: true});
const port = Number(process.env.HEDGE_FUNDS_TEST_PORT || 18129);
const target = `http://127.0.0.1:${port}`;
const endpoint = '/api/hedge-funds/aum-time-series';
const env = {...process.env, PORT: String(port)};
delete env.TRADESWIFT_HEDGE_FUNDS_DIRECTORY;
const child = spawn(path.resolve(process.argv[2] || './build/tradeswift-api'), [], {
  cwd: root, env, stdio: 'ignore'
});

async function request(base, suffix = '', options = {}) {
  const response = await fetch(base + endpoint + suffix, {redirect: 'manual', ...options});
  const text = await response.text();
  return {status: response.status, headers: response.headers,
    body: response.headers.get('content-type')?.includes('json') ? JSON.parse(text) : text};
}
async function route(path, options = {}) {
  const response = await fetch(target + path, {redirect:'manual', ...options});
  const text=await response.text();
  return {status:response.status,headers:response.headers,
    body:response.headers.get('content-type')?.includes('json')?JSON.parse(text):text};
}

async function main() {
  let ready = false;
  for (let i = 0; i < 100; ++i) {
    try { if ((await request(target)).status === 200) { ready = true; break; } } catch {}
    await new Promise(resolve => setTimeout(resolve, 100));
  }
  assert.ok(ready, 'server failed to start');
  const empty = {title: 'Quant Sector AUM', series: {}};
  assert.deepEqual((await request(target)).body, empty);
  fs.writeFileSync(csv, 'DT_COMPTC,other\n2024-01-01,3\n');
  assert.deepEqual((await request(target)).body, empty);
  fs.writeFileSync(csv, 'DT_COMPTC,VL_PATRIM_LIQ\n');
  assert.deepEqual((await request(target)).body, empty);
  fs.writeFileSync(csv, ',DT_COMPTC,VL_PATRIM_LIQ\n0,2024-01-03,1500000000\n1,2024-01-02,2000000000\n2,2024-01-04,500000000\n\n');
  const actual = await request(target);
  assert.equal(actual.status, 200);
  assert.deepEqual(actual.body, {title: 'Quant Sector AUM Over Time', series: {
    AUM: {dates: ['2024-01-02', '2024-01-03', '2024-01-04'], values: [2, 1.5, 0.5]}
  }});
  if (process.env.REFERENCE_AUM_URL)
    assert.deepEqual(actual.body, (await request(process.env.REFERENCE_AUM_URL)).body);
  const redirect = await request(target, '/?x=1', {method: 'POST'});
  assert.equal(redirect.status, 307);
  assert.equal(new URL(redirect.headers.get('location')).pathname, endpoint);
  assert.equal(new URL(redirect.headers.get('location')).search, '?x=1');
  const method = await request(target, '', {method: 'POST'});
  assert.equal(method.status, 405);
  assert.equal(method.headers.get('allow'), 'GET');
  fs.writeFileSync(csv, 'DT_COMPTC,VL_PATRIM_LIQ\n2023-02-29,1000\n');
  assert.equal((await request(target)).status, 500);
  fs.writeFileSync(csv, 'DT_COMPTC,VL_PATRIM_LIQ\n2024-01-02,not-a-number\n');
  assert.equal((await request(target)).status, 500);

  const base='/api/hedge-funds';
  assert.deepEqual((await route(base+'/fund-table')).body,{title:'Fund Table',data:[]});
  for(const [path,title] of [['top-quant-funds','Top Quant Funds'],['selected-quant-funds','Selected Quant Funds'],['all-quant-funds','All Quant Funds'],['industry-funds','Industry Funds']])
    assert.deepEqual((await route(`${base}/${path}`)).body,{title,series:{}});

  fs.writeFileSync(path.join(funds,'cdi_quant_feeder_funds.csv'),
    'CNPJ_FUNDO,DT_COMPTC,VL_PATRIM_LIQ,nome_fundo_42000\nA,2024-01-01,1000000000,Fund A\nA,2024-01-02,2000000000,Fund A\nB,2024-01-02,1000000000,Fund B\nC,2024-01-02,-1,Fund C\n');
  assert.deepEqual((await route(base+'/fund-table')).body,{title:'Active Quant Funds',data:[
    {cnpj:'A',name:'Fund A',aum_mm:2000,pct_total:66.67},
    {cnpj:'B',name:'Fund B',aum_mm:1000,pct_total:33.33}
  ]});
  fs.writeFileSync(path.join(funds,'top_funds_quant.csv'),
    'fund_name,DT_COMPTC,same_base_VL_QUOTA\nAlpha,2024-01-02,1.1\nAlpha,2024-01-01,1.0\n');
  fs.writeFileSync(path.join(funds,'cdi_data.csv'),
    'data_90200,indice_di_90200\n2024-01-02,1.2\n2024-01-01,1.0\n');
  assert.deepEqual((await route(base+'/top-quant-funds')).body,{title:'Top Quant Funds Performance',series:{
    Alpha:{dates:['2024-01-01','2024-01-02'],values:[1.0,1.1]},
    CDI:{dates:['2024-01-01','2024-01-02'],values:[1.0,1.2]}
  }});
  console.log('Hedge-fund table and performance routes, AUM loading, errors and routing passed');
}

main().catch(error => { console.error(error); process.exitCode = 1; })
  .finally(() => {
    child.kill('SIGTERM');
    if (fs.existsSync(funds)) for (const file of fs.readdirSync(funds)) fs.unlinkSync(path.join(funds,file));
    fs.rmdirSync(funds);
    fs.rmdirSync(processors);
    fs.rmdirSync(data);
    fs.rmdirSync(root);
  });
