import { useEffect, useState } from 'react'
import Plot from './Plot.jsx'
import SubTabs from './SubTabs.jsx'
import { Tex, TexBlock } from './Tex.jsx'
import { simPortfolioHeatmap, simHorizonBands } from './sharpeSim.js'

const r = String.raw

const N_SIMS = 1000
const SIGMA = 0.2

// Abas da simulação — `id` é o slug da URL (/laboratorio/matematica/sharpe/<id>)
export const SHARPE_ABAS = [
  { id: 'estrategias', label: 'Sharpe de carteira × nº de estratégias' },
  { id: 'horizonte', label: 'Incerteza do Sharpe × horizonte' },
]

// Roda uma simulação pesada fora do ciclo de render (deixa a UI pintar "Simulando…")
function useSimulation(run, deps) {
  const [result, setResult] = useState(null)
  const [busy, setBusy] = useState(true)
  useEffect(() => {
    setBusy(true)
    const id = setTimeout(() => {
      setResult(run())
      setBusy(false)
    }, 30)
    return () => clearTimeout(id)
  }, deps) // eslint-disable-line react-hooks/exhaustive-deps
  return { result, busy }
}

export default function SharpeSim({ aba, onNavigate }) {
  const [seed, setSeed] = useState(1)
  const active = SHARPE_ABAS.some((a) => a.id === aba) ? aba : SHARPE_ABAS[0].id

  return (
    <div className="doc-page">
      <h2>🎲 Simulação Sharpe Ratios</h2>
      <SubTabs tabs={SHARPE_ABAS} active={active} onSelect={(next) => onNavigate({ aba: next })} />

      {active === 'estrategias'
        ? <HeatmapTab seed={seed} onResimulate={() => setSeed((s) => s + 1)} />
        : <BandsTab seed={seed} onResimulate={() => setSeed((s) => s + 1)} />}

      {active === 'estrategias' ? <MetodologiaCarteira /> : <MetodologiaHorizonte />}
    </div>
  )
}

function SimBar({ busy, onResimulate, children }) {
  return (
    <div style={{ display: 'flex', alignItems: 'center', gap: 12, flexWrap: 'wrap', margin: '8px 0 12px' }}>
      <span>{N_SIMS.toLocaleString('pt-BR')} simulações · σ = {SIGMA * 100}% a.a. · 252 dias úteis/ano</span>
      {children}
      <button type="button" className="btn-small" onClick={onResimulate} disabled={busy}>
        {busy ? 'Simulando…' : '↻ Re-simular'}
      </button>
    </div>
  )
}

// ── Aba 1: heatmap Sharpe médio da carteira (nº de estratégias × Sharpe individual) ──
const HEATMAP_YEARS = 1

// Estatística exibida em cada célula do heatmap
const HEATMAP_STATS = [
  { id: 'mean', label: 'Média', theory: 'theory', name: 'SR médio', tex: 'SR·√X' },
  { id: 'p025', label: 'Limite inferior 95% (−1,96σ)', theory: 'theoryP025', name: 'SR p2,5%', tex: 'SR·√X − 1,96·EP' },
]

