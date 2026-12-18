import { useEffect, useRef, useState } from 'react'

// Ícone (i) com explicação em popover. Abre no hover e fixa no clique (útil em
// telas de toque); fecha com clique fora ou Esc.
export default function InfoTip({ title, children, label = 'Mais informações' }) {
  const [pinned, setPinned] = useState(false)
  const [hover, setHover] = useState(false)
  const ref = useRef(null)

  useEffect(() => {
    if (!pinned) return
    const onDown = (e) => { if (ref.current && !ref.current.contains(e.target)) setPinned(false) }
    const onKey = (e) => { if (e.key === 'Escape') setPinned(false) }
    document.addEventListener('mousedown', onDown)
    document.addEventListener('keydown', onKey)
    return () => {
      document.removeEventListener('mousedown', onDown)
      document.removeEventListener('keydown', onKey)
    }
  }, [pinned])

  const open = pinned || hover
  return (
    <span
      ref={ref}
      className="infotip"
      onMouseEnter={() => setHover(true)}
      onMouseLeave={() => setHover(false)}
    >
      <button
        type="button"
        className={pinned ? 'infotip-btn active' : 'infotip-btn'}
        aria-label={label}
        aria-expanded={open}
        onClick={(e) => { e.preventDefault(); setPinned((p) => !p) }}
      >
        i
      </button>
      {open && (
        <span className="infotip-pop" role="tooltip">
          {title && <strong className="infotip-title">{title}</strong>}
          {children}
        </span>
      )}
    </span>
  )
}
