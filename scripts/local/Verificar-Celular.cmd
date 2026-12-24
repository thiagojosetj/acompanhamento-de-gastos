@echo off
setlocal
set "CLARA_CHECK_SCRIPT=%~dp0ClaraMobileReadiness.ps1"
rem Prefer Microsoft-signed PowerShell 7 installed under Program Files. Both hosts apply their own policy.
"%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe" -NoLogo -NoProfile -NonInteractive -Command ^
 "try { $root=[Environment]::GetFolderPath('ProgramFiles') + '\'; $exe=(Get-Command pwsh.exe -CommandType Application -ErrorAction SilentlyContinue | Where-Object { $_.Source.StartsWith($root, [StringComparison]::OrdinalIgnoreCase) } | Select-Object -First 1).Source; if ($exe) { Import-Module (Join-Path $PSHOME 'Modules\Microsoft.PowerShell.Security\Microsoft.PowerShell.Security.psd1') -ErrorAction Stop; $sig=Get-AuthenticodeSignature -LiteralPath $exe; $version=(Get-Item -LiteralPath $exe).VersionInfo; if ($sig.Status -eq 'Valid' -and $sig.SignerCertificate.Subject -match '(^|,\s*)CN=Microsoft Corporation(,|$)' -and $version.ProductName -eq 'PowerShell' -and $version.FileMajorPart -eq 7) { & $exe -NoLogo -NoProfile -NonInteractive -File $env:CLARA_CHECK_SCRIPT; exit $LASTEXITCODE } }; & $env:CLARA_CHECK_SCRIPT; exit $LASTEXITCODE } catch { exit 2 }" 2>nul
set "RESULT=%ERRORLEVEL%"
if "%RESULT%"=="0" goto finish
echo Se as checagens nao apareceram, confira a extracao do ZIP e a politica do PowerShell.
if not "%RESULT%"=="1" set "RESULT=2"
:finish
echo.
pause
exit /b %RESULT%
