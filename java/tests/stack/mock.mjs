import {createServer} from 'node:http';

const time = Date.UTC(2090, 0, 1);
const optionSymbols = [];
const quotes = [];
for (const days of [30, 90, 180, 365]) {
  for (let k = 80; k <= 120; k += 5) {
    for (const side of ['CALL', 'PUT']) {
      const symbol = `BTC-${days}-${k}-${side[0]}`;
      optionSymbols.push({symbol, side, underlying:'BTCUSDT',
        expiryDate:time + days * 86400000, strikePrice:String(k)});
      const intrinsic = Math.max(0, side === 'CALL' ? 100-k : k-100);
      const mid = intrinsic + Math.sqrt(days / 30) * 3 * Math.exp(-Math.abs(k-100)/12);
      quotes.push({symbol, bidPrice:String(mid-.01), askPrice:String(mid+.01)});
    }
  }
}
const responses = {
  '/api/v3/ping': {},
  '/eapi/v1/ping': {},
  '/sapi/v1/system/status': {status:0, msg:'ok'},
  '/eapi/v1/index': {time, indexPrice:'100'},
  '/eapi/v1/exchangeInfo': {optionSymbols},
  '/eapi/v1/ticker': quotes,
  '/api/v3/klines': [0,1].map(i => {
    const start = Date.UTC(2024,0,1+i);
    return [start,'100','110','90','105','5',start+86399999,'500',10,'2','200','0'];
  })
};
createServer((request, response) => {
  const data = responses[new URL(request.url, 'http://exchange').pathname];
  response.writeHead(data ? 200 : 404, {'content-type':'application/json'});
  response.end(JSON.stringify(data));
}).listen(9000);
