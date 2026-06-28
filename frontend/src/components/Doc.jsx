import { useState } from 'react'

// Bloco de documentação ("Sobre") reutilizável e colapsável, usado no topo de
// cada etapa do pipe da Calculadora de Opções.
export default function Doc({ title = 'Sobre esta etapa', defaultOpen = true, children }) {
  const [open, setOpen] = useState(defaultOpen)
  return (
    <div className={open ? 'doc open' : 'doc'}>
      <button className="doc-head" onClick={() => setOpen((o) => !o)}>
        <span className="doc-icon">ℹ️</span>
        <span className="doc-title">{title}</span>
        <span className="doc-toggle">{open ? '▾' : '▸'}</span>
      </button>
      {open && <div className="doc-body">{children}</div>}
    </div>
  )
}
