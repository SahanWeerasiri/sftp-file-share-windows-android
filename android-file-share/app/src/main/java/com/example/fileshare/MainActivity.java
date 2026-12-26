package com.example.fileshare;

import android.Manifest;
import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class MainActivity extends AppCompatActivity {
    private static final String TAG = "PCFileShare";
    private static final int STORAGE_PERMISSION_CODE = 100;
    private static final int FILE_PICKER_CODE = 200;

    private static final int DEFAULT_FILE_PORT = 3333;
    private static final int COMMAND_PORT = 3334;
    private static final int DISCOVERY_PORT = 3335;
    private static final int MOBILE_FILE_PORT = 3336;

    private TextView tvConnectionStatus, tvSelectedDevice, tvSelectedFile, tvLog;
    private EditText etPcIp, etPort;
    private Button btnScanDevices, btnConnectRequest, btnDisconnect, btnSelectFile, btnSendFile, btnClearLogs;
    private ListView lvDevices;
    private ScrollView svLog;

    private final List<DiscoveredDevice> deviceList = new ArrayList<>();
    private final List<String> deviceLabels = new ArrayList<>();
    private ArrayAdapter<String> deviceAdapter;
    private DiscoveredDevice selectedDevice = null;

    private volatile boolean isConnectedToPc = false;
    private volatile String connectedPcIp = null;
    private volatile String connectedPcName = null;
    private volatile int connectedPcFilePort = DEFAULT_FILE_PORT;

    private Uri selectedFileUri;
    private String selectedFilePath;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newCachedThreadPool();

    private volatile boolean isAppActive = true;
    private ServerSocket mobileReceiveServerSocket;
    private DatagramSocket beaconListenSocket;

    static class DiscoveredDevice {
        final String name;
        final String ip;
        final int filePort;
        final String status;

        DiscoveredDevice(String name, String ip, int filePort, String status) {
            this.name = name;
            this.ip = ip;
            this.filePort = filePort;
            this.status = status;
        }

        String toDisplayString() {
            return name + " (" + ip + ") — " + status;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        initializeViews();
        setupDeviceList();
        setupClickListeners();

        startMobileFileReceiver();
        startBeaconListener();

        logMessage("App started (" + Build.MODEL + ")");
        logMessage("Turn on Hotspot and tap 'Scan Devices' to find your Ubuntu PC.");
        scanDevices();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        isAppActive = false;
        try {
            if (mobileReceiveServerSocket != null) mobileReceiveServerSocket.close();
        } catch (IOException ignored) {
        }
        if (beaconListenSocket != null) beaconListenSocket.close();
        executor.shutdownNow();
    }

    private void initializeViews() {
        tvConnectionStatus = findViewById(R.id.tvConnectionStatus);
        tvSelectedDevice = findViewById(R.id.tvSelectedDevice);
        tvSelectedFile = findViewById(R.id.tvSelectedFile);
        tvLog = findViewById(R.id.tvLog);
        svLog = findViewById(R.id.svLog);

        etPcIp = findViewById(R.id.etPcIp);
        etPort = findViewById(R.id.etPort);
        lvDevices = findViewById(R.id.lvDevices);

        btnScanDevices = findViewById(R.id.btnScanDevices);
        btnConnectRequest = findViewById(R.id.btnConnectRequest);
        btnDisconnect = findViewById(R.id.btnDisconnect);
        btnSelectFile = findViewById(R.id.btnSelectFile);
        btnSendFile = findViewById(R.id.btnSendFile);
        btnClearLogs = findViewById(R.id.btnClearLogs);

        updateConnectionUi(false, "Not connected — Scan for PCs");
    }

    private void setupDeviceList() {
        deviceAdapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_activated_1, deviceLabels);
        lvDevices.setAdapter(deviceAdapter);
        lvDevices.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < deviceList.size()) {
                selectedDevice = deviceList.get(position);
                lvDevices.setItemChecked(position, true);
                etPcIp.setText(selectedDevice.ip);
                etPort.setText(String.valueOf(selectedDevice.filePort));
                tvSelectedDevice.setText("Selected: " + selectedDevice.name + " (" + selectedDevice.ip + ")");
                logMessage("Selected device: " + selectedDevice.name + " [" + selectedDevice.ip + "]");
            }
        });
    }

    private void setupClickListeners() {
        btnScanDevices.setOnClickListener(v -> scanDevices());
        btnConnectRequest.setOnClickListener(v -> sendConnectionRequest());
        btnDisconnect.setOnClickListener(v -> disconnectFromPc());
        btnSelectFile.setOnClickListener(v -> requestStoragePermission());
        btnSendFile.setOnClickListener(v -> sendFile());
        btnClearLogs.setOnClickListener(v -> clearLogs());
    }

    private void updateConnectionUi(boolean connected, String statusText) {
        mainHandler.post(() -> {
            tvConnectionStatus.setText(statusText);
            if (connected) {
                tvConnectionStatus.setBackgroundColor(Color.parseColor("#E8F5E9"));
                tvConnectionStatus.setTextColor(Color.parseColor("#1B5E20"));
                btnDisconnect.setVisibility(View.VISIBLE);
                btnConnectRequest.setEnabled(false);
                btnSendFile.setEnabled(true);
            } else {
                tvConnectionStatus.setBackgroundColor(Color.parseColor("#FFF3E0"));
                tvConnectionStatus.setTextColor(Color.parseColor("#E65100"));
                btnDisconnect.setVisibility(View.GONE);
                btnConnectRequest.setEnabled(true);
                btnSendFile.setEnabled(true);
            }
        });
    }

    // ==================== DEVICE DISCOVERY ====================

    private void startBeaconListener() {
        executor.execute(() -> {
            try {
                beaconListenSocket = new DatagramSocket(DISCOVERY_PORT);
                beaconListenSocket.setBroadcast(true);
                byte[] buf = new byte[1024];
                while (isAppActive) {
                    DatagramPacket packet = new DatagramPacket(buf, buf.length);
                    beaconListenSocket.receive(packet);
                    String msg = new String(packet.getData(), 0, packet.getLength(), "UTF-8").trim();
                    DiscoveredDevice dev = parseDiscoveryPayload(msg);
                    if (dev != null) {
                        addOrUpdateDevice(dev);
                    }
                }
            } catch (Exception ignored) {
            }
        });
    }

    private void scanDevices() {
        logMessage("Scanning hotspot for connected PCs...");
        btnScanDevices.setEnabled(false);

        executor.execute(() -> {
            Map<String, DiscoveredDevice> found = new LinkedHashMap<>();
            WifiManager.MulticastLock multicastLock = null;

            try {
                WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                if (wm != null) {
                    multicastLock = wm.createMulticastLock("PCFileShareScan");
                    multicastLock.setReferenceCounted(true);
                    multicastLock.acquire();
                }
            } catch (Exception ignored) {
            }

            // 1. UDP broadcast probe
            try (DatagramSocket udpSocket = new DatagramSocket()) {
                udpSocket.setBroadcast(true);
                udpSocket.setSoTimeout(1200);
                byte[] probe = ("DISCOVER_PC|" + Build.MODEL).getBytes("UTF-8");

                try {
                    udpSocket.send(new DatagramPacket(probe, probe.length,
                            InetAddress.getByName("255.255.255.255"), DISCOVERY_PORT));
                } catch (Exception ignored) {
                }

                for (InetAddress bcast : getBroadcastAddresses()) {
                    try {
                        udpSocket.send(new DatagramPacket(probe, probe.length, bcast, DISCOVERY_PORT));
                    } catch (Exception ignored) {
                    }
                }

                long end = System.currentTimeMillis() + 1200;
                byte[] buf = new byte[1024];
                while (System.currentTimeMillis() < end) {
                    try {
                        DatagramPacket resp = new DatagramPacket(buf, buf.length);
                        udpSocket.receive(resp);
                        String msg = new String(resp.getData(), 0, resp.getLength(), "UTF-8").trim();
                        DiscoveredDevice dev = parseDiscoveryPayload(msg);
                        if (dev != null) {
                            found.put(dev.ip, dev);
                        }
                    } catch (IOException timeout) {
                        break;
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "UDP scan error", e);
            } finally {
                if (multicastLock != null && multicastLock.isHeld()) {
                    try {
                        multicastLock.release();
                    } catch (Exception ignored) {
                    }
                }
            }

            // 2. Fast TCP subnet scan on command port 3334 (reliable on Android Hotspot)
            if (found.isEmpty()) {
                List<String> localIps = getLocalIpv4Addresses();
                ExecutorService scanPool = Executors.newFixedThreadPool(32);
                for (String localIp : localIps) {
                    int lastDot = localIp.lastIndexOf('.');
                    if (lastDot <= 0) continue;
                    String prefix = localIp.substring(0, lastDot + 1);
                    for (int i = 1; i <= 254; i++) {
                        final String candidateIp = prefix + i;
                        if (candidateIp.equals(localIp)) continue;
                        scanPool.execute(() -> {
                            DiscoveredDevice dev = probeTcpDevice(candidateIp);
                            if (dev != null) {
                                synchronized (found) {
                                    found.put(dev.ip, dev);
                                }
                            }
                        });
                    }
                }
                scanPool.shutdown();
                try {
                    scanPool.awaitTermination(3, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                }
            }

            mainHandler.post(() -> {
                btnScanDevices.setEnabled(true);
                for (DiscoveredDevice d : found.values()) {
                    addOrUpdateDevice(d);
                }
                if (deviceList.isEmpty()) {
                    logMessage("No PCs found yet. Ensure run-server.sh is running on Ubuntu.");
                } else {
                    logMessage("Found " + deviceList.size() + " PC(s). Tap one to select.");
                }
            });
        });
    }

    private DiscoveredDevice probeTcpDevice(String ip) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(ip, COMMAND_PORT), 180);
            socket.setSoTimeout(500);
            try (DataOutputStream dos = new DataOutputStream(socket.getOutputStream());
                 DataInputStream dis = new DataInputStream(socket.getInputStream())) {
                dos.writeUTF("SERVER_INFO");
                dos.flush();
                String resp = dis.readUTF();
                if (resp.startsWith("SERVER_INFO:")) {
                    return parseServerInfo(resp.substring("SERVER_INFO:".length()), ip);
                }
            }
        } catch (IOException ignored) {
        }
        return null;
    }

    private DiscoveredDevice parseDiscoveryPayload(String msg) {
        if (!msg.startsWith("PC_HERE|")) return null;
        String[] parts = msg.split("\\|");
        if (parts.length < 4) return null;
        String name = parts[1];
        String ip = parts[2];
        int filePort = DEFAULT_FILE_PORT;
        try {
            filePort = Integer.parseInt(parts[3]);
        } catch (NumberFormatException ignored) {
        }
        String status = parts.length >= 6 ? parts[5] : "WAITING";
        return new DiscoveredDevice(name, ip, filePort, status);
    }

    private DiscoveredDevice parseServerInfo(String info, String fallbackIp) {
        String name = "Ubuntu-PC";
        String ip = fallbackIp;
        int port = DEFAULT_FILE_PORT;
        String status = "WAITING";
        for (String kv : info.split("\\|")) {
            String[] pair = kv.split(":", 2);
            if (pair.length == 2) {
                switch (pair[0]) {
                    case "NAME": name = pair[1]; break;
                    case "IP": ip = pair[1]; break;
                    case "PORT":
                        try { port = Integer.parseInt(pair[1]); } catch (NumberFormatException ignored) {}
                        break;
                    case "STATUS": status = pair[1]; break;
                }
            }
        }
        return new DiscoveredDevice(name, ip, port, status);
    }

    private void addOrUpdateDevice(DiscoveredDevice dev) {
        mainHandler.post(() -> {
            int existingIdx = -1;
            for (int i = 0; i < deviceList.size(); i++) {
                if (deviceList.get(i).ip.equals(dev.ip)) {
                    existingIdx = i;
                    break;
                }
            }
            if (existingIdx >= 0) {
                deviceList.set(existingIdx, dev);
                deviceLabels.set(existingIdx, dev.toDisplayString());
            } else {
                deviceList.add(dev);
                deviceLabels.add(dev.toDisplayString());
            }
            deviceAdapter.notifyDataSetChanged();
        });
    }

    private List<InetAddress> getBroadcastAddresses() {
        List<InetAddress> list = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                if (ni.isLoopback() || !ni.isUp()) continue;
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    if (ia.getBroadcast() != null) {
                        list.add(ia.getBroadcast());
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    private List<String> getLocalIpv4Addresses() {
        List<String> ips = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                if (ni.isLoopback() || !ni.isUp()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        ips.add(addr.getHostAddress());
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return ips;
    }

    // ==================== CONNECTION REQUEST & HANDSHAKE ====================

    private void sendConnectionRequest() {
        String ip = etPcIp.getText().toString().trim();
        if (ip.isEmpty() && selectedDevice != null) {
            ip = selectedDevice.ip;
        }
        if (ip.isEmpty()) {
            showToast("Please select a PC from the list or enter its IP");
            return;
        }

        final String targetIp = ip;
        btnConnectRequest.setEnabled(false);
        updateConnectionUi(false, "Sending connection request to " + targetIp + "...");
        logMessage("Sending connection request to " + targetIp + "...");
        logMessage("Waiting for PC user to accept...");

        executor.execute(() -> {
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(targetIp, COMMAND_PORT), 5000);
                socket.setSoTimeout(65000); // Wait up to 65s for PC user to type 'y'

                try (DataOutputStream dos = new DataOutputStream(socket.getOutputStream());
                     DataInputStream dis = new DataInputStream(socket.getInputStream())) {

                    dos.writeUTF("CONNECT_REQUEST|" + Build.MODEL + "|" + MOBILE_FILE_PORT);
                    dos.flush();

                    String response = dis.readUTF();
                    if (response.startsWith("CONNECT_ACCEPTED|")) {
                        String[] parts = response.split("\\|");
                        String pcName = parts.length > 1 ? parts[1] : "Ubuntu PC";
                        int filePort = DEFAULT_FILE_PORT;
                        if (parts.length > 2) {
                            try { filePort = Integer.parseInt(parts[2]); } catch (NumberFormatException ignored) {}
                        }

                        isConnectedToPc = true;
                        connectedPcIp = targetIp;
                        connectedPcName = pcName;
                        connectedPcFilePort = filePort;

                        updateConnectionUi(true, "Connected to " + pcName + " (" + targetIp + ") — Ready to send & receive");
                        logMessage("Connection accepted by " + pcName + "! Both sides ready to send and receive.");
                        showToast("Connected to " + pcName + "!");
                    } else {
                        isConnectedToPc = false;
                        updateConnectionUi(false, "Connection rejected by PC");
                        logMessage("PC rejected or timed out the connection request.");
                        showToast("Connection rejected");
                    }
                }
            } catch (IOException e) {
                isConnectedToPc = false;
                updateConnectionUi(false, "Connection failed — Check PC server");
                logMessage("Connection request failed: " + e.getMessage());
                showToast("Connection failed");
            }
        });
    }

    private void disconnectFromPc() {
        final String targetIp = connectedPcIp;
        isConnectedToPc = false;
        connectedPcIp = null;
        connectedPcName = null;
        updateConnectionUi(false, "Disconnected — Select a PC to connect");
        logMessage("Disconnected from PC.");

        if (targetIp != null) {
            executor.execute(() -> {
                try (Socket socket = new Socket()) {
                    socket.connect(new InetSocketAddress(targetIp, COMMAND_PORT), 2000);
                    try (DataOutputStream dos = new DataOutputStream(socket.getOutputStream())) {
                        dos.writeUTF("DISCONNECT");
                        dos.flush();
                    }
                } catch (IOException ignored) {
                }
            });
        }
    }

    // ==================== MOBILE FILE RECEIVER (PC -> MOBILE) ====================

    private void startMobileFileReceiver() {
        executor.execute(() -> {
            try {
                mobileReceiveServerSocket = new ServerSocket(MOBILE_FILE_PORT);
                logMessage("Mobile receiver listening on port " + MOBILE_FILE_PORT);

                while (isAppActive) {
                    Socket client = mobileReceiveServerSocket.accept();
                    executor.execute(() -> handleIncomingFileFromPc(client));
                }
            } catch (IOException e) {
                if (isAppActive) {
                    logMessage("Receiver error: " + e.getMessage());
                }
            }
        });
    }

    private void handleIncomingFileFromPc(Socket client) {
        try (DataInputStream dis = new DataInputStream(client.getInputStream());
             DataOutputStream dos = new DataOutputStream(client.getOutputStream())) {

            String rawName = dis.readUTF();
            String fileName = new File(rawName).getName();
            long fileSize = dis.readLong();

            logMessage("Receiving from PC: " + fileName + " (" + formatFileSize(fileSize) + ")");

            long totalReceived = saveIncomingStream(fileName, fileSize, dis);
            dos.writeUTF("SUCCESS:" + fileName);
            dos.writeLong(totalReceived);
            dos.flush();

            logMessage("Received from PC: " + fileName + " -> Downloads/PCFileShare/");
            showToast("Received: " + fileName);
        } catch (IOException e) {
            logMessage("Failed receiving file from PC: " + e.getMessage());
        } finally {
            try {
                client.close();
            } catch (IOException ignored) {
            }
        }
    }

    private long saveIncomingStream(String fileName, long fileSize, DataInputStream dis) throws IOException {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
            values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/PCFileShare");
            values.put(MediaStore.Downloads.IS_PENDING, 1);

            ContentResolver resolver = getContentResolver();
            Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri == null) {
                throw new IOException("Could not create file in Downloads/PCFileShare");
            }

            long totalRead = 0;
            try (OutputStream os = resolver.openOutputStream(uri)) {
                if (os == null) throw new IOException("Could not open output stream");
                totalRead = copyBytes(dis, os, fileSize);
            }
            values.clear();
            values.put(MediaStore.Downloads.IS_PENDING, 0);
            resolver.update(uri, values, null, null);
            return totalRead;
        } else {
            File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "PCFileShare");
            if (!dir.exists()) dir.mkdirs();
            File outFile = getUniqueLocalFile(dir, fileName);
            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                return copyBytes(dis, fos, fileSize);
            }
        }
    }

    private long copyBytes(DataInputStream dis, OutputStream os, long fileSize) throws IOException {
        byte[] buffer = new byte[8192];
        long totalRead = 0;
        int bytesRead;
        while (totalRead < fileSize &&
                (bytesRead = dis.read(buffer, 0, (int) Math.min(buffer.length, fileSize - totalRead))) != -1) {
            os.write(buffer, 0, bytesRead);
            totalRead += bytesRead;
        }
        os.flush();
        return totalRead;
    }

    private File getUniqueLocalFile(File dir, String fileName) {
        File f = new File(dir, fileName);
        if (!f.exists()) return f;
        String base = fileName;
        String ext = "";
        int dot = fileName.lastIndexOf('.');
        if (dot > 0) {
            base = fileName.substring(0, dot);
            ext = fileName.substring(dot);
        }
        int c = 1;
        while (f.exists()) {
            f = new File(dir, base + "_" + c + ext);
            c++;
        }
        return f;
    }

    // ==================== FILE PICKER & SEND (MOBILE -> PC) ====================

    private void requestStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            openFilePicker();
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            openFilePicker();
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE)
                    == PackageManager.PERMISSION_GRANTED) {
                openFilePicker();
            } else {
                ActivityCompat.requestPermissions(this,
                        new String[]{Manifest.permission.READ_EXTERNAL_STORAGE},
                        STORAGE_PERMISSION_CODE);
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == STORAGE_PERMISSION_CODE) {
            openFilePicker();
        }
    }

    private void openFilePicker() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("*/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(Intent.createChooser(intent, "Select File"), FILE_PICKER_CODE);
        } catch (Exception e) {
            showToast("No file picker available");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == FILE_PICKER_CODE && resultCode == Activity.RESULT_OK && data != null) {
            selectedFileUri = data.getData();
            try {
                selectedFilePath = FilePickerUtil.getPath(this, selectedFileUri);
            } catch (Exception e) {
                selectedFilePath = null;
            }
            String displayName = getDisplayName(selectedFileUri);
            long size = getFileSize(selectedFileUri);
            String fileInfo = displayName + (size > 0 ? " (" + formatFileSize(size) + ")" : "");
            tvSelectedFile.setText(fileInfo);
            logMessage("Selected: " + fileInfo);
        }
    }

    private String getDisplayName(Uri uri) {
        String displayName = "file";
        if (uri == null) return displayName;
        try (Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    displayName = cursor.getString(idx);
                }
            }
        } catch (Exception ignored) {
        }
        return displayName;
    }

    private long getFileSize(Uri uri) {
        if (selectedFilePath != null) {
            File f = new File(selectedFilePath);
            if (f.exists()) return f.length();
        }
        if (uri == null) return -1;
        try (Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (idx >= 0 && !cursor.isNull(idx)) {
                    return cursor.getLong(idx);
                }
            }
        } catch (Exception ignored) {
        }
        return -1;
    }

    private void sendFile() {
        if (selectedFilePath == null && selectedFileUri == null) {
            showToast("Please select a file first");
            return;
        }

        String ip = isConnectedToPc && connectedPcIp != null
                ? connectedPcIp
                : etPcIp.getText().toString().trim();
        String portStr = etPort.getText().toString().trim();
        int port = DEFAULT_FILE_PORT;
        try {
            if (!portStr.isEmpty()) port = Integer.parseInt(portStr);
        } catch (NumberFormatException ignored) {
        }
        if (isConnectedToPc) {
            port = connectedPcFilePort;
        }

        if (ip.isEmpty()) {
            showToast("Please connect to a PC first");
            return;
        }

        final String targetIp = ip;
        final int targetPort = port;
        final Uri uriToSend = selectedFileUri;
        final String pathToSend = selectedFilePath;

        btnSendFile.setEnabled(false);
        executor.execute(() -> {
            String fileName = getDisplayName(uriToSend);
            long fileSize = getFileSize(uriToSend);

            try {
                InputStream is;
                if (pathToSend != null && new File(pathToSend).exists()) {
                    File f = new File(pathToSend);
                    fileName = f.getName();
                    fileSize = f.length();
                    is = new FileInputStream(f);
                } else if (uriToSend != null) {
                    is = getContentResolver().openInputStream(uriToSend);
                } else {
                    throw new IOException("No file input stream available");
                }

                if (is == null || fileSize < 0) {
                    throw new IOException("Cannot read selected file");
                }

                logMessage("Sending to PC: " + fileName + " (" + formatFileSize(fileSize) + ")");

                try (InputStream fileIn = is;
                     Socket socket = new Socket()) {
                    socket.connect(new InetSocketAddress(targetIp, targetPort), 5000);
                    try (DataOutputStream dos = new DataOutputStream(socket.getOutputStream());
                         DataInputStream dis = new DataInputStream(socket.getInputStream())) {

                        dos.writeUTF(fileName);
                        dos.writeLong(fileSize);

                        byte[] buffer = new byte[8192];
                        int bytesRead;
                        long totalSent = 0;
                        int lastPct = -1;

                        while ((bytesRead = fileIn.read(buffer)) != -1) {
                            dos.write(buffer, 0, bytesRead);
                            totalSent += bytesRead;
                            int pct = fileSize > 0 ? (int) ((totalSent * 100) / fileSize) : 100;
                            if (pct != lastPct && pct % 25 == 0) {
                                lastPct = pct;
                                logMessage("Send progress: " + pct + "%");
                            }
                        }
                        dos.flush();

                        String serverResp = dis.readUTF();
                        logMessage("PC response: " + serverResp);
                        showToast("File sent successfully!");

                        mainHandler.post(() -> {
                            selectedFilePath = null;
                            selectedFileUri = null;
                            tvSelectedFile.setText("No file selected");
                            btnSendFile.setEnabled(true);
                        });
                    }
                }
            } catch (Exception e) {
                logMessage("Send failed: " + e.getMessage());
                showToast("File send failed");
                mainHandler.post(() -> btnSendFile.setEnabled(true));
            }
        });
    }

    // ==================== UTILITIES ====================

    private void clearLogs() {
        tvLog.setText("");
        logMessage("Logs cleared");
    }

    private void logMessage(String message) {
        String timestamp = new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date());
        String logEntry = "[" + timestamp + "] " + message + "\n";
        mainHandler.post(() -> {
            tvLog.append(logEntry);
            svLog.post(() -> svLog.fullScroll(View.FOCUS_DOWN));
        });
        Log.d(TAG, message);
    }

    private void showToast(String message) {
        mainHandler.post(() -> Toast.makeText(MainActivity.this, message, Toast.LENGTH_SHORT).show());
    }

    private String formatFileSize(long size) {
        if (size < 1024) return size + " B";
        if (size < 1024 * 1024) return String.format(Locale.US, "%.1f KB", size / 1024.0);
        return String.format(Locale.US, "%.1f MB", size / (1024.0 * 1024.0));
    }
}
