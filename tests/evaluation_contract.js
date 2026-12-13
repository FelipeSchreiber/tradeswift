// Run with REFERENCE_URL to compare directly with the original API.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const net = require('node:net');
const { spawn } = require('node:child_process');

const port = Number(process.env.EVALUATION_TEST_PORT || 18122);
const target = `http://127.0.0.1:${port}`;
const endpoint = '/api/evaluation/evaluate';
const fixturePath = path.join(__dirname, 'fixtures', 'evaluation.json');
const strategy = returns => ({id: 'synthetic', name: 'Synthetic', model: 'Manual', returns});
const series = (dates, values) => dates.map((date, i) => ({date, return: values[i]}));
const samples = {
  mixed: strategy(series(['2024-12-27','2024-12-30','2025-01-02','2025-01-03'], [.01,-.003,-.005,.002])),
  negative: strategy(series(['2024-01-01','2024-01-02','2024-01-03','2024-01-04'], [-.01,-.02,-.005,-.03])),
  constant: strategy(series(['2024-01-01','2024-01-02','2024-01-03','2024-01-04'], [-.01,-.01,-.01,-.01])),
  short: strategy(series(['2024-01-01','2024-01-02'], [-.01,.02])),
  episodes: strategy(series(['2023-01-01','2023-01-02','2023-01-03','2023-01-04','2023-01-05','2023-01-06','2024-01-01','2024-01-02','2024-01-03','2024-01-04'], [.05,-.03,.05,-.02,.04,-.04,.02,-.02,.03,-.01])),
  year_single: strategy(series(['2023-12-31','2024-01-01','2024-01-02'], [-.01,-.02,.03])),
  numeric_strings: {...strategy([{date:'2024-01-01T00:00:00',ret:'-0.01'}, {date:'2024-01-02',return:'0.02'}]),params:{a:'1.2'}},
  epoch_date: strategy([{date:1704067200000,return:-.01},{date:'2024-01-02T00:00:00.000Z',return:.02}]),
  epoch_inexact: strategy([{date:1704067201,return:-.01},{date:'2024-01-02',return:.02}]),
  midnight_offset: strategy([{date:'2024-01-01T00:00:00.000+05:00',return:-.01},{date:'2024-01-02T00:00',return:.02}]),
  fractional_time: strategy([{date:'2024-01-01T00:00:00.001',return:-.01},{date:'2024-01-02',return:.02}]),
  trailing_datetime: strategy([{date:'2024-01-01T00:00:00Zjunk',return:-.01},{date:'2024-01-02',return:.02}]),
  bad_timezone: strategy([{date:'2024-01-01T00:00:00+99:99',return:-.01},{date:'2024-01-02',return:.02}]),
  duplicate: strategy(series(['2024-01-01','2024-01-01'], [-.01,.02])),
  reversed: strategy(series(['2024-01-02','2024-01-01'], [-.01,.02])),
  invalid_return: strategy(series(['2024-01-01','2024-01-02'], [-1,.02])),
  short_list: strategy([{date:'2024-01-01',return:0}]),
  invalid_date: strategy(series(['2024-02-31','2024-03-01'], [-.01,.02])),
  errors: {id:123, name:null, params:{a:'x'}, returns:[{date:'x',return:'bad',extra:1}]},
  all_positive: strategy(series(['2024-01-01','2024-01-02'], [.01,.02])),
  extra: {...strategy(series(['2024-01-01','2024-01-02'], [-.01,.02])),extra:'x'}
};

async function request(base, input) {
  const res = await fetch(base + endpoint, {method:'POST', headers:{'content-type':'application/json',connection:'close'}, body:JSON.stringify(input)});
  const text = await res.text();
  return {status:res.status, body:res.headers.get('content-type')?.includes('json') ? JSON.parse(text) : text};
}

