#!/bin/bash
# Kotomate launcher (macOS). Double-click in Finder or run from a terminal.
# Requires a Java 25+ JDK. The fat JAR already bundles JavaFX, OpenCV and JNativeHook.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
JAR="$ROOT/kotomate-app/target/kotomate-app-0.1.0-SNAPSHOT.jar"

# Locate a Java 25+ runtime: JAVA_HOME, macOS java_home, ~/.local/jdk25, then PATH.
major() { "$1" -XshowSettings:properties -version 2>&1 | awk -F'= ' '/java.specification.version/ {print $2}'; }
JAVA=""
for c in "${JAVA_HOME:+$JAVA_HOME/bin/java}" \
         "$(/usr/libexec/java_home -v 25+ 2>/dev/null)/bin/java" \
         "$HOME/.local/jdk25/Contents/Home/bin/java" \
         "$(command -v java 2>/dev/null)"; do
    if [ -n "$c" ] && [ -x "$c" ] && [ "$(major "$c")" -ge 25 ] 2>/dev/null; then
        JAVA="$c"
        break
    fi
done
if [ -z "$JAVA" ]; then
    echo "Java 25+ JDK not found. Install one (e.g. 'brew install openjdk@25') and retry."
    exit 1
fi

if [ ! -f "$JAR" ]; then
    echo "Fat JAR not found, building it (mvn -DskipTests package)..."
    (cd "$ROOT" && JAVA_HOME="$(dirname "$(dirname "$JAVA")")" mvn -B -q -DskipTests package)
fi

exec "$JAVA" -Djavafx.accelerated=true -jar "$JAR" "$@"
