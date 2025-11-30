# 📱 WiFi File Share - PC to Mobile File Transfer

A lightweight file sharing solution that allows you to transfer files from your Android device to your PC over WiFi without cables or internet connection.

## ✨ Features

- 🚀 **Fast WiFi Transfer** - Direct file transfer over local network
- 📂 **Full Storage Access** - Access files from anywhere on your device (Android 11+)
- 🔒 **No Internet Required** - Works on local WiFi network
- 💾 **All File Types** - Transfer images, videos, audio, documents, and more
- 🖥️ **Simple PC Server** - Easy-to-use Java server application
- 📱 **Native Android App** - Clean, material design interface

## 📋 Prerequisites

### For PC Server:
- **Java JDK 8 or higher** - [Download here](https://www.oracle.com/java/technologies/downloads/)
- Windows, macOS, or Linux
- Connected to WiFi network

### For Android App:
- **Android Studio** (for building) - [Download here](https://developer.android.com/studio)
- Android device with **Android 5.0+** (API 21+)
- USB debugging enabled (for installation)

## 🚀 Quick Start

### 1️⃣ Setup PC Server

1. **Clone or download this repository**
   ```powershell
   git clone <repository-url>
   cd sftp-file-share
   ```

2. **Compile the Java code** (if not already compiled)
   ```powershell
   javac -d bin src/**/*.java
   ```

3. **Run the server**
   ```powershell
   # Using PowerShell script (recommended)
   .\run-server.ps1
   
   # Or run directly
   java -cp "bin;lib/*" main.FileShareServer
   ```

4. **Note the IP address and port** shown in the console
   ```
   Your PC IP Address: 192.168.1.100
   File Transfer Port: 3333
   ```

### 2️⃣ Build Android App

#### Option A: Using Android Studio (Recommended)

1. **Open the Android project**
   - Launch Android Studio
   - Open `android-file-share` folder

2. **Wait for Gradle sync** to complete

3. **Build and install**
   - Connect your Android device via USB
   - Enable USB debugging in Developer Options
   - Click **Run** (▶️) or press `Shift+F10`

#### Option B: Using Command Line

1. **Navigate to Android project**
   ```powershell
   cd android-file-share
   ```

2. **Build the APK**
   ```powershell
   .\gradlew.bat assembleDebug
   ```

3. **Install to connected device**
   ```powershell
   .\gradlew.bat installDebug
   ```
   
   Or manually install the APK:
   ```powershell
   adb install app\build\outputs\apk\debug\app-debug.apk
   ```

### 3️⃣ Transfer Files

1. **Open the app** on your Android device

2. **Grant permissions**
   - For Android 11+: Enable "All files access" permission
   - For Android 10-: Grant storage permission

3. **Enter PC details**
   - IP Address: (from server console, e.g., `192.168.1.100`)
   - Port: `3333` (default)

4. **Test connection** (optional but recommended)

5. **Select and send files**
   - Tap "Select File"
   - Choose any file from your device
   - Tap "Send File"

6. **Check received files** on PC
   - Files are saved in `received-files/` folder

## 📁 Project Structure

```
sftp-file-share/
├── android-file-share/          # Android mobile app
│   ├── app/
│   │   ├── src/main/
│   │   │   ├── java/.../MainActivity.java
│   │   │   ├── res/              # App resources
│   │   │   └── AndroidManifest.xml
│   │   └── build.gradle
│   └── build.gradle
├── src/                          # PC server source code
│   └── main/
│       ├── FileShareServer.java  # Main server
│       └── MobileClientSimulator.java
├── bin/                          # Compiled Java classes
├── lib/                          # Java dependencies
├── received-files/               # Received files folder
├── run-server.ps1               # Server launcher script
└── README.md                     # This file
```

## ⚙️ Configuration

### Server Ports
- **File Transfer Port**: `3333` (default)
- **Command Port**: `3334` (default)

To change ports, modify `FileShareServer.java`:
```java
private static final int FILE_TRANSFER_PORT = 3333;
private static final int COMMAND_PORT = 3334;
```

### Android App
- Default IP and port are saved for convenience
- Logs can be cleared using "Clear Logs" button

## 🔧 Troubleshooting

### PC Server Issues

**"Java not found"**
- Install Java JDK 8+ and add to PATH
- Verify: `java -version`

**"Port already in use"**
- Close other applications using port 3333/3334
- Or change ports in the code

**"No IP address shown"**
- Ensure you're connected to WiFi
- Check firewall settings

### Android App Issues

**"Permission denied" errors**
- For Android 11+: Grant "All files access" in settings
- For Android 10-: Grant storage permission when prompted

**"Connection failed"**
- Ensure both devices are on the same WiFi network
- Check if PC server is running
- Verify IP address and port are correct
- Disable firewall temporarily to test

**"Build failed" - Gradle/Java compatibility**
- Project uses Gradle 8.10 (supports Java 23)
- Ensure Android SDK is properly installed
- Check `local.properties` has correct SDK path

## 🛠️ Building Requirements

### Android App Build Requirements
- **Gradle**: 8.10
- **Android Gradle Plugin**: 8.1.0
- **Compile SDK**: 34
- **Min SDK**: 21 (Android 5.0)
- **Target SDK**: 34
- **Java Version**: 8 - 23 supported

## 📝 Development Notes

- The app uses `ACTION_GET_CONTENT` for file selection (compatible with all Android versions)
- For Android 11+, `MANAGE_EXTERNAL_STORAGE` permission enables full file system access
- Files are transferred over raw TCP sockets
- No external dependencies required for the server

## 🤝 Contributing

Feel free to submit issues and enhancement requests!

## 📄 License

This project is open source and available for personal and educational use.

## 🙏 Acknowledgments

Built with Java and Android SDK using modern Android development practices.
