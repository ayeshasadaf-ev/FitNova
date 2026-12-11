@echo off
setlocal
cd /d "%~dp0"

where javac >nul 2>nul
if errorlevel 1 goto nojdk

if "%FITNOVA_DB_USER%"=="" set FITNOVA_DB_USER=root
if not "%FITNOVA_DB_PASSWORD%"=="" goto havepass
set /p FITNOVA_DB_PASSWORD=Enter your MySQL password: 
:havepass

if not exist lib mkdir lib
if not exist "lib\gson-2.11.0.jar" call :download "https://repo1.maven.org/maven2/com/google/code/gson/gson/2.11.0/gson-2.11.0.jar" "lib\gson-2.11.0.jar"
if not exist "lib\mysql-connector-j-9.1.0.jar" call :download "https://repo1.maven.org/maven2/com/mysql/mysql-connector-j/9.1.0/mysql-connector-j-9.1.0.jar" "lib\mysql-connector-j-9.1.0.jar"
if not exist "lib\gson-2.11.0.jar" goto libfail
if not exist "lib\mysql-connector-j-9.1.0.jar" goto libfail

if exist out rmdir /s /q out
mkdir out
echo Compiling...
javac -encoding UTF-8 -cp "lib\*" -d out src\com\fitnova\*.java
if errorlevel 1 goto fail

echo Starting FitNova...
java -cp "out;lib\*" com.fitnova.FitNovaServer
pause
exit /b 0

:download
echo Downloading %~nx2 ...
powershell -NoProfile -ExecutionPolicy Bypass -Command "try { [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12; Invoke-WebRequest -UseBasicParsing -Uri '%~1' -OutFile '%~2' } catch { Write-Host $_.Exception.Message; if (Test-Path '%~2') { Remove-Item '%~2' } }"
exit /b 0

:nojdk
echo Java JDK not found. Install JDK 17 or newer, then reopen the terminal.
echo Check with: javac -version
pause
exit /b 1

:libfail
echo Could not download the library jars. Check your internet connection, or download these
echo two files manually and put them in the lib folder:
echo   https://repo1.maven.org/maven2/com/google/code/gson/gson/2.11.0/gson-2.11.0.jar
echo   https://repo1.maven.org/maven2/com/mysql/mysql-connector-j/9.1.0/mysql-connector-j-9.1.0.jar
pause
exit /b 1

:fail
echo Compile failed. See the errors above.
pause
exit /b 1
