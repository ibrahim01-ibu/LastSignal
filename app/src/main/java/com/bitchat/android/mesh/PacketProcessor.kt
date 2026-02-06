package com.bitchat.android.mesh

import android.util.Log
import com.bitchat.android.protocol.LastSignalPacket
import com.bitchat.android.protocol.MessageType
import com.bitchat.android.protocol.SpecialRecipients
import com.bitchat.android.model.RoutedPacket
import kotlinx.coroutines.*

/**
 * Optimized Packet Processor for LastSignal
 * Focuses on fast processing of Distress Signals and efficient Relaying.
 * Stripped of Chat/File/Sync logic.
 */
class PacketProcessor(private val myPeerID: String) {
    
    companion object {
        private const val TAG = "PacketProcessor"
    }
    
    // Delegate for callbacks
    var delegate: PacketProcessorDelegate? = null
    
    // Packet relay manager
    private val packetRelayManager = PacketRelayManager(myPeerID)
    
    // Coroutine scope
    private val processorScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    
    init {
        setupRelayManager()
    }
    
    /**
     * Set up the packet relay manager
     */
    private fun setupRelayManager() {
        packetRelayManager.delegate = object : PacketRelayManagerDelegate {
            override fun getNetworkSize(): Int = delegate?.getNetworkSize() ?: 1
            override fun getBroadcastRecipient(): ByteArray = SpecialRecipients.BROADCAST
            
            override fun broadcastPacket(routed: RoutedPacket) {
                delegate?.relayPacket(routed)
            }
            override fun sendToPeer(peerID: String, routed: RoutedPacket): Boolean {
                // Not used for pure flood, but kept for interface compliance
                return false
            }
        }
    }
    
    /**
     * Process received packet - Main Entry Point
     */
    fun processPacket(routed: RoutedPacket) {
        val packet = routed.packet
        val peerID = routed.peerID ?: "unknown"
        
        // 1. Process Distress Signal (Priority)
        if (packet.payload.isNotEmpty() && packet.payload[0] == 0xFF.toByte()) {
            delegate?.handleDistressSignal(routed)
        }
        
        // 2. Update Peer Last Seen (for Triage UI "Nearby" list)
        delegate?.updatePeerLastSeen(peerID)
        
        // 3. Relay Logic (Centralized)
        processorScope.launch {
            packetRelayManager.handlePacketRelay(routed)
        }
    }
    
    /**
     * Shutdown
     */
    fun shutdown() {
        packetRelayManager.shutdown()
        processorScope.cancel()
    }
}

/**
 * Delegate interface for packet processor callbacks
 */
interface PacketProcessorDelegate {
    // Peer management for Triage UI
    fun updatePeerLastSeen(peerID: String)
    fun getNetworkSize(): Int
    
    // Message handling
    fun handleDistressSignal(routed: RoutedPacket)
    
    // Communication
    fun relayPacket(routed: RoutedPacket)
}
