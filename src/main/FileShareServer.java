package main;

import java.io.*;
import java.net.*;
import java.util.Scanner;

public class FileShareServer {
    private static final int FILE_PORT = 3333;
    private static final int COMMAND_PORT = 3334;
    private static final String BASE_DIR = "received-files";
    private static boolean isRunning = true;

    public static void main(String[] args) {
        try {
            // Create received files directory
            new File(BASE_DIR).mkdirs();
            
            // Get local IP address
            String localIP = getLocalIP();
            
            System.out.println("=== WiFi File Share Server ===");
            System.out.println("Server started successfully!");
            System.out.println("Your PC IP Address: " + localIP);
            System.out.println("File Transfer Port: " + FILE_PORT);
            System.out.println("Command Port: " + COMMAND_PORT);
            System.out.println("Files will be saved to: " + new File(BASE_DIR).getAbsolutePath());
            System.out.println("\n=== Mobile Connection Instructions ===");
            System.out.println("1. Connect to the same WiFi network");
            System.out.println("2. Use IP: " + localIP + " and Port: " + FILE_PORT);
            System.out.println("3. Or use the mobile simulator included");
            System.out.println("\nServer is running... Press 'q' to quit");
            
            // Start file server in separate thread
            Thread fileServerThread = new Thread(FileShareServer::startFileServer);
            fileServerThread.start();
            
            // Start command server in separate thread
            Thread commandServerThread = new Thread(FileShareServer::startCommandServer);
            commandServerThread.start();
            
            // Handle user input
            handleUserInput();
            
        } catch (Exception e) {
            System.err.println("Error starting server: " + e.getMessage());
            e.printStackTrace();
        }
    }
    
    private static void startFileServer() {
        try (ServerSocket serverSocket = new ServerSocket(FILE_PORT)) {
            System.out.println("File server listening on port " + FILE_PORT);
            
            while (isRunning) {
                try {
                    Socket clientSocket = serverSocket.accept();
                    System.out.println("\n📱 Mobile connected: " + clientSocket.getInetAddress().getHostAddress());
                    
                    // Handle each client in a separate thread
                    new Thread(new FileReceiverHandler(clientSocket)).start();
                } catch (IOException e) {
                    if (isRunning) {
                        System.err.println("Error accepting client connection: " + e.getMessage());
                    }
                }
            }
        } catch (IOException e) {
            System.err.println("Could not start file server: " + e.getMessage());
        }
    }
    
    private static void startCommandServer() {
        try (ServerSocket serverSocket = new ServerSocket(COMMAND_PORT)) {
            System.out.println("Command server listening on port " + COMMAND_PORT);
            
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
            String input = scanner.nextLine();
            if ("q".equalsIgnoreCase(input) || "quit".equalsIgnoreCase(input)) {
                isRunning = false;
                System.out.println("Shutting down server...");
                try {
                    // Trigger server socket to wake up and close
                    new Socket("localhost", FILE_PORT).close();
                    new Socket("localhost", COMMAND_PORT).close();
                } catch (IOException e) {
                    // Expected - servers are shutting down
                }
                break;
            }
        }
        scanner.close();
    }
    
