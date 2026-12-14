const assert = require('node:assert/strict');
const {spawn} = require('node:child_process');
const crypto = require('node:crypto');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const http = require('node:http');

const root = fs.mkdtempSync(path.join(os.tmpdir(), 'tradeswift-ckan-'));
const ckan = path.join(root, 'ckan');
const dataset = path.join(ckan, 'acme', 'sample');
fs.mkdirSync(dataset, {recursive:true});
fs.writeFileSync(path.join(ckan, 'catalog.json'), JSON.stringify({updated:'2024-01-03T00:00:00+00:00', datasets:[{
  id:'acme/sample', name:'sample', title:'Sample', owner_org:'acme', version:'1.0.0', keywords:['test'], resources:['bars']
}]}));
fs.writeFileSync(path.join(dataset, 'datapackage.json'), JSON.stringify({name:'sample', resources:[{
  name:'bars', path:'bars.csv', format:'csv', bytes:42, rowcount:3,
  schema:{fields:[{name:'date'},{name:'value'}],primaryKey:['date']}
}]}));
fs.writeFileSync(path.join(dataset, 'bars.csv'), 'date,value\n2024-01-01,1\n2024-01-02,\n2024-01-03,3\n');

const port = Number(process.env.DATA_CATALOG_TEST_PORT || 18131);
const target = `http://127.0.0.1:${port}`;
let paginationRequests = 0;
const candles = [[1704067200000,'100.0','110.0','90.0','105.0','5.0',1704153599999,'500.0',10,'2.0','200.0','0'],
  [1704153600000,'105.0','115.0','100.0','110.0','6.0',1704239999999,'660.0',11,'3.0','330.0','0'],
  [1704240000000,'110.0','120.0','105.0','115.0','7.0',1704326399999,'805.0',12,'4.0','460.0','0']];
const upstream = http.createServer((request, response) => {
  const query = new URL(request.url, 'http://localhost').searchParams;
  if (query.get('symbol') === 'PAGEUSDT') {
    paginationRequests++;
    const base = 1704067200000;
    const makeCandle = (i, price) => {
      const open = base + i * 60_000;
      return [open,`${price}.0`,`${price + 1}.0`,`${price - 1}.0`,`${price}.0`,'1.0',open + 59_999,'1.0',1,'0.5','0.5','0'];
    };
    const page = paginationRequests === 1
      ? Array.from({length:1000}, (_,i) => makeCandle(i, i + 1))
      : [makeCandle(999, 9999), makeCandle(1000, 1001)];
    response.writeHead(200, {'content-type':'application/json'});
    response.end(JSON.stringify(page));
    return;
  }
  response.writeHead(200, {'content-type':'application/json'});
  response.end(JSON.stringify(candles));
});
const upstreamReady = new Promise(resolve => upstream.listen(0, '127.0.0.1', resolve));
let child;

async function request(route, options={}) {
  const response = await fetch(target + route, {redirect:'manual', ...options});
  const text = await response.text();
  return {status:response.status, headers:response.headers,
    body:response.headers.get('content-type')?.includes('json') ? JSON.parse(text) : text};
}

