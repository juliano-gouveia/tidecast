@echo off
cd /d "%~dp0"
where node >nul 2>nul || (echo Tidecast needs Node.js 20 or newer: https://nodejs.org & pause & exit /b 1)
rem Update first, if this folder was cloned from GitHub. The brackets matter: git may replace this very file.
(
  if exist .git where git >nul 2>nul && echo Checking for updates... && git pull --ff-only --quiet
  call npm install --no-audit --no-fund --silent
  node server.js --open
  pause
  exit /b
)
