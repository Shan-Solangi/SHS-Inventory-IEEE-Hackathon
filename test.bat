@echo off
rem Smart Inventory - compiles the app and runs the README feature tests.
rem Tests use temporary databases; data\inventory.db is never touched.
setlocal
cd /d "%~dp0"

set "JAVA=java"
set "JAVAC=javac"
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\javac.exe" (
    set "JAVA=%JAVA_HOME%\bin\java.exe"
    set "JAVAC=%JAVA_HOME%\bin\javac.exe"
)

if not exist build\test-classes mkdir build\test-classes
echo Compiling...
"%JAVAC%" --release 17 -encoding UTF-8 -nowarn -d build\test-classes -cp "lib\*" src\main\java\com\inventory\*.java src\test\java\com\inventory\*.java
if errorlevel 1 (
    echo Compilation failed.
    if "%1"=="" pause
    exit /b 1
)

echo Running tests...
rem test-only secret, same as the original CI workflow
set "JWT_SECRET=test-secret-only"
"%JAVA%" -cp "build\test-classes;lib\*" com.inventory.AppTests 2>nul
set RESULT=%ERRORLEVEL%
if "%1"=="" pause
exit /b %RESULT%
