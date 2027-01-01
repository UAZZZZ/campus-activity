@echo off
rem Reset demo data and run server-side constraint checks.
setlocal
set "MYSQL_PWD=YOUR_DB_PASSWORD"
set "ROOT=%~dp0.."

cd /d "%ROOT%"
mysql --default-character-set=utf8mb4 -uroot < "db\init.sql"
if errorlevel 1 (
  echo [ERROR] Database reset failed.
  exit /b 1
)
cd /d "%ROOT%\tools"
javac -encoding UTF-8 Verify.java
java -Dfile.encoding=UTF-8 Verify
endlocal
