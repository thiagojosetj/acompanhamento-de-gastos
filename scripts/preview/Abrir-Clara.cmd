@echo off
setlocal
cd /d "%~dp0" || exit /b 1
set "NO_BROWSER="
if "%~1"=="" goto findjdk
if "%~1"=="--pluggy-sandbox" (
    if not "%~2"=="" goto usage
    set "NO_BROWSER=--pluggy-sandbox"
    goto findjdk
)
if "%~1"=="--android-usb" (
    if not "%~2"=="" goto usage
    set "NO_BROWSER=--android-usb"
    goto findjdk
)
if not "%~1"=="--no-browser" goto usage
if not "%~2"=="" goto usage
set "NO_BROWSER=--no-browser"
:findjdk
if defined JAVA_HOME if "%JAVA_HOME:~1,2%"==":\" (
    set "JDK=%JAVA_HOME%"
    call :checkjdk
    if not errorlevel 1 goto launch
)
for /d %%D in ("%ProgramFiles%\Java\jdk-21*") do (
    set "JDK=%%~fD"
    call :checkjdk
    if not errorlevel 1 goto launch
)
echo JDK 21 ausente. Configure JAVA_HOME com o caminho absoluto do JDK 21.
if not defined NO_BROWSER pause
exit /b 1
:launch
set "JDK_JAVA_OPTIONS="
set "JAVA_TOOL_OPTIONS="
set "_JAVA_OPTIONS="
set "CLASSPATH="
"%JDK%\bin\java.exe" -XX:-UsePerfData "%~dp0ClaraPreview.java" %NO_BROWSER%
set "RESULT=%ERRORLEVEL%"
if not defined NO_BROWSER (
    echo.
    pause
)
exit /b %RESULT%
:checkjdk
if not exist "%JDK%\bin\java.exe" exit /b 1
if not exist "%JDK%\bin\javac.exe" exit /b 1
if not exist "%JDK%\release" exit /b 1
"%SystemRoot%\System32\findstr.exe" /R /C:"^JAVA_VERSION=.21\." /C:"^JAVA_VERSION=.21.$" "%JDK%\release" >nul
exit /b %ERRORLEVEL%
:usage
echo Opcoes disponiveis: --no-browser, --android-usb ou --pluggy-sandbox
exit /b 1
