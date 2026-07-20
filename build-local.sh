#!/bin/sh

PROJECT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
JAVA_HOME="$PROJECT_DIR/.toolchains/jdk17/Contents/Home"
ANDROID_HOME="$PROJECT_DIR/.toolchains/android-sdk"
ANDROID_SDK_ROOT="$ANDROID_HOME"
GRADLE_USER_HOME="$PROJECT_DIR/.toolchains/gradle-home"
PATH="$JAVA_HOME/bin:/usr/bin:/bin"

export JAVA_HOME ANDROID_HOME ANDROID_SDK_ROOT GRADLE_USER_HOME PATH

exec "$PROJECT_DIR/gradlew" --no-daemon "$@"
