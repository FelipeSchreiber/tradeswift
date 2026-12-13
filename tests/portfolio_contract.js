const assert = require('node:assert/strict');
const {spawn} = require('node:child_process');
const assetsFixtures = require('./fixtures/portfolio-assets-reference.json');
const catalogFixture = require('./fixtures/portfolio-catalog.json');

const port = Number(process.env.PORTFOLIO_TEST_PORT || 18125);
const target = `http://127.0.0.1:${port}`;
const child = spawn(process.argv[2] || './build/tradeswift-api', [], {
  env: {...process.env, PORT: String(port)}, stdio: 'ignore'
});

async function request(base, path, options = {}) {
  const res = await fetch(base + path, {redirect:'manual', ...options});
  const text = await res.text();
  return {status:res.status, headers:res.headers,
    body:res.headers.get('content-type')?.includes('json') ? JSON.parse(text) : text};
}

function compare(actual, expected, path = '') {
  if (typeof expected === 'number') {
    assert.ok(typeof actual === 'number' && Math.abs(actual - expected) <= 1e-10 * Math.max(1, Math.abs(expected)),
      `${path}: ${actual} != ${expected}`);
  } else if (Array.isArray(expected)) {
    assert.equal(actual.length, expected.length, path);
    expected.forEach((value, i) => compare(actual[i], value, `${path}[${i}]`));
  } else if (expected !== null && typeof expected === 'object') {
    assert.deepEqual(Object.keys(actual).sort(), Object.keys(expected).sort(), path);
    for (const key of Object.keys(expected)) compare(actual[key], expected[key], `${path}.${key}`);
  } else assert.equal(actual, expected, path);
}

