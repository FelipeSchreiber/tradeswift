import { useEffect, useState } from 'react'
import { api } from '../api.js'
import Plot from './Plot.jsx'
import Doc from './Doc.jsx'

// Aba 2 — preços de opções observados → superfície de vol implícita por inversão
// de Black-Scholes / Garman-Kohlhagen.
export default function CalculoVol({ market }) {
  const [data, setData] = useState(null)
  const [err, setErr] = useState(null)
  const [loading, setLoading] = useState(false)
  const [tenor, setTenor] = useState(null)

  useEffect(() => {
    let alive = true
    setLoading(true)
    setErr(null)
    api
      .observedVol(market)
      .then((d) => {
        if (!alive) return
        setData(d)
        setTenor((t) => t ?? d.tenors[0])
      })
      .catch((e) => alive && setErr(e.message))
      .finally(() => alive && setLoading(false))
    return () => { alive = false }
  }, [market])

  if (err) return <div className="error">Erro: {err}</div>

  const surf = data && {
    type: 'surface',
    x: data.ks,
    y: data.Ts,
    z: data.z.map((row) => row.map((v) => v * 100)),
    colorscale: 'Viridis',
    colorbar: { title: 'IV %' },
  }
  const rows = data ? data.points.filter((p) => p.tenor === tenor) : []

  return (
    <div>
      <h2>Cálculo de vol · superfície observada (Black-Scholes)</h2>
      <Doc title="Sobre · Etapa 2: Cálculo de vol">
        <p>
          No mercado não observamos a volatilidade diretamente — observamos <b>preços de
          opções</b>. Aqui geramos preços de opções OTM (calls acima do forward, puts abaixo)
          e recuperamos a <b>vol implícita</b> invertendo a fórmula de Garman-Kohlhagen para FX:
        </p>
        <div className="formula">
          encontre σ tal que <b>GK(S, K, T, r<sub>d</sub>, r<sub>f</sub>, σ) = preço observado</b>
          <span className="muted"> — inversão por Brent (root-finding).</span>
        </div>
        <p>
          Diferente da etapa 1 (insumos teóricos), esta superfície é o que se <i>reconstrói a
          partir de preços</i> — com o ruído de preço propagado para a vol. É o insumo honesto
          para a interpolação.
        </p>
      </Doc>

      {loading || !data ? (
        <div className="muted">Calculando superfície observada…</div>
      ) : (
        <>
          <Plot
            data={[surf]}
            layout={{
              height: 520, margin: { l: 0, r: 0, t: 10, b: 0 },
              scene: {
                xaxis: { title: 'k = ln(K/F)' },
                yaxis: { title: 'T (anos)' },
                zaxis: { title: 'IV observada (%)' },
              },
            }}
            style={{ height: 520 }}
          />

          <h3>Preços de opções → IV (por tenor)</h3>
          <div className="toolbar">
            <label className="field inline">
              <span>Tenor</span>
              <select value={tenor ?? ''} onChange={(e) => setTenor(e.target.value)}>
                {data.tenors.map((t) => (
                  <option key={t} value={t}>{t}</option>
                ))}
              </select>
            </label>
          </div>
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>tipo</th><th>k</th><th>strike K</th><th>preço</th><th>IV (%)</th>
                </tr>
              </thead>
              <tbody>
                {rows.map((p, i) => (
                  <tr key={i}>
                    <td>{p.option}</td>
                    <td>{p.k >= 0 ? `+${p.k.toFixed(3)}` : p.k.toFixed(3)}</td>
                    <td>{p.K.toFixed(4)}</td>
                    <td>{p.price.toFixed(5)}</td>
                    <td>{(p.iv * 100).toFixed(2)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </>
      )}
    </div>
  )
}
