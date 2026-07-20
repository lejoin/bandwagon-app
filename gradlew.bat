@rem Gradle startup script for Windows
@echo off
setlocal
set APP_HOME=%~dp0
java.exe -Dorg.gradle.appname=gradlew -classpath "%APP_HOME%\gradle\wrapper\gradle-wrapper.jar" org.gradle.wrapper.GradleWrapperMain %*
endlocal
