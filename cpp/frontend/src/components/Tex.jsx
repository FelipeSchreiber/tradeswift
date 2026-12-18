import katex from 'katex'

// Renderiza LaTeX via KaTeX. <Tex> inline; <TexBlock> em display centralizado.
function render(tex, displayMode) {
  return katex.renderToString(tex, {
    displayMode,
    throwOnError: false,
    strict: false,
  })
}

export function Tex({ children }) {
  return <span dangerouslySetInnerHTML={{ __html: render(String(children), false) }} />
}

export function TexBlock({ children }) {
  return (
    <div
      className="tex-block"
      dangerouslySetInnerHTML={{ __html: render(String(children), true) }}
    />
  )
}

export default Tex