async function main() {
  await upstreamReady;
  const upstreamAddress = upstream.address();
  const env = {...process.env, PORT:String(port), TRADESWIFT_CKAN_DIR:ckan,
    TRADESWIFT_BINANCE_API:`http://127.0.0.1:${upstreamAddress.port}`};
  child = spawn(path.resolve(process.argv[2] || './build/tradeswift-api'), [], {cwd:root, env, stdio:'ignore'});
  try {
    let ready = false;
    for (let i=0;i<100;i++) {
      try { if ((await request('/api/health')).status === 200) { ready=true; break; } } catch {}
      await new Promise(resolve => setTimeout(resolve, 100));
    }
    assert.ok(ready, 'C++ server failed to start');

    const catalog = await request('/api/data/catalog');
    assert.equal(catalog.status, 200);
    assert.deepEqual(catalog.body.stats, {n_datasets:1,n_resources:1,n_orgs:1,total_bytes:42,total_rows:3,by_org:{acme:1}});
    assert.equal(catalog.body.datasets[0].resources[0].n_fields, 2);
    assert.deepEqual(catalog.body.datasets[0].resources[0].primary_key, ['date']);

    assert.deepEqual((await request('/api/data/dataset/acme/sample')).body.name, 'sample');
    const preview = await request('/api/data/dataset/acme/sample/resource/bars/preview?limit=2');
    assert.equal(preview.status, 200);
    assert.deepEqual(preview.body.columns, ['date','value']);
    assert.deepEqual(preview.body.rows, [['2024-01-01',1],['2024-01-02',null]]);
    assert.equal(preview.body.rowcount, 3);
    assert.equal(preview.body.preview_rows, 2);
    assert.equal((await request('/api/data/dataset/acme/sample/resource/bars/preview?limit=501')).status, 422);
    assert.equal((await request('/api/data/dataset/acme/sample/resource/missing/preview')).status, 404);
    assert.equal((await request('/api/data/dataset/missing/dataset')).status, 404);
    const redirect = await request('/api/data/dataset/acme/sample/');
    assert.equal(redirect.status, 307);
    assert.equal(new URL(redirect.headers.get('location')).pathname, '/api/data/dataset/acme/sample');
    assert.equal((await request('/api/data/catalog', {method:'POST'})).status, 405);

    fs.writeFileSync(path.join(dataset, 'bars.json'), '[{"x":1},{"x":2}]');
    fs.writeFileSync(path.join(dataset, 'bars.ndjson'), '{"x":1}\n{"x":2}\n');
    fs.writeFileSync(path.join(dataset, 'latin.csv'), 'name,value\nação,1\nSão Paulo,2\n', 'latin1');
    const packagePath = path.join(dataset, 'datapackage.json');
    fs.writeFileSync(packagePath, JSON.stringify({resources:[
      {name:'json',path:'bars.json',format:'json',rowcount:2},
      {name:'latin',path:'latin.csv',format:'csv',encoding:'ISO-8859-1',rowcount:2},
      {name:'records',path:'bars.json',format:'ndjson',rowcount:2},
      {name:'ndjson',path:'bars.ndjson',format:'ndjson',rowcount:2},
      {name:'broken',path:'bars.csv',format:'parquet',rowcount:3},
      {name:'unsupported',path:'bars.csv',format:'unknown',rowcount:3}
    ]}));
    assert.deepEqual((await request('/api/data/dataset/acme/sample/resource/json/preview')).body.rows, [[1],[2]]);
    assert.deepEqual((await request('/api/data/dataset/acme/sample/resource/ndjson/preview')).body.rows, [[1],[2]]);
    assert.deepEqual((await request('/api/data/dataset/acme/sample/resource/records/preview?limit=1')).body,
      {columns:['x'],rows:[[1]],rowcount:2,preview_rows:1});
    assert.deepEqual((await request('/api/data/dataset/acme/sample/resource/latin/preview')).body.rows,
      [['ação',1],['São Paulo',2]]);
    assert.equal((await request('/api/data/dataset/acme/sample/resource/unsupported/preview')).status, 400);
    assert.equal((await request('/api/data/dataset/acme/sample/resource/broken/preview')).status, 500);

    for (const invalidBody of [null, {symbol:null}, {interval:2}, {start:7}, {limit:2.5}]) {
      const invalid = await request('/api/data/ingest/binance', {method:'POST',
        headers:{'content-type':'application/json'}, body:JSON.stringify(invalidBody)});
      assert.equal(invalid.status, 422, JSON.stringify(invalidBody));
    }

    const ingest = await request('/api/data/ingest/binance', {method:'POST',
      headers:{'content-type':'application/json'}, body:JSON.stringify({symbol:'BTCUSDT',interval:'1d',limit:2})});
    assert.equal(ingest.status, 200, JSON.stringify(ingest.body));
    assert.equal(ingest.body.rows, 2);
    assert.equal(ingest.body.coverage_start, '2024-01-02 00:00:00+00:00');
    assert.equal(ingest.body.coverage_end, '2024-01-03 00:00:00+00:00');
    assert.ok(fs.existsSync(ingest.body.datapackage));
    const packageJson = JSON.parse(fs.readFileSync(ingest.body.datapackage, 'utf8'));
    assert.equal(packageJson.resources[0].rowcount, 2);
    const expectedCsv = 'symbol,interval,open_time,open,high,low,close,volume,close_time,quote_volume,trades,taker_buy_base,taker_buy_quote\n'
      + 'BTCUSDT,1d,2024-01-02 00:00:00+00:00,105.0,115.0,100.0,110.0,6.0,2024-01-02 23:59:59.999000+00:00,660.0,11,3.0,330.0\n'
      + 'BTCUSDT,1d,2024-01-03 00:00:00+00:00,110.0,120.0,105.0,115.0,7.0,2024-01-03 23:59:59.999000+00:00,805.0,12,4.0,460.0\n';
    const resourceFile = path.join(path.dirname(ingest.body.datapackage), packageJson.resources[0].path);
    const csvBytes = fs.readFileSync(resourceFile);
    assert.equal(csvBytes.toString('utf8'), expectedCsv);
    assert.equal(packageJson.resources[0].hash, 'sha256:' + crypto.createHash('sha256').update(expectedCsv, 'utf8').digest('hex'));
    assert.equal(packageJson.resources[0].hash, 'sha256:2438fbf6d2284170b5971d9aba3379b5de8ab111d920baef33f68fa018d2ed3b');
    assert.equal(packageJson.resources[0].schema.fields[2].type, 'datetime');
    assert.equal(packageJson.resources[0].schema.fields[10].type, 'integer');
    assert.equal(packageJson.extras.coverage_start, '2024-01-02');
    assert.equal(packageJson.extras.coverage_end, '2024-01-03');
    const catalogAfterIngest = await request('/api/data/catalog');
    assert.equal(catalogAfterIngest.body.stats.n_datasets, 2);
    const ingestedPreview = await request('/api/data/dataset/binance/binance-btcusdt-1d/resource/btcusdt-1d/preview');
    assert.equal(ingestedPreview.status, 200);
    assert.equal(ingestedPreview.body.preview_rows, 2);

    const paginated = await request('/api/data/ingest/binance', {method:'POST',
      headers:{'content-type':'application/json'}, body:JSON.stringify({symbol:'PAGEUSDT',interval:'1m',limit:1001})});
    assert.equal(paginated.status, 200, JSON.stringify(paginated.body));
    assert.equal(paginated.body.rows, 1001);
    assert.equal(paginationRequests, 2);
    const pageCsv = fs.readFileSync(path.join(path.dirname(paginated.body.datapackage), 'pageusdt-1m.csv'), 'utf8');
    assert.ok(pageCsv.includes('2024-01-01 16:39:00+00:00,1000.0,1001.0,999.0,1000.0'));
    assert.ok(pageCsv.includes('2024-01-01 16:40:00+00:00,1001.0,1002.0,1000.0,1001.0'));
    assert.ok(!pageCsv.includes('2024-01-01 16:39:00+00:00,9999.0'));
    console.log('Data catalog, pandas Binance fixture, paginated collection, table previews and route errors passed');
  } finally {
    if (child) child.kill('SIGTERM');
    upstream.close();
    fs.rmSync(root, {recursive:true, force:true});
  }
}

main().catch(error => { console.error(error); process.exitCode=1; });
