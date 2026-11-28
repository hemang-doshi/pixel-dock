#!/bin/sh
JAVA_HOME=${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}
exec "$JAVA_HOME/bin/java" -Dorg.gradle.appname=gradlew -classpath "$(dirname "$0")/gradle/wrapper/gradle-wrapper.jar" org.gradle.wrapper.GradleWrapperMain "$@"
