const assert = require('node:assert/strict');
const {spawn} = require('node:child_process');
const fs = require('node:fs');
const path = require('node:path');

const port = Number(process.env.CVM_FUNDS_TEST_PORT || 18125);
const target = `http://127.0.0.1:${port}`;
const fundsPath = '/api/evaluation/cvm-funds';
const fundPath = '/api/evaluation/cvm-fund';
const reference = process.env.REFERENCE_URL;
const child = spawn(process.argv[2] || './build/tradeswift-api', [], {
  env: {...process.env, PORT: String(port)}, stdio: 'ignore'
});

async function get(base, path) {
  const res = await fetch(base + path, {redirect: 'manual'});
  const text = await res.text();
  return {
    status: res.status,
    headers: res.headers,
    body: res.headers.get('content-type')?.includes('json') && text
      ? JSON.parse(text) : text
  };
}

function closeEnough(actual, expected, context) {
  assert.equal(actual.length, expected.length, `${context}: return count`);
  for (let i = 0; i < actual.length; i++) {
    assert.equal(actual[i].date, expected[i].date, `${context}: date ${i}`);
    assert.ok(Math.abs(actual[i].return - expected[i].return) <= 1e-14,
      `${context}: return ${i}, ${actual[i].return} != ${expected[i].return}`);
  }
}

function canonicalFunds(funds) {
  return [...funds].sort((a, b) => a.cnpj.localeCompare(b.cnpj));
}