function compare(actual, expected, at = '$') {
  if (typeof expected === 'number') {
    assert.equal(typeof actual, 'number', at);
    // Independent libc/NumPy evaluation differs in floating-point rounding.
    const tolerance = 1e-10 * Math.max(1, Math.abs(expected));
    assert.ok(Math.abs(actual - expected) <= tolerance, `${at}: ${actual} != ${expected} (tolerance ${tolerance})`);
  } else if (Array.isArray(expected)) {
    assert.ok(Array.isArray(actual), at);
    assert.equal(actual.length, expected.length, at);
    expected.forEach((value,i) => compare(actual[i],value,`${at}[${i}]`));
  } else if (expected !== null && typeof expected === 'object') {
    assert.ok(actual !== null && typeof actual === 'object', at);
    assert.deepEqual(Object.keys(actual).sort(), Object.keys(expected).sort(), at);
    for (const key of Object.keys(expected)) compare(actual[key],expected[key],`${at}.${key}`);
  } else assert.equal(actual, expected, at);
}

async function rawRequest(chunks, end = false) {
  return new Promise((resolve,reject) => {
    const socket = net.createConnection(port,'127.0.0.1');
    let response = '';
    socket.setTimeout(5000, () => {socket.destroy(); reject(new Error('socket timeout'));});
    socket.on('error', reject);
    socket.on('data', data => response += data);
    socket.on('end', () => resolve(response));
    socket.on('connect', async () => {
      for (const chunk of chunks) { socket.write(chunk); await new Promise(r => setTimeout(r,20)); }
      if (end) socket.end();
    });
  });
}

