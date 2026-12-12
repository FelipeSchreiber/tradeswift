const assert = require('node:assert/strict');
const {spawn} = require('node:child_process');

const port = Number(process.env.STRATEGIES_TEST_PORT || 18124);
const target = `http://127.0.0.1:${port}`;
const endpoint = '/api/evaluation/strategies';
const child = spawn(process.argv[2] || './build/tradeswift-api', [], {
  env: {...process.env, PORT: String(port)}, stdio: 'ignore'
});

async function get(base, path = endpoint, options = {}) {
  const res = await fetch(base + path, {redirect:'manual', ...options});
  const text = await res.text();
  return {status:res.status, headers:res.headers, body:res.headers.get('content-type')?.includes('json') ? JSON.parse(text) : text};
}

async function main() {
  let ready = false;
  for (let i=0; i<100; i++) {
    try { if ((await get(target, '/api/health')).status === 200) { ready = true; break; } } catch {}
    await new Promise(r => setTimeout(r, 100));
  }
  assert.ok(ready, 'server failed to start');
  const invalid = [
    '?pontos=abc&mu=x&sigma=0', '?pontos=59&mu=3&sigma=6',
    '?pontos=5041&mu=-2.1&sigma=-0.1', '?pontos=60.1',
    '?mu=nan&sigma=nan', '?pontos=&sigma=', '?pontos=1e2',
  ];
  for (const query of invalid) {
    const actual = await get(target, endpoint + query);
    assert.equal(actual.status, 422, query);
    if (process.env.REFERENCE_URL) {
      const expected = await get(process.env.REFERENCE_URL, endpoint + query);
      assert.equal(expected.status, actual.status, query);
      assert.deepEqual(actual.body, expected.body, query);
    }
  }
  for (const [query, n, mu, sigma] of [
    ['',3780,.12,.18], ['?pontos=60.0&mu=-2&sigma=.01',60,-2,.01],
    ['?pontos=5040&mu=2&sigma=.02',5040,2,.02],
    ['?pontos=60&pontos=61&mu=%2B0.1&sigma=0.2&unknown=x',61,.1,.2]
  ]) {
    const result = await get(target, endpoint + query);
    assert.equal(result.status, 200, query);
    assert.deepEqual(result.body.params, {pontos:n, mu, sigma});
    assert.deepEqual(result.body.defaults, {pontos:3780, mu:.12, sigma:.18});
    assert.deepEqual(result.body.strategies.map(s => s.id), ['gbm','ou','jump']);
    if (process.env.REFERENCE_URL) {
      const original = await get(process.env.REFERENCE_URL, endpoint + query);
      assert.equal(original.status, 200, query);
      assert.deepEqual(result.body.params, original.body.params);
      assert.deepEqual(result.body.defaults, original.body.defaults);
      for (let i=0; i<3; i++) {
        const {returns: generated, ...metadata} = result.body.strategies[i];
        const {returns: reference, ...referenceMetadata} = original.body.strategies[i];
        assert.deepEqual(metadata, referenceMetadata);
        assert.deepEqual(generated.map(p => p.date), reference.map(p => p.date));
      }
    }
    for (const strategy of result.body.strategies) {
      assert.equal(strategy.returns.length, n);
      assert.equal(strategy.returns.at(-1).date, '2025-12-31');
      for (let i=0; i<n; i++) {
        const point = strategy.returns[i];
        assert.ok(Number.isFinite(point.return) && point.return > -1);
        assert.ok(i === 0 || point.date > strategy.returns[i-1].date);
        assert.ok(![0,6].includes(new Date(point.date + 'T00:00:00Z').getUTCDay()));
      }
    }
  }
  const first = await get(target, endpoint + '?pontos=252');
  const second = await get(target, endpoint + '?pontos=252');
  assert.notDeepEqual(first.body.strategies, second.body.strategies);
  for (const strategy of first.body.strategies) {
    const options = {
      method:'POST', headers:{'content-type':'application/json'}, body:JSON.stringify(strategy)
    };
    const evaluated = await get(target, '/api/evaluation/evaluate', options);
    assert.ok([200,500].includes(evaluated.status), strategy.id);
    if (process.env.REFERENCE_URL) {
      const original = await get(process.env.REFERENCE_URL, '/api/evaluation/evaluate', options);
      assert.equal(evaluated.status, original.status, strategy.id);
    }
  }
  const redirect = await get(target, endpoint + '/?pontos=60');
  assert.equal(redirect.status, 307);
  assert.equal(new URL(redirect.headers.get('location')).pathname, endpoint);
  assert.equal(new URL(redirect.headers.get('location')).search, '?pontos=60');
  const method = await get(target, endpoint, {method:'POST'});
  assert.equal(method.status, 405);
  assert.equal(method.headers.get('allow'), 'GET');
  console.log('Strategy HTTP validation, routing, randomness and evaluation passed');
}

main().catch(error => { console.error(error); process.exitCode = 1; })
  .finally(() => child.kill('SIGTERM'));
