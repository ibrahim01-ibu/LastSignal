package com.bitchat.android.mesh
import com.bitchat.android.protocol.MessageType

import android.util.Log
import com.bitchat.android.model.RoutedPacket
import com.bitchat.android.protocol.LastSignalPacket
import com.bitchat.android.util.toHexString
import kotlinx.coroutines.*
import kotlin.random.Random

/**
 * Centralized packet relay management
 *
 * This class handles all relay decisions and logic for packets.
 * Optimized for LastSignal Distress Beacons (Flood Routing).
 */
class PacketRelayManager(private val myPeerID: String) {

    companion object {
        private const val TAG = "PacketRelayManager"
    }

    // Delegate for callbacks
    var delegate: PacketRelayManagerDelegate? = null

    // Coroutines
    private val relayScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    /**
     * Main entry point for relay decisions
     * Only packets that aren't specifically addressed to us should be passed here
     */
    suspend fun handlePacketRelay(routed: RoutedPacket) {
        val packet = routed.packet
        val peerID = routed.peerID ?: "unknown"

        // Double-check this packet isn't addressed to us
        if (isPacketAddressedToMe(packet)) {
            return
        }

        // Skip our own packets
        if (peerID == myPeerID) {
            return
        }

        // Check TTL and decrement
        if (packet.ttl == 0u.toUByte()) {
            return
        }

        // Decrement TTL by 1
        val relayPacket = packet.copy(ttl = (packet.ttl - 1u).toUByte())

        // Source-based routing handled here if needed, but for flood (distress) we broadcast.
        // Simplified: Just broadcast if we should relay.

        // Apply relay logic
        if (shouldRelayPacket(relayPacket, peerID)) {
            Log.d(TAG, "🔄 Relaying packet type ${relayPacket.type} TTL ${relayPacket.ttl}")
            delegate?.broadcastPacket(RoutedPacket(relayPacket, peerID, routed.relayAddress))
        }
    }

    /**
     * Check if a packet is specifically addressed to us
     */
    internal fun isPacketAddressedToMe(packet: LastSignalPacket): Boolean {
        val recipientID = packet.recipientID

        // No recipient means broadcast (not addressed to us specifically)
        if (recipientID == null) {
            return false
        }

        // Check if it's a broadcast recipient
        val broadcastRecipient = delegate?.getBroadcastRecipient()
        if (broadcastRecipient != null && recipientID.contentEquals(broadcastRecipient)) {
            return false
        }

        // Check if recipient matches our peer ID
        val recipientIDString = recipientID.toHexString()
        return recipientIDString == myPeerID
    }

    /**
     * Determine if we should relay this packet based on type and network conditions
     */
    private fun shouldRelayPacket(packet: LastSignalPacket, fromPeerID: String): Boolean {
        // ALWAYS relay distress signals (payload starts with 0xFF)
        if (packet.payload.isNotEmpty() && packet.payload[0] == 0xFF.toByte()) {
            return true
        }

        // Always relay if TTL is high enough (indicates important message)
        if (packet.ttl >= 4u) {
            return true
        }

        // Get network size
        val networkSize = delegate?.getNetworkSize() ?: 1

        // Small networks always relay to ensure connectivity
        if (networkSize <= 5) {
            return true
        }

        // Adaptive probability for larger networks
        val relayProb = when {
            networkSize <= 10 -> 1.0
            networkSize <= 30 -> 0.85
            else -> 0.7
        }

        return Random.nextDouble() < relayProb
    }

    fun shutdown() {
        relayScope.cancel()
    }
}

/**
 * Delegate interface for packet relay manager callbacks
 */
interface PacketRelayManagerDelegate {
    // Network information
    fun getNetworkSize(): Int
    fun getBroadcastRecipient(): ByteArray

    // Packet operations
    fun broadcastPacket(routed: RoutedPacket)
    fun sendToPeer(peerID: String, routed: RoutedPacket): Boolean
}
