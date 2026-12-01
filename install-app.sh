#!/bin/sh
# Build the Android app and install it on the USB-connected phone.
cd "$(dirname "$0")/android" && JAVA_HOME=$(echo ~/.local/jdks/jdk-21*) ./gradlew -q installDebug
