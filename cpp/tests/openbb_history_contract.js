const assert = require("node:assert/strict");
const { once } = require("node:events");
const { spawn } = require("node:child_process");
const { createServer } = require("node:http");

const upstreamCalls = [];
const valid = [{date: "2026-01-03", open: 10, high: 13, low: 9, close: 12},
               {date: "2026-01-02T00:00:00Z", open: 10, high: 12, low: 9, close: 11, volume: 100}];
const upstream = createServer((request, response) => {
  const url = new URL(request.url, "http://local");
  const symbol = url.searchParams.get("symbol");
  upstreamCalls.push(url);
  response.setHeader("Content-Type", "application/json");
  if (symbol === "REDIRECT") { response.writeHead(302, {"Location":"/should-not-fetch"}); response.end(); return; }
  if (symbol === "FAIL") { response.writeHead(429); response.end("non-public upstream text"); return; }
  if (symbol === "LARGE") { response.end("x".repeat(2 * 1024 * 1024 + 1)); return; }
  const provider = url.pathname.startsWith("/broadcast/") ? "broadcast" : "yfinance";
  const results = symbol === "INVALID" ? [{...valid[0], low: 999}]
    : symbol === "DUP" ? [valid[0], valid[0]] : symbol === "EMPTY" ? [] : valid;
  response.end(JSON.stringify({provider, results}));
});

async function listen(server) {
  server.listen(0, "127.0.0.1");
  await once(server, "listening");
  return server.address().port;
}
const pause = ms => new Promise(resolve => setTimeout(resolve, ms));
async function run() {
  const port = await listen(upstream);
  const reserver = createServer();
  const apiPort = await listen(reserver);
  await new Promise(resolve => reserver.close(resolve));
  const env = {...process.env, PORT: String(apiPort), TRADESWIFT_OPENBB_URL: "http://127.0.0.1:" + port,
    TRADESWIFT_OPENBB_BRAZIL_URL: "http://127.0.0.1:" + port,
    TRADESWIFT_OPENBB_TOKEN: "", TRADESWIFT_OPENBB_BRAZIL_TOKEN: ""};
  const child = spawn(process.argv[2], [], {env, stdio:"inherit"});
  try {
    const api = "http://127.0.0.1:" + apiPort;
    let ok = false;
    for (let i = 0; i < 80; i++) {
      try { ok = (await fetch(api + "/api/health")).ok; if (ok) break; } catch {}
      await pause(50);
    }
    assert.ok(ok, "TradeSwift did not start");
    const call = (symbol, provider="yfinance", start="2026-01-01", end="2026-01-04") =>
      fetch(api + "/api/market-data/openbb/equity/history?" + new URLSearchParams({
        symbol, provider, start_date:start, end_date:end}));
    const main = await call("petr4.sa");
    assert.equal(main.status, 200);
    const body = await main.json();
    assert.equal(body.source, "openbb");
    assert.equal(body.symbol, "PETR4.SA");
    assert.deepEqual(body.results.map(x => [x.date, x.close, x.volume]),
      [["2026-01-02",11,100],["2026-01-03",12,null]]);
    assert.equal(upstreamCalls[0].pathname, "/api/v1/equity/price/historical");
    assert.equal(upstreamCalls[0].searchParams.get("provider"), "yfinance");
    assert.equal(upstreamCalls[0].searchParams.get("interval"), "1d");
    const br = await call("PETR4", "broadcast");
    assert.equal(br.status, 200);
    assert.equal((await br.json()).source, "openbb-brazil");
    assert.equal(upstreamCalls[1].pathname, "/broadcast/equity/price/historical");
    assert.equal(upstreamCalls[1].searchParams.get("provider"), null);
    assert.equal((await call("PETR4&provider=broadcast")).status, 400);
    assert.equal((await call("PETR4", "yfinance", "2026-02-30")).status, 400);
    assert.equal(upstreamCalls.length, 2);
    for (const symbol of ["REDIRECT","INVALID","DUP","LARGE","FAIL"]) {
      const failed = await call(symbol);
      assert.equal(failed.status, 502, symbol);
      assert.doesNotMatch(await failed.text(), /non-public/);
    }
    assert.ok(upstreamCalls.every(url => url.pathname !== "/should-not-fetch"));
    assert.deepEqual((await (await call("EMPTY")).json()).results, []);
    console.log("OpenBB history HTTP contract passed");
  } finally {
    child.kill("SIGTERM");
    upstream.close();
    await once(child, "exit");
  }
}
run().catch(err => { console.error(err); process.exitCode = 1; });
