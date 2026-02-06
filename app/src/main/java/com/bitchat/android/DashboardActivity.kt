package com.bitchat.android

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.cardview.widget.CardView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bitchat.android.service.MeshForegroundService
import com.bitchat.android.service.MeshServiceHolder
import com.bitchat.android.services.DistressEventBus
import com.bitchat.android.services.LastSignalEngine
import java.text.SimpleDateFormat
import java.util.*

/**
 * DashboardActivity - LastSignal Visualization Layer
 * 
 * Top Half: Pulse animation showing monitoring status (Green) or trapped status (Red)
 * Bottom Half: Victim Radar - RecyclerView showing detected distress signals
 */
class DashboardActivity : AppCompatActivity(), DistressEventBus.DistressListener {

    companion object {
        private const val TAG = "DashboardActivity"
        private const val STATUS_UPDATE_INTERVAL = 1000L  // 1 second
    }

    // UI Components
    private lateinit var rootLayout: LinearLayout
    private lateinit var statusCard: CardView
    private lateinit var pulseCircle: View
    private lateinit var statusText: TextView
    private lateinit var statusSubtext: TextView
    private lateinit var victimRadarTitle: TextView
    private lateinit var victimRecyclerView: RecyclerView
    private lateinit var emptyStateText: TextView
    private var permissionStatusText: TextView? = null

    // Animation
    private var pulseAnimator: ObjectAnimator? = null

    // Data
    private val victimAdapter = VictimRadarAdapter()
    private val detectedVictims = mutableListOf<DistressEventBus.DistressSignal>()

    // Status monitoring
    private val handler = Handler(Looper.getMainLooper())
    private var statusUpdateRunnable: Runnable? = null

    // Sound
    private var toneGenerator: ToneGenerator? = null

    // Service binding
    private var lastSignalEngine: LastSignalEngine? = null
    
    // Permission handling
    private var permissionsGranted = false
    
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val allGranted = permissions.entries.all { it.value }
        if (allGranted) {
            Log.i(TAG, "All permissions granted")
            permissionsGranted = true
            onPermissionsGranted()
        } else {
            Log.w(TAG, "Some permissions denied: ${permissions.filter { !it.value }.keys}")
            showPermissionError()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // DEMO: Keep screen on while activity is visible
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        // Initialize tone generator for sonar ping - USE LOUD TONE FOR DEMO
        // TONE_CDMA_HIGH_L is very distinctive and audible in noisy environments
        try {
            toneGenerator = ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create ToneGenerator: ${e.message}")
        }

        // Build UI programmatically
        createUI()
        setContentView(rootLayout)

        // Setup RecyclerView
        victimRecyclerView.layoutManager = LinearLayoutManager(this)
        victimRecyclerView.adapter = victimAdapter

        // Register for distress events
        DistressEventBus.register(this)

        // Check and request permissions
        checkAndRequestPermissions()
        
        Log.i(TAG, "DashboardActivity created")
    }
    
    private fun checkAndRequestPermissions() {
        val requiredPermissions = mutableListOf<String>()
        
        // Bluetooth permissions (Android 12+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            requiredPermissions.add(Manifest.permission.BLUETOOTH_SCAN)
            requiredPermissions.add(Manifest.permission.BLUETOOTH_ADVERTISE)
            requiredPermissions.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        
        // Location permission
        requiredPermissions.add(Manifest.permission.ACCESS_FINE_LOCATION)
        
        // Notification permission (Android 13+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requiredPermissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        
        val permissionsToRequest = requiredPermissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        
        if (permissionsToRequest.isEmpty()) {
            Log.i(TAG, "All permissions already granted")
            permissionsGranted = true
            onPermissionsGranted()
        } else {
            Log.i(TAG, "Requesting permissions: $permissionsToRequest")
            permissionLauncher.launch(permissionsToRequest.toTypedArray())
        }
    }
    
    private fun onPermissionsGranted() {
        // Start the mesh service
        MeshForegroundService.start(applicationContext)
        
        // Start status monitoring
        startStatusMonitoring()
        
        // Load any existing signals
        loadExistingSignals()
        
        // Update UI
        permissionStatusText?.visibility = View.GONE
    }
    
