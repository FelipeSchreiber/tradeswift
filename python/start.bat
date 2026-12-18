@echo off
REM Start all dev servers: Frontend (Vite) + Backend (FastAPI)
REM Execute this from the root directory

setlocal enabledelayedexpansion
cd /d "%~dp0"

echo ===== TradeSwift Development Stack =====
echo.

REM Setup Backend (Python venv + requirements)
if not exist venv (
  echo [1/4] Creating Python virtual environment...
  python -m venv venv
)

echo [2/4] Activating venv and installing backend dependencies...
call venv\Scripts\activate.bat
pip install -q -r requirements.txt

REM Setup Frontend (npm install)
echo [3/4] Installing frontend dependencies...
cd frontend
if not exist node_modules (
  call npm install
)
cd ..

echo [4/4] Starting servers...
echo.
echo   Frontend: http://localhost:5173 (Vite)
echo   Backend:  http://localhost:8001 (FastAPI)
echo.
echo Press Ctrl+C in any window to stop the respective server.
echo.

REM Start Backend in new terminal
start "TradeSwift Backend" cmd /k "venv\Scripts\activate.bat && uvicorn backend.main:app --reload --port 8001"

REM Small delay to avoid race condition
timeout /t 1 /nobreak

REM Start Frontend in new terminal
start "TradeSwift Frontend" cmd /k "cd frontend && npm run dev"

echo All servers started. Close this window when done.
pause
