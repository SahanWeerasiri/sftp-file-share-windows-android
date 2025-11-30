package com.example.fileshare;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {
    private static final String TAG = "PCFileShare";
    private static final int STORAGE_PERMISSION_CODE = 100;
    private static final int FILE_PICKER_CODE = 200;

    private EditText etPcIp, etPort;
    private Button btnTestConnection, btnSelectFile, btnSendFile, btnClearLogs;
    private TextView tvSelectedFile, tvLog;
    
    private Uri selectedFileUri;
    private String selectedFilePath;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        
        initializeViews();
        setupClickListeners();
        
        logMessage("App started");
        logMessage("Make sure your PC server is running!");
    }

    private void initializeViews() {
        etPcIp = findViewById(R.id.etPcIp);
        etPort = findViewById(R.id.etPort);
        btnTestConnection = findViewById(R.id.btnTestConnection);
        btnSelectFile = findViewById(R.id.btnSelectFile);
        btnSendFile = findViewById(R.id.btnSendFile);
        btnClearLogs = findViewById(R.id.btnClearLogs);
        tvSelectedFile = findViewById(R.id.tvSelectedFile);
        tvLog = findViewById(R.id.tvLog);
    }

    private void setupClickListeners() {
        btnTestConnection.setOnClickListener(v -> testConnection());
        btnSelectFile.setOnClickListener(v -> requestStoragePermission());
        btnSendFile.setOnClickListener(v -> sendFile());
        btnClearLogs.setOnClickListener(v -> clearLogs());
    }

    private void testConnection() {
        String ip = etPcIp.getText().toString().trim();
        String portStr = etPort.getText().toString().trim();
        
        if (ip.isEmpty() || portStr.isEmpty()) {
            showToast("Please enter IP and port");
            return;
        }

        new ConnectionTestTask().execute(ip, portStr);
    }

    private void requestStoragePermission() {
        // Android 11+ (API 30+) - Request MANAGE_EXTERNAL_STORAGE for full file access
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (Environment.isExternalStorageManager()) {
                openFilePicker();
            } else {
                try {
                    Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                    intent.setData(Uri.parse("package:" + getPackageName()));
                    startActivityForResult(intent, STORAGE_PERMISSION_CODE);
                    showToast("Please grant 'All files access' permission");
                    logMessage("Requesting All Files Access permission");
                } catch (Exception e) {
                    Intent intent = new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION);
                    startActivityForResult(intent, STORAGE_PERMISSION_CODE);
                }
            }
        }
        // Android 13+ (API 33+) uses granular media permissions
        else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_IMAGES) 
                    == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) 
                    == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO) 
                    == PackageManager.PERMISSION_GRANTED) {
                openFilePicker();
            } else {
                ActivityCompat.requestPermissions(this,
                        new String[]{
                            Manifest.permission.READ_MEDIA_IMAGES,
                            Manifest.permission.READ_MEDIA_VIDEO,
                            Manifest.permission.READ_MEDIA_AUDIO
                        },
                        STORAGE_PERMISSION_CODE);
            }
        } 
        // Android 12 and below
        else {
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
            // Check if at least one permission was granted
            boolean anyGranted = false;
            for (int result : grantResults) {
                if (result == PackageManager.PERMISSION_GRANTED) {
                    anyGranted = true;
                    break;
                }
            }
            
            if (anyGranted) {
                openFilePicker();
            } else {
                showToast("Storage permission denied. Please grant permission in settings.");
                logMessage("Permission denied - app needs storage access");
            }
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
        
        // Handle All Files Access permission result (Android 11+)
        if (requestCode == STORAGE_PERMISSION_CODE && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (Environment.isExternalStorageManager()) {
                logMessage("All Files Access granted");
                openFilePicker();
            } else {
                showToast("All Files Access permission denied");
                logMessage("All Files Access denied - limited file access");
            }
            return;
        }
        
        // Handle file picker result
        if (requestCode == FILE_PICKER_CODE && resultCode == Activity.RESULT_OK) {
            if (data != null) {
                selectedFileUri = data.getData();
                try {
                    selectedFilePath = FilePickerUtil.getPath(this, selectedFileUri);
                    
                    if (selectedFilePath != null) {
                        File file = new File(selectedFilePath);
                        String fileInfo = file.getName() + " (" + formatFileSize(file.length()) + ")";
                        tvSelectedFile.setText(fileInfo);
                        logMessage("Selected: " + fileInfo);
                    } else {
                        // Fallback: try to get display name
                        String displayName = getDisplayName(data.getData());
                        tvSelectedFile.setText(displayName);
                        logMessage("Selected: " + displayName);
                    }
                } catch (Exception e) {
                    showToast("Error getting file path: " + e.getMessage());
                }
            }
        }
    }
    
    private String getDisplayName(Uri uri) {
        String displayName = "Unknown file";
        try {
            android.database.Cursor cursor = getContentResolver().query(uri, null, null, null, null);
            if (cursor != null) {
                try {
                    if (cursor.moveToFirst()) {
                        int nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                        if (nameIndex >= 0) {
                            displayName = cursor.getString(nameIndex);
                        }
                    }
                } finally {
                    cursor.close();
                }
            }
        } catch (Exception e) {
            // Ignore
        }
        return displayName;
    }

    private void sendFile() {
        if (selectedFilePath == null && selectedFileUri == null) {
            showToast("Please select a file first");
            return;
        }

        String ip = etPcIp.getText().toString().trim();
        String portStr = etPort.getText().toString().trim();
        
        if (ip.isEmpty() || portStr.isEmpty()) {
            showToast("Please enter IP and port");
            return;
        }

        new FileSendTask().execute(ip, portStr, selectedFilePath != null ? selectedFilePath : selectedFileUri.toString());
    }

    private void clearLogs() {
        tvLog.setText("Logs cleared\n");
        logMessage("Logs cleared");
    }

    private void logMessage(String message) {
        String timestamp = new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date());
        String logEntry = "[" + timestamp + "] " + message + "\n";
        
        mainHandler.post(() -> {
            tvLog.append(logEntry);
            // Auto-scroll to bottom
            final int scrollAmount = tvLog.getLayout().getLineTop(tvLog.getLineCount()) - tvLog.getHeight();
            if (scrollAmount > 0) {
                tvLog.scrollTo(0, scrollAmount);
            }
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

    // AsyncTask for testing connection
    private class ConnectionTestTask extends AsyncTask<String, Void, Boolean> {
        @Override
        protected Boolean doInBackground(String... params) {
            String ip = params[0];
            int port = Integer.parseInt(params[1]);
            
            try (Socket socket = new Socket(ip, port)) {
                return socket.isConnected();
            } catch (IOException e) {
                logMessage("Connection test failed: " + e.getMessage());
                return false;
            }
        }

        @Override
        protected void onPostExecute(Boolean isConnected) {
            if (isConnected) {
                showToast("Connection successful!");
                logMessage("✓ Connected to PC at " + etPcIp.getText().toString());
            } else {
                showToast("Connection failed");
                logMessage("✗ Connection failed");
            }
        }
    }

    // AsyncTask for sending files
    private class FileSendTask extends AsyncTask<String, Integer, String> {
        private long fileSize;

        @Override
        protected String doInBackground(String... params) {
            String ip = params[0];
            int port = Integer.parseInt(params[1]);
            String filePath = params[2];
            
            File file = new File(filePath);
            if (!file.exists()) {
                return "ERROR: File not found";
            }
            
            fileSize = file.length();
            
            logMessage("Starting file transfer: " + file.getName());
            
            try (Socket socket = new Socket(ip, port);
                 DataOutputStream dos = new DataOutputStream(socket.getOutputStream());
                 FileInputStream fis = new FileInputStream(file)) {
                
                // Send file metadata
                dos.writeUTF(file.getName());
                dos.writeLong(fileSize);
                
                // Send file data
                byte[] buffer = new byte[8192];
                int bytesRead;
                long totalSent = 0;
                
                while ((bytesRead = fis.read(buffer)) != -1) {
                    dos.write(buffer, 0, bytesRead);
                    totalSent += bytesRead;
                    
                    // Calculate and log progress
                    int progress = (int) ((totalSent * 100) / fileSize);
                    if (progress % 10 == 0) { // Log every 10%
                        logMessage("Transfer progress: " + progress + "%");
                    }
                    
                    publishProgress(progress);
                }
                
                logMessage("File data sent, waiting for server response...");
                
                return "SUCCESS: File transferred successfully";
                
            } catch (IOException e) {
                return "ERROR: " + e.getMessage();
            }
        }

        @Override
        protected void onProgressUpdate(Integer... progress) {
            logMessage("Transfer progress: " + progress[0] + "%");
        }

        @Override
        protected void onPostExecute(String result) {
            if (result.startsWith("SUCCESS")) {
                showToast("File sent successfully!");
                logMessage("✓ File transfer completed");
                logMessage("Server response: " + result);
                
                // Reset selected file
                selectedFilePath = null;
                selectedFileUri = null;
                tvSelectedFile.setText("No file selected");
                
            } else {
                showToast("File send failed");
                logMessage("✗ Transfer failed: " + result);
            }
        }
    }
}