    private fun showPermissionError() {
        Toast.makeText(this, "Permissions required for mesh networking", Toast.LENGTH_LONG).show()
        permissionStatusText?.apply {
            text = "⚠️ Permissions Required\nTap to request again"
            visibility = View.VISIBLE
            setOnClickListener { checkAndRequestPermissions() }
        }
    }

    private fun createUI() {
        // Root layout - vertical LinearLayout with dark background
        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0D1117.toInt())  // Dark gray-black
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // === TOP HALF: Status Section ===
        val topSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(0xFF161B22.toInt())  // Slightly lighter
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f  // Weight 1
            ).apply {
                setMargins(0, 0, 0, 8.dp)
            }
        }

        // Status Card with pulse circle - LONG-PRESS to force trigger trapped state
        statusCard = CardView(this).apply {
            radius = 200f.dp.toFloat()
            cardElevation = 16f.dp.toFloat()
            setCardBackgroundColor(0xFF1F6B2F.toInt())  // Green default
            layoutParams = LinearLayout.LayoutParams(200.dp, 200.dp).apply {
                gravity = Gravity.CENTER
                setMargins(0, 32.dp, 0, 16.dp)
            }
            // DEMO: Long-press to toggle trapped state for testing
            setOnLongClickListener {
                val engine = MeshServiceHolder.lastSignalEngine
                if (engine != null) {
                    val newState = !engine.isTrapped
                    engine.forceTrapped(newState)
                    Toast.makeText(this@DashboardActivity, 
                        if (newState) "⚠️ FORCED TRAPPED - Broadcasting!" else "✅ CLEARED - Monitoring", 
                        Toast.LENGTH_SHORT).show()
                    updateStatus()
                }
                true
            }
        }

        // Inner pulse circle for animation
        pulseCircle = View(this).apply {
            setBackgroundColor(0xFF2ECC71.toInt())  // Bright green
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        
        val cardContainer = FrameLayout(this)
        cardContainer.addView(pulseCircle)
        statusCard.addView(cardContainer)

        // Status Text
        statusText = TextView(this).apply {
            text = "MONITORING"
            textSize = 28f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setTypeface(null, android.graphics.Typeface.BOLD)
        }

        // Status Subtext
        statusSubtext = TextView(this).apply {
            text = "Listening for Silence..."
            textSize = 14f
            setTextColor(0xFFB0B0B0.toInt())
            gravity = Gravity.CENTER
        }

        topSection.addView(statusCard)
        topSection.addView(statusText)
        topSection.addView(statusSubtext)

        // === BOTTOM HALF: Victim Radar ===
        val bottomSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0D1117.toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f  // Weight 1
            )
            setPadding(16.dp, 16.dp, 16.dp, 16.dp)
        }

        // Radar Title - TAP for calibration info, LONG-PRESS to reset
        victimRadarTitle = TextView(this).apply {
            text = "📡 VICTIM RADAR"
            textSize = 20f
            setTextColor(0xFFE74C3C.toInt())  // Red
            setTypeface(null, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 0, 0, 16.dp)
            }
            // TAP: Show calibration info
            setOnClickListener { showCalibrationInfo() }
            // LONG-PRESS: Reset radar for next demo
            setOnLongClickListener { 
                resetVictimRadar()
                true
            }
        }

        // Empty state
        emptyStateText = TextView(this).apply {
            text = "No distress signals detected\nListening for 0xFF beacons..."
            textSize = 14f
            setTextColor(0xFF666666.toInt())
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
            visibility = View.VISIBLE
        }

        // RecyclerView for victims
        victimRecyclerView = RecyclerView(this).apply {
            setBackgroundColor(0xFF161B22.toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
            visibility = View.GONE
        }

        // Container for recycler + empty state
        val radarContainer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        radarContainer.addView(emptyStateText)
        radarContainer.addView(victimRecyclerView)

        bottomSection.addView(victimRadarTitle)
        bottomSection.addView(radarContainer)

        // Add sections to root
        rootLayout.addView(topSection)
        rootLayout.addView(bottomSection)
    }

    private fun startPulseAnimation(isTrapped: Boolean) {
        pulseAnimator?.cancel()

        val color = if (isTrapped) 0xFFFF5722.toInt() else 0xFF2ECC71.toInt()  // Vibrant Orange or Green
        pulseCircle.setBackgroundColor(color)
        statusCard.setCardBackgroundColor(if (isTrapped) 0xFFD84315.toInt() else 0xFF1F6B2F.toInt())

        val scaleX = PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.15f, 1f)
        val scaleY = PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.15f, 1f)
        val alpha = PropertyValuesHolder.ofFloat(View.ALPHA, 1f, 0.7f, 1f)

        pulseAnimator = ObjectAnimator.ofPropertyValuesHolder(statusCard, scaleX, scaleY, alpha).apply {
            duration = if (isTrapped) 500L else 2000L  // Faster when trapped
            repeatCount = ObjectAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }
    }

    private fun startStatusMonitoring() {
        statusUpdateRunnable = object : Runnable {
            override fun run() {
                updateStatus()
                handler.postDelayed(this, STATUS_UPDATE_INTERVAL)
            }
        }
        handler.post(statusUpdateRunnable!!)
    }

    private fun updateStatus() {
        // Get engine status from MeshServiceHolder
        val engine = MeshServiceHolder.lastSignalEngine
        val isTrapped = engine?.isTrapped ?: false
        val currentStdDev = engine?.getCurrentStdDev() ?: 0f
        val threshold = engine?.getMovementThreshold() ?: 0.05f
        
        runOnUiThread {
            if (isTrapped) {
                statusText.text = "⚠️ TRAPPED"
                statusText.setTextColor(0xFFFF5722.toInt())
                statusSubtext.text = "BROADCASTING DISTRESS SIGNAL"
                statusSubtext.setTextColor(0xFFFF5722.toInt())
            } else {
                statusText.text = "MONITORING"
                statusText.setTextColor(0xFF2ECC71.toInt())
                // DEMO: Show live StdDev for calibration
                val stdDevStr = String.format("%.4f", currentStdDev)
                val threshStr = String.format("%.2f", threshold)
                statusSubtext.text = "StdDev: $stdDevStr / Threshold: $threshStr"
                // Color code: green if well below threshold, yellow if close
                val ratio = currentStdDev / threshold
                statusSubtext.setTextColor(when {
                    ratio < 0.5f -> 0xFF2ECC71.toInt()  // Green - very still
                    ratio < 0.8f -> 0xFFF39C12.toInt()  // Yellow - approaching
                    else -> 0xFFE74C3C.toInt()          // Red - near threshold
                })
            }
            startPulseAnimation(isTrapped)
        }
    }

    private fun loadExistingSignals() {
        val existing = DistressEventBus.getActiveSignals()
        if (existing.isNotEmpty()) {
            detectedVictims.clear()
            detectedVictims.addAll(existing)
            updateRadarUI()
        }
    }

    private fun updateRadarUI() {
        runOnUiThread {
            if (detectedVictims.isEmpty()) {
                emptyStateText.visibility = View.VISIBLE
                victimRecyclerView.visibility = View.GONE
                victimRadarTitle.text = "📡 VICTIM RADAR"
            } else {
                emptyStateText.visibility = View.GONE
                victimRecyclerView.visibility = View.VISIBLE
                victimRadarTitle.text = "📡 VICTIM RADAR (${detectedVictims.size})"
                victimAdapter.updateData(detectedVictims.toList())
            }
        }
    }

    private fun playSonarPing() {
        try {
            // DEMO: Use TONE_CDMA_HIGH_L - very loud and distinctive for noisy halls
            // Alternative: TONE_CDMA_EMERGENCY_RINGBACK for even more urgency
            toneGenerator?.startTone(ToneGenerator.TONE_CDMA_HIGH_L, 800)
            // Log.d(TAG, "🔊 Sonar ping played (TONE_CDMA_HIGH_L)")
            
            // Also vibrate for tactile feedback
            try {
                val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator?.vibrate(android.os.VibrationEffect.createOneShot(300, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(300)
                }
            } catch (e: Exception) {
                // Vibration is optional
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to play sonar ping: ${e.message}")
        }
    }
    
    /**
     * RESET: Clear victim radar for fresh demo
     * Call this before each judge demo
     */
    private fun resetVictimRadar() {
        Log.i(TAG, "🔄 RESETTING Victim Radar")
        detectedVictims.clear()
        DistressEventBus.clearAll()
        updateRadarUI()
        Toast.makeText(this, "Victim Radar cleared!", Toast.LENGTH_SHORT).show()
    }
    
    /**
     * Show calibration info for venue adjustment
     */
    private fun showCalibrationInfo() {
        val engine = MeshServiceHolder.lastSignalEngine
        val currentStdDev = engine?.getCurrentStdDev() ?: 0f
        val threshold = engine?.getMovementThreshold() ?: 0.05f
        
        val message = """
            |📊 CALIBRATION INFO
            |Current StdDev: %.4f
            |Threshold: %.2f
            |
            |Recommended thresholds:
            |0.05 = Stable table
            |0.08 = Slight vibration
            |0.12 = Very noisy venue
            |
            |Long-press radar title to reset
        """.trimMargin().format(currentStdDev, threshold)
        
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    // === DistressEventBus.DistressListener Implementation ===

    override fun onDistressSignalReceived(signal: DistressEventBus.DistressSignal) {
        Log.w(TAG, "🚨 DISTRESS SIGNAL UI: ${signal.deviceId}")
        
        runOnUiThread {
            // Check if already in list
            val existing = detectedVictims.find { it.deviceId == signal.deviceId }
            if (existing == null) {
                detectedVictims.add(0, signal)  // Add to top
            } else {
                // Update timestamp
                val index = detectedVictims.indexOf(existing)
                detectedVictims[index] = signal
            }
            
            updateRadarUI()
            playSonarPing()
        }
    }

    override fun onDistressSignalCleared(deviceId: String) {
        Log.i(TAG, "Distress signal cleared: $deviceId")
        
        runOnUiThread {
            detectedVictims.removeAll { it.deviceId == deviceId }
            updateRadarUI()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        
        // Cleanup
        DistressEventBus.unregister(this)
        statusUpdateRunnable?.let { handler.removeCallbacks(it) }
        pulseAnimator?.cancel()
        toneGenerator?.release()
        
        Log.i(TAG, "DashboardActivity destroyed")
    }

    // === Helper Extensions ===
    private val Int.dp: Int
        get() = (this * resources.displayMetrics.density).toInt()

    private val Float.dp: Int
        get() = (this * resources.displayMetrics.density).toInt()

    // === RecyclerView Adapter ===
    inner class VictimRadarAdapter : RecyclerView.Adapter<VictimRadarAdapter.ViewHolder>() {
        
        private var items = listOf<DistressEventBus.DistressSignal>()
        private val dateFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

        fun updateData(newItems: List<DistressEventBus.DistressSignal>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val card = CardView(parent.context).apply {
                radius = 12f.dp.toFloat()
                cardElevation = 4f.dp.toFloat()
                setCardBackgroundColor(0xFF2D1F1F.toInt())  // Dark red tint
                layoutParams = RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT,
                    RecyclerView.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(8.dp, 4.dp, 8.dp, 4.dp)
                }
            }

            val content = LinearLayout(parent.context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(16.dp, 12.dp, 16.dp, 12.dp)
            }

            val warningIcon = TextView(parent.context).apply {
                text = "🚨"
                textSize = 24f
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(0, 0, 12.dp, 0)
                }
            }

            val textContainer = LinearLayout(parent.context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                )
            }

            val deviceIdText = TextView(parent.context).apply {
                textSize = 14f
                setTextColor(0xFFE74C3C.toInt())
                setTypeface(null, android.graphics.Typeface.BOLD)
            }

            val timestampText = TextView(parent.context).apply {
                textSize = 12f
                setTextColor(0xFF999999.toInt())
            }

            textContainer.addView(deviceIdText)
            textContainer.addView(timestampText)
            content.addView(warningIcon)
            content.addView(textContainer)
            card.addView(content)

            return ViewHolder(card, deviceIdText, timestampText)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val signal = items[position]
            holder.deviceIdText.text = "DEVICE: ${signal.deviceId.uppercase()}"
            holder.timestampText.text = "Detected: ${dateFormat.format(Date(signal.timestamp))}"
        }

        override fun getItemCount() = items.size

        inner class ViewHolder(
            view: View,
            val deviceIdText: TextView,
            val timestampText: TextView
        ) : RecyclerView.ViewHolder(view)
    }
}
