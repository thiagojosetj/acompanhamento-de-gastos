@echo off
setlocal
cd /d "%~dp0" || exit /b 1
if not "%~1"=="" exit /b 1
call .\Abrir-Clara.cmd --pluggy-sandbox
if errorlevel 1 (
    echo Confira o guia do sandbox. As credenciais nao devem ser passadas por argumento.
    pause
    exit /b 1
)
exit /b 0