async function main() {
  let ready = false;
  for (let i = 0; i < 100; i++) {
    try {
      if ((await get(target, '/api/health')).status === 200) {
        ready = true;
        break;
      }
    } catch (error) {
      if (i === 99) throw error;
    }
    await new Promise(resolve => setTimeout(resolve, 100));
  }
  assert.ok(ready, 'server failed to start');

  const defaultList = await get(target, fundsPath);
  assert.equal(defaultList.status, 200);
  assert.ok(Array.isArray(defaultList.body.funds));
  for (let i = 1; i < defaultList.body.funds.length; i++) {
    const previous = defaultList.body.funds[i - 1];
    const current = defaultList.body.funds[i];
    if (previous.pontos === current.pontos)
      assert.ok(previous.cnpj < current.cnpj, 'ties use deterministic CNPJ ordering');
  }
  for (const limit of [1, 2, 43, 44, 45, 46, 50, 62, 100, 1000]) {
    const actual = await get(target, `${fundsPath}?limit=${limit}`);
    assert.deepEqual(actual.body.funds,
      defaultList.body.funds.slice(0, limit), `limit=${limit}: deterministic prefix`);
  }
  if (reference) {
    const expected = await get(reference, fundsPath);
    assert.equal(expected.status, defaultList.status);
    assert.deepEqual(canonicalFunds(defaultList.body.funds),
      canonicalFunds(expected.body.funds), 'default listing');
    const referenceByCnpj = new Map(expected.body.funds.map(fund => [fund.cnpj, fund]));
    for (const limit of [1, 2, 43, 44, 45, 46, 50, 62, 100, 1000]) {
      const path = `${fundsPath}?limit=${limit}`;
      const actual = await get(target, path);
      const expectedLimited = await get(reference, path);
      assert.equal(actual.status, expectedLimited.status, path);
      assert.equal(actual.body.funds.length, expectedLimited.body.funds.length, path);
      assert.deepEqual(actual.body.funds.map(fund => fund.pontos),
        expectedLimited.body.funds.map(fund => fund.pontos), path);
      assert.deepEqual(actual.body.funds,
        defaultList.body.funds.slice(0, limit), `${path}: deterministic prefix`);
      for (const fund of actual.body.funds)
        assert.deepEqual(fund, referenceByCnpj.get(fund.cnpj), `${path}: ${fund.cnpj}`);
    }
  }
  const searches = [
    '?q=KADIMA&limit=2',
    '?q=09.412.694%2F0001-49',
    '?q=NO_SUCH_CVM_FUND',
    '?limit=1',
    '?q=%20%20&limit=3',
    '?q=0001-49&limit=100',
    '?q=SPARTA&limit=20',
    '?q=FIM&limit=44',
  ];
  for (const query of searches) {
    const actual = await get(target, fundsPath + query);
    assert.equal(actual.status, 200, query);
    if (reference) {
      const expected = await get(reference, fundsPath + query);
      assert.equal(expected.status, actual.status, query);
      if (query === '?q=%20%20&limit=3') {
        assert.deepEqual(actual.body.funds.map(fund => fund.pontos),
          expected.body.funds.map(fund => fund.pontos), query);
        const allCandidates = await get(reference, fundsPath + '?limit=1000');
        const byCnpj = new Map(allCandidates.body.funds.map(fund => [fund.cnpj, fund]));
        for (const fund of actual.body.funds)
          assert.deepEqual(fund, byCnpj.get(fund.cnpj), `${query}: ${fund.cnpj}`);
      } else if (query === '?q=0001-49&limit=100' || query === '?q=FIM&limit=44') {
        assert.deepEqual(canonicalFunds(actual.body.funds),
          canonicalFunds(expected.body.funds), query);
      } else {
        assert.deepEqual(actual.body, expected.body, query);
      }
    }
  }

  for (const [query, expectedLimit] of [
    ['?limit=2.0', 2], ['?limit=2.00', 2], ['?limit=2_0', 20], ['?limit=+2', 2],
  ]) {
    const actual = await get(target, fundsPath + query);
    assert.equal(actual.status, 200, query);
    const normalized = await get(target, `${fundsPath}?limit=${expectedLimit}`);
    assert.deepEqual(actual.body, normalized.body, query);
    if (reference) {
      const expected = await get(reference, fundsPath + query);
      assert.equal(expected.status, 200, query);
      assert.deepEqual(actual.body.funds.map(fund => fund.pontos),
        expected.body.funds.map(fund => fund.pontos), query);
      for (const fund of actual.body.funds)
        assert.ok(defaultList.body.funds.some(item => item.cnpj === fund.cnpj), query);
    }
  }
  for (const query of [
    '?limit=0', '?limit=1001', '?limit=1_001', '?limit=abc', '?limit=',
    '?limit=2.1', '?limit=1e1', '?limit=2__0',
  ]) {
    const actual = await get(target, fundsPath + query);
    assert.equal(actual.status, 422, query);
    if (reference) {
      const expected = await get(reference, fundsPath + query);
      assert.equal(expected.status, 422, query);
      assert.deepEqual(actual.body, expected.body, query);
    }
  }

  const missingParameter = await get(target, fundPath);
  assert.equal(missingParameter.status, 422);
  if (reference) {
    const expected = await get(reference, fundPath);
    assert.equal(expected.status, missingParameter.status);
    assert.deepEqual(missingParameter.body, expected.body);
  }
  const missingFund = await get(target, fundPath + '?cnpj=00.000.000%2F0000-00');
  assert.equal(missingFund.status, 404);
  assert.deepEqual(missingFund.body, {detail: 'fundo CVM não encontrado'});
  for (const path of [fundPath + '?cnpj=00.000.000%2F0000-00', fundPath + '?cnpj=']) {
    const actual = await get(target, path);
    assert.equal(actual.status, 404);
    if (reference) {
      const expected = await get(reference, path);
      assert.equal(expected.status, actual.status, path);
      assert.deepEqual(actual.body, expected.body, path);
    }
  }

  if (defaultList.body.funds.length) {
    const representatives = [
      defaultList.body.funds[0].cnpj,
      '09.412.694/0001-49',
      defaultList.body.funds.at(-1).cnpj,
    ];
    for (const cnpj of new Set(representatives)) {
      const path = `${fundPath}?cnpj=${encodeURIComponent(cnpj)}`;
      const actual = await get(target, path);
      assert.equal(actual.status, 200, cnpj);
      assert.equal(actual.body.id, `cvm:${cnpj}`);
      assert.equal(actual.body.model, 'Fundo CVM');
      assert.deepEqual(actual.body.params, {});
      assert.ok(actual.body.returns.length >= 2);
      for (let i = 1; i < actual.body.returns.length; i++)
        assert.ok(actual.body.returns[i].date > actual.body.returns[i - 1].date);
      if (reference) {
        const expected = await get(reference, path);
        assert.equal(expected.status, actual.status, cnpj);
        const {returns: expectedReturns, ...expectedMetadata} = expected.body;
        const {returns: actualReturns, ...actualMetadata} = actual.body;
        assert.deepEqual(actualMetadata, expectedMetadata, cnpj);
        closeEnough(actualReturns, expectedReturns, cnpj);
      }
    }
  }

  const retryCsvPath = path.resolve(__dirname, `../build/cvm-retry-${process.pid}.csv`);
  const missingCsv = spawn(process.argv[2] || './build/tradeswift-api', [], {
    env: {...process.env, PORT: String(port + 1),
      TRADESWIFT_CVM_FUNDS_CSV: retryCsvPath},
    stdio: 'ignore'
  });
  try {
    let emptyReady = false;
    for (let i = 0; i < 100; i++) {
      try {
        if ((await get(`http://127.0.0.1:${port + 1}`, '/api/health')).status === 200) {
          emptyReady = true;
          break;
        }
      } catch (error) {
        if (i === 99) throw error;
      }
      await new Promise(resolve => setTimeout(resolve, 100));
    }
    assert.ok(emptyReady, 'server without optional CSV failed to start');
    assert.deepEqual((await get(`http://127.0.0.1:${port + 1}`, fundsPath)).body,
      {funds: []});
    assert.equal((await get(`http://127.0.0.1:${port + 1}`,
      fundPath + '?cnpj=09.412.694%2F0001-49')).status, 404);
    fs.copyFileSync(path.resolve(__dirname, 'fixtures/cvm-invalid-return.csv'),
      retryCsvPath);
    const loadedAfterAbsence = await get(`http://127.0.0.1:${port + 1}`, fundsPath);
    assert.equal(loadedAfterAbsence.body.funds.length, 1,
      'missing file is retried when it later appears');
    const invalidReturn = await get(`http://127.0.0.1:${port + 1}`,
      fundPath + '?cnpj=00.000.000%2F0000-01');
    assert.equal(invalidReturn.status, 422);
    assert.deepEqual(invalidReturn.body, {
      detail: 'fundo CVM fora do contrato: Value error, retorno simples deve ser maior que -1 (-100%)'
    });
    fs.unlinkSync(retryCsvPath);
    assert.deepEqual((await get(`http://127.0.0.1:${port + 1}`, fundsPath)).body,
      {funds: []});
  } finally {
    missingCsv.kill('SIGTERM');
    if (fs.existsSync(retryCsvPath)) fs.unlinkSync(retryCsvPath);
  }

  assert.equal((await get(target, fundsPath + '/?limit=1')).status, 307);
  const methodNotAllowed = await fetch(target + fundsPath, {method: 'POST'});
  assert.equal(methodNotAllowed.status, 405);
  assert.equal(methodNotAllowed.headers.get('allow'), 'GET');
  console.log('CVM fund listing, deterministic tie order, parsing, invalid returns, missing data and routing passed');
}

main().catch(error => {
  console.error(error);
  process.exitCode = 1;
}).finally(() => child.kill('SIGTERM'));
