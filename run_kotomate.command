#!/bin/bash
# Kotomate launcher (macOS). Double-click in Finder or run from a terminal.
# Requires a Java 21+ JDK. The fat JAR already bundles JavaFX, OpenCV and JNativeHook.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
JAR="$ROOT/kotomate-app/target/kotomate-app-0.1.0-SNAPSHOT.jar"

# Locate Java 21+: JAVA_HOME, then macOS java_home, then PATH.
JAVA=""
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
    JAVA="$JAVA_HOME/bin/java"
elif [ -x /usr/libexec/java_home ] && JH=$(/usr/libexec/java_home -v 21+ 2>/dev/null); then
    JAVA="$JH/bin/java"
elif command -v java >/dev/null 2>&1; then
    JAVA="$(command -v java)"
fi
if [ -z "$JAVA" ]; then
    echo "Java 21+ JDK not found. Install one (e.g. 'brew install openjdk@21') and retry."
    exit 1
fi

if [ ! -f "$JAR" ]; then
    echo "Fat JAR not found, building it (mvn -DskipTests package)..."
    (cd "$ROOT" && mvn -B -q -DskipTests package)
fi

exec "$JAVA" -Djavafx.accelerated=true -jar "$JAR" "$@"
