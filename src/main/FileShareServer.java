package main;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class FileShareServer {
    private static final int FILE_PORT = 3333;
    private static final int COMMAND_PORT = 3334;
    private static final int DISCOVERY_PORT = 3335;
    private static final String BASE_DIR = "received-files";
    private static final String STATUS_FILE = "/tmp/wifi-file-share-status.txt";
    private static String targetSsid = "Redmi 15";
    private static boolean guiMode = false;

    private static volatile boolean isRunning = true;

    // Active paired mobile session
    private static volatile boolean isConnected = false;
    private static volatile String connectedMobileIp = null;
    private static volatile String connectedMobileName = null;
    private static volatile int connectedMobileFilePort = 3336;

    // Pending connection request awaiting PC user approval
    private static volatile PendingRequest pendingRequest = null;
    private static final Object requestLock = new Object();

    static class PendingRequest {
        final String mobileName;
        final String mobileIp;
        final int mobileFilePort;
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicBoolean accepted = new AtomicBoolean(false);

        PendingRequest(String mobileName, String mobileIp, int mobileFilePort) {
            this.mobileName = mobileName;
            this.mobileIp = mobileIp;
            this.mobileFilePort = mobileFilePort;
        }
    }

    public static void main(String[] args) {
        for (int i = 0; i < args.length; i++) {
            if ("--ssid".equals(args[i]) && i + 1 < args.length) {
                targetSsid = args[++i];
            } else if ("--gui".equals(args[i])) {
                guiMode = true;
            }
        }

        try {
            new File(BASE_DIR).mkdirs();

            String hostName = getHostName();
            String localIP = getLocalIP();
            String ssid = getCurrentWifiSsid();

            System.out.println("=== WiFi File Share Server (Ubuntu / Linux) ===");
            System.out.println("PC Name:            " + hostName);
            System.out.println("Target Hotspot:     " + targetSsid);
            System.out.println("Current Wi-Fi SSID: " + (ssid != null ? ssid : "Not connected / Ethernet"));
            System.out.println("Your PC IP Address: " + localIP);
            System.out.println("File Transfer Port: " + FILE_PORT);
            System.out.println("Command Port:       " + COMMAND_PORT);
            System.out.println("Discovery Port:     " + DISCOVERY_PORT + " (UDP)");
            System.out.println("Save Directory:     " + new File(BASE_DIR).getAbsolutePath());
            System.out.println();

            if (targetSsid.equals(ssid)) {
                System.out.println("Connected to \"" + targetSsid + "\" hotspot! Ready for connection requests.");
            } else {
                System.out.println("Waiting to connect to \"" + targetSsid + "\" hotspot (or any local Wi-Fi)...");
            }
            System.out.println("PC is waiting for connection request from mobile...");
            System.out.println("Type 'help' for commands, 'q' to quit.\n");

            new Thread(FileShareServer::startFileServer, "FileServer").start();
            new Thread(FileShareServer::startCommandServer, "CommandServer").start();
            new Thread(FileShareServer::startDiscoveryServer, "DiscoveryServer").start();
            new Thread(FileShareServer::startDiscoveryBeacon, "DiscoveryBeacon").start();
            new Thread(FileShareServer::monitorWifiHotspot, "WifiMonitor").start();
            writeStatusFile();

            handleUserInput();
        } catch (Exception e) {
            System.err.println("Error starting server: " + e.getMessage());
            e.printStackTrace();
        }
    }

    private static void monitorWifiHotspot() {
        String lastSsid = getCurrentWifiSsid();
        String lastIp = getLocalIP();

        while (isRunning) {
            try {
                Thread.sleep(2500);
                String currentSsid = getCurrentWifiSsid();
                String currentIp = getLocalIP();

                boolean ssidChanged = !Objects.equals(currentSsid, lastSsid);
                boolean ipChanged = !Objects.equals(currentIp, lastIp);

                if (ssidChanged || ipChanged) {
                    lastSsid = currentSsid;
                    lastIp = currentIp;

                    if (targetSsid.equals(currentSsid)) {
                        System.out.println("\n[Wi-Fi] Connected to \"" + targetSsid + "\"! PC IP: " + currentIp);
                        System.out.println("[Ready] PC is waiting for connection request from mobile...");
                        notifyDesktop("WiFi File Share Ready", "Connected to " + targetSsid + " (" + currentIp + ")");
                        broadcastDiscoveryOnce();
                    } else if (currentSsid != null) {
                        System.out.println("\n[Wi-Fi] Network changed -> SSID: " + currentSsid + ", IP: " + currentIp);
                        broadcastDiscoveryOnce();
                    }
                    writeStatusFile();
                }
            } catch (InterruptedException e) {
                break;
            } catch (Exception ignored) {
            }
        }
    }

    private static void startDiscoveryServer() {
        try (DatagramSocket socket = new DatagramSocket(DISCOVERY_PORT)) {
            socket.setBroadcast(true);
            byte[] buf = new byte[1024];

            while (isRunning) {
                DatagramPacket packet = new DatagramPacket(buf, buf.length);
                socket.receive(packet);
                String msg = new String(packet.getData(), 0, packet.getLength(), "UTF-8").trim();

                if (msg.startsWith("DISCOVER_PC")) {
                    String reply = buildDiscoveryPayload();
                    byte[] replyBytes = reply.getBytes("UTF-8");
                    DatagramPacket replyPacket = new DatagramPacket(
                            replyBytes, replyBytes.length, packet.getAddress(), packet.getPort());
                    socket.send(replyPacket);
                }
            }
        } catch (IOException e) {
            if (isRunning) {
                System.err.println("Discovery server error: " + e.getMessage());
            }
        }
    }

    private static void startDiscoveryBeacon() {
        while (isRunning) {
            broadcastDiscoveryOnce();
            try {
                Thread.sleep(2000);
            } catch (InterruptedException e) {
                break;
            }
        }
    }

    private static void broadcastDiscoveryOnce() {
        String payload = buildDiscoveryPayload();
        byte[] data;
        try {
            data = payload.getBytes("UTF-8");
        } catch (UnsupportedEncodingException e) {
            return;
        }

        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setBroadcast(true);

            // Global broadcast
            try {
                DatagramPacket p = new DatagramPacket(
                        data, data.length, InetAddress.getByName("255.255.255.255"), DISCOVERY_PORT);
                socket.send(p);
            } catch (Exception ignored) {
            }

            // Interface-specific subnet broadcasts (important for mobile hotspots on Linux)
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                if (ni.isLoopback() || !ni.isUp()) continue;
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    InetAddress broadcast = ia.getBroadcast();
                    if (broadcast != null) {
                        try {
                            DatagramPacket p = new DatagramPacket(
                                    data, data.length, broadcast, DISCOVERY_PORT);
                            socket.send(p);
                        } catch (Exception ignored) {
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static String buildDiscoveryPayload() {
        String status = isConnected ? "CONNECTED" : "WAITING";
        return "PC_HERE|" + getHostName() + "|" + getLocalIP() + "|"
                + FILE_PORT + "|" + COMMAND_PORT + "|" + status;
    }

    private static void startFileServer() {
        try (ServerSocket serverSocket = new ServerSocket(FILE_PORT)) {
            while (isRunning) {
                try {
                    Socket clientSocket = serverSocket.accept();
                    String clientIp = clientSocket.getInetAddress().getHostAddress();
                    System.out.println("\n[Transfer] Incoming file from: " + clientIp);
                    new Thread(new FileReceiverHandler(clientSocket)).start();
                } catch (IOException e) {
                    if (isRunning) {
                        System.err.println("Error accepting file connection: " + e.getMessage());
                    }
                }
            }
        } catch (IOException e) {
            System.err.println("Could not start file server: " + e.getMessage());
        }
    }

    private static void startCommandServer() {
        try (ServerSocket serverSocket = new ServerSocket(COMMAND_PORT)) {
            while (isRunning) {
                try {
                    Socket clientSocket = serverSocket.accept();
                    new Thread(new CommandHandler(clientSocket)).start();
                } catch (IOException e) {
                    if (isRunning) {
                        System.err.println("Error in command server: " + e.getMessage());
                    }
                }
            }
        } catch (IOException e) {
            System.err.println("Could not start command server: " + e.getMessage());
        }
    }

    private static void handleUserInput() {
        Scanner scanner = new Scanner(System.in);
        while (isRunning) {
            if (!scanner.hasNextLine()) break;
            String input = scanner.nextLine().trim();
            if (input.isEmpty()) continue;

            // Check if we are waiting for y/n approval on a connection request
            PendingRequest req = pendingRequest;
            if (req != null) {
                if ("y".equalsIgnoreCase(input) || "yes".equalsIgnoreCase(input)) {
                    req.accepted.set(true);
                    req.latch.countDown();
                    continue;
                } else if ("n".equalsIgnoreCase(input) || "no".equalsIgnoreCase(input)) {
                    req.accepted.set(false);
                    req.latch.countDown();
                    continue;
                } else {
                    System.out.print("Please answer 'y' (accept) or 'n' (reject): ");
                    continue;
                }
            }

            if ("q".equalsIgnoreCase(input) || "quit".equalsIgnoreCase(input)) {
                isRunning = false;
                System.out.println("Shutting down server...");
                try {
                    new Socket("127.0.0.1", FILE_PORT).close();
                } catch (IOException ignored) {
                }
                try {
                    new Socket("127.0.0.1", COMMAND_PORT).close();
                } catch (IOException ignored) {
                }
                break;
            } else if ("help".equalsIgnoreCase(input)) {
                printHelp();
            } else if ("status".equalsIgnoreCase(input)) {
                printStatus();
            } else if ("list".equalsIgnoreCase(input)) {
                listLocalFiles();
            } else if ("disconnect".equalsIgnoreCase(input)) {
                isConnected = false;
                connectedMobileIp = null;
                connectedMobileName = null;
                writeStatusFile();
                System.out.println("Disconnected. PC is waiting for a new connection request...");
            } else if (input.equalsIgnoreCase("send")) {
                System.out.print("Enter file path to send: ");
                if (scanner.hasNextLine()) {
                    String path = scanner.nextLine().trim();
                    sendFileToMobile(path);
                }
            } else if (input.toLowerCase().startsWith("send ")) {
                String path = input.substring(5).trim();
                sendFileToMobile(path);
            } else {
                System.out.println("Unknown command. Type 'help' for available commands.");
            }
        }
        scanner.close();
    }

    private static void printHelp() {
        System.out.println("\n=== Commands ===");
        System.out.println("  send <file_path>  - Send a file to the connected mobile device");
        System.out.println("  list              - List files in received-files/");
        System.out.println("  status            - Show Wi-Fi SSID, PC IP, and connection status");
        System.out.println("  disconnect        - Disconnect current mobile device");
        System.out.println("  q                 - Quit server\n");
    }

    private static void printStatus() {
        String ssid = getCurrentWifiSsid();
        System.out.println("\n=== Status ===");
        System.out.println("  PC Name:    " + getHostName());
        System.out.println("  Wi-Fi SSID: " + (ssid != null ? ssid : "Not connected / Ethernet"));
        System.out.println("  PC IP:      " + getLocalIP());
        if (isConnected) {
            System.out.println("  Mobile:     Connected to " + connectedMobileName
                    + " (" + connectedMobileIp + ":" + connectedMobileFilePort + ")");
        } else {
            System.out.println("  Mobile:     Waiting for connection request...");
        }
        System.out.println();
    }

    private static void listLocalFiles() {
        File dir = new File(BASE_DIR);
        File[] files = dir.listFiles();
        System.out.println("\n=== Received Files ===");
        if (files == null || files.length == 0) {
            System.out.println("  (none)");
        } else {
            for (File f : files) {
                if (f.isFile()) {
                    System.out.println("  " + f.getName() + " (" + formatFileSize(f.length()) + ")");
                }
            }
        }
        System.out.println();
    }

    private static void sendFileToMobile(String rawPath) {
        if (!isConnected || connectedMobileIp == null) {
            System.out.println("No mobile device connected! Wait for mobile to send a connection request and accept it first.");
            return;
        }

        String path = rawPath;
        if ((path.startsWith("\"") && path.endsWith("\"")) || (path.startsWith("'") && path.endsWith("'"))) {
            path = path.substring(1, path.length() - 1);
        }
        if (path.startsWith("~/")) {
            path = System.getProperty("user.home") + path.substring(1);
        }

        File file = new File(path);
        if (!file.exists() || !file.isFile()) {
            System.out.println("File not found: " + file.getAbsolutePath());
            return;
        }

        System.out.println("Sending " + file.getName() + " (" + formatFileSize(file.length()) + ") to "
                + connectedMobileName + " (" + connectedMobileIp + ":" + connectedMobileFilePort + ")...");

        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(connectedMobileIp, connectedMobileFilePort), 5000);
            try (DataOutputStream dos = new DataOutputStream(socket.getOutputStream());
                 DataInputStream dis = new DataInputStream(socket.getInputStream());
                 FileInputStream fis = new FileInputStream(file)) {

                dos.writeUTF(file.getName());
                dos.writeLong(file.length());

                byte[] buffer = new byte[8192];
                int bytesRead;
                long totalSent = 0;
                long fileSize = file.length();
                int lastProgress = -1;

                while ((bytesRead = fis.read(buffer)) != -1) {
                    dos.write(buffer, 0, bytesRead);
                    totalSent += bytesRead;
                    int progress = fileSize > 0 ? (int) ((totalSent * 100) / fileSize) : 100;
                    if (progress != lastProgress && progress % 10 == 0) {
                        System.out.print("\rSending: " + progress + "%");
                        lastProgress = progress;
                    }
                }
                dos.flush();
                System.out.println("\rSending: 100%");

                String response = dis.readUTF();
                System.out.println("Mobile response: " + response);
            }
        } catch (IOException e) {
            System.err.println("Failed to send file to mobile: " + e.getMessage());
        }
    }

    private static String getHostName() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            return "Ubuntu-PC";
        }
    }

    private static String getCurrentWifiSsid() {
        // Try nmcli (standard on Ubuntu Desktop)
        try {
            Process p = new ProcessBuilder("nmcli", "-t", "-f", "ACTIVE,SSID", "dev", "wifi")
                    .redirectErrorStream(true)
                    .start();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (line.startsWith("yes:")) {
                        String ssid = line.substring(4).trim();
                        if (!ssid.isEmpty()) return ssid;
                    }
                }
            }
            p.waitFor(2, TimeUnit.SECONDS);
        } catch (Exception ignored) {
        }

        // Fallback: iwgetid -r
        try {
            Process p = new ProcessBuilder("iwgetid", "-r")
                    .redirectErrorStream(true)
                    .start();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line = br.readLine();
                if (line != null && !line.trim().isEmpty()) {
                    return line.trim();
                }
            }
            p.waitFor(2, TimeUnit.SECONDS);
        } catch (Exception ignored) {
        }

        return null;
    }

    private static String getLocalIP() {
        String fallbackIp = null;
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                String name = ni.getName().toLowerCase();
                if (ni.isLoopback() || !ni.isUp() || ni.isVirtual()) continue;
                if (name.startsWith("docker") || name.startsWith("br-")
                        || name.startsWith("veth") || name.startsWith("virbr")) {
                    continue;
                }

                Enumeration<InetAddress> addresses = ni.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress addr = addresses.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        String ip = addr.getHostAddress();
                        // Prefer wireless interfaces (wlan*, wlp*, wlo*)
                        if (name.startsWith("wl")) {
                            return ip;
                        }
                        if (addr.isSiteLocalAddress() && fallbackIp == null) {
                            fallbackIp = ip;
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }

        if (fallbackIp != null) return fallbackIp;

        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("192.168.43.1", 80), 300);
            return socket.getLocalAddress().getHostAddress();
        } catch (Exception e) {
            return "127.0.0.1";
        }
    }

    static class FileReceiverHandler implements Runnable {
        private final Socket clientSocket;

        public FileReceiverHandler(Socket socket) {
            this.clientSocket = socket;
        }

        @Override
        public void run() {
            try (DataInputStream dis = new DataInputStream(clientSocket.getInputStream());
                 DataOutputStream dos = new DataOutputStream(clientSocket.getOutputStream())) {

                String fileName = dis.readUTF();
                long fileSize = dis.readLong();

                System.out.println("Receiving file: " + fileName + " (" + formatFileSize(fileSize) + ")");

                File outputFile = getUniqueFile(fileName);

                try (FileOutputStream fos = new FileOutputStream(outputFile)) {
                    byte[] buffer = new byte[8192];
                    int bytesRead;
                    long totalBytesRead = 0;
                    int lastProgress = -1;

                    while (totalBytesRead < fileSize &&
                            (bytesRead = dis.read(buffer, 0,
                                    (int) Math.min(buffer.length, fileSize - totalBytesRead))) != -1) {
                        fos.write(buffer, 0, bytesRead);
                        totalBytesRead += bytesRead;

                        int progress = fileSize > 0 ? (int) ((totalBytesRead * 100) / fileSize) : 100;
                        if (progress != lastProgress && progress % 10 == 0) {
                            System.out.print("\rProgress: " + progress + "%");
                            lastProgress = progress;
                        }
                    }

                    System.out.println("\rFile received: " + outputFile.getName()
                            + " -> " + outputFile.getAbsolutePath());
                    notifyDesktop("File Received", outputFile.getName() + " saved to received-files/");

                    dos.writeUTF("SUCCESS:" + outputFile.getName());
                    dos.writeLong(totalBytesRead);
                    dos.flush();
                } catch (IOException e) {
                    System.err.println("Error saving file: " + e.getMessage());
                    dos.writeUTF("ERROR:Failed to save file");
                }
            } catch (IOException e) {
                System.err.println("Error handling file transfer: " + e.getMessage());
            } finally {
                try {
                    clientSocket.close();
                } catch (IOException ignored) {
                }
            }
        }

        private File getUniqueFile(String fileName) {
            // Sanitize filename to prevent path traversal
            String safeName = new File(fileName).getName();
            File file = new File(BASE_DIR, safeName);
            if (!file.exists()) {
                return file;
            }

            String nameWithoutExt = safeName;
            String extension = "";
            int dotIndex = safeName.lastIndexOf('.');
            if (dotIndex > 0) {
                nameWithoutExt = safeName.substring(0, dotIndex);
                extension = safeName.substring(dotIndex);
            }

            int counter = 1;
            while (file.exists()) {
                file = new File(BASE_DIR, nameWithoutExt + "_" + counter + extension);
                counter++;
            }
            return file;
        }
    }

    static class CommandHandler implements Runnable {
        private final Socket clientSocket;

        public CommandHandler(Socket socket) {
            this.clientSocket = socket;
        }

        @Override
        public void run() {
            try (DataInputStream dis = new DataInputStream(clientSocket.getInputStream());
                 DataOutputStream dos = new DataOutputStream(clientSocket.getOutputStream())) {

                String command = dis.readUTF();
                if ("PING".equals(command)) {
                    dos.writeUTF("PONG");
                } else if ("LIST_FILES".equals(command)) {
                    listFiles(dos);
                } else if ("SERVER_INFO".equals(command)) {
                    sendServerInfo(dos);
                } else if (command.startsWith("CONNECT_REQUEST|")) {
                    handleConnectRequest(command, dos);
                } else if ("DISCONNECT".equals(command)) {
                    isConnected = false;
                    connectedMobileIp = null;
                    connectedMobileName = null;
                    writeStatusFile();
                    System.out.println("\nMobile disconnected. Waiting for new connection request...");
                    dos.writeUTF("DISCONNECTED");
                } else {
                    dos.writeUTF("ERROR:Unknown command");
                }
                dos.flush();
            } catch (IOException e) {
                System.err.println("Error handling command: " + e.getMessage());
            } finally {
                try {
                    clientSocket.close();
                } catch (IOException ignored) {
                }
            }
        }

        private void handleConnectRequest(String command, DataOutputStream dos) throws IOException {
            String[] parts = command.split("\\|");
            String mobileName = parts.length > 1 ? parts[1] : "Mobile Device";
            int mobileFilePort = 3336;
            if (parts.length > 2) {
                try {
                    mobileFilePort = Integer.parseInt(parts[2]);
                } catch (NumberFormatException ignored) {
                }
            }
            String mobileIp = clientSocket.getInetAddress().getHostAddress();

            PendingRequest req = new PendingRequest(mobileName, mobileIp, mobileFilePort);
            synchronized (requestLock) {
                pendingRequest = req;
                System.out.println("\n========================================");
                System.out.println("Incoming connection request!");
                System.out.println("  Device: " + mobileName);
                System.out.println("  IP:     " + mobileIp);
                System.out.print("Accept connection? (y/n): ");
                System.out.flush();

                if (guiMode) {
                    new Thread(() -> {
                        boolean guiAccept = askUserAcceptGui(mobileName, mobileIp);
                        req.accepted.set(guiAccept);
                        req.latch.countDown();
                    }, "GuiAcceptPrompt").start();
                }

                boolean answered = false;
                try {
                    answered = req.latch.await(60, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                } finally {
                    pendingRequest = null;
                }

                if (answered && req.accepted.get()) {
                    isConnected = true;
                    connectedMobileIp = mobileIp;
                    connectedMobileName = mobileName;
                    connectedMobileFilePort = mobileFilePort;
                    writeStatusFile();
                    notifyDesktop("Mobile Connected", "Connected to " + mobileName + " (" + mobileIp + ")");

                    System.out.println("Connection accepted! Connected to " + mobileName + " (" + mobileIp + ")");
                    System.out.println("Both sides are ready to send and receive files!");
                    System.out.println("Type 'send <file_path>' to send a file to " + mobileName + ", or wait to receive.\n");

                    dos.writeUTF("CONNECT_ACCEPTED|" + getHostName() + "|" + FILE_PORT);
                } else {
                    writeStatusFile();
                    System.out.println(answered ? "\nConnection rejected." : "\nConnection request timed out.");
                    System.out.println("PC is waiting for connection request...\n");
                    dos.writeUTF("CONNECT_REJECTED");
                }
            }
        }

        private void listFiles(DataOutputStream dos) throws IOException {
            File dir = new File(BASE_DIR);
            File[] files = dir.listFiles();
            if (files != null && files.length > 0) {
                StringBuilder fileList = new StringBuilder();
                for (File file : files) {
                    if (file.isFile()) {
                        fileList.append(file.getName()).append("|")
                                .append(formatFileSize(file.length())).append("\n");
                    }
                }
                dos.writeUTF("FILE_LIST:" + fileList.toString());
            } else {
                dos.writeUTF("FILE_LIST:No files received yet");
            }
        }

        private void sendServerInfo(DataOutputStream dos) throws IOException {
            String status = isConnected ? "CONNECTED" : "WAITING";
            String info = "NAME:" + getHostName() + "|IP:" + getLocalIP()
                    + "|PORT:" + FILE_PORT + "|STATUS:" + status;
            dos.writeUTF("SERVER_INFO:" + info);
        }
    }

    private static void writeStatusFile() {
        try (PrintWriter pw = new PrintWriter(new FileWriter(STATUS_FILE))) {
            String ssid = getCurrentWifiSsid();
            pw.println("STATE=" + (isConnected ? "CONNECTED" : "WAITING"));
            pw.println("SSID=" + (ssid != null ? ssid : ""));
            pw.println("IP=" + getLocalIP());
            pw.println("MOBILE=" + (connectedMobileName != null ? connectedMobileName : ""));
        } catch (IOException ignored) {
        }
    }

    private static void notifyDesktop(String title, String body) {
        if (!guiMode) return;
        try {
            new ProcessBuilder("notify-send", "-i", "network-transmit-receive", title, body)
                    .start();
        } catch (Exception ignored) {
        }
    }

    private static boolean askUserAcceptGui(String mobileName, String mobileIp) {
        try {
            Process p = new ProcessBuilder(
                    "zenity", "--question",
                    "--title=WiFi File Share - Connection Request",
                    "--text=Incoming connection request from:\n\nDevice: " + mobileName + "\nIP: " + mobileIp + "\n\nAccept connection?",
                    "--ok-label=Accept",
                    "--cancel-label=Reject",
                    "--timeout=60"
            ).start();
            return p.waitFor() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    private static String formatFileSize(long size) {
        if (size < 1024) return size + " B";
        if (size < 1024 * 1024) return String.format("%.1f KB", size / 1024.0);
        if (size < 1024 * 1024 * 1024) return String.format("%.1f MB", size / (1024.0 * 1024.0));
        return String.format("%.1f GB", size / (1024.0 * 1024.0 * 1024.0));
    }
}
