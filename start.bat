@echo off
cd /d "%~dp0"

:: Force UTF-8 so Japanese and Chinese file names do not crash console output.
chcp 65001 >nul
set PYTHONUTF8=1
set PYTHONIOENCODING=utf-8

where py >nul 2>nul
if errorlevel 1 (
  echo Python 3.10 or newer is required. Install Python from https://www.python.org/downloads/ and try again.
  pause
  exit /b 1
)

if not exist ".venv\Scripts\python.exe" (
  echo Preparing MusicDesk for first use...
  py -3 -m venv .venv
  if errorlevel 1 goto :error
)

:: Reinstall whenever requirements.txt changes: YouTube regularly breaks old yt-dlp releases.
:: If an update fails (for example offline), keep going with the tools already installed.
fc /b requirements.txt ".venv\requirements-installed.txt" >nul 2>nul
if errorlevel 1 (
  echo Installing or updating audio converter and tools...
  ".venv\Scripts\python.exe" -m pip install -r requirements.txt
  if errorlevel 1 (
    if not exist ".venv\ffmpeg-ready" goto :error
    echo Update failed. Starting with the tools already installed.
  ) else (
    copy /y requirements.txt ".venv\requirements-installed.txt" >nul
    type nul > ".venv\ffmpeg-ready"
  )
)

start "" http://127.0.0.1:8765
".venv\Scripts\python.exe" app.py %*
exit /b 0

:error
echo Setup failed. Check your internet connection and Python installation, then run start.bat again.
pause
exit /b 1
