package com.example.lubaainsurance

import android.location.Location
import android.util.Log
import kotlin.math.*

/**
 * Error correction algorithms for signal loss compensation and accuracy improvement
 */
class ErrorCorrectionAlgorithms {
    
    companion object {
        private const val TAG = "ErrorCorrectionAlgorithms"
        private const val MAX_INTERPOLATION_TIME_MS = 10000L // 10 seconds
        private const val MIN_ACCURACY_THRESHOLD = 50.0f // meters
        private const val OUTLIER_SPEED_THRESHOLD = 60.0 // m/s (216 km/h)
        private const val TUNNEL_DETECTION_ACCURACY = 100.0f // meters
        private const val DEAD_RECKONING_MAX_TIME = 30000L // 30 seconds
    }
    
    private val locationHistory = mutableListOf<TimestampedLocation>()
    private val kalmanFilter = KalmanLocationFilter()
    private var lastKnownGoodLocation: Location? = null
    private var signalLossStartTime = 0L
    private var isInTunnel = false
    
    data class TimestampedLocation(
        val location: Location,
        val timestamp: Long,
        val confidence: Float = 1.0f
    )
    
    data class CorrectedLocation(
        val location: Location,
        val confidence: Float,
        val correctionType: CorrectionType,
        val metadata: Map<String, Any> = emptyMap()
    )
    
    enum class CorrectionType {
        NONE,
        KALMAN_FILTERED,
        INTERPOLATED,
        DEAD_RECKONING,
        OUTLIER_REMOVED,
        TUNNEL_COMPENSATED
    }
    
    /**
     * Process incoming location with error correction
     */
    fun processLocation(location: Location, sensorData: Map<String, Float>? = null): CorrectedLocation {
        val timestamp = System.currentTimeMillis()
        val timestampedLocation = TimestampedLocation(location, timestamp)
        
        // Add to history with size limit
        locationHistory.add(timestampedLocation)
        if (locationHistory.size > 50) {
            locationHistory.removeAt(0)
        }
        
        // Detect signal quality issues
        val signalQuality = assessSignalQuality(location)
        
        return when {
            isOutlier(location) -> {
                android.util.Log.w(TAG, "Outlier detected, using last known good location")
                handleOutlier(location)
            }
            
            signalQuality.isInTunnel -> {
                android.util.Log.i(TAG, "Tunnel/bridge detected, using dead reckoning")
                handleTunnelNavigation(location, sensorData)
            }
            
            signalQuality.isLowAccuracy -> {
                android.util.Log.i(TAG, "Low accuracy signal, applying Kalman filter")
                applyKalmanFilter(location)
            }
            
            signalQuality.hasSignalLoss -> {
                android.util.Log.w(TAG, "Signal loss detected, interpolating position")
                handleSignalLoss(location)
            }
            
            else -> {
                // Good signal, update last known good location
                lastKnownGoodLocation = location
                signalLossStartTime = 0L
                isInTunnel = false
                
                // Still apply light Kalman filtering for smoothness
                applyKalmanFilter(location)
            }
        }
    }
    
    private fun assessSignalQuality(location: Location): SignalQuality {
        val hasSignalLoss = location.accuracy > MIN_ACCURACY_THRESHOLD * 2
        val isLowAccuracy = location.accuracy > MIN_ACCURACY_THRESHOLD
        val isInTunnelDetected = location.accuracy > TUNNEL_DETECTION_ACCURACY && 
                                 locationHistory.size > 3 &&
                                 isConsistentlyPoorSignal()
        
        return SignalQuality(hasSignalLoss, isLowAccuracy, isInTunnelDetected)
    }
    
    private fun isConsistentlyPoorSignal(): Boolean {
        if (locationHistory.size < 3) return false
        
        val recentLocations = locationHistory.takeLast(3)
        return recentLocations.all { it.location.accuracy > TUNNEL_DETECTION_ACCURACY }
    }
    
    private fun isOutlier(location: Location): Boolean {
        val lastLoc = locationHistory.lastOrNull()?.location ?: return false
        
        val distance = lastLoc.distanceTo(location)
        val timeDiff = (location.time - lastLoc.time) / 1000.0 // seconds
        
        if (timeDiff <= 0) return true
        
        val speed = distance / timeDiff
        return speed > OUTLIER_SPEED_THRESHOLD
    }
    
