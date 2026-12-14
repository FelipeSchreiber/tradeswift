@echo off
setlocal
cd /d "%~dp0"
if not defined WEB_PORT set "WEB_PORT=5173"
if not defined API_PORT set "API_PORT=8001"
docker compose up -d --build --wait
if errorlevel 1 exit /b 1
echo TradeSwift Java 21 API: http://127.0.0.1:%API_PORT%
echo Frontend: http://127.0.0.1:%WEB_PORT%
echo Run docker compose down to stop both services.
start "" "http://127.0.0.1:%WEB_PORT%/"
