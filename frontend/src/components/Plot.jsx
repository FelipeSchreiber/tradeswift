import { useEffect, useRef } from 'react'
import Plotly from 'plotly.js-dist-min'

// Wrapper minimo de Plotly: re-renderiza quando data/layout mudam.
export default function Plot({ data, layout, style }) {
  const ref = useRef(null)

  useEffect(() => {
    if (!ref.current) return
    Plotly.react(
      ref.current,
      data,
      { autosize: true, ...layout },
      { responsive: true, displaylogo: false, displayModeBar: false }
    )
  }, [data, layout])

  useEffect(() => () => { if (ref.current) Plotly.purge(ref.current) }, [])

  return <div ref={ref} style={{ width: '100%', height: 460, ...style }} />
}
