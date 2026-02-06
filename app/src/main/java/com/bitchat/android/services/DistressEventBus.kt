package com.bitchat.android.services

import android.util.Log

/**
 * EventBus for Distress Signal events.
 * Allows UI components to receive distress beacon notifications
 * without tight coupling to the mesh service.
 */
object DistressEventBus {
    
    private const val TAG = "DistressEventBus"
    
    /**
     * Represents a detected distress signal from another device
     */
    data class DistressSignal(
        val deviceId: String,
        val timestamp: Long = System.currentTimeMillis(),
        val rssi: Int? = null,
        val riskScore: Int = 0,
        val latitude: Double = 0.0,
        val batteryLevel: Int = 0,
        val ttl: Int = 0
    )
    
    /**
     * Listener interface for distress signal events
     */
    interface DistressListener {
        fun onDistressSignalReceived(signal: DistressSignal)
        fun onDistressSignalCleared(deviceId: String)
    }
    
    private val listeners = mutableListOf<DistressListener>()
    private val activeSignals = mutableMapOf<String, DistressSignal>()
    
    /**
     * Register a listener for distress events
     */
    fun register(listener: DistressListener) {
        synchronized(listeners) {
            if (!listeners.contains(listener)) {
                listeners.add(listener)
                Log.d(TAG, "Listener registered, total: ${listeners.size}")
                
                // Send existing signals to new listener
                activeSignals.values.forEach { signal ->
                    listener.onDistressSignalReceived(signal)
                }
            }
        }
    }
    
    /**
     * Unregister a listener
     */
    fun unregister(listener: DistressListener) {
        synchronized(listeners) {
            listeners.remove(listener)
            Log.d(TAG, "Listener unregistered, total: ${listeners.size}")
        }
    }
    
    /**
     * Post a distress signal to all listeners
     * Called when a 0xFF packet is received
     */
    fun postDistressSignal(signal: DistressSignal) {
        Log.w(TAG, "📡 DISTRESS SIGNAL RECEIVED: ${signal.deviceId}")
        
        synchronized(activeSignals) {
            activeSignals[signal.deviceId] = signal
        }
        
        synchronized(listeners) {
            listeners.forEach { listener ->
                try {
                    listener.onDistressSignalReceived(signal)
                } catch (e: Exception) {
                    Log.e(TAG, "Error notifying listener: ${e.message}")
                }
            }
        }
    }
    
    /**
     * Clear a distress signal (e.g., when device starts moving again)
     */
    fun clearDistressSignal(deviceId: String) {
        Log.i(TAG, "Clearing distress signal for: $deviceId")
        
        synchronized(activeSignals) {
            activeSignals.remove(deviceId)
        }
        
        synchronized(listeners) {
            listeners.forEach { listener ->
                try {
                    listener.onDistressSignalCleared(deviceId)
                } catch (e: Exception) {
                    Log.e(TAG, "Error notifying listener: ${e.message}")
                }
            }
        }
    }
    
    /**
     * Get all currently active distress signals
     */
    fun getActiveSignals(): List<DistressSignal> {
        return synchronized(activeSignals) {
            activeSignals.values.toList()
        }
    }
    
    /**
     * Check if we have any active distress signals
     */
    fun hasActiveSignals(): Boolean {
        return synchronized(activeSignals) {
            activeSignals.isNotEmpty()
        }
    }
    
    /**
     * Clear all signals (for cleanup)
     */
    fun clearAll() {
        synchronized(activeSignals) {
            activeSignals.clear()
        }
    }
}