function HeatmapTab({ seed, onResimulate }) {
  const years = HEATMAP_YEARS
  const [statId, setStatId] = useState('mean')
  const stat = HEATMAP_STATS.find((s) => s.id === statId)
  const { result, busy } = useSimulation(
    () => simPortfolioHeatmap({ nSims: N_SIMS, years, maxN: 20, seed }),
    [seed]
  )

  return (
    <>
      <SimBar busy={busy} onResimulate={onResimulate}>
        <span style={{ display: 'flex', gap: 6, alignItems: 'center' }}>
          {HEATMAP_STATS.map((s) => (
            <button
              key={s.id}
              type="button"
              className={statId === s.id ? 'btn-small active' : 'btn-small'}
              onClick={() => setStatId(s.id)}
            >
              {s.label}
            </button>
          ))}
        </span>
      </SimBar>

      {result ? (
        <Plot
          data={[
            {
              type: 'heatmap',
              // transposta: z[j][k] = SR da estratégia j × nº de estratégias k
              x: result.ns,
              y: result.sharpes.map((s) => s.toFixed(2)),
              z: result.sharpes.map((_, j) => result[stat.id].map((row) => row[j])),
              customdata: result.sharpes.map((_, j) => result[stat.theory].map((row) => row[j])),
              texttemplate: '%{z:.2f}',
              hovertemplate:
                'Nº estratégias: %{x}<br>SR estratégia: %{y}<br>' +
                `SR carteira (${stat.name}): %{z:.3f}` +
                `<br>Teórico ${stat.tex}: %{customdata:.3f}<extra></extra>`,
              colorscale: 'Viridis',
              colorbar: { title: { text: stat.name } },
              xgap: 1,
              ygap: 1,
            },
          ]}
          layout={{
            height: 560,
            title: `${statId === 'mean' ? 'Sharpe médio' : 'Limite inferior 95% (p2,5%) do Sharpe'} da carteira equal-weight (${years} ${years === 1 ? 'ano' : 'anos'} de observação)`,
            margin: { l: 80, r: 20, t: 50, b: 60 },
            xaxis: { title: 'Nº de estratégias', dtick: 1 },
            yaxis: { title: 'Sharpe de cada estratégia (movimento browniano)', type: 'category' },
          }}
          style={{ height: 560, opacity: busy ? 0.5 : 1 }}
        />
      ) : (
        <p>Simulando…</p>
      )}
    </>
  )
}

// ── Aba 2: velas com a faixa de 90% do Sharpe observado por anos de observação ──
function BandsTab({ seed, onResimulate }) {
  const { result, busy } = useSimulation(
    () => simHorizonBands({ nSims: N_SIMS, sigma: SIGMA, seed: seed + 1000 }),
    [seed]
  )

  return (
    <>
      <SimBar busy={busy} onResimulate={onResimulate} />
      {result ? (
        <div
          style={{
            display: 'grid',
            gridTemplateColumns: 'repeat(auto-fit, minmax(380px, 1fr))',
            gap: 16,
            opacity: busy ? 0.5 : 1,
          }}
        >
          {result.series.map((s) => <BandChart key={s.sr} years={result.years} serie={s} />)}
        </div>
      ) : (
        <p>Simulando…</p>
      )}
    </>
  )
}

function BandChart({ years, serie }) {
  const st = serie.stats
  return (
    <Plot
      data={[
        {
          // Vela = banda de 90% simulada (percentil 5% → 95%)
          type: 'bar',
          name: 'Banda simulada 90%',
          x: years,
          base: st.map((q) => q.p05),
          y: st.map((q) => q.p95 - q.p05),
          customdata: st.map((q) => [q.p95, q.p05]),
          width: 0.5,
          marker: { color: 'rgba(78,121,167,0.45)', line: { color: '#4e79a7', width: 1.5 } },
          hovertemplate:
            'Anos de observação: %{x}<br>Superior 90%: %{customdata[0]:.2f}<br>Inferior 90%: %{customdata[1]:.2f}<extra></extra>',
        },
        {
          type: 'scatter', mode: 'lines', name: 'Banda teórica 90%',
          x: years, y: st.map((q) => q.hi),
          line: { color: '#f28e2b', width: 1, dash: 'dot' },
          hovertemplate: 'Teórico superior 90%: %{y:.2f}<extra></extra>',
        },
        {
          type: 'scatter', mode: 'lines', name: 'Banda teórica 90%', showlegend: false,
          x: years, y: st.map((q) => q.lo),
          line: { color: '#f28e2b', width: 1, dash: 'dot' },
          hovertemplate: 'Teórico inferior 90%: %{y:.2f}<extra></extra>',
        },
        {
          // Sharpe verdadeiro — trace (e não shape) para aparecer na legenda
          type: 'scatter', mode: 'lines', name: 'Média',
          x: [0.4, years.length + 0.6], y: [serie.sr, serie.sr],
          line: { color: '#e15759', width: 1.5, dash: 'dash' },
          hovertemplate: `Média: ${serie.sr}<extra></extra>`,
        },
      ]}
      layout={{
        height: 380,
        title: `Sharpe Ratio ${serie.sr}`,
        margin: { l: 55, r: 10, t: 45, b: 45 },
        xaxis: { title: 'Anos de observação', dtick: 1, range: [0.4, years.length + 0.6] },
        yaxis: { title: 'Sharpe Ratio', zeroline: true },
        legend: { orientation: 'h', x: 0, y: -0.22 },
      }}
      style={{ height: 380 }}
    />
  )
}

