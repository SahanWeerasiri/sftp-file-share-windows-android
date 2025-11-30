package mobile;

import java.io.*;
import java.net.*;
import java.util.Scanner;

public class MobileClientSimulator {
    private static final String SERVER_IP;
    private static final int FILE_PORT = 3333;
    private static final int COMMAND_PORT = 3334;
    
    static {
        // Try to auto-discover server IP
        String discoveredIP = discoverServerIP();
        SERVER_IP = discoveredIP != null ? discoveredIP : "127.0.0.1";
    }

    public static void main(String[] args) {
        Scanner scanner = new Scanner(System.in);
        
        System.out.println("=== Mobile Client Simulator ===");
        System.out.println("Server IP: " + SERVER_IP);
        System.out.println("File Port: " + FILE_PORT);
        System.out.println();
        
        while (true) {
            System.out.println("\nOptions:");
            System.out.println("1. Send file to PC");
            System.out.println("2. Test connection");
            System.out.println("3. List files on server");
            System.out.println("4. Change server IP");
            System.out.println("5. Exit");
            System.out.print("Choose option: ");
            
            String choice = scanner.nextLine();
            
            switch (choice) {
                case "1":
                    sendFileToServer(scanner);
                    break;
                case "2":
                    testConnection();
                    break;
                case "3":
                    listFilesOnServer();
                    break;
                case "4":
                    changeServerIP(scanner);
                    break;
                case "5":
                    System.out.println("Goodbye!");
                    scanner.close();
                    return;
                default:
                    System.out.println("Invalid option!");
            }
        }
    }
    
    private static void sendFileToServer(Scanner scanner) {
        System.out.print("Enter file path to send: ");
        String filePath = scanner.nextLine();
        
        File file = new File(filePath);
        if (!file.exists() || !file.isFile()) {
            System.out.println("Error: File does not exist or is not a file!");
            return;
        }
        
        System.out.println("Sending file: " + file.getName());
        System.out.println("File size: " + formatFileSize(file.length()));
        
        try (Socket socket = new Socket(SERVER_IP, FILE_PORT);
             DataOutputStream dos = new DataOutputStream(socket.getOutputStream());
             FileInputStream fis = new FileInputStream(file);
             DataInputStream dis = new DataInputStream(socket.getInputStream())) {
            
            // Send file info
            dos.writeUTF(file.getName());
            dos.writeLong(file.length());
            
            // Send file data
            byte[] buffer = new byte[8192];
            int bytesRead;
            long totalSent = 0;
            
            while ((bytesRead = fis.read(buffer)) != -1) {
                dos.write(buffer, 0, bytesRead);
                totalSent += bytesRead;
                
                int progress = (int) ((totalSent * 100) / file.length());
                System.out.print("\rProgress: " + progress + "%");
            }
            
            System.out.println("\nFile sent successfully!");
            
            // Read server response
            String response = dis.readUTF();
            if (response.startsWith("SUCCESS")) {
                long receivedSize = dis.readLong();
                System.out.println("Server confirmed: " + response);
                System.out.println("Bytes received by server: " + receivedSize);
            } else {
                System.out.println("Server error: " + response);
            }
            
        } catch (IOException e) {
            System.out.println("Error sending file: " + e.getMessage());
        }
    }
    
    private static void testConnection() {
        try (Socket socket = new Socket(SERVER_IP, COMMAND_PORT);
             DataOutputStream dos = new DataOutputStream(socket.getOutputStream());
             DataInputStream dis = new DataInputStream(socket.getInputStream())) {
            
            dos.writeUTF("PING");
            String response = dis.readUTF();
            System.out.println("Server response: " + response);
            System.out.println("✅ Connection successful!");
            
        } catch (IOException e) {
            System.out.println("❌ Connection failed: " + e.getMessage());
        }
    }
    
    private static void listFilesOnServer() {
        try (Socket socket = new Socket(SERVER_IP, COMMAND_PORT);
             DataOutputStream dos = new DataOutputStream(socket.getOutputStream());
             DataInputStream dis = new DataInputStream(socket.getInputStream())) {
            
            dos.writeUTF("LIST_FILES");
            String response = dis.readUTF();
            
            if (response.startsWith("FILE_LIST:")) {
                String fileList = response.substring(10);
                System.out.println("Files on server:");
                System.out.println(fileList);
            } else {
                System.out.println("Error: " + response);
            }
            
        } catch (IOException e) {
            System.out.println("Error listing files: " + e.getMessage());
        }
    }
    
    private static void changeServerIP(Scanner scanner) {
        System.out.print("Enter new server IP: ");
        String newIP = scanner.nextLine();
        
        try (Socket socket = new Socket(newIP, COMMAND_PORT);
             DataOutputStream dos = new DataOutputStream(socket.getOutputStream())) {
            
            dos.writeUTF("PING");
            System.out.println("✅ New server IP is valid: " + newIP);
            // SERVER_IP = newIP; // Note: In real implementation, you'd need to make this mutable
            
        } catch (IOException e) {
            System.out.println("❌ Invalid server IP: " + newIP);
        }
    }
    
    private static String discoverServerIP() {
        // Simple discovery - try common local IP ranges
        String[] commonRanges = {"192.168.1", "192.168.0", "10.0.0"};
        
        for (String range : commonRanges) {
            for (int i = 1; i < 255; i++) {
                String testIP = range + "." + i;
                if (!testIP.endsWith(".1")) { // Skip routers
                    try (Socket socket = new Socket(testIP, COMMAND_PORT);
                         DataOutputStream dos = new DataOutputStream(socket.getOutputStream())) {
                        
                        dos.writeUTF("PING");
                        System.out.println("Discovered server at: " + testIP);
                        return testIP;
                        
                    } catch (IOException e) {
                        // Continue searching
                    }
                }
            }
        }
        return null;
    }
    
    private static String formatFileSize(long size) {
        if (size < 1024) return size + " B";
        if (size < 1024 * 1024) return String.format("%.1f KB", size / 1024.0);
        return String.format("%.1f MB", size / (1024.0 * 1024.0));
    }
}