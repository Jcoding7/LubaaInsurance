package com.example.lubaainsurance

import android.content.Context
import android.location.Location
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.*
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.*

/**
 * Real-time location manager that provides continuous position updates
 * with sub-500ms latency and 1Hz minimum frequency during motion
 */
class RealTimeLocationManager(
    private val context: Context,
    private val navigationSystem: NavigationSystem,
    private val highPrecisionProvider: HighPrecisionLocationProvider
) {
    
    companion object {
        private const val TAG = "RealTimeLocationManager"
        private const val MAX_LATENCY_MS = 500L
        private const val MIN_UPDATE_FREQUENCY_MS = 1000L
        private const val MOTION_UPDATE_FREQUENCY_MS = 250L
        private const val STATIONARY_UPDATE_FREQUENCY_MS = 5000L
        private const val LOCATION_BUFFER_SIZE = 10
    }
    
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val locationBuffer = ConcurrentLinkedQueue<TimestampedLocation>()
    private val updateHandler = Handler(Looper.getMainLooper())
    
    private var isActive = false
    private var isInMotion = false
    private var currentUpdateFrequency = MIN_UPDATE_FREQUENCY_MS
    private var lastUpdateTime = 0L
    private var lastProcessedLocation: Location? = null
    
    // Performance metrics
    private var totalUpdates = 0
    private var totalLatency = 0L
    private var maxLatency = 0L
    
    // Listeners
    private val listeners = mutableSetOf<RealTimeLocationListener>()
    
    interface RealTimeLocationListener {
        fun onRealTimeLocationUpdate(location: Location, latency: Long, frequency: Long)
        fun onPerformanceMetrics(avgLatency: Long, maxLatency: Long, updateRate: Float)
    }
    
    data class TimestampedLocation(
        val location: Location,
        val timestamp: Long,
        val accuracy: Float,
        val sources: List<String>
    )
    
    fun addListener(listener: RealTimeLocationListener) {
        listeners.add(listener)
    }
    
    fun removeListener(listener: RealTimeLocationListener) {
        listeners.remove(listener)
    }
    
    fun startRealTimeUpdates() {
        if (isActive) return
        
        isActive = true
        android.util.Log.d(TAG, "Starting real-time location updates")
        
        // Start location processing coroutine
        scope.launch {
            processLocationUpdates()
        }
        
        // Start performance monitoring
        scope.launch {
            monitorPerformance()
        }
        
        // Initialize with high-frequency updates
        setUpdateFrequency(MOTION_UPDATE_FREQUENCY_MS)
    }
    
    fun stopRealTimeUpdates() {
        if (!isActive) return
        
        isActive = false
        android.util.Log.d(TAG, "Stopping real-time location updates")
        
        scope.cancel()
        updateHandler.removeCallbacksAndMessages(null)
        locationBuffer.clear()
        
        // Reset metrics
        totalUpdates = 0
        totalLatency = 0L
        maxLatency = 0L
    }
    
    fun onMotionStateChanged(inMotion: Boolean) {
        if (isInMotion != inMotion) {
            isInMotion = inMotion
            
            val newFrequency = if (inMotion) {
                MOTION_UPDATE_FREQUENCY_MS
            } else {
                STATIONARY_UPDATE_FREQUENCY_MS
            }
            
            setUpdateFrequency(newFrequency)
            android.util.Log.d(TAG, "Motion state changed: $inMotion, frequency: ${newFrequency}ms")
        }
    }
    
    fun addLocationUpdate(location: Location, accuracy: Float, sources: List<String>) {
        if (!isActive) return
        
        val timestamp = System.currentTimeMillis()
        val timestampedLocation = TimestampedLocation(location, timestamp, accuracy, sources)
        
        // Add to buffer with size limit
        locationBuffer.offer(timestampedLocation)
        while (locationBuffer.size > LOCATION_BUFFER_SIZE) {
            locationBuffer.poll()
        }
        
        // Process immediately if latency requirements demand it
        val timeSinceLastUpdate = timestamp - lastUpdateTime
        if (timeSinceLastUpdate >= currentUpdateFrequency || 
            (isInMotion && timeSinceLastUpdate >= MOTION_UPDATE_FREQUENCY_MS)) {
            
            scope.launch {
                processLatestLocation()
            }
        }
    }
    
    private suspend fun processLocationUpdates() {
        while (isActive) {
            try {
                processLatestLocation()
                delay(currentUpdateFrequency / 2) // Check twice per update frequency
            } catch (e: Exception) {
                android.util.Log.e(TAG, "Error processing location updates", e)
                delay(1000) // Wait before retrying
            }
        }
    }
    
    private suspend fun processLatestLocation() {
        val location = locationBuffer.poll() ?: return
        
        val currentTime = System.currentTimeMillis()
        val latency = currentTime - location.timestamp
        
        // Skip if latency is too high (stale location)
        if (latency > MAX_LATENCY_MS * 2) {
            android.util.Log.w(TAG, "Skipping stale location with latency: ${latency}ms")
            return
        }
        
        // Apply smoothing and error correction
        val processedLocation = applyLocationSmoothing(location.location)
        
        // Update metrics
        updatePerformanceMetrics(latency)
        
        // Notify listeners
        withContext(Dispatchers.Main) {
            listeners.forEach { listener ->
                try {
                    listener.onRealTimeLocationUpdate(
                        processedLocation, 
                        latency, 
                        currentUpdateFrequency
                    )
                } catch (e: Exception) {
                    android.util.Log.e(TAG, "Error notifying listener", e)
                }
            }
        }
        
        lastProcessedLocation = processedLocation
        lastUpdateTime = currentTime
        
        android.util.Log.v(TAG, "Processed location update - Latency: ${latency}ms, Accuracy: ${location.accuracy}m")
    }
    
    private fun applyLocationSmoothing(newLocation: Location): Location {
        val lastLoc = lastProcessedLocation ?: return newLocation
        
        // Calculate distance and time difference
        val distance = lastLoc.distanceTo(newLocation)
        val timeDiff = (newLocation.time - lastLoc.time) / 1000.0 // seconds
        
        // Skip obviously erroneous locations
        if (timeDiff > 0 && distance / timeDiff > 150) { // > 540 km/h
            android.util.Log.w(TAG, "Skipping erroneous location: speed = ${distance/timeDiff} m/s")
            return lastLoc
        }
        
        // Apply simple smoothing for small movements
        if (distance < 5.0 && newLocation.accuracy > 10.0) {
            val smoothedLocation = Location(newLocation.provider)
            smoothedLocation.latitude = (lastLoc.latitude + newLocation.latitude) / 2.0
            smoothedLocation.longitude = (lastLoc.longitude + newLocation.longitude) / 2.0
            smoothedLocation.time = newLocation.time
            smoothedLocation.accuracy = min(lastLoc.accuracy, newLocation.accuracy)
            
            if (newLocation.hasSpeed()) smoothedLocation.speed = newLocation.speed
            if (newLocation.hasBearing()) smoothedLocation.bearing = newLocation.bearing
            if (newLocation.hasAltitude()) smoothedLocation.altitude = newLocation.altitude
            
            return smoothedLocation
        }
        
        return newLocation
    }
    
    private fun setUpdateFrequency(frequencyMs: Long) {
        currentUpdateFrequency = max(frequencyMs, MIN_UPDATE_FREQUENCY_MS)
        android.util.Log.d(TAG, "Update frequency set to: ${currentUpdateFrequency}ms")
    }
    
    private fun updatePerformanceMetrics(latency: Long) {
        totalUpdates++
        totalLatency += latency
        maxLatency = max(maxLatency, latency)
    }
    
    private suspend fun monitorPerformance() {
        while (isActive) {
            delay(10000) // Report every 10 seconds
            
            if (totalUpdates > 0) {
                val avgLatency = totalLatency / totalUpdates
                val updateRate = totalUpdates / 10.0f // updates per second over 10s window
                
                withContext(Dispatchers.Main) {
                    listeners.forEach { listener ->
                        try {
                            listener.onPerformanceMetrics(avgLatency, maxLatency, updateRate)
                        } catch (e: Exception) {
                            android.util.Log.e(TAG, "Error reporting performance metrics", e)
                        }
                    }
                }
                
                android.util.Log.i(TAG, "Performance - Avg Latency: ${avgLatency}ms, Max: ${maxLatency}ms, Rate: ${updateRate}/s")
                
                // Reset metrics for next window
                totalUpdates = 0
                totalLatency = 0L
                maxLatency = 0L
            }
        }
    }
    
    fun getCurrentMetrics(): Map<String, Any> {
        return mapOf(
            "isActive" to isActive,
            "isInMotion" to isInMotion,
            "updateFrequency" to currentUpdateFrequency,
            "bufferSize" to locationBuffer.size,
            "avgLatency" to if (totalUpdates > 0) totalLatency / totalUpdates else 0L,
            "maxLatency" to maxLatency,
            "totalUpdates" to totalUpdates
        )
    }
}