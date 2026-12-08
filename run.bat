@echo off
rem Smart Inventory - compiles (if a JDK is available) and starts the Swing app.
setlocal
cd /d "%~dp0"

set "JAVA=java"
set "JAVAC=javac"
set "JAVAW=javaw"
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\javac.exe" (
    set "JAVA=%JAVA_HOME%\bin\java.exe"
    set "JAVAC=%JAVA_HOME%\bin\javac.exe"
    set "JAVAW=%JAVA_HOME%\bin\javaw.exe"
)

where "%JAVAC%" >nul 2>nul
if errorlevel 1 if not exist "%JAVAC%" goto run

echo Compiling...
if not exist build\classes mkdir build\classes
"%JAVAC%" --release 17 -encoding UTF-8 -nowarn -d build\classes -cp "lib\*" src\main\java\com\inventory\*.java
if errorlevel 1 (
    echo Compilation failed.
    pause
    exit /b 1
)

:run
if not exist build\classes\com\inventory\Main.class (
    echo No compiled classes found and no JDK javac available. Install JDK 17+.
    pause
    exit /b 1
)
if not exist data mkdir data
rem JWT signing secret (README: comes from the JWT_SECRET environment variable only)
if not defined JWT_SECRET set "JWT_SECRET=dev-local-secret"
echo Starting Smart Inventory (database: %CD%\data\inventory.db)
start "Smart Inventory" "%JAVAW%" -Dinventory.db="%CD%\data\inventory.db" -cp "build\classes;lib\*" com.inventory.Main
endlocal