    private fun handleOutlier(location: Location): CorrectedLocation {
        val lastGood = lastKnownGoodLocation ?: location
        
        return CorrectedLocation(
            location = lastGood,
            confidence = 0.3f,
            correctionType = CorrectionType.OUTLIER_REMOVED,
            metadata = mapOf(
                "originalAccuracy" to location.accuracy,
                "reason" to "Speed outlier detected"
            )
        )
    }
    
    private fun applyKalmanFilter(location: Location): CorrectedLocation {
        val filtered = kalmanFilter.filter(location)
        
        return CorrectedLocation(
            location = filtered,
            confidence = calculateConfidence(location, filtered),
            correctionType = CorrectionType.KALMAN_FILTERED,
            metadata = mapOf(
                "originalAccuracy" to location.accuracy,
                "filteredAccuracy" to filtered.accuracy
            )
        )
    }
    
    private fun handleSignalLoss(location: Location): CorrectedLocation {
        if (signalLossStartTime == 0L) {
            signalLossStartTime = System.currentTimeMillis()
        }
        
        val timeSinceLoss = System.currentTimeMillis() - signalLossStartTime
        
        return if (timeSinceLoss < MAX_INTERPOLATION_TIME_MS && locationHistory.size >= 2) {
            interpolatePosition(location)
        } else {
            // Use current location with low confidence
            CorrectedLocation(
                location = location,
                confidence = 0.2f,
                correctionType = CorrectionType.NONE,
                metadata = mapOf("signalLossTime" to timeSinceLoss)
            )
        }
    }
    
    private fun interpolatePosition(currentLocation: Location): CorrectedLocation {
        if (locationHistory.size < 2) {
            return CorrectedLocation(currentLocation, 0.5f, CorrectionType.NONE)
        }
        
        val recent = locationHistory.takeLast(2)
        val loc1 = recent[0].location
        val loc2 = recent[1].location
        
        // Calculate velocity vector
        val timeDiff = (loc2.time - loc1.time) / 1000.0 // seconds
        if (timeDiff <= 0) {
            return CorrectedLocation(currentLocation, 0.5f, CorrectionType.NONE)
        }
        
        val deltaLat = loc2.latitude - loc1.latitude
        val deltaLng = loc2.longitude - loc1.longitude
        
        val velocityLat = deltaLat / timeDiff
        val velocityLng = deltaLng / timeDiff
        
        // Extrapolate position
        val currentTimeDiff = (currentLocation.time - loc2.time) / 1000.0
        val interpolatedLat = loc2.latitude + (velocityLat * currentTimeDiff)
        val interpolatedLng = loc2.longitude + (velocityLng * currentTimeDiff)
        
        val interpolatedLocation = Location(currentLocation.provider).apply {
            latitude = interpolatedLat
            longitude = interpolatedLng
            time = currentLocation.time
            accuracy = currentLocation.accuracy * 1.5f // Reduce confidence
            
            if (currentLocation.hasSpeed()) speed = currentLocation.speed
            if (currentLocation.hasBearing()) bearing = currentLocation.bearing
            if (currentLocation.hasAltitude()) altitude = currentLocation.altitude
        }
        
        return CorrectedLocation(
            location = interpolatedLocation,
            confidence = 0.7f,
            correctionType = CorrectionType.INTERPOLATED,
            metadata = mapOf(
                "velocityLat" to velocityLat,
                "velocityLng" to velocityLng,
                "extrapolationTime" to currentTimeDiff
            )
        )
    }
    
    private fun handleTunnelNavigation(location: Location, sensorData: Map<String, Float>?): CorrectedLocation {
        if (!isInTunnel) {
            isInTunnel = true
            lastKnownGoodLocation = locationHistory.lastOrNull { it.location.accuracy < TUNNEL_DETECTION_ACCURACY }?.location
        }
        
        return if (sensorData != null && lastKnownGoodLocation != null) {
            applyDeadReckoning(location, sensorData)
        } else {
            // Fallback to interpolation
            interpolatePosition(location)
        }
    }
    
