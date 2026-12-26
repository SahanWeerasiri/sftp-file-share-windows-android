#!/usr/bin/env bash
set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

echo "=== WiFi File Share Server (Ubuntu) ==="

if ! command -v java >/dev/null 2>&1 || ! command -v javac >/dev/null 2>&1; then
    echo "ERROR: Java JDK (java & javac) not found. Install with:"
    echo "  sudo apt update && sudo apt install -y openjdk-21-jdk"
    exit 1
fi

mkdir -p bin lib received-files

echo "Compiling server..."
javac -d bin src/main/FileShareServer.java

# Remind user if UFW firewall is active and ports aren't allowed
if command -v ufw >/dev/null 2>&1; then
    if ufw status 2>/dev/null | grep -q "Status: active"; then
        echo "NOTE: UFW firewall is active. If mobile cannot discover/connect to PC, allow ports:"
        echo "  sudo ufw allow 3333/tcp && sudo ufw allow 3334/tcp && sudo ufw allow 3335/udp"
    fi
fi

echo ""
exec java -cp "bin:lib/*" main.FileShareServer "$@"
