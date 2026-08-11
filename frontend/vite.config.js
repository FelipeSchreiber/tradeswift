import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// O frontend (5173) faz proxy de /api para o backend FastAPI (8001).
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      '/api': 'http://127.0.0.1:8001'
    }
  }
})