// ── Metodologia (abaixo dos gráficos — cada aba mostra a sua) ──
function MetodologiaCarteira() {
  return (
    <div className="doc-page-body" style={{ marginTop: 32 }}>
      <section>
        <h2 style={{ fontSize: '1.15rem', borderBottom: '2px solid var(--accent)', paddingBottom: '6px' }}>
          Metodologia — Sharpe de carteira com X estratégias
        </h2>
        <p>
          Cada estratégia <Tex>{r`i`}</Tex> é um <b>movimento browniano aritmético</b> com Sharpe
          verdadeiro <Tex>{r`SR`}</Tex> e volatilidade <Tex>{r`\sigma = 20\%`}</Tex> a.a. O retorno
          diário (<Tex>{r`\Delta t = 1/252`}</Tex>) é
        </p>
        <TexBlock>{r`r_{i,t} = \mu\,\Delta t + \sigma\sqrt{\Delta t}\,Z_{i,t}, \qquad \mu = SR\cdot\sigma, \qquad Z_{i,t}\overset{iid}{\sim}\mathcal{N}(0,1).`}</TexBlock>
        <p>
          As <Tex>{r`X`}</Tex> estratégias são independentes entre si e a carteira tem pesos iguais{' '}
          <Tex>{r`w_i = 1/X`}</Tex>, rebalanceada a cada período:
        </p>
        <TexBlock>{r`r_{P,t} = \frac{1}{X}\sum_{i=1}^{X} r_{i,t} = \mu\,\Delta t + \sigma\sqrt{\Delta t}\,\bar Z_{X,t}, \qquad \operatorname{Var}(\bar Z_{X,t}) = \tfrac{1}{X}.`}</TexBlock>
        <p>
          O retorno esperado não muda, mas a volatilidade cai para <Tex>{r`\sigma/\sqrt{X}`}</Tex>. Logo,
          o Sharpe teórico da carteira é
        </p>
        <TexBlock>{r`SR_P = \frac{\mu}{\sigma/\sqrt{X}} = SR\cdot\sqrt{X}.`}</TexBlock>
        <p>
          Em cada uma das 1.000 rodadas, simulamos 1 ano de retornos diários e
          calculamos o Sharpe observado anualizado, com <Tex>{r`r_f = 0`}</Tex>:
        </p>
        <TexBlock>{r`\widehat{SR}_P = \frac{\bar r_P}{s_P}\sqrt{252}.`}</TexBlock>
        <p>
          No modo <b>Média</b>, cada célula do heatmap é a média de <Tex>{r`\widehat{SR}_P`}</Tex> entre as
          rodadas. No modo <b>Limite inferior 95%</b>, é o percentil 2,5% da distribuição simulada, o
          ponto <Tex>{r`-1{,}96\,\sigma`}</Tex> abaixo da média sob normalidade. É o Sharpe que a carteira
          supera em 97,5% das rodadas, e o teórico correspondente é{' '}
          <Tex>{r`SR\sqrt{X} - 1{,}96\sqrt{(1 + SR_P^2/(2\cdot 252))/T}`}</Tex>. Os mesmos
          choques <Tex>{r`Z`}</Tex> servem para todos os valores de <Tex>{r`SR`}</Tex> da grade: o drift só
          desloca a média amostral, então <Tex>{r`\widehat{SR}_P = (SR\sqrt{\Delta t} + \bar m)/\bar s\cdot\sqrt{252}`}</Tex>,
          em que <Tex>{r`\bar m`}</Tex> e <Tex>{r`\bar s`}</Tex> são a média e o desvio-padrão amostrais
          de <Tex>{r`\bar Z_X`}</Tex>. Com isso, a comparação entre colunas fica livre de ruído
          de amostragem. A média simulada fica próxima de <Tex>{r`SR\sqrt{X}`}</Tex>; o pequeno desvio
          vem do viés do estimador em amostra finita, que é maior em horizontes curtos.
          A hipótese de correlação zero é otimista: com correlação <Tex>{r`\rho`}</Tex> entre as
          estratégias, o ganho se limita a <Tex>{r`SR_P = SR\sqrt{X/(1+(X-1)\rho)}`}</Tex>.
        </p>
      </section>
    </div>
  )
}

