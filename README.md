# WiFi File Share - Ubuntu PC & Android Mobile

A lightweight, zero-internet local Wi-Fi file sharing solution between your **Ubuntu PC** and **Android phone** (e.g. Redmi 15 hotspot).

## Features

- **Hotspot Ready ("Redmi 15")** - Automatically detects when your Ubuntu PC connects to your mobile hotspot and advertises itself on the network.
- **Device Discovery** - Mobile app lists connected/discovered PCs on the hotspot (no manual IP typing needed, with manual IP fallback).
- **Request & Accept Handshake** - Mobile selects the PC and sends a connection request; PC waits and accepts (`y`/`n`).
- **Bidirectional Transfer** - Once connected, both sides can send and receive files (Mobile -> PC and PC -> Mobile).

## Quick Start (Ubuntu PC)

1. **Ensure Java JDK is installed:**
   ```bash
   sudo apt update && sudo apt install -y openjdk-21-jdk
   ```

2. **Allow ports if UFW firewall is enabled:**
   ```bash
   sudo ufw allow 3333/tcp
   sudo ufw allow 3334/tcp
   sudo ufw allow 3335/udp
   ```

3. **Start the PC server:**
   ```bash
   chmod +x run-server.sh
   ./run-server.sh
   ```
   *(Optional: pass a different hotspot name with `./run-server.sh --ssid "My Hotspot"`)*

4. **Connect Ubuntu to your mobile hotspot (`Redmi 15`):**
   - As soon as Ubuntu connects to `Redmi 15`, the server detects the hotspot IP and waits for a connection request.

## Connection & Transfer Flow

1. **On Mobile (Android App):**
   - Turn on your mobile hotspot (`Redmi 15`) and connect your Ubuntu PC to it.
   - Open **PC File Share** on your phone.
   - Tap **Scan Devices** to see connected PCs.
   - Tap your PC in the **Connected Devices** list to select it.
   - Tap **Send Connection Request**.

2. **On Ubuntu PC:**
   - The terminal displays the incoming request from your phone:
     ```
     Incoming connection request!
       Device: Redmi 15
       IP:     192.168.x.1
     Accept connection? (y/n):
     ```
   - Type `y` and press Enter to accept.

3. **Send & Receive Files:**
   - **Mobile -> PC:** Tap **Select File**, choose a file, and tap **Send File**. Saved to `received-files/` on Ubuntu.
   - **PC -> Mobile:** In the Ubuntu terminal, type:
     ```
     send /path/to/your/file
     ```
     The file is sent directly to your phone and saved in `Downloads/PCFileShare/`.

## Building the Android App on Ubuntu

```bash
cd android-file-share
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./gradlew assembleDebug
```
The APK will be at `android-file-share/app/build/outputs/apk/debug/app-debug.apk`.
