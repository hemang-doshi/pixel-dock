@echo off
rem Windows launcher for the Gradle wrapper (the .sh one is for macOS/Linux). Needs JDK 17 (JAVA_HOME or java on PATH).
if defined JAVA_HOME (set "JAVA_EXE=%JAVA_HOME%\bin\java.exe") else (set "JAVA_EXE=java.exe")
"%JAVA_EXE%" -Dorg.gradle.appname=gradlew -classpath "%~dp0gradle\wrapper\gradle-wrapper.jar" org.gradle.wrapper.GradleWrapperMain %*
