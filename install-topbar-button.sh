#!/usr/bin/env bash
set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
TRAY_SCRIPT="$SCRIPT_DIR/ubuntu-topbar/file_share_tray.py"

chmod +x "$TRAY_SCRIPT" "$SCRIPT_DIR/run-server.sh"

mkdir -p "$HOME/.config/autostart" "$HOME/.local/share/applications"

cat > "$HOME/.local/share/applications/wifi-file-share-tray.desktop" <<EOF
[Desktop Entry]
Type=Application
Name=WiFi File Share (Top Bar)
Comment=Start/Stop WiFi File Share Server from the Ubuntu top bar
Exec=python3 "$TRAY_SCRIPT"
Icon=network-transmit-receive
Terminal=false
Categories=Network;Utility;
EOF

cp "$HOME/.local/share/applications/wifi-file-share-tray.desktop" "$HOME/.config/autostart/wifi-file-share-tray.desktop"

# Restart tray if already running
pkill -f "file_share_tray.py" 2>/dev/null || true
nohup python3 "$TRAY_SCRIPT" >/tmp/wifi-file-share-tray.log 2>&1 &

echo "Top bar button installed and launched!"
echo "Look at your Ubuntu top bar (top-right) for the WiFi File Share icon."
