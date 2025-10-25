package com.example.lubaainsurance

import android.animation.ValueAnimator
import android.location.Location
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.animation.DecelerateInterpolator
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import kotlin.math.*

/**
 * Enhanced map rotation manager that provides smooth, real-time map rotation
 * with proper orientation synchronization and performance optimization.
 */
class MapRotationManager {
    
    companion object {
        private const val TAG = "MapRotationManager"
        private const val ROTATION_THRESHOLD_DEGREES = 5.0f
        private const val ANIMATION_DURATION_MS = 300L
        private const val MAX_ANIMATION_DURATION_MS = 1000L
        private const val MIN_SPEED_FOR_ROTATION = 0.5f // m/s
        private const val COMPASS_CORRECTION_THRESHOLD = 10.0f
        private const val BEARING_SMOOTHING_FACTOR = 0.3f
        private const val TARGET_FPS = 60
        private const val FRAME_TIME_MS = 1000L / TARGET_FPS
    }
    
    private var googleMap: GoogleMap? = null
    private var currentBearing: Float = 0f
    private var targetBearing: Float = 0f
    private var lastBearing: Float = 0f
    private var smoothedBearing: Float = 0f
    private var lastRotationTime: Long = 0L
    
    private var isAnimating: Boolean = false
    
    // Performance optimization - background thread for calculations
    private val calculationThread: HandlerThread = HandlerThread("MapRotationCalculation")
    private val calculationHandler: Handler
    private val mainHandler: Handler = Handler(Looper.getMainLooper())
    
    // Animation system
    private var rotationAnimator: ValueAnimator? = null
    
    // Rotation state tracking
    private var lastLocation: Location? = null
    private var rotationHistory: MutableList<Float> = mutableListOf()
    private val maxHistorySize = 5
    
    // Compass integration
    private var compassBearing: Float = 0f
    private var lastCompassUpdate: Long = 0L
    private val compassUpdateThreshold = 100L // 100ms minimum between compass updates
    private var useCompassCorrection: Boolean = true
    
    // Callbacks
    interface RotationListener {
        fun onRotationUpdate(bearing: Float, isSmooth: Boolean)
        fun onRotationError(error: String)
    }
    
    private var rotationListener: RotationListener? = null
    
    init {
        calculationThread.start()
        calculationHandler = Handler(calculationThread.looper)
    }
    
    /**
     * Initialize the rotation manager with a Google Map instance
     */
    fun initialize(map: GoogleMap) {
        this.googleMap = map
        currentBearing = 0f
        targetBearing = 0f
        lastBearing = 0f
        smoothedBearing = 0f
    }
    
    /**
     * Set rotation listener for callbacks
     */
    fun setRotationListener(listener: RotationListener) {
        this.rotationListener = listener
    }
    
    /**
     * Update map rotation based on location data
     */
    fun updateRotation(currentLocation: Location, speed: Float) {
        // Check if thread is still alive before posting
        if (calculationThread.isAlive && !calculationThread.isInterrupted) {
            try {
                calculationHandler.post {
                    try {
                        calculateAndApplyRotation(currentLocation, speed)
                    } catch (e: Exception) {
                        // Check if main thread is available before posting
                        if (Looper.getMainLooper().thread.isAlive) {
                            mainHandler.post {
                                rotationListener?.onRotationError("Rotation calculation error: ${e.message}")
                            }
                        }
                    }
                }
            } catch (e: IllegalStateException) {
                // Handler thread is dead, ignore the update
                android.util.Log.w(TAG, "Cannot update rotation: Handler thread is dead")
            }
        }
    }
    
    /**
     * Update compass bearing for rotation correction
     */
    fun updateCompassBearing(bearing: Float) {
        val currentTime = System.currentTimeMillis()
        if (currentTime - lastCompassUpdate >= compassUpdateThreshold) {
            compassBearing = normalizeBearing(bearing)
            lastCompassUpdate = currentTime
            
            // Check if thread is still alive before posting
            if (calculationThread.isAlive && !calculationThread.isInterrupted) {
                try {
                    calculationHandler.post {
                        // Apply compass correction if enabled
                        if (useCompassCorrection) {
                            // Update smoothed bearing with compass correction
                            smoothedBearing = applyCompassCorrection(smoothedBearing)
                        }
                    }
                } catch (e: IllegalStateException) {
                    android.util.Log.w(TAG, "Cannot update compass bearing: Handler thread is dead")
                }
            }
        }
    }
    