    private fun applyDeadReckoning(location: Location, sensorData: Map<String, Float>): CorrectedLocation {
        val lastGood = lastKnownGoodLocation ?: return CorrectedLocation(location, 0.3f, CorrectionType.NONE)
        
        // Get sensor data
        val speed = sensorData["speed"] ?: 0f
        val heading = sensorData["heading"] ?: lastGood.bearing
        val timeDiff = (location.time - lastGood.time) / 1000.0 // seconds
        
        if (timeDiff > DEAD_RECKONING_MAX_TIME / 1000.0) {
            // Too much time has passed, use current location with low confidence
            return CorrectedLocation(location, 0.2f, CorrectionType.DEAD_RECKONING)
        }
        
        // Calculate new position using dead reckoning
        val distance = speed * timeDiff
        val headingRad = Math.toRadians(heading.toDouble())
        
        val deltaLat = distance * cos(headingRad) / 111320.0 // meters to degrees
        val deltaLng = distance * sin(headingRad) / (111320.0 * cos(Math.toRadians(lastGood.latitude)))
        
        val deadReckonedLocation = Location(location.provider).apply {
            latitude = lastGood.latitude + deltaLat
            longitude = lastGood.longitude + deltaLng
            time = location.time
            accuracy = min(location.accuracy, 20.0f) // Cap accuracy in tunnels
            this.speed = speed
            bearing = heading
            
            if (location.hasAltitude()) altitude = location.altitude
        }
        
        return CorrectedLocation(
            location = deadReckonedLocation,
            confidence = 0.6f,
            correctionType = CorrectionType.DEAD_RECKONING,
            metadata = mapOf(
                "distance" to distance,
                "heading" to heading,
                "timeDiff" to timeDiff
            )
        )
    }
    
    private fun calculateConfidence(original: Location, filtered: Location): Float {
        val accuracyFactor = min(1.0f, 10.0f / original.accuracy)
        val consistencyFactor = if (locationHistory.size > 2) {
            val recent = locationHistory.takeLast(3)
            val avgAccuracy = recent.map { it.location.accuracy }.average().toFloat()
            min(1.0f, 20.0f / avgAccuracy)
        } else {
            0.8f
        }
        
        return (accuracyFactor + consistencyFactor) / 2.0f
    }
    
    fun reset() {
        locationHistory.clear()
        kalmanFilter.reset()
        lastKnownGoodLocation = null
        signalLossStartTime = 0L
        isInTunnel = false
    }
    
    fun getLocationHistory(): List<TimestampedLocation> = locationHistory.toList()
    
    fun getCurrentState(): Map<String, Any> {
        return mapOf(
            "historySize" to locationHistory.size,
            "hasLastKnownGood" to (lastKnownGoodLocation != null),
            "isInTunnel" to isInTunnel,
            "signalLossTime" to if (signalLossStartTime > 0) System.currentTimeMillis() - signalLossStartTime else 0L
        )
    }
    
    private data class SignalQuality(
        val hasSignalLoss: Boolean,
        val isLowAccuracy: Boolean,
        val isInTunnel: Boolean
    )
}

/**
 * Simple Kalman filter for location smoothing
 */
class KalmanLocationFilter {
    private var isInitialized = false
    private var lastLocation: Location? = null
    private var lastTimestamp = 0L
    
    // Kalman filter parameters
    private var processNoise = 0.5f
    private var measurementNoise = 1.0f
    private var estimationError = 1.0f
    
    fun filter(location: Location): Location {
        if (!isInitialized) {
            isInitialized = true
            lastLocation = location
            lastTimestamp = location.time
            return location
        }
        
        val lastLoc = lastLocation ?: return location
        val timeDelta = (location.time - lastTimestamp) / 1000.0f // seconds
        
        if (timeDelta <= 0) return location
        
        // Predict step
        estimationError += processNoise * timeDelta
        
        // Update step
        val kalmanGain = estimationError / (estimationError + measurementNoise)
        
        val filteredLocation = Location(location.provider).apply {
            latitude = lastLoc.latitude + kalmanGain * (location.latitude - lastLoc.latitude)
            longitude = lastLoc.longitude + kalmanGain * (location.longitude - lastLoc.longitude)
            time = location.time
            accuracy = location.accuracy * (1 - kalmanGain) + lastLoc.accuracy * kalmanGain
            
            if (location.hasSpeed()) speed = location.speed
            if (location.hasBearing()) bearing = location.bearing
            if (location.hasAltitude()) {
                altitude = if (lastLoc.hasAltitude()) {
                    lastLoc.altitude + kalmanGain * (location.altitude - lastLoc.altitude)
                } else {
                    location.altitude
                }
            }
        }
        
        // Update estimation error
        estimationError *= (1 - kalmanGain)
        
        lastLocation = filteredLocation
        lastTimestamp = location.time
        
        return filteredLocation
    }
    
    fun reset() {
        isInitialized = false
        lastLocation = null
        lastTimestamp = 0L
        estimationError = 1.0f
    }
}