@echo off
setlocal
powershell.exe -NoLogo -NoProfile -File "%~dp0Conectar-Android.ps1"
if errorlevel 1 (
  echo Nao foi possivel concluir. Consulte a mensagem acima.
  pause
  exit /b 1
)
exit /b 0
