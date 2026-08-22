import { useEffect, useState } from 'react'
import { api } from '../api.js'
import Plot from './Plot.jsx'
import SubTabs from './SubTabs.jsx'
import { Tex, TexBlock } from './Tex.jsx'

const r = String.raw

const METHOD_ORDER = ['linear', 'spline', 'poly', 'svi', 'sabr']
const METHOD_LABELS = {
  linear: 'Linear por partes', spline: 'Spline cúbico', poly: 'Polinomial (grau 2)',
  svi: 'SVI (Gatheral)', sabr: 'SABR (Hagan)',
}

const TABS = [
  { id: 'superficie', label: 'Superfície' },
  { id: 'formula', label: 'Fórmula' },
  { id: 'decomposicao', label: 'Decomposição' },
  { id: 'flyrr', label: 'Fly & Risk Reversal' },
]

const fmt = (x, d = 5) => (x == null || !Number.isFinite(x) ? '—' : x.toFixed(d))
const pct = (x, d = 2) => (x == null || !Number.isFinite(x) ? '—' : (x * 100).toFixed(d))

// Uma linha da tabela de RR/Fly em pontos de vol (×100), tolerante a pivôs None.
function rrFly(row) {
  const rr = (c, p) => (c == null || p == null ? null : (c - p) * 100)
  const fly = (c, p, atm) =>
    (c == null || p == null || atm == null ? null : ((c + p) / 2 - atm) * 100)
  return {
    rr25: rr(row.c25, row.p25), fly25: fly(row.c25, row.p25, row.atm),
    rr10: rr(row.c10, row.p10), fly10: fly(row.c10, row.p10, row.atm),
  }
}

