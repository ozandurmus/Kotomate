#!/bin/bash
# Kotomate Launcher — macOS
# Java 21 yüklü olmalı

# JDK path denemesi
for candidate in \
    "$HOME/.local/jdk" \
    "$HOME/.sdkman/candidates/java/current" \
    "/usr/local/lib/jdk" \
    "/Library/Java/JavaVirtualMachines" ; do
    if [ -d "$candidate" ]; then
        JDK_DIR=$(ls -d "$candidate"/jdk* 2>/dev/null | head -1)
        if [ -n "$JDK_DIR" ] && [ -d "$JDK_DIR/Contents/Home" ]; then
            JAVA="$JDK_DIR/Contents/Home/bin/java"
            break
        fi
    fi
done

# Fallback: system java
if [ -z "$JAVA" ]; then
    JAVA=$(command -v java 2>/dev/null)
    if [ -z "$JAVA" ]; then
        echo "❌ Java 21 JDK bulunamadı."
        echo "   ~/.sdkman veya ~/.local/jdk dizinine yükleyin."
        exit 1
    fi
fi

JAR="$(cd "$(dirname "$0")" && pwd)/kotomate-app-0.1.0-SNAPSHOT.jar"
if [ ! -f "$JAR" ]; then
    echo "❌ Fat JAR bulunamadı: $JAR"
    echo "   Önce 'mvn clean package' ile oluşturun."
    exit 1
fi

exec "$JAVA" \
    --module-path /Users/OzanDur/.m2/repository/org/openjfx \
    --add-modules=javafx.base,javafx.graphics,javafx.controls,javafx.fxml \
    -Djavafx.accelerated=true \
    -jar "$JAR" "$@"
