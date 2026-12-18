export default function Placeholder({ title, icon }) {
  return (
    <div className="placeholder" style={{ textAlign: 'center', padding: '60px 20px', color: '#888' }}>
      <div style={{ fontSize: '3rem', marginBottom: '12px' }}>{icon}</div>
      <h2 style={{ margin: '8px 0', fontSize: '1.3rem' }}>{title}</h2>
      <p style={{ fontSize: '0.9rem' }}>Em construção</p>
    </div>
  )
}
