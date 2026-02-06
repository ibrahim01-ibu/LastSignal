package com.bitchat.android.mesh

import android.util.Log
import kotlinx.coroutines.*
import java.util.concurrent.ConcurrentHashMap

/**
 * Minimal Peer Info
 */
data class PeerInfo(
    val id: String,
    var lastSeen: Long
)

/**
 * Minimal PeerManager for LastSignal
 * Tracks active peers for network size estimation (Relay Probability)
 * and Triage UI (Nearby count).
 */
class PeerManager {
    
    companion object {
        private const val TAG = "PeerManager"
        private const val STALE_PEER_TIMEOUT_MS = 180_000L // 3 mins
    }
    
    // Peer tracking
    private val peers = ConcurrentHashMap<String, PeerInfo>()
    
    // Coroutine scope
    private val managerScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    
    init {
        startPeriodicCleanup()
    }
    
    /**
     * Update peer last seen timestamp
     * Create peer entry if new.
     */
    fun updatePeerLastSeen(peerID: String) {
        if (peerID == "unknown") return
        
        val now = System.currentTimeMillis()
        val existing = peers[peerID]
        
        if (existing != null) {
            existing.lastSeen = now
        } else {
            peers[peerID] = PeerInfo(peerID, now)
            Log.d(TAG, "New peer detected: $peerID")
        }
    }
    
    fun getActivePeerCount(): Int = peers.size
    
    fun shutdown() {
        managerScope.cancel()
        peers.clear()
    }
    
    private fun startPeriodicCleanup() {
        managerScope.launch {
            while (isActive) {
                delay(STALE_PEER_TIMEOUT_MS)
                cleanupStalePeers()
            }
        }
    }
    
    private fun cleanupStalePeers() {
        val now = System.currentTimeMillis()
        val stale = peers.filter { (now - it.value.lastSeen) > STALE_PEER_TIMEOUT_MS }
        
        stale.keys.forEach { 
            peers.remove(it)
            Log.d(TAG, "Removed stale peer: $it")
        }
    }
}
