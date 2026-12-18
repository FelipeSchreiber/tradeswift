import { Tex, TexBlock } from './Tex.jsx'

const r = String.raw

export default function MatematicaFinanceira() {
  return (
    <div className="doc-page">
      <h2>📐 Matemática</h2>

      <section style={{ marginTop: '28px' }}>
        <h2 style={{ fontSize: '1.15rem', borderBottom: '2px solid var(--accent)', paddingBottom: '6px' }}>
          Matemática Financeira
        </h2>

        <div className="doc-page-body">
          <h3>Retornos e Retornos Logarítmicos</h3>

          <p>
            Dado um ativo com preço <Tex>{r`P_t`}</Tex> no instante <Tex>{r`t`}</Tex>, existem duas
            formas convencionais de medir variação de preço entre <Tex>{r`t-1`}</Tex> e <Tex>{r`t`}</Tex>.
          </p>

          <h3>Retorno Simples (Aritmético)</h3>
          <p>
            O <b>retorno simples</b> — também chamado de retorno aritmético ou percentual — é a
            variação relativa do preço:
          </p>
          <TexBlock>{r`R_t = \frac{P_t - P_{t-1}}{P_{t-1}} = \frac{P_t}{P_{t-1}} - 1.`}</TexBlock>
          <p>
            É a medida mais intuitiva: um ativo que vai de 100 a 110 tem{' '}
            <Tex>{r`R_t = 10\%`}</Tex>. O preço pode ser recuperado por
          </p>
          <TexBlock>{r`P_t = P_{t-1}\,(1 + R_t).`}</TexBlock>
          <p>
            Para um horizonte de <Tex>{r`T`}</Tex> períodos, os retornos simples compõem-se de forma
            multiplicativa:
          </p>
          <TexBlock>{r`1 + R_{0,T} = \prod_{t=1}^{T}(1 + R_t).`}</TexBlock>

          <h3>Retorno Logarítmico (Contínuo)</h3>
          <p>
            O <b>retorno logarítmico</b> — ou retorno contínuo — é definido como o logaritmo natural
            da razão de preços:
          </p>
          <TexBlock>{r`r_t = \ln\!\left(\frac{P_t}{P_{t-1}}\right) = \ln P_t - \ln P_{t-1}.`}</TexBlock>
          <p>
            A principal propriedade é a <b>aditividade temporal</b>: o retorno acumulado de{' '}
            <Tex>{r`0`}</Tex> a <Tex>{r`T`}</Tex> é simplesmente a soma dos retornos por período,
          </p>
          <TexBlock>{r`r_{0,T} = \sum_{t=1}^{T} r_t = \ln\!\left(\frac{P_T}{P_0}\right).`}</TexBlock>
          <p>
            O preço em <Tex>{r`T`}</Tex> se reconstrói por
          </p>
          <TexBlock>{r`P_T = P_0\,e^{\,r_{0,T}} = P_0\,\exp\!\left(\sum_{t=1}^T r_t\right).`}</TexBlock>

          <h3>Relação entre Retorno Simples e Logarítmico</h3>
          <p>As duas medidas são exatamente intercambiáveis via as identidades:</p>
          <TexBlock>{r`r_t = \ln(1 + R_t), \qquad R_t = e^{\,r_t} - 1.`}</TexBlock>
          <p>
            Para retornos pequenos, <Tex>{r`\ln(1+x)\approx x`}</Tex>, logo{' '}
            <Tex>{r`r_t \approx R_t`}</Tex>. A diferença cresce com a magnitude do movimento: uma
            queda de <Tex>{r`50\%`}</Tex> em <Tex>{r`R`}</Tex> corresponde a{' '}
            <Tex>{r`r = \ln 0{,}5 \approx -69{,}3\%`}</Tex>.
          </p>

          <h3>Por que usar log-retornos?</h3>
          <ul>
            <li>
              <b>Aditividade:</b> a soma de log-retornos é o log-retorno acumulado — cálculos
              algébricos simples substituem produtos.
            </li>
            <li>
              <b>Simetria:</b> subida e descida de igual magnitude têm o mesmo valor absoluto em{' '}
              <Tex>{r`r`}</Tex> (mas não em <Tex>{r`R`}</Tex>: <Tex>{r`+50\%`}</Tex> não
              compensa <Tex>{r`-50\%`}</Tex>).
            </li>
            <li>
              <b>Propriedades estatísticas:</b> ao assumir que <Tex>{r`r_t`}</Tex> são i.i.d. e
              normalmente distribuídos, o preço segue uma distribuição <b>log-normal</b>:
              <TexBlock>{r`\ln P_T \sim \mathcal{N}\!\left(\ln P_0 + \mu T,\; \sigma^2 T\right),`}</TexBlock>
              o que garante <Tex>{r`P_T > 0`}</Tex> e é a base do modelo de Black–Scholes.
            </li>
            <li>
              <b>Processos em tempo contínuo:</b> o log-retorno infinitesimal aparece naturalmente
              no GBM,
              <TexBlock>{r`d\ln S_t = \left(\mu - \tfrac{1}{2}\sigma^2\right)dt + \sigma\,dW_t,`}</TexBlock>
              onde o termo <Tex>{r`-\tfrac{1}{2}\sigma^2`}</Tex> (correção de Itô) é a diferença
              entre o retorno esperado em log e em nível.
            </li>
          </ul>

          <h3>Retorno de Carteira</h3>
          <p>
            Para uma carteira com <Tex>{r`n`}</Tex> ativos e pesos <Tex>{r`w_i`}</Tex> (com{' '}
            <Tex>{r`\sum w_i = 1`}</Tex>), o retorno simples é <b>exatamente</b> aditivo nos pesos:
          </p>
          <TexBlock>{r`R_P = \sum_{i=1}^{n} w_i\,R_i.`}</TexBlock>
          <p>
            O log-retorno da carteira <b>não</b> é linear nos pesos; a aproximação de primeira ordem é:
          </p>
          <TexBlock>{r`r_P = \ln\!\left(\sum_{i=1}^{n} w_i\,e^{\,r_i}\right) \approx \sum_{i=1}^{n} w_i\,r_i,`}</TexBlock>
          <p>
            com erro da ordem de <Tex>{r`O(\sigma^2)`}</Tex>. Para horizontes curtos e baixa
            volatilidade a aproximação é precisa; para longas janelas prefere-se trabalhar com
            retornos simples ao nível da carteira.
          </p>
        </div>
      </section>
    </div>
  )
}