function MetodologiaHorizonte() {
  return (
    <div className="doc-page-body" style={{ marginTop: 32 }}>
      <section>
        <h2 style={{ fontSize: '1.15rem', borderBottom: '2px solid var(--accent)', paddingBottom: '6px' }}>
          Metodologia — Incerteza do Sharpe observado por horizonte
        </h2>
        <p>
          A estratégia é um <b>movimento browniano geométrico</b> (GBM) com Sharpe verdadeiro{' '}
          <Tex>{r`SR \in \{0{,}25;\ 0{,}5;\ 0{,}75;\ 1\}`}</Tex> e <Tex>{r`\sigma = 20\%`}</Tex> a.a.:
        </p>
        <TexBlock>{r`\frac{dS_t}{S_t} = \mu\,dt + \sigma\,dW_t \;\Rightarrow\; S_{t+\Delta t} = S_t\exp\!\left[\left(\mu - \tfrac12\sigma^2\right)\Delta t + \sigma\sqrt{\Delta t}\,Z_t\right], \quad \mu = SR\cdot\sigma.`}</TexBlock>
        <p>
          O termo <Tex>{r`-\tfrac12\sigma^2`}</Tex> é a correção de Itô; ele garante que o retorno
          simples esperado seja <Tex>{r`\mu`}</Tex>. Em cada uma das 1.000 rodadas simulamos 10 anos
          de retornos diários e medimos o Sharpe anualizado usando apenas o 1º ano, os 2 primeiros
          anos, e assim até os 10 anos:
        </p>
        <TexBlock>{r`\widehat{SR}_T = \frac{\bar R_{[0,T]}}{s_{[0,T]}}\sqrt{252}, \qquad T = 1,\dots,10.`}</TexBlock>
        <p>
          Cada vela é a <b>banda de 90%</b> de <Tex>{r`\widehat{SR}_T`}</Tex> nas 1.000 rodadas: vai do
          percentil 5% (limite inferior) ao 95% (limite superior). A linha vermelha tracejada é o
          Sharpe verdadeiro. As linhas pontilhadas laranja são a banda assintótica de 90% (Lo, 2002), com{' '}
          <Tex>{r`n = 252\,T`}</Tex> observações i.i.d. normais:
        </p>
        <TexBlock>{r`\operatorname{EP}\big(\widehat{SR}_T\big) \approx \sqrt{\frac{1 + SR^2/(2\cdot 252)}{T}} \approx \frac{1}{\sqrt{T}}, \qquad IC_{90\%} = SR \pm 1{,}645\,\operatorname{EP}.`}</TexBlock>
        <p>
          A incerteza encolhe com <Tex>{r`1/\sqrt{T}`}</Tex>. Com 1 ano de histórico, o intervalo de 90%
          tem largura de cerca de <Tex>{r`\pm 1{,}64`}</Tex> pontos de Sharpe: não dá para distinguir
          uma estratégia de <Tex>{r`SR = 1`}</Tex> de uma sem habilidade nenhuma. Com 10 anos, a largura
          cai para cerca de <Tex>{r`\pm 0{,}52`}</Tex>. Mesmo assim, só para{' '}
          <Tex>{r`SR \gtrsim 0{,}52`}</Tex> o intervalo exclui o zero. Medir o Sharpe com mais
          frequência (diária em vez de mensal) quase não ajuda, porque o que manda é o tempo
          total de calendário <Tex>{r`T`}</Tex>.
        </p>
      </section>
    </div>
  )
}