    /**
     * Enable or disable compass correction
     */
    fun setCompassCorrectionEnabled(enabled: Boolean) {
        useCompassCorrection = enabled
    }
    
    /**
     * Calculate and apply rotation on background thread
     */
    private fun calculateAndApplyRotation(currentLocation: Location, speed: Float) {
        val currentTime = System.currentTimeMillis()
        
        // Skip rotation if speed is too low (stationary)
        if (speed < MIN_SPEED_FOR_ROTATION) {
            return
        }
        
        // Calculate bearing from movement
        val movementBearing = calculateMovementBearing(currentLocation)
        if (movementBearing == null) {
            lastLocation = currentLocation
            return
        }
        
        // Apply compass correction if enabled
        val correctedBearing = if (useCompassCorrection) {
            applyCompassCorrection(movementBearing)
        } else {
            movementBearing
        }
        
        // Normalize bearing to 0-360 range
        val normalizedBearing = normalizeBearing(correctedBearing)
        
        // Apply smoothing
        val smoothedBearing = applySmoothingFilter(normalizedBearing)
        
        // Check if rotation threshold is met
        val bearingDifference = calculateBearingDifference(currentBearing, smoothedBearing)
        
        if (abs(bearingDifference) >= ROTATION_THRESHOLD_DEGREES) {
            // Update rotation history
            updateRotationHistory(smoothedBearing)
            
            // Apply rotation on main thread
            mainHandler.post {
                applyRotationToMap(smoothedBearing, currentLocation, speed)
            }
        }
        
        lastLocation = currentLocation
        lastRotationTime = currentTime
    }
    
    /**
     * Calculate bearing from location movement with GPS and compass integration
     */
    private fun calculateMovementBearing(currentLocation: Location): Float? {
        val prevLocation = lastLocation ?: return null
        
        return try {
            // Calculate bearing from GPS movement
            val gpsBearing = prevLocation.bearingTo(currentLocation)
            
            // Apply compass correction for stationary or low-speed scenarios
            val correctedBearing = if (currentLocation.speed < 2.0f && compassBearing != 0f) {
                // Use compass bearing when moving slowly or stationary
                compassBearing
            } else {
                // Use GPS bearing for normal movement, with compass as fallback
                if (gpsBearing != 0f) gpsBearing else compassBearing
            }
            
            correctedBearing
        } catch (e: Exception) {
            null
        }
    }
    
    /**
     * Apply compass correction to movement bearing
     */
    private fun applyCompassCorrection(movementBearing: Float): Float {
        val bearingDiff = calculateBearingDifference(movementBearing, compassBearing)
        
        return if (abs(bearingDiff) <= COMPASS_CORRECTION_THRESHOLD) {
            // Use compass bearing for small differences
            compassBearing
        } else {
            // Use movement bearing for large differences (compass might be inaccurate)
            movementBearing
        }
    }
    
    /**
     * Apply smoothing filter to reduce jitter
     */
    private fun applySmoothingFilter(newBearing: Float): Float {
        if (smoothedBearing == 0f) {
            smoothedBearing = newBearing
            return newBearing
        }
        
        val bearingDiff = calculateBearingDifference(smoothedBearing, newBearing)
        smoothedBearing = normalizeBearing(smoothedBearing + bearingDiff * BEARING_SMOOTHING_FACTOR)
        
        return smoothedBearing
    }
    
    /**
     * Update rotation history for trend analysis
     */
    private fun updateRotationHistory(bearing: Float) {
        rotationHistory.add(bearing)
        if (rotationHistory.size > maxHistorySize) {
            rotationHistory.removeAt(0)
        }
    }
    
    /**
     * Apply rotation to map with smooth animation
     */
    private fun applyRotationToMap(targetBearing: Float, location: Location, speed: Float) {
        val map = googleMap ?: return
        
        // Cancel any existing animation
        rotationAnimator?.cancel()
        
        this.targetBearing = targetBearing
        val startBearing = currentBearing
        
        // Calculate animation duration based on bearing difference
        val bearingDiff = abs(calculateBearingDifference(startBearing, targetBearing))
        val animationDuration = calculateAnimationDuration(bearingDiff)
        
        // Create smooth rotation animation
        rotationAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = animationDuration
            interpolator = DecelerateInterpolator()
            
            addUpdateListener { animator ->
                val progress = animator.animatedValue as Float
                val interpolatedBearing = interpolateBearing(startBearing, targetBearing, progress)
                
                // Update camera position
                updateCameraPosition(map, location, interpolatedBearing, speed)
                
                currentBearing = interpolatedBearing
                
                // Notify listener
                rotationListener?.onRotationUpdate(interpolatedBearing, true)
            }
            
            start()
        }
        
