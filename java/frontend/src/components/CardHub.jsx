import { Icon } from './Home.jsx'

// Tela de seleção em cartões — mesmo visual da página inicial
export default function CardHub({ title, blocks, onOpen }) {
  return (
    <div className="home home-pro">
      <section>
        <div className="home-section-head">
          <h2>{title}</h2>
          <span>{blocks.length} módulos</span>
        </div>
        <ol className="home-grid">
          {blocks.map((b) => (
            <li key={b.id}>
              <button type="button" className="home-card" onClick={() => onOpen(b.id)}>
                <div className="home-card-top">
                  <span className="home-card-icon"><Icon id={b.id} /></span>
                </div>
                <h3>{b.title}</h3>
                <p>{b.description}</p>
              </button>
            </li>
          ))}
        </ol>
      </section>
    </div>
  )
}
