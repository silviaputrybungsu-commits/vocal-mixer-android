@rem Gradle wrapper
@if "%DEBUG%"=="" @echo off
setlocal
set DIRNAME=%~dp0
java -classpath "%DIRNAME%gradle\wrapper\gradle-wrapper.jar" org.gradle.wrapper.GradleWrapperMain %*