        isAnimating = true
        
        // Set animation end callback
        rotationAnimator?.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                isAnimating = false
                currentBearing = targetBearing
            }
        })
    }
    
    /**
     * Update camera position with new bearing
     */
    private fun updateCameraPosition(map: GoogleMap, location: Location, bearing: Float, speed: Float) {
        val latLng = LatLng(location.latitude, location.longitude)
        val zoom = if (speed > 1.5f) 17f else 15f
        
        val cameraPosition = CameraPosition.Builder()
            .target(latLng)
            .zoom(zoom)
            .tilt(45f)
            .bearing(bearing)
            .build()
        
        map.moveCamera(CameraUpdateFactory.newCameraPosition(cameraPosition))
    }
    
    /**
     * Calculate animation duration based on bearing difference
     */
    private fun calculateAnimationDuration(bearingDifference: Float): Long {
        val baseDuration = ANIMATION_DURATION_MS
        val scaleFactor = (bearingDifference / 180f).coerceIn(0.2f, 1.0f)
        return (baseDuration * scaleFactor).toLong().coerceAtMost(MAX_ANIMATION_DURATION_MS)
    }
    
    /**
     * Interpolate between two bearings considering circular nature
     */
    private fun interpolateBearing(startBearing: Float, endBearing: Float, progress: Float): Float {
        val diff = calculateBearingDifference(startBearing, endBearing)
        return normalizeBearing(startBearing + diff * progress)
    }
    
    /**
     * Calculate the shortest difference between two bearings
     */
    private fun calculateBearingDifference(bearing1: Float, bearing2: Float): Float {
        var diff = bearing2 - bearing1
        
        // Normalize to [-180, 180] range for shortest path
        while (diff > 180f) diff -= 360f
        while (diff < -180f) diff += 360f
        
        return diff
    }
    
    /**
     * Normalize bearing to 0-360 degree range
     */
    private fun normalizeBearing(bearing: Float): Float {
        var normalized = bearing % 360f
        if (normalized < 0f) normalized += 360f
        return normalized
    }
    
    /**
     * Validate orientation to prevent upside-down display
     */
    private fun validateOrientation(bearing: Float): Float {
        val normalized = normalizeBearing(bearing)
        
        // Check if bearing would result in upside-down orientation
        // This is a simplified check - in practice, you might want more sophisticated logic
        return if (normalized > 90f && normalized < 270f) {
            // Adjust bearing to prevent upside-down orientation
            if (normalized < 180f) 90f else 270f
        } else {
            normalized
        }
    }
    
    /**
     * Force immediate rotation without animation
     */
    fun setImmediateRotation(bearing: Float) {
        val map = googleMap ?: return
        val normalizedBearing = normalizeBearing(bearing)
        
        currentBearing = normalizedBearing
        targetBearing = normalizedBearing
        smoothedBearing = normalizedBearing
        
        rotationListener?.onRotationUpdate(normalizedBearing, false)
    }
    
    /**
     * Get current bearing
     */
    fun getCurrentBearing(): Float = currentBearing
    
    /**
     * Check if rotation animation is in progress
     */
    fun isRotating(): Boolean = isAnimating
    
    /**
     * Reset rotation state
     */
    fun reset() {
        rotationAnimator?.cancel()
        currentBearing = 0f
        targetBearing = 0f
        lastBearing = 0f
        smoothedBearing = 0f
        isAnimating = false
        rotationHistory.clear()
        lastLocation = null
    }
    
    /**
     * Clean up resources
     */
    fun destroy() {
        rotationAnimator?.cancel()
        rotationAnimator = null
        
        // Clear handlers before quitting thread
        calculationHandler.removeCallbacksAndMessages(null)
        mainHandler.removeCallbacksAndMessages(null)
        
        calculationThread.quitSafely()
        rotationListener = null
        googleMap = null
        
        // Clear collections
        rotationHistory.clear()
    }
    
    /**
     * Get rotation performance metrics
     */
    fun getPerformanceMetrics(): Map<String, Any> {
        return mapOf(
            "currentBearing" to currentBearing,
            "targetBearing" to targetBearing,
            "isAnimating" to isAnimating,
            "rotationHistorySize" to rotationHistory.size,
            "lastRotationTime" to lastRotationTime
        )
    }
}