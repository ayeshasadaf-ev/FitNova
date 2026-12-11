#!/usr/bin/env bash
# FitNova launcher for macOS / Linux (same job as run.bat)
set -e
cd "$(dirname "$0")"
command -v javac >/dev/null || { echo "JDK 17+ not found. Install it, then retry."; exit 1; }
export FITNOVA_DB_USER="${FITNOVA_DB_USER:-root}"
if [ -z "$FITNOVA_DB_PASSWORD" ]; then read -rsp "MySQL password: " FITNOVA_DB_PASSWORD; echo; export FITNOVA_DB_PASSWORD; fi
mkdir -p lib
G=lib/gson-2.11.0.jar; M=lib/mysql-connector-j-9.1.0.jar
[ -f $G ] || curl -fL -o $G https://repo1.maven.org/maven2/com/google/code/gson/gson/2.11.0/gson-2.11.0.jar
[ -f $M ] || curl -fL -o $M https://repo1.maven.org/maven2/com/mysql/mysql-connector-j/9.1.0/mysql-connector-j-9.1.0.jar
rm -rf out && mkdir out
javac -encoding UTF-8 -cp "lib/*" -d out src/com/fitnova/*.java
echo "Starting FitNova on http://localhost:${FITNOVA_PORT:-8080}"
exec java -cp "out:lib/*" com.fitnova.FitNovaServer
