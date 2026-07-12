// Barra de sub-navegação dentro de uma etapa (3º nível), no mesmo estilo do
// header. Cada aba mostra um dos gráficos/seções da etapa.
export default function SubTabs({ tabs, active, onSelect }) {
  return (
    <nav className="subtabs">
      {tabs.map((t) => (
        <button
          key={t.id}
          className={active === t.id ? 'subtab active' : 'subtab'}
          onClick={() => onSelect(t.id)}
        >
          {t.label}
        </button>
      ))}
    </nav>
  )
}