    private static String getLocalIP() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("google.com", 80), 1000);
            return socket.getLocalAddress().getHostAddress();
        } catch (Exception e) {
            try {
                return InetAddress.getLocalHost().getHostAddress();
            } catch (Exception ex) {
                return "127.0.0.1";
            }
        }
    }
    
    static class FileReceiverHandler implements Runnable {
        private Socket clientSocket;
        
        public FileReceiverHandler(Socket socket) {
            this.clientSocket = socket;
        }
        
        @Override
        public void run() {
            try (DataInputStream dis = new DataInputStream(clientSocket.getInputStream());
                 DataOutputStream dos = new DataOutputStream(clientSocket.getOutputStream())) {
                
                // Read file information
                String fileName = dis.readUTF();
                long fileSize = dis.readLong();
                
                System.out.println("📄 Receiving file: " + fileName);
                System.out.println("📊 File size: " + formatFileSize(fileSize));
                
                // Create unique filename if file already exists
                File outputFile = getUniqueFile(fileName);
                
                // Receive file data
                try (FileOutputStream fos = new FileOutputStream(outputFile)) {
                    byte[] buffer = new byte[8192];
                    int bytesRead;
                    long totalBytesRead = 0;
                    
                    while (totalBytesRead < fileSize && 
                           (bytesRead = dis.read(buffer, 0, 
                           (int) Math.min(buffer.length, fileSize - totalBytesRead))) != -1) {
                        fos.write(buffer, 0, bytesRead);
                        totalBytesRead += bytesRead;
                        
                        // Show progress
                        int progress = (int) ((totalBytesRead * 100) / fileSize);
                        if (progress % 10 == 0) { // Update every 10% to avoid spam
                            System.out.print("\r📈 Progress: " + progress + "%");
                        }
                    }
                    
                    System.out.println("\r✅ File received successfully: " + outputFile.getName());
                    System.out.println("💾 Saved to: " + outputFile.getAbsolutePath());
                    
                    // Send success response
                    dos.writeUTF("SUCCESS:" + outputFile.getName());
                    dos.writeLong(totalBytesRead);
                    
                } catch (IOException e) {
                    System.err.println("Error saving file: " + e.getMessage());
                    dos.writeUTF("ERROR:Failed to save file");
                }
                
            } catch (IOException e) {
                System.err.println("Error handling file transfer: " + e.getMessage());
            } finally {
                try {
                    clientSocket.close();
                } catch (IOException e) {
                    // Ignore close errors
                }
            }
        }
        
        private File getUniqueFile(String fileName) {
            File file = new File(BASE_DIR, fileName);
            if (!file.exists()) {
                return file;
            }
            
            // If file exists, append number
            String nameWithoutExt = fileName;
            String extension = "";
            int dotIndex = fileName.lastIndexOf('.');
            if (dotIndex > 0) {
                nameWithoutExt = fileName.substring(0, dotIndex);
                extension = fileName.substring(dotIndex);
            }
            
            int counter = 1;
            while (file.exists()) {
                String newName = nameWithoutExt + "_" + counter + extension;
                file = new File(BASE_DIR, newName);
                counter++;
            }
            
            return file;
        }
    }
    
    static class CommandHandler implements Runnable {
        private Socket clientSocket;
        
        public CommandHandler(Socket socket) {
            this.clientSocket = socket;
        }
        
        @Override
        public void run() {
            try (DataInputStream dis = new DataInputStream(clientSocket.getInputStream());
                 DataOutputStream dos = new DataOutputStream(clientSocket.getOutputStream())) {
                
                String command = dis.readUTF();
                switch (command) {
                    case "PING":
                        dos.writeUTF("PONG");
                        break;
                    case "LIST_FILES":
                        listFiles(dos);
                        break;
                    case "SERVER_INFO":
                        sendServerInfo(dos);
                        break;
                    default:
                        dos.writeUTF("ERROR:Unknown command");
                }
                
            } catch (IOException e) {
                System.err.println("Error handling command: " + e.getMessage());
            } finally {
                try {
                    clientSocket.close();
                } catch (IOException e) {
                    // Ignore close errors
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
            String info = "IP:" + getLocalIP() + "|PORT:" + FILE_PORT + "|STATUS:RUNNING";
            dos.writeUTF("SERVER_INFO:" + info);
        }
    }
    
    private static String formatFileSize(long size) {
        if (size < 1024) return size + " B";
        if (size < 1024 * 1024) return String.format("%.1f KB", size / 1024.0);
        if (size < 1024 * 1024 * 1024) return String.format("%.1f MB", size / (1024.0 * 1024.0));
        return String.format("%.1f GB", size / (1024.0 * 1024.0 * 1024.0));
    }
}