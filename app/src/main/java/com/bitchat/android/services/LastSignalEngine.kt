package com.bitchat.android.services

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.util.Log
import com.bitchat.android.mesh.BluetoothMeshService
import com.bitchat.android.model.RoutedPacket
import com.bitchat.android.protocol.LastSignalPacket
import com.bitchat.android.protocol.MessageType
import com.bitchat.android.protocol.SpecialRecipients
import kotlinx.coroutines.*
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import java.nio.ByteBuffer
import kotlin.math.sqrt

/**
 * LastSignal Engine - Silence Detection & Distress Beacon System
 * 
 * This engine monitors device motion using the accelerometer and detects
 * when the user has been stationary (trapped/incapacitated) for an extended period.
 * 
 * When silence is detected:
 * - Sets isTrapped = true
 * - Broadcasts a distress beacon over the Bluetooth mesh network
 * 
 * Beacon format: 0xFF (distress flag) + Device ID (16 bytes)
 */
class LastSignalEngine(
    private val context: Context,
    private val meshService: BluetoothMeshService
) : SensorEventListener {

    companion object {
        private const val TAG = "LastSignalEngine"
        
        // Silence detection thresholds - CALIBRATE FOR YOUR VENUE
        // 0.05 = absolute stillness (quiet room, stable table)
        // 0.08 = slight vibration tolerance (crowded venue, vibrating table)
        // 0.12 = high tolerance (very noisy environment)
        private const val DEFAULT_MOVEMENT_THRESHOLD = 0.05f
        
        // Duration thresholds
        private const val SILENCE_DURATION_MS = 60_000L       // 60 seconds for production
        private const val DEMO_SILENCE_DURATION_MS = 10_000L  // 10 seconds for demo/testing
        
        // Beacon broadcast interval
        private const val BEACON_INTERVAL_MS = 60_000L        // Broadcast every 60 seconds when trapped
        private const val DEMO_BEACON_INTERVAL_MS = 15_000L   // 15 seconds for demo
        
        // Distress flag byte - MUST be at index 0 of payload
        const val DISTRESS_FLAG: Byte = 0xFF.toByte()
        
        // Sample collection
        private const val SAMPLE_WINDOW_SIZE = 100  // Number of samples to analyze
        private const val SENSOR_DELAY = SensorManager.SENSOR_DELAY_NORMAL
    }

    // Sensor management
    private val sensorManager: SensorManager = 
        context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accelerometer: Sensor? = 
        sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
    
    // Motion tracking
    private val accelerationSamples = mutableListOf<Float>()
    private var lastMovementTime = System.currentTimeMillis()
    
    // State
    var isTrapped: Boolean = false
        private set
    
    // Configurable thresholds - USE setDemoMode() or individual setters for calibration
    private var movementThreshold = DEFAULT_MOVEMENT_THRESHOLD
    private var silenceDurationThreshold = DEMO_SILENCE_DURATION_MS  // Default to demo mode
    private var beaconIntervalMs = DEMO_BEACON_INTERVAL_MS
    
    // Coroutines
    private val engineScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var beaconJob: Job? = null
    private var isRunning = false

    /**
     * Start the silence detection engine
     */
    fun start() {
        if (isRunning) {
            Log.w(TAG, "Engine already running")
            return
        }
        
        if (accelerometer == null) {
            Log.e(TAG, "No linear acceleration sensor available on this device")
            return
        }
        
        Log.i(TAG, "Starting LastSignal Engine - Silence detection active")
        Log.i(TAG, "Silence threshold: ${silenceDurationThreshold}ms, Movement threshold: $MOVEMENT_THRESHOLD")
        
        // Register sensor listener
        sensorManager.registerListener(this, accelerometer, SENSOR_DELAY)
        isRunning = true
        
        // Start beacon broadcast loop
        startBeaconLoop()
    }

    /**
     * Stop the silence detection engine
     */
    fun stop() {
        if (!isRunning) {
            Log.w(TAG, "Engine not running")
            return
        }
        
        Log.i(TAG, "Stopping LastSignal Engine")
        
        // Unregister sensor listener
        sensorManager.unregisterListener(this)
        isRunning = false
        
        // Cancel beacon job
        beaconJob?.cancel()
        beaconJob = null
        
        // Cancel scope
        engineScope.coroutineContext.cancelChildren()
        
        // Reset state
        isTrapped = false
        accelerationSamples.clear()
    }

    /**
     * Set custom silence duration (for testing)
     */
    fun setSilenceDuration(durationMs: Long) {
        silenceDurationThreshold = durationMs
        // Log.d(TAG, "Silence duration set to ${durationMs}ms")
    }
    
    /**
     * Set movement threshold - CALIBRATE FOR YOUR VENUE
     * @param threshold Typical values:
     *   0.05 = absolute stillness (quiet room, stable table)
     *   0.08 = slight vibration tolerance (crowded venue, vibrating table)
     *   0.12 = high tolerance (very noisy environment)
     */
    fun setMovementThreshold(threshold: Float) {
        movementThreshold = threshold
        // Log.d(TAG, "Movement threshold set to $threshold")
    }
    
    /**
     * Configure for DEMO mode (faster detection, more frequent beacons)
     */
    fun setDemoMode(enabled: Boolean) {
        if (enabled) {
            silenceDurationThreshold = DEMO_SILENCE_DURATION_MS
            beaconIntervalMs = DEMO_BEACON_INTERVAL_MS
            Log.i(TAG, "DEMO MODE ENABLED: ${silenceDurationThreshold}ms silence, ${beaconIntervalMs}ms beacon interval")
        } else {
            silenceDurationThreshold = SILENCE_DURATION_MS
            beaconIntervalMs = BEACON_INTERVAL_MS
            Log.i(TAG, "PRODUCTION MODE: ${silenceDurationThreshold}ms silence, ${beaconIntervalMs}ms beacon interval")
        }
    }
    
    /**
     * Force trigger trapped state (for testing)
     */
    fun forceTrapped(trapped: Boolean) {
        isTrapped = trapped
        Log.w(TAG, "⚠️ FORCE TRAPPED: $trapped")
        if (trapped) {
            broadcastDistressBeacon()
        }
    }
    
    /**
     * Get current movement threshold for UI display
     */
    fun getMovementThreshold(): Float = movementThreshold
    
    /**
     * Get current stdDev for live calibration display
     */
    fun getCurrentStdDev(): Float {
        val samples = synchronized(accelerationSamples) { accelerationSamples.toList() }
        if (samples.size < 10) return 0f
        val mean = samples.average().toFloat()
        val variance = samples.map { (it - mean) * (it - mean) }.average().toFloat()
        return sqrt(variance)
    }

    /**
     * Sensor event callback - receives accelerometer data
     */
    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type != Sensor.TYPE_LINEAR_ACCELERATION) return
        
        // Calculate magnitude of acceleration vector
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        val magnitude = sqrt(x * x + y * y + z * z)
        
        // Add to sample window
        synchronized(accelerationSamples) {
            accelerationSamples.add(magnitude)
            
            // Keep only the last N samples
            if (accelerationSamples.size > SAMPLE_WINDOW_SIZE) {
                accelerationSamples.removeAt(0)
            }
            
            // Analyze movement when we have enough samples
            if (accelerationSamples.size >= SAMPLE_WINDOW_SIZE) {
                analyzeMovement()
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // Not used
    }

    /**
     * Analyze the collected acceleration samples to detect silence
     */
    private fun analyzeMovement() {
        val samples = synchronized(accelerationSamples) { 
            accelerationSamples.toList() 
        }
        
        if (samples.isEmpty()) return
        
        // Calculate standard deviation
        val mean = samples.average().toFloat()
        val variance = samples.map { (it - mean) * (it - mean) }.average().toFloat()
        val stdDev = sqrt(variance)
        
        val currentTime = System.currentTimeMillis()
        
        if (stdDev >= movementThreshold) {
            // Movement detected - reset timer
            lastMovementTime = currentTime
            
            if (isTrapped) {
                Log.i(TAG, "Movement detected! Clearing trapped state. StdDev: $stdDev")
                isTrapped = false
            }
        } else {
            // Check if silence duration exceeded
            val silenceDuration = currentTime - lastMovementTime
            
            if (!isTrapped && silenceDuration >= silenceDurationThreshold) {
                // HAD ALGORITHM: Calculate Risk Score
                val riskScore = calculateRiskScore()
                val riskThreshold = 75 // 0.75 * 100
                
                // Log.d(TAG, "Silence detected. Risk Score: $riskScore")
                
                if (riskScore > riskThreshold) {
                    Log.w(TAG, "⚠️ TRAPPED CONFIRMED (Risk: $riskScore)! Broadcasting Beacon.")
                    isTrapped = true
                    // Immediately broadcast first beacon
                    broadcastDistressBeacon()
                } else {
                     // Log.d(TAG, "Silence detected but Risk ($riskScore) < Threshold ($riskThreshold). Not triggering.")
                }
            }
        }
    }

    /**
     * Start the periodic beacon broadcast loop
     */
    private fun startBeaconLoop() {
        beaconJob = engineScope.launch {
            // Log.d(TAG, "Starting beacon broadcast loop (interval: ${beaconIntervalMs}ms)")
            
            while (isActive) {
                delay(beaconIntervalMs)
                
                if (isTrapped) {
                    broadcastDistressBeacon()
                }
            }
        }
    }

    /**
     * Broadcast a distress beacon over the mesh network
     * 
     * Payload format:
     * - Byte 0: 0xFF (distress flag)
     * - Bytes 1-16: Device ID (peer ID as hex bytes)
     */
    private fun broadcastDistressBeacon() {
        try {
            val deviceId = meshService.myPeerID
            // Log.w(TAG, "📡 Broadcasting DISTRESS BEACON - ID: $deviceId")
            
            val deviceIdBytes = hexStringToByteArray(deviceId)
            val riskScore = calculateRiskScore()
            val batteryLevel = getBatteryLevel()
            val timestamp = (System.currentTimeMillis() / 1000).toInt() // Unix Epoch seconds
            
            // Payload Construction (24 bytes)
            // 0: Flag (0xFF)
            // 1-8: DeviceID (8)
            // 9: RiskScore (1)
            // 10-17: LastLat (8) (Double)
            // 18: TTL (1) (Default 0x0A or similar, just for metadata)
            // 19: Battery (1)
            // 20-23: Timestamp (4)
            
            val buffer = ByteBuffer.allocate(24)
            buffer.put(DISTRESS_FLAG)           // 0
            buffer.put(deviceIdBytes, 0, 8)     // 1-8
            buffer.put(riskScore.toByte())      // 9
            buffer.putDouble(0.0)               // 10-17 (LastLat placeholder)
            buffer.put(com.bitchat.android.util.AppConstants.MESSAGE_TTL_HOPS.toByte()) // 18 (TTL)
            buffer.put(batteryLevel.toByte())   // 19
            buffer.putInt(timestamp)            // 20-23
            
            val payload = buffer.array()
            
            val packet = LastSignalPacket(
                version = 1u,
                type = MessageType.MESSAGE.value,
                senderID = deviceIdBytes,
                recipientID = SpecialRecipients.BROADCAST,
                timestamp = System.currentTimeMillis().toULong(),
                payload = payload,
                signature = null,
                ttl = com.bitchat.android.util.AppConstants.MESSAGE_TTL_HOPS
            )
            
            meshService.connectionManager.broadcastPacket(RoutedPacket(packet))
            Log.w(TAG, "📡 Distress beacon sent! Risk: $riskScore")
            
        } catch (e: Exception) {
            Log.e(TAG, "Failed to broadcast distress beacon: ${e.message}", e)
        }
    }

    private fun calculateRiskScore(): Int {
        var score = 0.0
        
        // 1. Stillness (0.5) - Assumed true if we are calling this (silent > threshold)
        score += 0.5
        
        // 2. Battery (0.2) - If < 20%
        if (getBatteryLevel() < 20) {
            score += 0.2
        }
        
        // 3. Connectivity Loss (0.3) - No Internet
        if (!isNetworkAvailable()) {
            score += 0.3
        }
        
        return (score * 100).toInt()
    }

    private fun getBatteryLevel(): Int {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        return bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    }

    private fun isNetworkAvailable(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /**
     * Convert hex string to byte array
     */
    private fun hexStringToByteArray(hex: String): ByteArray {
        val len = hex.length
        val data = ByteArray(len / 2)
        var i = 0
        while (i < len) {
            data[i / 2] = ((Character.digit(hex[i], 16) shl 4) + Character.digit(hex[i + 1], 16)).toByte()
            i += 2
        }
        return data
    }

    /**
     * Get current engine status for debugging
     */
    fun getStatus(): String {
        val silenceDuration = System.currentTimeMillis() - lastMovementTime
        return buildString {
            appendLine("=== LastSignal Engine Status ===")
            appendLine("Running: $isRunning")
            appendLine("Trapped: $isTrapped")
            appendLine("Silence Duration: ${silenceDuration}ms")
            appendLine("Threshold: ${silenceDurationThreshold}ms")
            appendLine("Samples: ${accelerationSamples.size}")
            if (accelerationSamples.isNotEmpty()) {
                val mean = accelerationSamples.average().toFloat()
                val variance = accelerationSamples.map { (it - mean) * (it - mean) }.average().toFloat()
                val stdDev = sqrt(variance)
                appendLine("Current StdDev: $stdDev")
            }
        }
    }
}
