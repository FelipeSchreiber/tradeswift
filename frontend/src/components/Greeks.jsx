import { useEffect, useState } from 'react'
import { api } from '../api.js'
import Plot from './Plot.jsx'
import Doc from './Doc.jsx'

const GREEKS = [
  { key: 'delta', title: 'Delta (Δ)', desc: '∂Preço/∂S', color: '#4e79a7' },
  { key: 'gamma', title: 'Gamma (Γ)', desc: '∂²Preço/∂S²', color: '#59a14f' },
  { key: 'vega', title: 'Vega (por 1%)', desc: '∂Preço/∂σ', color: '#b07aa1' },
  { key: 'theta', title: 'Theta (por dia)', desc: '∂Preço/∂t', color: '#e15759' },
  { key: 'rho', title: 'Rho (por 1%)', desc: '∂Preço/∂r_d', color: '#edc948' },
]

// Aba 7 — gregas da opção precificada na etapa 6, ao longo do spot.
export default function Greeks({ market, pricing, onGoTo }) {
  const [data, setData] = useState(null)
  const [err, setErr] = useState(null)
  const [loading, setLoading] = useState(false)

  const inputs = pricing?.inputs ?? null

  useEffect(() => {
    if (!inputs) return
    let alive = true
    setLoading(true)
    setErr(null)
    api
      .greeks(market, inputs.option, inputs.style, inputs.T, inputs.K, inputs.method)
      .then((d) => alive && setData(d))
      .catch((e) => alive && setErr(e.message))
      .finally(() => alive && setLoading(false))
    return () => { alive = false }
  }, [market, inputs])

  return (
    <div>
      <h2>Greeks · sensibilidades da opção</h2>
      <Doc title="Sobre · Etapa 7: Greeks">
        <p>
          As gregas medem a sensibilidade do preço a cada fator de risco. São calculadas para a
          <b> opção precificada na etapa 6</b> (mesmo tipo, strike, prazo e método), avaliadas com
          as fórmulas analíticas de Garman-Kohlhagen na vol implícita da superfície, ao longo de
          uma faixa de spot.
        </p>
        <ul className="muted">
          <li><b>Δ</b> hedge direcional · <b>Γ</b> convexidade · <b>Vega</b> exposição à vol ·
          <b> Θ</b> decaimento temporal · <b>ρ</b> sensibilidade à taxa BRL.</li>
        </ul>
        {inputs?.style === 'american' && (
          <p className="muted small">
            Nota: para a opção americana as gregas GK são uma <b>aproximação</b> (ignoram o prêmio
            de exercício antecipado).
          </p>
        )}
      </Doc>

      {!inputs ? (
        <div className="warn">
          Nenhuma opção precificada ainda.{' '}
          <button className="link-btn" onClick={() => onGoTo('preco')}>
            Vá para a etapa 6 (Precificação)
          </button>{' '}
          e precifique uma opção primeiro.
        </div>
      ) : (
        <>
          <p className="muted small">
            Opção: {inputs.option} {inputs.style} · K = {inputs.K} · T = {inputs.T}a ·
            método {inputs.method}.
          </p>
          {err && <div className="error">Erro: {err}</div>}
          {loading || !data ? (
            <div className="muted">Calculando gregas…</div>
          ) : (
            <div className="greeks-grid">
              {GREEKS.map((g) => (
                <div key={g.key} className="greek-cell">
                  <h4>{g.title} <span className="muted small">{g.desc}</span></h4>
                  <Plot
                    data={[
                      {
                        type: 'scatter', mode: 'lines', name: g.title,
                        x: data.spots, y: data[g.key], line: { color: g.color },
                      },
                      {
                        type: 'scatter', mode: 'lines', name: 'spot atual',
                        x: [data.spot, data.spot],
                        y: [Math.min(...data[g.key]), Math.max(...data[g.key])],
                        line: { color: '#888', dash: 'dot', width: 1 }, showlegend: false,
                      },
                    ]}
                    layout={{
                      height: 280, margin: { l: 55, r: 10, t: 10, b: 40 },
                      xaxis: { title: 'spot S' }, yaxis: { title: g.title },
                      showlegend: false,
                    }}
                    style={{ height: 280 }}
                  />
                </div>
              ))}
            </div>
          )}
        </>
      )}
    </div>
  )
}
