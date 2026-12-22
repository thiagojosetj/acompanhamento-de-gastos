@echo off
setlocal
set "CLARA_USB_SCRIPT=%~dp0Conectar-Android.ps1"
"%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe" -NoLogo -NoProfile -NonInteractive -Command "$ErrorActionPreference='Stop'; $policy=Get-ExecutionPolicy; if ($policy -eq 'Restricted' -or ($policy -eq 'AllSigned' -and (Get-AuthenticodeSignature -LiteralPath $env:CLARA_USB_SCRIPT).Status -ne 'Valid')) { exit 1 }"
if errorlevel 1 (
  echo A politica do PowerShell nao permite iniciar este script ou nao foi possivel verifica-la.
  echo Use uma copia assinada ou aprovada pela politica vigente. Nenhuma politica sera alterada.
  pause
  exit /b 1
)
"%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe" -NoLogo -NoProfile -File "%~dp0Conectar-Android.ps1"
if errorlevel 1 (
  echo Nao foi possivel concluir. Consulte a mensagem acima.
  echo Se a politica exigir assinatura, use uma copia aprovada. Confira tambem docs\ANDROID_USB.md.
  pause
  exit /b 1
)
exit /b 0
