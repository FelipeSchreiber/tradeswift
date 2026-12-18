import { Tex, TexBlock } from './Tex.jsx'

// Documentação dedicada de cada etapa do pipe, com equações em LaTeX (KaTeX).
// Cada entrada de DOCS descreve a metodologia e todas as fórmulas usadas no
// backend correspondente.
const r = String.raw

const DOCS = {
  insumos: {
    title: '1 · Insumos — superfície de volatilidade',
    body: () => (
      <>
        <p>
          O pipe parte de uma <b>superfície de volatilidade implícita</b> para opções de câmbio
          USDBRL. Nesta versão a superfície é <b>simulada</b> de forma determinística (controlada
          por uma <i>seed</i>), reproduzindo as feições típicas de mercado: nível, <i>skew</i> e
          curvatura por prazo.
        </p>

        <h3>Convenção de câmbio (Garman–Kohlhagen)</h3>
        <p>
          O spot <Tex>{r`S`}</Tex> está em BRL por USD; <Tex>{r`r_d`}</Tex> é a taxa doméstica
          (BRL/CDI) e <Tex>{r`r_f`}</Tex> a estrangeira (USD/SOFR). O <b>forward</b> de câmbio é
        </p>
        <TexBlock>{r`F(T) = S\,e^{(r_d - r_f)\,T}.`}</TexBlock>
        <p>Trabalhamos em <b>log-moneyness</b> e em <b>variância total</b>:</p>
        <TexBlock>{r`k = \ln\!\left(\frac{K}{F}\right), \qquad w(k,T) = \sigma_{\text{BS}}^2(k,T)\,T.`}</TexBlock>

        <h3>Forma paramétrica da volatilidade</h3>
        <p>
          A volatilidade “verdadeira” por slice é um polinômio de 2ª ordem em <Tex>{r`k`}</Tex>,
          com coeficientes dependentes do prazo:
        </p>
        <TexBlock>{r`\sigma(k,T) = \sigma_{\text{ATM}}(T) + s(T)\,k + c(T)\,k^2,`}</TexBlock>
        <TexBlock>{r`\sigma_{\text{ATM}}(T) = 0.105 + 0.035\,\sqrt{T},`}</TexBlock>
        <TexBlock>{r`s(T) = 0.10 + 0.22\,e^{-1.5\,T}, \qquad c(T) = 0.20 + 0.90\,e^{-2\,T}.`}</TexBlock>
        <p>
          O nível ATM cresce com <Tex>{r`\sqrt{T}`}</Tex>; o <i>skew</i> <Tex>{r`s(T)`}</Tex>
          (calls de USD mais caras) e a curvatura <Tex>{r`c(T)`}</Tex> decaem com o prazo.
        </p>

        <h3>Ruído de observação</h3>
        <p>Adiciona-se ruído gaussiano em pontos de vol, com piso para evitar valores não físicos:</p>
        <TexBlock>{r`\tilde{\sigma}(k,T) = \max\!\Big(\sigma(k,T) + \varepsilon,\; 0.02\Big), \quad \varepsilon \sim \mathcal{N}\!\left(0, \left(\tfrac{\text{noise\_bps}}{10^4}\right)^{2}\right).`}</TexBlock>
        <p>
          A grade tem 9 strikes (<Tex>{r`k \in [-0.22, 0.22]`}</Tex>) por tenor
          (<Tex>{r`1W,\,2W,\,1M,\,2M,\,3M,\,6M,\,9M,\,1Y`}</Tex>). Esta superfície alimenta a
          interpolação (etapa 3) e a vol local (etapa 4).
        </p>
      </>
    ),
  },

  vol: {
    title: '2 · Cálculo de vol — superfície observada por inversão',
    body: () => (
      <>
        <p>
          No mercado observamos <b>preços de opções</b>, não a volatilidade. Esta etapa gera
          preços de opções OTM e recupera a <b>vol implícita</b> invertendo a fórmula de
          Garman–Kohlhagen.
        </p>

        <h3>Preço de opção europeia de FX</h3>
        <TexBlock>{r`d_1 = \frac{\ln(F/K) + \tfrac12 \sigma^2 T}{\sigma\sqrt{T}}, \qquad d_2 = d_1 - \sigma\sqrt{T}.`}</TexBlock>
        <TexBlock>{r`c = e^{-r_d T}\big[\,F\,N(d_1) - K\,N(d_2)\,\big], \qquad p = e^{-r_d T}\big[\,K\,N(-d_2) - F\,N(-d_1)\,\big],`}</TexBlock>
        <p>
          onde <Tex>{r`N(\cdot)`}</Tex> é a CDF normal padrão. Escolhem-se opções <b>fora do
          dinheiro</b>: <i>put</i> quando <Tex>{r`k<0`}</Tex>, <i>call</i> quando <Tex>{r`k\ge 0`}</Tex>.
        </p>

        <h3>Inversão para a vol implícita</h3>
        <p>
          Procuramos <Tex>{r`\sigma^\*`}</Tex> tal que o preço do modelo iguale o preço observado:
        </p>
        <TexBlock>{r`\text{ache } \sigma^\* : \quad \mathrm{GK}(S,K,T,r_d,r_f,\sigma^\*) = V_{\text{obs}}.`}</TexBlock>
        <p>
          Como o preço é estritamente crescente na volatilidade (a vega é positiva),
        </p>
        <TexBlock>{r`\nu = \frac{\partial V}{\partial \sigma} = S\,e^{-r_f T}\,\varphi(d_1)\,\sqrt{T} > 0,`}</TexBlock>
        <p>
          a raiz é única e é encontrada pelo <b>método de Brent</b>. O ruído aplicado ao preço se
          propaga para a vol observada — por isso esta superfície difere da “teórica” da etapa 1.
        </p>
      </>
    ),
  },

  interp: {
    title: '3 · Interpolação — cinco métodos de smile',
    body: () => (
      <>
        <p>
          Os pontos de mercado são discretos; para Dupire e simulação precisamos de uma curva
          contínua <Tex>{r`\sigma(k)`}</Tex> por slice. Comparamos cinco métodos. A qualidade do
          ajuste é medida pelo <b>RMSE</b> em pontos de vol:
        </p>
        <TexBlock>{r`\mathrm{RMSE} = \sqrt{\frac{1}{N}\sum_{i=1}^{N}\big(\sigma_{\text{modelo}}(k_i) - \sigma_i\big)^2}.`}</TexBlock>

        <h3>1. Linear por partes</h3>
        <p>Entre dois nós consecutivos, reta; fora do intervalo, valor da borda (sem extrapolação):</p>
        <TexBlock>{r`\sigma(k) = \sigma_i + \frac{\sigma_{i+1}-\sigma_i}{k_{i+1}-k_i}\,(k - k_i), \quad k\in[k_i, k_{i+1}].`}</TexBlock>

        <h3>2. Spline cúbico (natural)</h3>
        <p>
          Em cada intervalo um polinômio cúbico <Tex>{r`S_i(k)`}</Tex>, com continuidade
          <Tex>{r`C^2`}</Tex> nos nós e segunda derivada nula nas extremidades:
        </p>
        <TexBlock>{r`S_i(k_i)=\sigma_i,\quad S_{i-1}'(k_i)=S_i'(k_i),\quad S_{i-1}''(k_i)=S_i''(k_i),`}</TexBlock>
        <TexBlock>{r`S''(k_0)=S''(k_n)=0 \;\;(\text{natural}).`}</TexBlock>
        <p>Suave, porém pode oscilar perto das bordas.</p>

        <h3>3. Polinomial (grau 2)</h3>
        <p>Ajuste por mínimos quadrados de uma parábola em <Tex>{r`k`}</Tex>:</p>
        <TexBlock>{r`\min_{c_0,c_1,c_2}\;\sum_{i=1}^N \big(c_2 k_i^2 + c_1 k_i + c_0 - \sigma_i\big)^2.`}</TexBlock>

        <h3>4. SVI (raw, Gatheral)</h3>
        <p>Parametrização da variância total por slice:</p>
        <TexBlock>{r`w(k) = a + b\Big[\rho\,(k-m) + \sqrt{(k-m)^2 + \sigma^2}\Big], \qquad \sigma_{\text{BS}}(k) = \sqrt{\frac{w(k)}{T}}.`}</TexBlock>
        <p>
          <Tex>{r`a`}</Tex> desloca o nível, <Tex>{r`b`}</Tex> controla a abertura das asas,
          <Tex>{r`\rho`}</Tex> a assimetria, <Tex>{r`m`}</Tex> o deslocamento horizontal e
          <Tex>{r`\sigma`}</Tex> a suavidade do vértice. Ajuste por mínimos quadrados em
          <Tex>{r`w`}</Tex>; é livre de arbitragem de borboleta sob restrições nos parâmetros.
        </p>

        <h3>5. SABR (Hagan et al., 2002)</h3>
        <p>Aproximação lognormal da vol implícita com <Tex>{r`\beta`}</Tex> fixo:</p>
        <TexBlock>{r`\sigma(F,K) = \frac{\alpha}{(FK)^{(1-\beta)/2}\,\Big[1 + \frac{(1-\beta)^2}{24}\ln^2\frac{F}{K} + \frac{(1-\beta)^4}{1920}\ln^4\frac{F}{K}\Big]}\cdot\frac{z}{x(z)}\cdot\big[1 + B\,T\big],`}</TexBlock>
        <TexBlock>{r`z = \frac{\nu}{\alpha}(FK)^{(1-\beta)/2}\ln\frac{F}{K}, \qquad x(z) = \ln\!\frac{\sqrt{1-2\rho z + z^2} + z - \rho}{1-\rho},`}</TexBlock>
        <TexBlock>{r`B = \frac{(1-\beta)^2}{24}\frac{\alpha^2}{(FK)^{1-\beta}} + \frac{\rho\beta\nu\alpha}{4(FK)^{(1-\beta)/2}} + \frac{2-3\rho^2}{24}\nu^2.`}</TexBlock>
        <p>Ajustam-se <Tex>{r`\alpha,\rho,\nu`}</Tex> (com <Tex>{r`\beta`}</Tex> fixado).</p>
      </>
    ),
  },

  lv: {
    title: '4 · Calculadora LV — volatilidade local de Dupire',
    body: () => (
      <>
        <p>
          A vol implícita reflete preços de europeias <i>hoje</i>; para simular o spot precisamos
          da <b>volatilidade local</b> <Tex>{r`\sigma_{LV}(K,T)`}</Tex> — a difusão instantânea
          única consistente com toda a superfície de preços (Dupire, 1994).
        </p>

        <h3>Equação de Dupire (forma em strike)</h3>
        <TexBlock>{r`\sigma_{LV}^2(K,T) = \frac{\dfrac{\partial C}{\partial T} + (r_d - r_f)\,K\dfrac{\partial C}{\partial K} + r_f\,C}{\tfrac12 K^2 \dfrac{\partial^2 C}{\partial K^2}}.`}</TexBlock>

        <h3>Forma de Gatheral (em variância total)</h3>
        <p>
          Em coordenadas <Tex>{r`k=\ln(K/F)`}</Tex> e <Tex>{r`w(k,T)=\sigma_{\text{BS}}^2 T`}</Tex>,
          a variância local é (Gatheral, <i>The Volatility Surface</i>, eq. 1.10):
        </p>
        <TexBlock>{r`\sigma_{LV}^2 = \frac{\partial_T w}{\,1 - \dfrac{k}{w}\partial_k w + \dfrac14\!\left(-\dfrac14 - \dfrac{1}{w} + \dfrac{k^2}{w^2}\right)(\partial_k w)^2 + \dfrac12\,\partial_{kk} w\,}.`}</TexBlock>
        <p>
          O denominador é a correção que converte a vol implícita (uma média) na vol local
          (instantânea). O método de interpolação escolhido (etapa 3) define
          <Tex>{r`\partial_k w`}</Tex> e <Tex>{r`\partial_{kk} w`}</Tex> — daí a sensibilidade da
          vol local à suavidade do ajuste.
        </p>

        <h3>Interpolação no prazo e derivadas numéricas</h3>
        <p>A variância total é interpolada linearmente em <Tex>{r`T`}</Tex> entre slices,</p>
        <TexBlock>{r`w(k,T) = (1-\lambda)\,w_{j-1}(k) + \lambda\,w_j(k), \quad \lambda = \frac{T - T_{j-1}}{T_j - T_{j-1}},`}</TexBlock>
        <p>
          com extrapolação <i>flat em vol</i> fora do intervalo
          (<Tex>{r`w(k,T) = w_{\text{borda}}(k)\cdot T/T_{\text{borda}}`}</Tex>). As derivadas usam
          diferenças finitas centrais:
        </p>
        <TexBlock>{r`\partial_k w \approx \frac{w(k+h)-w(k-h)}{2h}, \quad \partial_{kk} w \approx \frac{w(k+h)-2w(k)+w(k-h)}{h^2}.`}</TexBlock>
      </>
    ),
  },

  sim: {
    title: '5 · Simulação — GBM, SLV e vol local',
    body: () => (
      <>
        <p>
          Simulamos trajetórias do spot sob a medida risk-neutral doméstica. O <b>combobox
          Modelo</b> escolhe a dinâmica; todos partilham o mesmo <i>drift</i> risk-neutral
          <Tex>{r`\,r_d-r_f\,`}</Tex> (para BTCUSDT, <Tex>{r`r_d=r_f=0`}</Tex>, logo o spot é um
          martingale) e a mesma discretização temporal <Tex>{r`0=t_0<\dots<t_n=T`}</Tex>. Os
          <b>parâmetros não estimados</b> (informados na tela) diferem por modelo; a
          <b> vol local</b> <Tex>{r`\sigma_{LV}(S,t)`}</Tex> da etapa 4 é <i>estimada</i> da
          superfície e usada pelos modelos Vol Local e SLV.
        </p>

        <h3>Modelo A · GBM (volatilidade constante)</h3>
        <p>
          Movimento browniano geométrico com volatilidade <Tex>{r`\sigma`}</Tex> constante
          (o único parâmetro não estimado; se em branco, usa a vol implícita ATM no prazo):
        </p>
        <TexBlock>{r`\frac{dS_t}{S_t} = (r_d - r_f)\,dt + \sigma\,dW_t.`}</TexBlock>
        <p>Por Itô em <Tex>{r`\ln S`}</Tex> a dinâmica tem solução exata (log-normal):</p>
        <TexBlock>{r`d\ln S_t = \Big(r_d - r_f - \tfrac12\sigma^2\Big)dt + \sigma\,dW_t,`}</TexBlock>
        <TexBlock>{r`S_T = S_0\,\exp\!\Big[\big(r_d - r_f - \tfrac12\sigma^2\big)T + \sigma\sqrt{T}\,Z\Big], \quad Z\sim\mathcal{N}(0,1).`}</TexBlock>
        <p>
          O passo em log é <b>exato</b> para <Tex>{r`\sigma`}</Tex> constante (não há erro de
          discretização): <Tex>{r`\ln S_{t+\Delta t} = \ln S_t + (r_d-r_f-\tfrac12\sigma^2)\Delta t + \sigma\sqrt{\Delta t}\,Z`}</Tex>.
        </p>

        <h3>Modelo B · Vol Local (Dupire)</h3>
        <p>
          A difusão instantânea é a vol local <Tex>{r`\sigma_{LV}(S,t)`}</Tex> da etapa 4 — sem
          parâmetros livres além do método de interpolação que define a superfície:
        </p>
        <TexBlock>{r`\frac{dS_t}{S_t} = (r_d - r_f)\,dt + \sigma_{LV}(S_t,t)\,dW_t,`}</TexBlock>
        <TexBlock>{r`\ln S_{t+\Delta t} = \ln S_t + \Big(r_d - r_f - \tfrac12\sigma^2\Big)\Delta t + \sigma\sqrt{\Delta t}\,Z, \quad \sigma = \sigma_{LV}(S_t,\,t+\tfrac{\Delta t}{2}),`}</TexBlock>
        <p>
          com a vol local avaliada no ponto médio do passo, após converter
          <Tex>{r`\;S \to k = \ln(S/F(t))`}</Tex> (Euler–Maruyama).
        </p>

        <h3>Modelo C · SLV (vol local × variância estocástica)</h3>
        <p>
          O <i>Stochastic Local Volatility</i> combina a vol local com uma variância estocástica
          <Tex>{r`\,v_t`}</Tex> tipo Heston, ligadas por uma função de <b>alavancagem</b>
          <Tex>{r`\,L(S,t)`}</Tex>:
        </p>
        <TexBlock>{r`\frac{dS_t}{S_t} = (r_d - r_f)\,dt + L(S_t,t)\,\sqrt{v_t}\,dW_t^{S},`}</TexBlock>
        <TexBlock>{r`dv_t = \kappa\,(\theta - v_t)\,dt + \xi\,\sqrt{v_t}\,dW_t^{v}, \qquad d\langle W^S, W^v\rangle_t = \rho\,dt.`}</TexBlock>
        <p>
          A variância <Tex>{r`v`}</Tex> reverte à média <Tex>{r`\theta`}</Tex> com velocidade
          <Tex>{r`\,\kappa`}</Tex>, tem vol-of-vol <Tex>{r`\xi`}</Tex> e correlaciona-se com o spot
          por <Tex>{r`\rho`}</Tex> — os <b>parâmetros não estimados</b> (junto de
          <Tex>{r`\,v_0`}</Tex>). Na tela, <Tex>{r`v_0`}</Tex> e <Tex>{r`\theta`}</Tex> entram como
          volatilidades <Tex>{r`\sqrt{v_0},\sqrt{\theta}`}</Tex> e são elevadas ao quadrado.
        </p>
        <p>Usamos a alavancagem na forma <b>desacoplada</b>:</p>
        <TexBlock>{r`L(S,t) = \frac{\sigma_{LV}(S,t)}{\sqrt{\mathbb{E}[v_t]}}, \qquad \mathbb{E}[v_t] = \theta + (v_0 - \theta)\,e^{-\kappa t},`}</TexBlock>
        <p>
          de modo que a vol instantânea do spot é a vol local reescalada pela razão entre a
          variância realizada e a esperada:
        </p>
        <TexBlock>{r`\sigma_{\text{inst}}(S,t) = L(S,t)\,\sqrt{v_t} = \sigma_{LV}(S,t)\,\sqrt{\frac{v_t}{\mathbb{E}[v_t]}}.`}</TexBlock>
        <p className="muted small">
          <b>Aproximação:</b> o SLV exato (Gyöngy) usaria a esperança <i>condicional</i>
          <Tex>{r`\;\mathbb{E}[v_t\mid S_t=S]`}</Tex>, que faz o modelo reprecificar as vanillas
          exatamente. Aqui usamos a esperança <i>incondicional</i> <Tex>{r`\mathbb{E}[v_t]`}</Tex>
          (desacoplada), fechada para o CIR — mais rápida, mas o encaixe às vanillas é apenas
          aproximado. A propriedade de martingale (abaixo) é preservada de qualquer forma. O caso
          <Tex>{r`\xi=0`}</Tex> com <Tex>{r`\sqrt{v_0}=\sqrt{\theta}`}</Tex> recupera o Modelo B.
        </p>
        <p>Discretização de Euler com <b>truncamento total</b> do CIR (<Tex>{r`v^+ = \max(v,0)`}</Tex>):</p>
        <TexBlock>{r`v_{t+\Delta t} = v_t + \kappa(\theta - v_t^{+})\,\Delta t + \xi\,\sqrt{v_t^{+}}\,\sqrt{\Delta t}\,Z^{v},`}</TexBlock>
        <TexBlock>{r`\ln S_{t+\Delta t} = \ln S_t + \Big(r_d - r_f - \tfrac12 L^2 v_t^{+}\Big)\Delta t + L\,\sqrt{v_t^{+}}\,\sqrt{\Delta t}\,Z^{S},`}</TexBlock>
        <p>com choques correlacionados e a condição de Feller que mantém <Tex>{r`v>0`}</Tex>:</p>
        <TexBlock>{r`Z^{S} = \rho\,Z^{v} + \sqrt{1-\rho^2}\,Z^{\perp}, \qquad 2\,\kappa\,\theta \ge \xi^2.`}</TexBlock>

        <h3>Densidade terminal e consistência</h3>
        <p>
          Em todos os modelos a densidade de <Tex>{r`S_T`}</Tex> é estimada por histograma. Como o
          <i>drift</i> é exatamente <Tex>{r`r_d-r_f`}</Tex> e a difusão é um martingale, vale
        </p>
        <TexBlock>{r`\mathbb{E}^{\,Q}[\,S_T\,] = S\,e^{(r_d-r_f)T} = F(T),`}</TexBlock>
        <p>verificada empiricamente na média amostral exibida na tela.</p>
      </>
    ),
  },

  preco: {
    title: '6 · Precificação — europeia e americana',
    body: () => (
      <>
        <h3>Opção europeia (Monte Carlo)</h3>
        <p>Preço como valor esperado descontado do payoff terminal:</p>
        <TexBlock>{r`V = e^{-r_d T}\,\mathbb{E}\big[\,\Phi(S_T)\,\big], \qquad \Phi_{\text{call}} = (S_T-K)^+,\;\; \Phi_{\text{put}} = (K-S_T)^+.`}</TexBlock>
        <p>O estimador de Monte Carlo e seu erro-padrão:</p>
        <TexBlock>{r`\hat V = e^{-r_d T}\frac{1}{N}\sum_{i=1}^N \Phi(S_T^{(i)}), \qquad \mathrm{SE} = \frac{e^{-r_d T}}{\sqrt{N}}\,\mathrm{sd}\big(\Phi(S_T^{(i)})\big).`}</TexBlock>
        <p>A referência fechada é o preço de Garman–Kohlhagen na vol implícita da superfície.</p>

        <h3>Opção americana — Longstaff–Schwartz (LSM)</h3>
        <p>O valor de uma americana satisfaz, em cada instante de decisão,</p>
        <TexBlock>{r`V_t = \max\Big(\,\underbrace{\Phi(S_t)}_{\text{exercer}},\; \underbrace{\mathbb{E}\big[e^{-r_d \Delta t}\,V_{t+\Delta t}\mid S_t\big]}_{\text{continuar}}\,\Big).`}</TexBlock>
        <p>
          O <b>valor de continuação</b> é estimado por regressão por mínimos quadrados sobre uma
          base polinomial dos caminhos no dinheiro:
        </p>
        <TexBlock>{r`\mathbb{E}\big[Y \mid S_t\big] \approx \beta_0 + \beta_1 S_t + \beta_2 S_t^2,`}</TexBlock>
        <p>
          onde <Tex>{r`Y`}</Tex> é o fluxo futuro descontado. Por <b>indução regressiva</b> de
          <Tex>{r`T`}</Tex> a <Tex>{r`0`}</Tex>, exerce-se quando o intrínseco supera a continuação
          estimada:
        </p>
        <TexBlock>{r`\text{exercer em } t \iff \Phi(S_t) \ge \widehat{\mathbb{E}}\big[Y\mid S_t\big].`}</TexBlock>
        <p>O <b>prêmio de exercício antecipado</b> é a diferença entre as duas:</p>
        <TexBlock>{r`\pi_{\text{early}} = V_{\text{americana}} - V_{\text{europeia}} \;\ge\; 0.`}</TexBlock>
      </>
    ),
  },

  greeks: {
    title: '7 · Greeks — sensibilidades',
    body: () => (
      <>
        <p>
          As gregas medem a sensibilidade do preço a cada fator de risco. São calculadas para a
          opção precificada na etapa 6, com as fórmulas analíticas de Garman–Kohlhagen avaliadas
          na vol implícita da superfície, ao longo de uma faixa de spot. Recorde
          <Tex>{r`\;d_1, d_2`}</Tex> e <Tex>{r`\varphi`}</Tex> (PDF normal padrão).
        </p>

        <h3>Delta — <Tex>{r`\Delta = \partial V/\partial S`}</Tex></h3>
        <TexBlock>{r`\Delta_{\text{call}} = e^{-r_f T}N(d_1), \qquad \Delta_{\text{put}} = -e^{-r_f T}N(-d_1).`}</TexBlock>

        <h3>Gamma — <Tex>{r`\Gamma = \partial^2 V/\partial S^2`}</Tex></h3>
        <TexBlock>{r`\Gamma = \frac{e^{-r_f T}\,\varphi(d_1)}{S\,\sigma\sqrt{T}}.`}</TexBlock>

        <h3>Vega — <Tex>{r`\partial V/\partial \sigma`}</Tex></h3>
        <TexBlock>{r`\nu = S\,e^{-r_f T}\,\varphi(d_1)\,\sqrt{T} \quad(\text{exibida por 1\% de vol: } \nu/100).`}</TexBlock>

        <h3>Theta — <Tex>{r`\Theta = \partial V/\partial t`}</Tex></h3>
        <TexBlock>{r`\Theta_{\text{call}} = -\frac{S e^{-r_f T}\varphi(d_1)\sigma}{2\sqrt{T}} + r_f S e^{-r_f T}N(d_1) - r_d K e^{-r_d T}N(d_2),`}</TexBlock>
        <TexBlock>{r`\Theta_{\text{put}} = -\frac{S e^{-r_f T}\varphi(d_1)\sigma}{2\sqrt{T}} - r_f S e^{-r_f T}N(-d_1) + r_d K e^{-r_d T}N(-d_2),`}</TexBlock>
        <p>exibida por dia (<Tex>{r`\Theta/365`}</Tex>).</p>

        <h3>Rho — <Tex>{r`\rho = \partial V/\partial r_d`}</Tex></h3>
        <TexBlock>{r`\rho_{\text{call}} = K T e^{-r_d T}N(d_2), \qquad \rho_{\text{put}} = -K T e^{-r_d T}N(-d_2),`}</TexBlock>
        <p>exibida por 1% de taxa (<Tex>{r`\rho/100`}</Tex>).</p>

        <p className="muted small">
          Para a opção <b>americana</b> estas gregas são uma aproximação: ignoram a fronteira de
          exercício antecipado.
        </p>
      </>
    ),
  },
}

export default function DocPage({ tab, onBack }) {
  const doc = DOCS[tab]
  if (!doc) {
    return (
      <div>
        <button className="back-link" onClick={onBack}>← Voltar</button>
        <p className="muted">Documentação não encontrada.</p>
      </div>
    )
  }
  return (
    <div className="doc-page">
      <button className="back-link" onClick={onBack}>← Voltar à etapa</button>
      <h2>📖 Sobre · {doc.title}</h2>
      <div className="doc-page-body">{doc.body()}</div>
    </div>
  )
}
