const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { spawn } = require('node:child_process');

const port = Number(process.env.SURFACE_TEST_PORT || 18123);
const target = `http://127.0.0.1:${port}`;
const endpoint = '/api/surface';
const cases = [
  ['default', {}],
  ['noiseless', {spot:6.1,rd:.08,rf:.03,seed:7,noise_bps:0}]
];

function compare(actual, expected, at = '$') {
  if (typeof expected === 'number') {
    assert.equal(typeof actual, 'number', at);
    assert.ok(Math.abs(actual - expected) <= 1e-10 * Math.max(1, Math.abs(expected)), at);
  } else if (Array.isArray(expected)) {
    assert.ok(Array.isArray(actual), at);
    assert.equal(actual.length, expected.length, at);
    expected.forEach((value,i) => compare(actual[i],value,`${at}[${i}]`));
  } else if (expected !== null && typeof expected === 'object') {
    assert.ok(actual !== null && typeof actual === 'object', at);
    assert.deepEqual(Object.keys(actual).sort(), Object.keys(expected).sort(), at);
    for (const key of Object.keys(expected)) compare(actual[key],expected[key],`${at}.${key}`);
  } else assert.equal(actual,expected,at);
}

async function request(base, input, route = endpoint) {
  const res = await fetch(base + route, {method:'POST',
    headers:{'content-type':'application/json',connection:'close'},body:JSON.stringify(input)});
  const text = await res.text();
  return {status:res.status,body:res.headers.get('content-type')?.includes('json') ? JSON.parse(text) : text};
}

function compareObserved(actual, expected, at = '$') {
  if (typeof expected === 'number') {
    assert.equal(typeof actual, 'number', at);
    assert.ok(Math.abs(actual - expected) <= 1e-10 * Math.max(1, Math.abs(expected)),
      `${at}: ${actual} != ${expected}`);
  } else if (Array.isArray(expected)) {
    assert.ok(Array.isArray(actual), at);
    assert.equal(actual.length, expected.length, at);
    expected.forEach((value,i) => compareObserved(actual[i],value,`${at}[${i}]`));
  } else if (expected !== null && typeof expected === 'object') {
    assert.ok(actual !== null && typeof actual === 'object', at);
    assert.deepEqual(Object.keys(actual).sort(), Object.keys(expected).sort(), at);
    for (const key of Object.keys(expected)) compareObserved(actual[key],expected[key],`${at}.${key}`);
  } else assert.equal(actual,expected,at);
}

async function main() {
  const child = spawn(process.argv[2] || './build/tradeswift-api', [],
    {env:{...process.env,PORT:String(port)},stdio:'ignore'});
  try {
    let ready = false;
    for (let i=0;i<50;i++) {
      try {ready = (await fetch(target+'/api/health')).ok; if (ready) break;} catch {}
      await new Promise(r=>setTimeout(r,100));
    }
    assert.ok(ready, 'server failed to start');
    for (const [name,input] of cases) {
      const fixture = JSON.parse(fs.readFileSync(path.join(__dirname,'fixtures',`surface-${name}.json`),'utf8'));
      const actual = await request(target,input);
      compare(actual,{status:200,body:fixture},name);
      if (process.env.REFERENCE_URL) compare(actual,await request(process.env.REFERENCE_URL,input),`${name} live`);
    }
    for (const input of [
      null, [], {spot:'bad',rd:null,rf:[1],seed:'bad',noise_bps:{}},
      {seed:1.2}, {noise_bps:-1}, {seed:-1}, {spot:1e305,noise_bps:0},
      {spot:'5.5',seed:'42'}, {extra:'ignored'}
    ]) {
      const actual = await request(target,input);
      if (process.env.REFERENCE_URL) compare(actual,await request(process.env.REFERENCE_URL,input),JSON.stringify(input));
      else if (input === null || Array.isArray(input) || input.seed === 1.2 || input.spot === 'bad')
        assert.equal(actual.status,422);
      else if (input.noise_bps === -1 || input.seed === -1 || input.spot === 1e305)
        assert.equal(actual.status,500);
      else assert.equal(actual.status,200);
    }
    const wrongMethod = await fetch(target+endpoint);
    assert.equal(wrongMethod.status,405);
    assert.equal(wrongMethod.headers.get('allow'),'POST');
    const redirect = await fetch(target+endpoint+'/?x=1',{method:'POST',redirect:'manual'});
    assert.equal(redirect.status,307);
    assert.ok(redirect.headers.get('location').endsWith('/api/surface?x=1'));

    const observed = '/api/observed-vol';
    for (const [name,input] of [['default',{}], ['noisy',{seed:0,noise_bps:10000}]]) {
      const fixture = JSON.parse(fs.readFileSync(path.join(__dirname,'fixtures',`observed-vol-${name}.json`),'utf8'));
      const actual = await request(target,input,observed);
      compareObserved(actual,{status:200,body:fixture});
      if (process.env.REFERENCE_URL)
        compareObserved(actual,await request(process.env.REFERENCE_URL,input,observed));
    }
    for (const input of [
      {seed:-1}, {seed:0,noise_bps:0}, {spot:6.1,rd:.08,rf:.03,seed:7,noise_bps:30},
      {spot:-5}, {rf:1}, {spot:1e-8}, {seed:4294967296,spot:1,rd:-.03,rf:-.01,noise_bps:1000},
      {spot:'5.5',seed:'42',extra:'ignored'}, null, [], {spot:'bad',rd:null},
      {seed:1.2}, {spot:0}, {seed:-2}, {noise_bps:-1}
    ]) {
      const actual = await request(target,input,observed);
      if (input && input.seed === -1) {
        assert.equal(actual.body.points[4].price,.03276);
        assert.equal(actual.body.points[4].iv,.109765);
      }
      if (process.env.REFERENCE_URL)
        compareObserved(actual,await request(process.env.REFERENCE_URL,input,observed));
      else if (input === null || Array.isArray(input) || input.seed === 1.2 || input.spot === 'bad')
        assert.equal(actual.status,422);
      else if (input.spot === 0 || input.seed === -2 || input.noise_bps === -1)
        assert.equal(actual.status,500);
      else assert.equal(actual.status,200);
    }
    for (const [body,contentType] of [['','application/json'],['{','application/json'],['{}','text/plain']]) {
      const options = {method:'POST',headers:{'content-type':contentType},body};
      const response = await fetch(target+observed,options);
      const actual = {status:response.status,body:await response.json()};
      assert.equal(actual.status,422);
      if (process.env.REFERENCE_URL) {
        const reference = await fetch(process.env.REFERENCE_URL+observed,options);
        compareObserved(actual,{status:reference.status,body:await reference.json()});
      }
    }
    const observedMethod = await fetch(target+observed);
    assert.equal(observedMethod.status,405);
    assert.equal(observedMethod.headers.get('allow'),'POST');
    const observedRedirect = await fetch(target+observed+'/?x=1',{method:'POST',redirect:'manual'});
    assert.equal(observedRedirect.status,307);
    assert.ok(observedRedirect.headers.get('location').endsWith(observed+'?x=1'));
    console.log('Observed vol: two full fixtures, validation, and routing passed');
    console.log('Surface: two full fixtures, validation, and routing passed');
  } finally {child.kill('SIGTERM'); await new Promise(r=>child.once('exit',r));}
}
main().catch(e=>{console.error(e);process.exitCode=1;});
