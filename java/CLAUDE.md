# TradeSwift Codebase Guide

## Project Structure
- **frontend/** — React + Vite app (port 5173)
- **backend/** — FastAPI server (port 8001)
- **quant/**, **research/**, **execution/** — Core trading logic

## Running the Dev Server

### Frontend (React + Vite)
```bash
cd frontend
npm install  # if needed
npm run dev
```
Starts on http://localhost:5173 and proxies `/api` to http://localhost:8001

### Backend (FastAPI)
From root, run Python backend (see README.md for dependencies)

## Important Notes
- Frontend must run in `frontend/` directory, not root
- Backend must be running for `/api` calls to work (proxy on port 8001)
- Screenshots of frontend require both services operational
