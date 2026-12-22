@echo off
setlocal
if not "%1"=="" exit /b 1
set "JDK="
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
pause
exit /b 1
:launch
set "JDK_JAVA_OPTIONS="
set "JAVA_TOOL_OPTIONS="
set "_JAVA_OPTIONS="
set "CLASSPATH="
"%JDK%\bin\java.exe" -XX:-UsePerfData "%~dp0ClaraAndroid.java"
set "RESULT=%ERRORLEVEL%"
echo.
pause
exit /b %RESULT%
:checkjdk
if not exist "%JDK%\bin\java.exe" exit /b 1
if not exist "%JDK%\bin\javac.exe" exit /b 1
if not exist "%JDK%\release" exit /b 1
"%SystemRoot%\System32\findstr.exe" /R /C:"^JAVA_VERSION=.21\." /C:"^JAVA_VERSION=.21.$" "%JDK%\release" >nul
exit /b %ERRORLEVEL%
