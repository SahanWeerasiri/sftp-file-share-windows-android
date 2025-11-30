# WiFi File Share Server Launcher
# This script starts the file sharing server

Write-Host "=== WiFi File Share Server ===" -ForegroundColor Cyan
Write-Host ""

# Check if Java is installed
try {
    $javaVersion = java -version 2>&1 | Select-Object -First 1
    Write-Host "Java detected: $javaVersion" -ForegroundColor Green
}
catch {
    Write-Host "ERROR: Java is not installed or not in PATH" -ForegroundColor Red
    Write-Host "Please install Java JDK 8 or higher" -ForegroundColor Yellow
    exit 1
}

# Check if bin directory exists
if (-not (Test-Path "bin")) {
    Write-Host "ERROR: 'bin' folder not found" -ForegroundColor Red
    Write-Host "Please compile the Java files first" -ForegroundColor Yellow
    exit 1
}

# Check if lib directory exists
if (-not (Test-Path "lib")) {
    Write-Host "WARNING: 'lib' folder not found" -ForegroundColor Yellow
    Write-Host "Creating lib directory..." -ForegroundColor Yellow
    New-Item -ItemType Directory -Path "lib" | Out-Null
}

# Create received-files directory if it doesn't exist
if (-not (Test-Path "received-files")) {
    Write-Host "Creating 'received-files' directory..." -ForegroundColor Yellow
    New-Item -ItemType Directory -Path "received-files" | Out-Null
}

Write-Host ""
Write-Host "Starting server..." -ForegroundColor Green
Write-Host ""

# Run the server
java -cp "bin;lib/*" main.FileShareServer