async function main() {
  let ready = false;
  for (let i = 0; i < 100; ++i) {
    try { if ((await request(target, '/api/health')).status === 200) { ready = true; break; } } catch {}
    await new Promise(resolve => setTimeout(resolve, 100));
  }
  assert.ok(ready, 'server failed to start');
  const catalog = '/api/portfolio-opt/catalog', assets = '/api/portfolio-opt/assets';
  const gotCatalog = await request(target, catalog);
  assert.equal(gotCatalog.status, 200);
  assert.deepEqual(gotCatalog.body, catalogFixture);
  if (process.env.REFERENCE_URL)
    assert.deepEqual(gotCatalog.body, (await request(process.env.REFERENCE_URL, catalog)).body);
  for (const fixture of assetsFixtures) {
    const query = `?seed=${fixture.seed}&n_assets=${fixture.n_assets}&n=${fixture.n}`;
    const actual = await request(target, assets + query);
    assert.equal(actual.status, 200, query);
    compare(actual.body, fixture.result, query);
    if (process.env.REFERENCE_URL) compare(actual.body, (await request(process.env.REFERENCE_URL, assets + query)).body, query);
  }
  const success = ['', '?n=0&n_assets=0', '?n=3&n_assets=0', '?seed=1.0&n_assets=2.0&n=2.0',
    '?seed=0&seed=7&n=1&n_assets=1', '?seed=18446744073709551615&n=10&n_assets=2'];
  for (const query of success) {
    const result = await request(target, assets + query);
    assert.equal(result.status, 200, query);
    if (process.env.REFERENCE_URL) {
      const expected = await request(process.env.REFERENCE_URL, assets + query);
      assert.equal(expected.status, 200, query);
      compare(result.body, expected.body, query);
    }
  }
  for (const query of ['?seed=abc&n=foo&n_assets=3.1', '?n=1e2', '?seed=&n_assets=_1&n=1.',
                       '?n=1__0', '?seed=12x']) {
    const actual = await request(target, assets + query);
    assert.equal(actual.status, 422, query);
    if (process.env.REFERENCE_URL) {
      const expected = await request(process.env.REFERENCE_URL, assets + query);
      assert.equal(expected.status, 422, query);
      assert.deepEqual(actual.body, expected.body, query);
    }
  }
  for (const query of ['?seed=-1', '?n=-1', '?n_assets=-1', '?n=0&n_assets=1',
                       '?seed=18446744073709551616', '?n=10001&n_assets=0',
                       '?n=0&n_assets=501', '?n=2001&n_assets=500']) {
    assert.equal((await request(target, assets + query)).status, 500, query);
  }
  for (const query of ['?n=10000&n_assets=0', '?n=1&n_assets=500', '?n=2000&n_assets=500']) {
    assert.equal((await request(target, assets + query)).status, 200, query);
  }

  const optimization = await request(target, '/api/experimental/portfolio-opt/optimize', {
    method:'POST', headers:{'content-type':'application/json'},
    body:JSON.stringify({returns:[[0.01,0.02],[-0.01,0.01],[0.02,-0.01],[0,0.03]],
      metric:'ann_return',direction:'higher',algorithm:'random_search',seed:42,iterations:50})
  });
  assert.equal(optimization.status, 200);
  assert.equal(optimization.body.n_eval, 50);
  assert.equal(optimization.body.weights.length, 2);
  assert.ok(Math.abs(optimization.body.weights.reduce((a,b)=>a+b,0)-1) < 1e-12);
  const invalidOptimization = await request(target, '/api/experimental/portfolio-opt/optimize', {
    method:'POST', headers:{'content-type':'application/json'}, body:'{"returns":[]}'
  });
  assert.equal(invalidOptimization.status, 422);
  const simulatedOptimization = await request(target, '/api/portfolio-opt/optimize', {
    method:'POST', headers:{'content-type':'application/json'},
    body:JSON.stringify({metric:'sharpe',algorithms:['equal_weight'],seed:7,n_assets:3,n:60})
  });
  assert.equal(simulatedOptimization.status, 200);
  assert.equal(simulatedOptimization.body.dates.length, 60);
  assert.equal(simulatedOptimization.body.results[0].rank, 1);
  assert.equal(simulatedOptimization.body.results[0].equity.length, 60);
  const sixAlgorithmRun = await request(target, '/api/portfolio-opt/optimize', {
    method:'POST', headers:{'content-type':'application/json'},
    body:JSON.stringify({metric:'sharpe',seed:7,n_assets:2,n:60})
  });
  assert.equal(sixAlgorithmRun.status, 200);
  assert.deepEqual(sixAlgorithmRun.body.results.map(x=>x.id),
    ['equal_weight','min_variance','max_sharpe','slsqp','differential_evolution','random_search']);
  const analyticalFixture = await request(target, '/api/portfolio-opt/optimize', {
    method:'POST', headers:{'content-type':'application/json'},
    body:JSON.stringify({metric:'sharpe',algorithms:['min_variance','max_sharpe'],seed:7,n_assets:2,n:60})
  });
  assert.equal(analyticalFixture.status, 200);
  assert.ok(Math.abs(analyticalFixture.body.results[0].weights[0]-0.5423845880853169) < 2e-6);
  assert.ok(Math.abs(analyticalFixture.body.results[1].weights[0]-0.3431956358295728) < 2e-6);
  const randomSearchFixture = await request(target, '/api/portfolio-opt/optimize', {
    method:'POST', headers:{'content-type':'application/json'},
    body:JSON.stringify({metric:'sharpe',algorithms:['random_search'],seed:7,n_assets:2,n:60})
  });
  assert.equal(randomSearchFixture.status, 200);
  assert.ok(Math.abs(randomSearchFixture.body.results[0].weights[0]-0.9999442042479625) < 2e-12);
  assert.ok(Math.abs(randomSearchFixture.body.results[0].objective-(-2.529136532503171)) < 2e-10);
  assert.equal(randomSearchFixture.body.results[0].n_eval, 4000);
  const tooShortRun = await request(target, '/api/portfolio-opt/optimize', {
    method:'POST', headers:{'content-type':'application/json'},
    body:JSON.stringify({metric:'sharpe',algorithms:['equal_weight'],n_assets:2,n:59})
  });
  assert.equal(tooShortRun.status, 422);
  const unknownMetric = await request(target, '/api/portfolio-opt/optimize', {
    method:'POST', headers:{'content-type':'application/json'},
    body:JSON.stringify({metric:'invalid',algorithms:['equal_weight'],n_assets:2,n:60})
  });
  assert.equal(unknownMetric.status, 400);
  const nullMetric = await request(target, '/api/portfolio-opt/optimize', {
    method:'POST', headers:{'content-type':'application/json'},
    body:JSON.stringify({metric:null,algorithms:['equal_weight'],n_assets:2,n:60})
  });
  assert.equal(nullMetric.status, 422);
  const defaultDirection = await request(target, '/api/portfolio-opt/optimize', {
    method:'POST', headers:{'content-type':'application/json'},
    body:JSON.stringify({metric:'ann_vol',direction:null,algorithms:['equal_weight'],n_assets:2,n:60})
  });
  assert.equal(defaultDirection.status, 200);
  assert.equal(defaultDirection.body.direction, 'lower');
  const unknownAlgorithm = await request(target, '/api/portfolio-opt/optimize', {
    method:'POST', headers:{'content-type':'application/json'},
    body:JSON.stringify({metric:'sharpe',algorithms:['unknown'],n_assets:2,n:60})
  });
  assert.equal(unknownAlgorithm.status, 400);
  const negativeSeed = await request(target, '/api/portfolio-opt/optimize', {
    method:'POST', headers:{'content-type':'application/json'},
    body:JSON.stringify({metric:'sharpe',seed:-1,algorithms:['equal_weight'],n_assets:2,n:60})
  });
  assert.equal(negativeSeed.status, 400);
  const experimental = '/api/experimental/portfolio-opt/optimize';
  const optimizationRedirect = await request(target, experimental + '/?x=1', {method:'POST'});
  assert.equal(optimizationRedirect.status, 307);
  assert.equal(new URL(optimizationRedirect.headers.get('location')).pathname, experimental);
  assert.equal(new URL(optimizationRedirect.headers.get('location')).search, '?x=1');
  const optimizationMethod = await request(target, experimental);
  assert.equal(optimizationMethod.status, 405);
  assert.equal(optimizationMethod.headers.get('allow'), 'POST');

  for (const path of [catalog, assets]) {
    const redirect = await request(target, path + '/?x=1', {method:'POST'});
    assert.equal(redirect.status, 307);
    assert.equal(new URL(redirect.headers.get('location')).pathname, path);
    assert.equal(new URL(redirect.headers.get('location')).search, '?x=1');
    const method = await request(target, path, {method:'POST'});
    assert.equal(method.status, 405);
    assert.equal(method.headers.get('allow'), 'GET');
  }
  console.log('Portfolio catalog, seeded assets, validation, limits and routing passed');
}
main().catch(error => { console.error(error); process.exitCode = 1; })
  .finally(() => child.kill('SIGTERM'));
