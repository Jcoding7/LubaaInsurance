package com.example.lubaainsurance

import android.content.Context
import android.location.Location
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.*
import kotlin.math.*

/**
 * Performance optimizer for battery usage and smooth map updates
 */
class PerformanceOptimizer(
    private val context: Context
) {
    
    companion object {
        private const val TAG = "PerformanceOptimizer"
        private const val BATTERY_OPTIMIZATION_THRESHOLD = 20 // 20% battery
        private const val SMOOTH_ANIMATION_DURATION = 300 // milliseconds
        private const val CAMERA_UPDATE_THRESHOLD = 5.0 // meters
        private const val ZOOM_SPEED_THRESHOLD = 10.0 // m/s for zoom adjustment
        private const val MAX_FPS = 60
        private const val MIN_FPS = 15
    }
    
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val updateHandler = Handler(Looper.getMainLooper())
    
    private var googleMap: GoogleMap? = null
    private var lastCameraUpdate = 0L
    private var lastCameraPosition: LatLng? = null
    private var currentZoomLevel = 15f
    private var isLowPowerMode = false
    private var targetFPS = MAX_FPS
    private var frameInterval = 1000L / targetFPS
    
    // Performance tracking
    private var frameCount = 0
    private var lastFPSCheck = System.currentTimeMillis()
    private var actualFPS = 0f
    
    // Battery optimization settings
    private var batteryOptimizationEnabled = true
    private var adaptiveUpdateFrequency = true
    private var smoothAnimationsEnabled = true
    
    // Camera animation queue
    private val cameraUpdateQueue = mutableListOf<CameraUpdate>()
    private var isProcessingCameraUpdates = false
    
    data class CameraUpdate(
        val position: LatLng,
        val zoom: Float,
        val bearing: Float,
        val tilt: Float,
        val animate: Boolean,
        val priority: Priority = Priority.NORMAL
    )
    
    enum class Priority {
        LOW, NORMAL, HIGH, CRITICAL
    }
    
    data class PerformanceSettings(
        val targetFPS: Int = MAX_FPS,
        val batteryOptimization: Boolean = true,
        val adaptiveUpdates: Boolean = true,
        val smoothAnimations: Boolean = true,
        val lowPowerThreshold: Int = BATTERY_OPTIMIZATION_THRESHOLD
    )
    
    fun initialize(map: GoogleMap, settings: PerformanceSettings = PerformanceSettings()) {
        googleMap = map
        targetFPS = settings.targetFPS
        frameInterval = 1000L / targetFPS
        batteryOptimizationEnabled = settings.batteryOptimization
        adaptiveUpdateFrequency = settings.adaptiveUpdates
        smoothAnimationsEnabled = settings.smoothAnimations
        
        // Configure map for performance
        configureMapForPerformance()
        
        // Start performance monitoring
        startPerformanceMonitoring()
        
        android.util.Log.i(TAG, "Performance optimizer initialized with target FPS: $targetFPS")
    }
    
    private fun configureMapForPerformance() {
        googleMap?.let { map ->
            // Optimize map settings for performance
            map.uiSettings.apply {
                isRotateGesturesEnabled = true
                isTiltGesturesEnabled = false // Disable 3D tilt for better performance
                isCompassEnabled = false
                isIndoorLevelPickerEnabled = false
                isMapToolbarEnabled = false
            }
            
            // Set appropriate map type
            map.mapType = GoogleMap.MAP_TYPE_NORMAL
            
            // Disable unnecessary features in low power mode
            if (isLowPowerMode) {
                map.isTrafficEnabled = false
                map.isBuildingsEnabled = false
            }
        }
    }
    
    fun updateLocation(location: Location, speed: Float = 0f, animate: Boolean = true) {
        val currentTime = System.currentTimeMillis()
        
        // Check if we should skip this update for performance
        if (shouldSkipUpdate(location, currentTime)) {
            return
        }
        
        val position = LatLng(location.latitude, location.longitude)
        val zoom = calculateOptimalZoom(speed, location.accuracy)
        val bearing = if (location.hasBearing()) location.bearing else 0f
        
        val cameraUpdate = CameraUpdate(
            position = position,
            zoom = zoom,
            bearing = bearing,
            tilt = 0f,
            animate = animate && smoothAnimationsEnabled,
            priority = if (speed > ZOOM_SPEED_THRESHOLD) Priority.HIGH else Priority.NORMAL
        )
        
        queueCameraUpdate(cameraUpdate)
    }
    
    private fun shouldSkipUpdate(location: Location, currentTime: Long): Boolean {
        // Skip if too frequent updates
        if (currentTime - lastCameraUpdate < frameInterval) {
            return true
        }
        
        // Skip if location hasn't changed significantly
        lastCameraPosition?.let { lastPos ->
            val distance = FloatArray(1)
            Location.distanceBetween(
                lastPos.latitude, lastPos.longitude,
                location.latitude, location.longitude,
                distance
            )
            
            if (distance[0] < CAMERA_UPDATE_THRESHOLD) {
                return true
            }
        }
        
        return false
    }
    
    private fun calculateOptimalZoom(speed: Float, accuracy: Float): Float {
        // Base zoom level on speed and accuracy
        val speedZoom = when {
            speed < 5f -> 18f      // Walking/stationary
            speed < 15f -> 17f     // City driving
            speed < 25f -> 16f     // Suburban driving
            speed < 35f -> 15f     // Highway driving
            else -> 14f            // High-speed highway
        }
        
        // Adjust for accuracy
        val accuracyAdjustment = when {
            accuracy < 5f -> 0.5f
            accuracy < 10f -> 0f
            accuracy < 20f -> -0.5f
            else -> -1f
        }
        
        return (speedZoom + accuracyAdjustment).coerceIn(12f, 20f)
    }
    
    private fun queueCameraUpdate(update: CameraUpdate) {
        // Remove lower priority updates if queue is full
        if (cameraUpdateQueue.size > 5) {
            cameraUpdateQueue.removeAll { it.priority == Priority.LOW }
        }
        
        cameraUpdateQueue.add(update)
        
        if (!isProcessingCameraUpdates) {
            processCameraUpdates()
        }
    }
    
    private fun processCameraUpdates() {
        if (cameraUpdateQueue.isEmpty()) {
            isProcessingCameraUpdates = false
            return
        }
        
        isProcessingCameraUpdates = true
        
        scope.launch {
            while (cameraUpdateQueue.isNotEmpty()) {
                val update = cameraUpdateQueue.removeAt(0)
                applyCameraUpdate(update)
                
                // Respect frame rate limit
                delay(frameInterval)
            }
            isProcessingCameraUpdates = false
        }
    }
    
    private suspend fun applyCameraUpdate(update: CameraUpdate) {
        withContext(Dispatchers.Main) {
            googleMap?.let { map ->
                val cameraPosition = CameraPosition.Builder()
                    .target(update.position)
                    .zoom(update.zoom)
                    .bearing(update.bearing)
                    .tilt(update.tilt)
                    .build()
                
                try {
                    if (update.animate && !isLowPowerMode) {
                        map.animateCamera(
                            CameraUpdateFactory.newCameraPosition(cameraPosition),
                            SMOOTH_ANIMATION_DURATION,
                            null
                        )
                    } else {
                        map.moveCamera(CameraUpdateFactory.newCameraPosition(cameraPosition))
                    }
                    
                    lastCameraUpdate = System.currentTimeMillis()
                    lastCameraPosition = update.position
                    currentZoomLevel = update.zoom
                    
                    // Update frame count for FPS tracking
                    frameCount++
                    
                } catch (e: Exception) {
                    android.util.Log.e(TAG, "Error updating camera", e)
                }
            }
        }
    }
    
    private fun startPerformanceMonitoring() {
        scope.launch {
            while (true) {
                delay(1000) // Check every second
                
                // Update FPS calculation
                val currentTime = System.currentTimeMillis()
                val timeDiff = currentTime - lastFPSCheck
                
                if (timeDiff >= 1000) {
                    actualFPS = (frameCount * 1000f) / timeDiff
                    frameCount = 0
                    lastFPSCheck = currentTime
                    
                    // Adjust performance based on actual FPS
                    adjustPerformanceSettings()
                }
                
                // Check battery level
                checkBatteryOptimization()
            }
        }
    }
    
    private fun adjustPerformanceSettings() {
        when {
            actualFPS < MIN_FPS -> {
                // Performance is poor, reduce quality
                if (targetFPS > MIN_FPS) {
                    targetFPS = max(MIN_FPS, targetFPS - 5)
                    frameInterval = 1000L / targetFPS
                    android.util.Log.w(TAG, "Reducing target FPS to $targetFPS due to poor performance")
                }
                
                // Disable animations if performance is very poor
                if (actualFPS < MIN_FPS * 0.8f) {
                    smoothAnimationsEnabled = false
                    android.util.Log.w(TAG, "Disabling smooth animations due to poor performance")
                }
            }
            
            actualFPS > targetFPS * 1.2f && targetFPS < MAX_FPS -> {
                // Performance is good, can increase quality
                targetFPS = min(MAX_FPS, targetFPS + 5)
                frameInterval = 1000L / targetFPS
                smoothAnimationsEnabled = true
                android.util.Log.i(TAG, "Increasing target FPS to $targetFPS due to good performance")
            }
        }
    }
    
    private fun checkBatteryOptimization() {
        if (!batteryOptimizationEnabled) return
        
        val batteryLevel = getBatteryLevel()
        val shouldEnableLowPower = batteryLevel < BATTERY_OPTIMIZATION_THRESHOLD || powerManager.isPowerSaveMode
        
        if (shouldEnableLowPower != isLowPowerMode) {
            isLowPowerMode = shouldEnableLowPower
            applyBatteryOptimizations()
            android.util.Log.i(TAG, "Low power mode: $isLowPowerMode (battery: $batteryLevel%)")
        }
    }
    
    private fun applyBatteryOptimizations() {
        if (isLowPowerMode) {
            // Reduce performance for battery saving
            targetFPS = MIN_FPS
            frameInterval = 1000L / targetFPS
            smoothAnimationsEnabled = false
            
            // Configure map for battery saving
            googleMap?.let { map ->
                map.isTrafficEnabled = false
                map.isBuildingsEnabled = false
            }
        } else {
            // Restore normal performance
            targetFPS = MAX_FPS
            frameInterval = 1000L / targetFPS
            smoothAnimationsEnabled = true
            
            // Restore map features
            googleMap?.let { map ->
                map.isBuildingsEnabled = true
            }
        }
    }
    
    private fun getBatteryLevel(): Int {
        return try {
            val batteryIntent = context.registerReceiver(null, 
                android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
            val level = batteryIntent?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = batteryIntent?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1) ?: -1
            
            if (level >= 0 && scale > 0) {
                (level * 100 / scale)
            } else {
                100 // Assume full battery if can't determine
            }
        } catch (e: Exception) {
            android.util.Log.e(TAG, "Error getting battery level", e)
            100
        }
    }
    
    fun setPerformanceMode(mode: PerformanceMode) {
        when (mode) {
            PerformanceMode.HIGH_PERFORMANCE -> {
                targetFPS = MAX_FPS
                smoothAnimationsEnabled = true
                batteryOptimizationEnabled = false
            }
            
            PerformanceMode.BALANCED -> {
                targetFPS = (MAX_FPS + MIN_FPS) / 2
                smoothAnimationsEnabled = true
                batteryOptimizationEnabled = true
            }
            
            PerformanceMode.BATTERY_SAVER -> {
                targetFPS = MIN_FPS
                smoothAnimationsEnabled = false
                batteryOptimizationEnabled = true
                isLowPowerMode = true
                applyBatteryOptimizations()
            }
        }
        
        frameInterval = 1000L / targetFPS
        android.util.Log.i(TAG, "Performance mode set to: $mode (FPS: $targetFPS)")
    }
    
    fun getCurrentPerformanceMetrics(): Map<String, Any> {
        return mapOf(
            "actualFPS" to actualFPS,
            "targetFPS" to targetFPS,
            "isLowPowerMode" to isLowPowerMode,
            "batteryLevel" to getBatteryLevel(),
            "smoothAnimations" to smoothAnimationsEnabled,
            "queueSize" to cameraUpdateQueue.size,
            "currentZoom" to currentZoomLevel
        )
    }
    
    fun cleanup() {
        scope.cancel()
        updateHandler.removeCallbacksAndMessages(null)
        cameraUpdateQueue.clear()
    }
    
    enum class PerformanceMode {
        HIGH_PERFORMANCE,
        BALANCED,
        BATTERY_SAVER
    }
}