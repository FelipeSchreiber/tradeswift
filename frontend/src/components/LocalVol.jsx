import { useEffect, useState } from 'react'
import { api } from '../api.js'
import Plot from './Plot.jsx'

export default function LocalVol({ market }) {
  const [surf, setSurf] = useState(null)
  const [err, setErr] = useState(null)
  const [loading, setLoading] = useState(false)

  // form de precificacao
  const [option, setOption] = useState('call')
  const [T, setT] = useState(0.5)
  const [K, setK] = useState(5.4)
  const [nPaths, setNPaths] = useState(40000)
  const [quote, setQuote] = useState(null)
  const [pricing, setPricing] = useState(false)

  useEffect(() => {
    let alive = true
    setLoading(true)
    setErr(null)
    setQuote(null)
    api
      .localvolSurface(market)
      .then((d) => alive && setSurf(d))
      .catch((e) => alive && setErr(e.message))
      .finally(() => alive && setLoading(false))
    return () => {
      alive = false
    }
  }, [market])

  const price = async () => {
    setPricing(true)
    setErr(null)
    try {
      const q = await api.price(market, option, T, K, nPaths)
      setQuote(q)
    } catch (e) {
      setErr(e.message)
    } finally {
      setPricing(false)
    }
  }

  if (err) return <div className="error">Erro: {err}</div>

  return (
    <div>
      <h2>Local Volatility · Gatheral</h2>
      <p className="muted">
        Variancia local de Dupire derivada da superficie SVI; preco por Monte Carlo.
      </p>

      {loading || !surf ? (
        <div className="muted">Calculando superficie de vol local…</div>
      ) : (
        <Plot
          data={[
            {
              type: 'surface', name: 'local vol', x: surf.ks, y: surf.Ts,
              z: surf.local.map((row) => row.map((v) => v * 100)),
              colorscale: 'Inferno', colorbar: { title: 'LV %' }
            },
            {
              type: 'surface', name: 'implied vol', x: surf.ks, y: surf.Ts,
              z: surf.implied.map((row) => row.map((v) => v * 100)),
              colorscale: 'Blues', opacity: 0.4, showscale: false
            }
          ]}
          layout={{
            height: 540, margin: { l: 0, r: 0, t: 10, b: 0 },
            scene: {
              xaxis: { title: 'k = ln(K/F)' }, yaxis: { title: 'T (anos)' },
              zaxis: { title: 'vol (%)' }
            }
          }}
          style={{ height: 540 }}
        />
      )}
      <p className="muted small">
        Superficie sólida = vol local (Gatheral); superfície azul translúcida = vol implícita.
      </p>

      <div className="formula">
        σ<sub>LV</sub>² = ∂<sub>T</sub>w / [ 1 − (k/w)∂<sub>k</sub>w + ¼(−¼ − 1/w + k²/w²)(∂<sub>k</sub>w)² + ½ ∂<sub>kk</sub>w ]
        <span className="muted"> — Gatheral, com w = σ²T e k = ln(K/F).</span>
      </div>

      <h3>Precificar uma opcao</h3>
      <div className="toolbar">
        <label className="field inline">
          <span>Tipo</span>
          <select value={option} onChange={(e) => setOption(e.target.value)}>
            <option value="call">call</option>
            <option value="put">put</option>
          </select>
        </label>
        <label className="field inline">
          <span>T (anos)</span>
          <input type="number" step="0.05" min="0.05" max="1"
            value={T} onChange={(e) => setT(parseFloat(e.target.value))} />
        </label>
        <label className="field inline">
          <span>Strike K</span>
          <input type="number" step="0.05"
            value={K} onChange={(e) => setK(parseFloat(e.target.value))} />
        </label>
        <label className="field inline">
          <span>Caminhos MC</span>
          <select value={nPaths} onChange={(e) => setNPaths(parseInt(e.target.value))}>
            {[10000, 20000, 40000, 80000].map((n) => (
              <option key={n} value={n}>{n.toLocaleString()}</option>
            ))}
          </select>
        </label>
        <button className="primary" onClick={price} disabled={pricing}>
          {pricing ? 'Simulando…' : 'Precificar'}
        </button>
      </div>

      {quote && (
        <div>
          <div className="metrics">
            <Metric label="Preco MC (LV)" value={quote.price.toFixed(5)}
              sub={`± ${quote.stderr.toFixed(5)}`} />
            <Metric label="Preco BS (vol impl.)" value={quote.bs.toFixed(5)} />
            <Metric label="Dif. MC − BS" value={(quote.diff >= 0 ? '+' : '') + quote.diff.toFixed(5)} />
            <Metric label="Vol implicita" value={`${(quote.iv * 100).toFixed(2)}%`} />
          </div>
          <p className="muted small">
            Forward T={T.toFixed(2)}a: {quote.F.toFixed(4)} · k = ln(K/F) = {quote.k.toFixed(4)} ·
            vol local em (K,T): {(quote.local_vol * 100).toFixed(2)}%
          </p>
          {Math.abs(quote.diff) <= 3 * quote.stderr ? (
            <div className="ok">
              MC sob vol local ≈ BS dentro de ~3 erros-padrão — consistência esperada: a vol
              local de Dupire reproduz, por construção, os preços vanilla da superfície implícita.
            </div>
          ) : (
            <div className="warn">
              Diferença acima de 3 erros-padrão: aumente os caminhos ou verifique a região de
              extrapolação da superfície.
            </div>
          )}
        </div>
      )}
    </div>
  )
}

function Metric({ label, value, sub }) {
  return (
    <div className="metric">
      <span className="metric-label">{label}</span>
      <span className="metric-value">{value}</span>
      {sub && <span className="metric-sub muted">{sub}</span>}
    </div>
  )
}
