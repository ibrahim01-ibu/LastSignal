package com.bitchat.android.mesh

import android.util.Log
import com.bitchat.android.model.RoutedPacket
import com.bitchat.android.services.DistressEventBus

/**
 * LastSignal Message Handler - Optimized for Distress Beacons
 * Stripped of all chat, encryption, and profile logic.
 */
class MessageHandler(private val myPeerID: String, private val appContext: android.content.Context) {
    
    companion object {
        private const val TAG = "MessageHandler"
    }
    
    /**
     * Handle incoming packet
     * Only processes broadcast distress signals.
     */
    suspend fun handleMessage(routed: RoutedPacket) {
        val packet = routed.packet
        
        // We only care about BROADCAST messages with 0xFF prefix (Distress)
        // Ignoring Private Messages, Handshakes, etc.
        
        if (packet.payload.isNotEmpty() && packet.payload[0] == 0xFF.toByte()) {
            handleDistressSignal(packet.payload, routed.peerID ?: "unknown")
        }
    }
    
    /**
     * Handle incoming distress signal (0xFF prefix)
     * Parse device ID and notify UI via EventBus
     */
    private fun handleDistressSignal(payload: ByteArray, fromPeerID: String) {
        try {
            // Payload format: 0xFF + DeviceID (8) + Risk (1) + Lat (8) + TTL (1) + Batt (1) + Time (4) = 24 bytes
            // Backward compatibility: Support shorter payloads (just ID)
            
            if (payload.size < 9) { // At least Flag + 8 bytes ID
                // Log.w(TAG, "Distress signal too short")
                return
            }
            
            val buffer = java.nio.ByteBuffer.wrap(payload)
            buffer.get() // Skip 0xFF
            
            val deviceIdBytes = ByteArray(8)
            buffer.get(deviceIdBytes)
            val deviceId = deviceIdBytes.joinToString("") { "%02x".format(it) }
            
            var riskScore = 0
            var latitude = 0.0
            var batteryLevel = 0
            
            if (payload.size >= 24) {
                riskScore = buffer.get().toInt()
                latitude = buffer.getDouble()
                buffer.get() // Skip TTL placeholder
                batteryLevel = buffer.get().toInt()
                // Timestamp handled by receiver time for now
            }
            
            Log.w(TAG, "🚨 DISTRESS SIGNAL DETECTED from $fromPeerID (Device: $deviceId, Risk: $riskScore)")
            
            // Post to event bus for UI notification (Geiger Counter)
            DistressEventBus.postDistressSignal(
                DistressEventBus.DistressSignal(
                    deviceId = deviceId,
                    timestamp = System.currentTimeMillis(), // Use local receipt time
                    riskScore = riskScore,
                    latitude = latitude,
                    batteryLevel = batteryLevel
                )
            )
            
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse distress signal: ${e.message}")
        }
    }
}
