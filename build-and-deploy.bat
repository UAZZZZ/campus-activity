@echo off
rem Build WAR and deploy to local Tomcat. Run this from any directory.
setlocal
set "CATALINA_HOME=D:\user\apache-tomcat-9.0.122"
set "JAVA_HOME=D:\user\JDK8"

cd /d "%~dp0.."
call mvn.cmd clean package -q
if errorlevel 1 (
  echo [ERROR] Maven build failed.
  exit /b 1
)
copy /Y "target\campus-activity.war" "%CATALINA_HOME%\webapps\" >nul
if errorlevel 1 (
  echo [ERROR] Copy WAR failed. Is Tomcat running?
  exit /b 1
)
echo [OK] WAR built and copied to Tomcat webapps.
echo      Open http://localhost:8080/campus-activity/
endlocal
