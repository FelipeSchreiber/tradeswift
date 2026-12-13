const assert = require('node:assert/strict');
const {spawn} = require('node:child_process');
const path = require('node:path');
const fs = require('node:fs');

const port = Number(process.env.OPTIONS_TEST_PORT || 18130);
const target = `http://127.0.0.1:${port}`;
const env = {...process.env, PORT: String(port)};
const child = spawn(path.resolve(process.argv[2] || './build/tradeswift-api'), [], {env, stdio:'ignore'});
const fixtures = path.resolve(__dirname,'fixtures');

function compare(expected, actual, tolerance, at='$') {
  if (typeof expected === 'number') {
    assert.equal(typeof actual,'number',at);
    assert.ok(Math.abs(expected-actual)<=tolerance,`${at}: ${expected} != ${actual}`);
  } else if (Array.isArray(expected)) {
    assert.ok(Array.isArray(actual),at); assert.equal(expected.length,actual.length,at);
    expected.forEach((value,i)=>compare(value,actual[i],tolerance,`${at}[${i}]`));
  } else if (expected && typeof expected === 'object') {
    assert.deepEqual(Object.keys(actual).sort(),Object.keys(expected).sort(),at);
    for(const key of Object.keys(expected))compare(expected[key],actual[key],tolerance,`${at}.${key}`);
  } else assert.equal(expected,actual,at);
}

async function request(route, body) {
  const response = await fetch(target + route, {method:'POST', headers:{'content-type':'application/json'}, body:JSON.stringify(body)});
  return {status:response.status, body:JSON.parse(await response.text())};
}

async function main() {
  try {
    let ready=false;
    for(let i=0;i<100;i++) {
      try { const r=await fetch(target+'/api/health'); if(r.status===200){ready=true;break;} } catch {}
      await new Promise(resolve=>setTimeout(resolve,100));
    }
    assert.ok(ready,'C++ server did not start');
    const interpolation=await request('/api/interpolation',{});
    assert.equal(interpolation.status,200);
    assert.equal(interpolation.body.tenor,'3M');
    assert.equal(interpolation.body.market.length,9);
    assert.equal(interpolation.body.svi.curve.length,160);
    assert.equal(interpolation.body.sabr.curve.length,160);
    assert.equal(interpolation.body.tenors.length,8);
    assert.equal(interpolation.body.surface.ks.length,50);
    const body=interpolation.body;
    const fitActual={tenor:body.tenor,T:body.T,F:body.F,market:body.market,
      svi_rmse:body.svi.rmse,svi_curve:body.svi.curve,sabr_params:body.sabr.params,
      sabr_rmse:body.sabr.rmse,sabr_curve:body.sabr.curve,surface:body.surface,tenors:body.tenors};
    compare(JSON.parse(fs.readFileSync(path.join(fixtures,'options-interpolation-default.json'))),fitActual,1e-5);

    const surface=await request('/api/localvol/surface',{});
    assert.equal(surface.status,200);
    assert.equal(surface.body.ks.length,45);
    assert.equal(surface.body.Ts.length,35);
    assert.equal(surface.body.local.length,35);
    assert.equal(surface.body.local[0].length,45);
    assert.equal(surface.body.implied[34].length,45);
    assert.ok(Math.abs(surface.body.local[17][22]-0.14041110135499868)<1e-4);
    assert.ok(Math.abs(surface.body.implied[17][22]-0.13059902441162763)<1e-4);
    const expectedSurface=JSON.parse(fs.readFileSync(path.join(fixtures,'localvol-surface-default.json')));
    compare(expectedSurface,surface.body,2e-4);

    const first=await request('/api/localvol/price',{n_paths:128});
    const second=await request('/api/localvol/price',{n_paths:128});
    assert.equal(first.status,200);
    assert.equal(first.body.price,second.body.price);
    assert.ok(first.body.stderr>=0);
    assert.ok(Math.abs(first.body.price-0.20811512951789646)<2e-5);
    assert.ok(Math.abs(first.body.stderr-0.02957412593902771)<1e-4);
    console.log('Options interpolation and local-volatility routes passed');
  } finally { child.kill('SIGTERM'); }
}
main().catch(error=>{console.error(error);process.exitCode=1;});