async function main() {
  if (process.argv.includes('--record')) {
    assert.ok(process.env.REFERENCE_URL, 'REFERENCE_URL is required');
    const results = {};
    for (const [name,input] of Object.entries(samples)) results[name] = await request(process.env.REFERENCE_URL,input);
    fs.mkdirSync(path.dirname(fixturePath), {recursive:true});
    fs.writeFileSync(fixturePath, JSON.stringify(results,null,2)+'\n');
    return;
  }
  const expected = JSON.parse(fs.readFileSync(fixturePath,'utf8'));
  const child = spawn(process.argv[2] || './build/tradeswift-api', [], {env:{...process.env,PORT:String(port)},stdio:'ignore'});
  try {
    let ready = false;
    for (let i=0;i<50;i++) {
      try {ready = (await fetch(target+'/api/health')).ok; if (ready) break;} catch {}
      await new Promise(r=>setTimeout(r,100));
    }
    assert.ok(ready, 'server failed to start');
    const schema = await fetch(target+'/api/evaluation/schema');
    assert.equal(schema.status, 200);
    const schemaBody = await schema.json();
    assert.equal(schemaBody.title, 'StrategyObject');
    assert.equal(schemaBody.properties.returns.minItems, 2);
    if (process.env.REFERENCE_URL) {
      const original = await fetch(process.env.REFERENCE_URL+'/api/evaluation/schema');
      compare(schemaBody, await original.json(), 'strategy schema');
    }
    const wrongSchemaMethod = await fetch(target+'/api/evaluation/schema', {method:'POST'});
    assert.equal(wrongSchemaMethod.status, 405);
    assert.equal(wrongSchemaMethod.headers.get('allow'), 'GET');
    const schemaRedirect = await fetch(target+'/api/evaluation/schema/?x=1', {redirect:'manual'});
    assert.equal(schemaRedirect.status, 307);
    assert.ok(schemaRedirect.headers.get('location').endsWith('/api/evaluation/schema?x=1'));
    for (const [name,input] of Object.entries(samples)) {
      const actual = await request(target,input);
      compare(actual, expected[name], name);
      if (process.env.REFERENCE_URL) compare(actual, await request(process.env.REFERENCE_URL,input), `${name} live`);
    }
    const baselineFiles = fs.readdirSync(path.dirname(fixturePath)).filter(name => /^evaluation-.+\.json$/.test(name));
    for (const file of baselineFiles) {
      const fixture = JSON.parse(fs.readFileSync(path.join(path.dirname(fixturePath),file),'utf8'));
      compare(await request(target,fixture.input), {status:fixture.status,body:fixture.body}, file);
      if (process.env.REFERENCE_URL)
        compare(await request(target,fixture.input), await request(process.env.REFERENCE_URL,fixture.input), `${file} live`);
    }
    const longSeries = strategy(Array.from({length:1200}, (_, i) => ({
      date: new Date(Date.UTC(2020,0,1+i)).toISOString().slice(0,10),
      return: i % 3 === 0 ? -.01 - (i % 7) * .0001 : .008 + (i % 5) * .0001
    })));
    const longResult = await request(target,longSeries);
    assert.equal(longResult.status, 200);
    assert.equal(longResult.body.metrics.n, 1200);
    if (process.env.REFERENCE_URL) compare(longResult, await request(process.env.REFERENCE_URL,longSeries), 'long body live');
    const repeatedDownside = strategy(longSeries.returns.map((point,i) =>
      ({...point,return:i % 3 === 0 ? -.01 : .008})));
    if (process.env.REFERENCE_URL)
      compare(await request(target,repeatedDownside), await request(process.env.REFERENCE_URL,repeatedDownside), 'repeated downside live');
    for (const [body,position,message] of [
      ['{',1,'Expecting property name enclosed in double quotes'],
      ['[',1,'Expecting value'],
      ['{"a":}',5,'Expecting value'],
      ['{"x": 1',7,"Expecting ',' delimiter"],
      ['{"x" 1}',5,"Expecting ':' delimiter"],
      ['"bad',0,'Unterminated string starting at'],
      ['true false',5,'Extra data']
    ]) {
      const options = {method:'POST',headers:{'content-type':'application/json',connection:'close'},body};
      const result = await fetch(target+endpoint,options);
      const actual = {status:result.status,body:await result.json()};
      const expectedError = {status:422,body:{detail:[{type:'json_invalid',loc:['body',position],msg:'JSON decode error',input:{},ctx:{error:message}}]}};
      compare(actual,expectedError,`malformed ${body}`);
      if (process.env.REFERENCE_URL) {
        const reference = await fetch(process.env.REFERENCE_URL+endpoint,options);
        compare(actual,{status:reference.status,body:await reference.json()},`malformed ${body} live`);
      }
    }
    const text = await fetch(target+endpoint,{method:'POST',headers:{'content-type':'text/plain'},body:'{}'});
    compare({status:text.status,body:await text.json()}, {status:422,body:{detail:[{type:'model_attributes_type',loc:['body'],msg:'Input should be a valid dictionary or object to extract fields from',input:'{}'}]}}, 'text input');
    const payload = JSON.stringify(samples.mixed);
    const headers = `POST ${endpoint} HTTP/1.1\r\nHost: localhost\r\nContent-Length: ${Buffer.byteLength(payload)}\r\nContent-Type: application/json\r\n\r\n`;
    assert.match(await rawRequest([headers,payload.slice(0,20),payload.slice(20)]), /^HTTP\/1\.1 200 /);
    assert.match(await rawRequest([`POST ${endpoint} HTTP/1.1\r\nHost: x\r\nContent-Length: 4194305\r\n\r\n`]), /^HTTP\/1\.1 413 /);
    assert.match(await rawRequest([`POST ${endpoint} HTTP/1.1\r\nHost: x\r\nContent-Length: 1\r\nContent-Length: 1\r\n\r\nx`]), /^HTTP\/1\.1 400 /);
    assert.match(await rawRequest([`POST ${endpoint} HTTP/1.1\r\nHost: x\r\nTransfer-Encoding: chunked\r\n\r\n0\r\n\r\n`]), /^HTTP\/1\.1 400 /);
    assert.match(await rawRequest([`POST ${endpoint} HTTP/1.1\r\nHost: x\r\nContent-Length: 30\r\n\r\n{`]), /^HTTP\/1\.1 408 /);
    assert.match(await rawRequest([`POST ${endpoint} HTTP/1.1\r\nHost: x\r\nContent-Length: 30\r\n\r\n{`],true), /^HTTP\/1\.1 400 /);
    console.log(`Evaluation: ${Object.keys(samples).length + baselineFiles.length} reference cases, long body, 7 JSON errors, and 6 HTTP framing cases passed`);
  } finally {child.kill('SIGTERM'); await new Promise(r=>child.once('exit',r));}
}
main().catch(e=>{console.error(e);process.exitCode=1;});
