import Matematica from './Matematica.jsx'
import Credito from './Credito.jsx'
import { Icon } from './Home.jsx'

const LAB_BLOCKS = [
  { id: 'matematica', title: 'Matemática', description: 'Retornos simples, logarítmicos e de carteira' },
  { id: 'credito', title: 'Crédito', description: 'Modelos de retorno de crédito: percentual e financeiro' },
]

export default function Laboratorio({ page, onOpen, credito, onNavigateCredito }) {
  if (page === 'matematica') return <Matematica />
  if (page === 'credito') return <Credito route={credito} onNavigate={onNavigateCredito} />
  return <LabHub onOpen={onOpen} />
}

// Tela de seleção do Laboratório — mesmos cartões da página inicial
function LabHub({ onOpen }) {
  return (
    <div className="home home-pro">
      <section>
        <div className="home-section-head">
          <h2>Laboratório</h2>
          <span>{LAB_BLOCKS.length} módulos</span>
        </div>
        <ol className="home-grid">
          {LAB_BLOCKS.map((b) => (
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
