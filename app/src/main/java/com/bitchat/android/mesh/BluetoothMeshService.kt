package com.bitchat.android.mesh

import android.content.Context
import android.util.Log
import com.bitchat.android.crypto.EncryptionService
import com.bitchat.android.model.BitchatMessage
import com.bitchat.android.model.RoutedPacket
import com.bitchat.android.protocol.LastSignalPacket
import com.bitchat.android.protocol.MessageType
import com.bitchat.android.protocol.SpecialRecipients
import kotlinx.coroutines.*

/**
 * LastSignal Bluetooth Mesh Service
 *
 * Minimalist coordinator for:
 * 1. Connection Management (BLE)
 * 2. Packet Processing (Distress Signals)
 * 3. Flood Relaying
 *
 * Stripped of Chat, Store&Forward, Sync, and Encryption/Noise logic.
 */
class BluetoothMeshService(private val context: Context) {

    companion object {
        private const val TAG = "BluetoothMeshService"
        private val MAX_TTL: UByte = com.bitchat.android.util.AppConstants.MESSAGE_TTL_HOPS
    }

    // Core components
    private val encryptionService = EncryptionService(context)
    val myPeerID: String = encryptionService.getIdentityFingerprint().take(16)

    // Managers
    private val fragmentManager = FragmentManager()
    private val peerManager = PeerManager() // Kept for network stats/tracking
    private val messageHandler = MessageHandler(myPeerID, context.applicationContext)
    internal val connectionManager = BluetoothConnectionManager(context, myPeerID, fragmentManager)
    private val packetProcessor = PacketProcessor(myPeerID)

    // Service state
    private var isActive = false
    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    init {
        Log.i(TAG, "Initializing LastSignal Mesh for peer=$myPeerID")
        setupDelegates()
    }

    private fun setupDelegates() {
        // PacketProcessor Delegate
        packetProcessor.delegate = object : PacketProcessorDelegate {
            override fun updatePeerLastSeen(peerID: String) {
                peerManager.updatePeerLastSeen(peerID)
            }

            override fun getNetworkSize(): Int {
                return peerManager.getActivePeerCount()
            }

            override fun handleDistressSignal(routed: RoutedPacket) {
                serviceScope.launch {
                    messageHandler.handleMessage(routed)
                }
            }

            override fun relayPacket(routed: RoutedPacket) {
                connectionManager.broadcastPacket(routed)
            }
        }

        // ConnectionManager Delegate
        connectionManager.delegate = object : BluetoothConnectionManagerDelegate {
            override fun onPacketReceived(packet: LastSignalPacket, peerID: String, device: android.bluetooth.BluetoothDevice?) {
                packetProcessor.processPacket(RoutedPacket(packet, peerID, device?.address))
            }

            override fun onDeviceConnected(device: android.bluetooth.BluetoothDevice) {
                Log.d(TAG, "Device connected: ${device.address}")
                // In a chat app, we'd send ANNOUNCE here.
                // In LastSignal, we stay silent until DISTRESS or just listen.
                // Or maybe send a heartbeat?
                // For now, minimal = silent until trigger.
            }

            override fun onDeviceDisconnected(device: android.bluetooth.BluetoothDevice) {
                Log.d(TAG, "Device disconnected: ${device.address}")
                // Update PeerManager if needed, but we don't rely on it for routing anymore
            }

            override fun onRSSIUpdated(deviceAddress: String, rssi: Int) {
                // Optional: Update peer RSSI for distance estimation
            }
        }
    }

    fun startServices() {
        if (isActive) return
        Log.i(TAG, "Starting LastSignal Mesh Services")
        if (connectionManager.startServices()) {
            isActive = true
        } else {
            Log.e(TAG, "Failed to start Bluetooth services")
        }
    }

    fun stopServices() {
        if (!isActive) return
        Log.i(TAG, "Stopping LastSignal Mesh Services")
        isActive = false
        connectionManager.stopServices()
        packetProcessor.shutdown()
        peerManager.shutdown()
        fragmentManager.shutdown()
        serviceScope.cancel()
    }
}