// Aba 4 — vol local de Dupire derivada da interpolação escolhida.
export default function LocalVol({
  market, ds = { source: 'sim', underlying: 'BTCUSDT' }, method = 'svi', setMethod,
}) {
  const [surf, setSurf] = useState(null)
  const [err, setErr] = useState(null)
  const [loading, setLoading] = useState(false)

  // Bloco B — ponto (k, T) de debug + decomposição dos termos de Gatheral.
  const [kDbg, setKDbg] = useState(0)
  const [tDbg, setTDbg] = useState(0.5)
  const [decomp, setDecomp] = useState(null)

  // Bloco C — smile por delta da superfície de insumos (para RR/Fly).
  const [smile, setSmile] = useState(null)

  const [tab, setTab] = useState('superficie')

  const binance = ds.source === 'binance'

  useEffect(() => {
    let alive = true
    setLoading(true)
    setErr(null)
    const req = binance
      ? api.binanceLocalvolSurface(ds.underlying, method)
      : api.localvolSurface(market, method)
    req
      .then((d) => alive && setSurf(d))
      .catch((e) => alive && setErr(e.message))
      .finally(() => alive && setLoading(false))
    return () => { alive = false }
  }, [market, method, binance, ds.underlying])

  useEffect(() => {
    let alive = true
    const req = binance
      ? api.binanceLocalvolDecompose(ds.underlying, method, kDbg, tDbg)
      : api.localvolDecompose(market, method, kDbg, tDbg)
    req.then((d) => alive && setDecomp(d)).catch(() => alive && setDecomp(null))
    return () => { alive = false }
  }, [market, method, binance, ds.underlying, kDbg, tDbg])

  useEffect(() => {
    let alive = true
    const req = binance ? api.binanceObservedSurface(ds.underlying) : api.observedVol(market)
    req
      .then((d) => alive && setSmile(d.smile ?? null))
      .catch(() => alive && setSmile(null))
    return () => { alive = false }
  }, [market, binance, ds.underlying])

  if (err) return <div className="error">Erro: {err}</div>

  // Termos do denominador de Gatheral, na ordem em que somam a 1 + ...
  const denomRows = decomp && [
    [r`w = \sigma_{\text{BS}}^2\,T`, fmt(decomp.w, 6)],
    [r`\sigma_{\text{impl}} = \sqrt{w/T}`, `${pct(decomp.implied_vol)} %`],
    [r`\partial_k w`, fmt(decomp.dwdk, 6)],
    [r`\partial_{kk} w`, fmt(decomp.d2wdk2, 6)],
    [r`\partial_T w \;\text{(numerador)}`, fmt(decomp.dwdT, 6)],
    [r`-\dfrac{k}{w}\,\partial_k w`, fmt(decomp.term_skew, 6)],
    [r`\tfrac14\!\left(-\tfrac14 - \tfrac1w + \tfrac{k^2}{w^2}\right)(\partial_k w)^2`, fmt(decomp.term_quartic, 6)],
    [r`\tfrac12\,\partial_{kk} w`, fmt(decomp.term_curv, 6)],
    [r`\text{denominador} = 1 + \textstyle\sum \text{termos}`, fmt(decomp.denom, 6)],
    [r`v_L = \partial_T w / \text{denom}`, fmt(decomp.v_loc, 6)],
    [r`\sigma_{LV} = \sqrt{v_L}`, `${pct(decomp.sigma_lv)} %`],
  ]

  return (
    <div>
      <h2>Calculadora LV · vol local de Dupire (Gatheral)</h2>

      <div className="toolbar">
        <label className="field inline">
          <span>Interpolação base</span>
          <select value={method} onChange={(e) => setMethod && setMethod(e.target.value)}>
            {METHOD_ORDER.map((m) => (
              <option key={m} value={m}>{METHOD_LABELS[m]}</option>
            ))}
          </select>
        </label>
        {loading && <span className="muted">calculando…</span>}
      </div>

      <SubTabs tabs={TABS} active={tab} onSelect={setTab} />

      {tab === 'superficie' && (
        loading || !surf ? (
          <div className="muted">Calculando superfície de vol local…</div>
        ) : (
          <>
            <Plot
              data={[
                {
                  type: 'surface', name: 'local vol', x: surf.ks, y: surf.Ts,
                  z: surf.local.map((row) => row.map((v) => v * 100)),
                  colorscale: 'Inferno', colorbar: { title: 'LV %' },
                },
                {
                  type: 'surface', name: 'implied vol', x: surf.ks, y: surf.Ts,
                  z: surf.implied.map((row) => row.map((v) => v * 100)),
                  colorscale: 'Blues', opacity: 0.4, showscale: false,
                },
              ]}
              layout={{
                height: 540, margin: { l: 0, r: 0, t: 10, b: 0 },
                scene: {
                  xaxis: { title: 'k = ln(K/F)' }, yaxis: { title: 'T (anos)' },
                  zaxis: { title: 'vol (%)' },
                },
              }}
              style={{ height: 540 }}
            />
            <p className="muted small">
              Superfície sólida = vol local (Gatheral); superfície azul translúcida = vol implícita.
              A vol local é alimentada à simulação (etapa 5) e à precificação (etapa 6).
            </p>
          </>
        )
      )}

      {tab === 'formula' && (
      <>
      {/* Bloco A — equação de Gatheral–Dupire em LaTeX */}
      <h3>Equação de Dupire (forma em strike)</h3>
      <TexBlock>{r`\sigma_{LV}^2(K,T) = \frac{\dfrac{\partial C}{\partial T} + (r_d - r_f)\,K\dfrac{\partial C}{\partial K} + r_f\,C}{\tfrac12 K^2 \dfrac{\partial^2 C}{\partial K^2}}.`}</TexBlock>

      <h3>Forma de Gatheral (variância total)</h3>
      <p>
        Em coordenadas <Tex>{r`k=\ln(K/F)`}</Tex> e <Tex>{r`w(k,T)=\sigma_{\text{BS}}^2 T`}</Tex>,
        a variância local é (Gatheral, <i>The Volatility Surface</i>, eq. 1.10):
      </p>
      <TexBlock>{r`\sigma_{LV}^2 = \frac{\partial_T w}{\,1 - \dfrac{k}{w}\partial_k w + \dfrac14\!\left(-\dfrac14 - \dfrac{1}{w} + \dfrac{k^2}{w^2}\right)(\partial_k w)^2 + \dfrac12\,\partial_{kk} w\,}.`}</TexBlock>
      <p>
        A variância total é interpolada linearmente em <Tex>{r`T`}</Tex> entre slices e as derivadas
        usam diferenças finitas centrais:
      </p>
      <TexBlock>{r`w(k,T) = (1-\lambda)\,w_{j-1}(k) + \lambda\,w_j(k), \quad \lambda = \frac{T - T_{j-1}}{T_j - T_{j-1}},`}</TexBlock>
      <TexBlock>{r`\partial_k w \approx \frac{w(k+h)-w(k-h)}{2h}, \quad \partial_{kk} w \approx \frac{w(k+h)-2w(k)+w(k-h)}{h^2}.`}</TexBlock>
      </>
      )}

      {tab === 'decomposicao' && (
      <>
      {/* Bloco B — decomposição numérica dos parâmetros no ponto (k, T) */}
      <h3>Decomposição dos parâmetros · debug do denominador</h3>
      <div className="toolbar">
        <label className="field inline">
          <span>k = ln(K/F)</span>
          <input
            type="number" step="0.01" value={kDbg}
            onChange={(e) => setKDbg(Number(e.target.value))}
          />
        </label>
        <label className="field inline">
          <span>T (anos)</span>
          <input
            type="number" step="0.05" min={decomp?.T_min} max={decomp?.T_max} value={tDbg}
            onChange={(e) => setTDbg(Number(e.target.value))}
          />
        </label>
        {decomp && (
          <span className="muted small">
            faixa de T: {fmt(decomp.T_min, 3)}–{fmt(decomp.T_max, 3)} · avaliado em T={fmt(decomp.T, 3)}
          </span>
        )}
      </div>
      {decomp ? (
        <div className="table-wrap">
          <table>
            <thead>
              <tr><th>componente</th><th>valor</th></tr>
            </thead>
            <tbody>
              {denomRows.map(([tex, val], i) => (
                <tr key={i}>
                  <td><Tex>{tex}</Tex></td>
                  <td>{val}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : (
        <p className="muted">Calculando decomposição…</p>
      )}
      <p className="muted small">
        Cada termo usa diferenças finitas centrais sob o método de interpolação selecionado. O
        denominador é <Tex>{r`1`}</Tex> mais os três termos acima; quando ele se aproxima de zero a
        vol local dispara (arbitragem de calendário/borboleta na superfície de insumos).
      </p>
      </>
      )}

      {tab === 'flyrr' && (
      <>
      {/* Bloco C — Fly & Risk Reversal da superfície de insumos (por delta) */}
      <h3>Fly &amp; Risk Reversal · superfície de insumos (por delta)</h3>
      {smile ? (
        <>
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>tenor (DU)</th>
                  <th>RR 25Δ</th><th>Fly 25Δ</th><th>RR 10Δ</th><th>Fly 10Δ</th>
                </tr>
              </thead>
              <tbody>
                {smile.map((row) => {
                  const m = rrFly(row)
                  return (
                    <tr key={row.tenor}>
                      <td>{row.du} <span className="muted small">({row.tenor})</span></td>
                      <td>{fmt(m.rr25, 2)}</td>
                      <td>{fmt(m.fly25, 2)}</td>
                      <td>{fmt(m.rr10, 2)}</td>
                      <td>{fmt(m.fly10, 2)}</td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>
          <p className="muted small">
            Valores em pontos de vol. <b>RR</b> = skew (call − put) de mesmo delta; positivo → calls
            mais caras. <b>Fly</b> = curvatura, média das asas menos a ATM; positivo → sorriso convexo.
          </p>
        </>
      ) : (
        <p className="muted">Smile por delta indisponível para esta fonte.</p>
      )}
      </>
      )}
    </div>
  )
}
