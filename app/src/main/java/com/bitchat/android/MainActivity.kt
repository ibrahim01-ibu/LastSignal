package com.bitchat.android

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.bitchat.android.service.MeshForegroundService

/**
 * LastSignal - Minimal Bluetooth Mesh Activity
 * 
 * This activity serves as a simple launcher that:
 * 1. Checks for required Bluetooth and Location permissions
 * 2. Starts the MeshForegroundService once permissions are granted
 * 3. Displays a minimal status TextView
 */
class MainActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "MainActivity"
        private const val PERMISSION_REQUEST_CODE = 1001
        
        // Required permissions for BLE mesh networking
        private val REQUIRED_PERMISSIONS = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.ACCESS_FINE_LOCATION
            )
        } else {
            arrayOf(
                Manifest.permission.BLUETOOTH,
                Manifest.permission.BLUETOOTH_ADMIN,
                Manifest.permission.ACCESS_FINE_LOCATION
            )
        }
    }
    
    private lateinit var statusTextView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Create simple UI programmatically
        val container = FrameLayout(this).apply {
            setBackgroundColor(0xFF121212.toInt()) // Dark background
        }
        
        statusTextView = TextView(this).apply {
            text = "LastSignal Active: Scanning for Silence..."
            textSize = 18f
            setTextColor(0xFFE0E0E0.toInt()) // Light gray text
            gravity = Gravity.CENTER
            setPadding(32, 32, 32, 32)
        }
        
        val params = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.CENTER
        }
        
        container.addView(statusTextView, params)
        setContentView(container)
        
        // Check permissions and start service
        checkPermissionsAndStart()
    }
    
    private fun checkPermissionsAndStart() {
        val missingPermissions = REQUIRED_PERMISSIONS.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        
        if (missingPermissions.isEmpty()) {
            // Log.d(TAG, "All permissions granted, starting mesh service")
            startMeshService()
        } else {
            // Log.d(TAG, "Requesting permissions: $missingPermissions")
            updateStatus("Requesting permissions...")
            ActivityCompat.requestPermissions(
                this,
                missingPermissions.toTypedArray(),
                PERMISSION_REQUEST_CODE
            )
        }
    }
    
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        
        if (requestCode == PERMISSION_REQUEST_CODE) {
            val allGranted = grantResults.all { it == PackageManager.PERMISSION_GRANTED }
            
            if (allGranted) {
                // Log.d(TAG, "All permissions granted")
                startMeshService()
            } else {
                Log.w(TAG, "Some permissions denied")
                updateStatus("Permissions required for Bluetooth mesh networking.\nPlease grant all permissions.")
            }
        }
    }
    
    private fun startMeshService() {
        try {
            // Log.d(TAG, "Starting MeshForegroundService")
            MeshForegroundService.start(applicationContext)
            updateStatus("LastSignal Active: Scanning for Silence...")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start mesh service", e)
            updateStatus("Error: ${e.message}")
        }
    }
    
    private fun updateStatus(message: String) {
        runOnUiThread {
            statusTextView.text = message
        }
    }
    
    override fun onResume() {
        super.onResume()
        // Re-check permissions in case they were revoked while app was backgrounded
        val hasAllPermissions = REQUIRED_PERMISSIONS.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
        
        if (hasAllPermissions) {
            updateStatus("LastSignal Active: Scanning for Silence...")
        }
    }
    
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        
        // Handle quit request from notification
        if (intent.getBooleanExtra("ACTION_QUIT_APP", false)) {
            // Log.d(TAG, "Quit request received, finishing activity")
            finish()
        }
    }
}
