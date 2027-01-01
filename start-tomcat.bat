@echo off
rem Start Tomcat with this project deployed. Double-click to launch.
setlocal
set "CATALINA_HOME=D:\user\apache-tomcat-9.0.122"
set "JAVA_HOME=D:\user\JDK8"
call "%CATALINA_HOME%\bin\catalina.bat" run
endlocal
