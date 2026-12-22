@echo off
setlocal
cd /d "%~dp0" || exit /b 1
if not "%~1"=="" exit /b 1
call .\Abrir-Clara.cmd --android-usb
if errorlevel 1 (
    echo Nao foi possivel iniciar a previa. Confira o guia na pasta Clara.
    pause
    exit /b 1
)
exit /b 0
