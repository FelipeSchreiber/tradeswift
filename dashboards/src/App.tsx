import { Routes, Route } from 'react-router-dom'
import Layout from './components/Layout'
import Home from './pages/Home'
import QuantAum from './pages/QuantAum'

function App() {
  return (
    <Routes>
      <Route element={<Layout />}>
        <Route path="/" element={<Home />} />
        <Route path="/quant-aum" element={<QuantAum />} />
      </Route>
    </Routes>
  )
}

export default App
