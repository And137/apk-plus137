#!/bin/sh
#
# Copyright (c) 2026 Meshtastic LLC
#
# This program is free software: you can redistribute it and/or modify
# it under the terms of the GNU General Public License as published by
# the Free Software Foundation, either version 3 of the License, or
# (at your option) any later version.
#
# This program is distributed in the hope that it will be useful,
# but WITHOUT ANY WARRANTY; without even the implied warranty of
# MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
# GNU General Public License for more details.
#
# You should have received a copy of the GNU General Public License
# along with this program.  If not, see <https://www.gnu.org/licenses/>.
#

# Xcode "Compile Kotlin Framework" build phase: builds the shared MeshPlus framework with Gradle and puts it in
# iosApp/build/xcode-frameworks/$CONFIGURATION/$SDK_NAME, where FRAMEWORK_SEARCH_PATHS looks for it.
set -e

if [ "YES" = "$OVERRIDE_KOTLIN_BUILD_IDE_SUPPORTED" ]; then
    echo "Skipping Gradle build task invocation due to OVERRIDE_KOTLIN_BUILD_IDE_SUPPORTED environment variable set to \"YES\""
    exit 0
fi

# Xcode does not read the login shell profile, so locate the JDK the same way the terminal setup does.
if [ -z "$JAVA_HOME" ]; then
    JAVA_HOME="$(/usr/libexec/java_home -v 25)"
    export JAVA_HOME
fi

GRADLE_FLAGS=""
# The device target (iosArm64) is opt-in, see isIosDeviceBuild() in build-logic.
if [ "$PLATFORM_NAME" = "iphoneos" ]; then
    GRADLE_FLAGS="$GRADLE_FLAGS -Pmeshtastic.ios.device=true"
fi
if [ "$CONFIGURATION" = "Release" ]; then
    GRADLE_FLAGS="$GRADLE_FLAGS -Pios.release=true"
fi

cd "$(dirname "$0")/.."
# shellcheck disable=SC2086 # GRADLE_FLAGS is a list of separate arguments.
./gradlew :iosApp:embedAndSignAppleFrameworkForXcode $GRADLE_FLAGS
