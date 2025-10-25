package com.example.lubaainsurance

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.android.gms.location.*
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.model.LatLng
import kotlin.math.*

/**
 * Real-time navigation system with motion detection and high-precision tracking
 */
class NavigationSystem(
    private val context: Context,
    private val fusedLocationClient: FusedLocationProviderClient
) : SensorEventListener {

    companion object {
        private const val TAG = "NavigationSystem"
        private const val MOTION_THRESHOLD = 0.5f // m/s² for motion detection
        private const val SPEED_THRESHOLD = 1.0f // m/s minimum speed for navigation mode
        private const val UPDATE_INTERVAL_STATIONARY = 5000L // 5 seconds when stationary
        private const val UPDATE_INTERVAL_MOVING = 1000L // 1 second when moving
        private const val FASTEST_INTERVAL = 500L // 500ms fastest update
        private const val ACCURACY_THRESHOLD = 10.0f // meters
        private const val KALMAN_PROCESS_NOISE = 0.5f
        private const val KALMAN_MEASUREMENT_NOISE = 3.0f
    }

    // Sensor management
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyroscope = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val magnetometer = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    // Motion detection
    private var isInMotion = false
    private var lastAcceleration = FloatArray(3)
    private var lastGyroscope = FloatArray(3)
    private val motionHandler = Handler(Looper.getMainLooper())
    private var motionTimeout: Runnable? = null

    // Location tracking
    private var locationRequest: LocationRequest = createLocationRequest()
    private var locationCallback: LocationCallback? = null
    private var lastKnownLocation: Location? = null
    private var currentSpeed = 0f
    private var currentBearing = 0f

    // Kalman filter for position smoothing
    private var kalmanLatitude: KalmanFilter? = null
    private var kalmanLongitude: KalmanFilter? = null

    // Navigation state
    private var isNavigationActive = false
    private var navigationListener: NavigationListener? = null

    // Performance tracking
    private var lastUpdateTime = 0L
    private var updateCount = 0
    private var totalLatency = 0L

    interface NavigationListener {
        fun onLocationUpdate(location: Location, speed: Float, bearing: Float, accuracy: Float)
        fun onMotionStateChanged(inMotion: Boolean)
        fun onNavigationStateChanged(active: Boolean)
        fun onPerformanceUpdate(latency: Long, accuracy: Float)
    }

    fun setNavigationListener(listener: NavigationListener) {
        this.navigationListener = listener
    }

    fun startNavigation() {
        android.util.Log.d(TAG, "Starting navigation system")
        isNavigationActive = true
        
        // Initialize Kalman filters
        kalmanLatitude = KalmanFilter(KALMAN_PROCESS_NOISE, KALMAN_MEASUREMENT_NOISE)
        kalmanLongitude = KalmanFilter(KALMAN_PROCESS_NOISE, KALMAN_MEASUREMENT_NOISE)
        
        // Start sensor monitoring
        startSensorMonitoring()
        
        // Start location updates
        startLocationUpdates()
        
        navigationListener?.onNavigationStateChanged(true)
    }

    fun stopNavigation() {
        android.util.Log.d(TAG, "Stopping navigation system")
        isNavigationActive = false
        
        // Stop sensors
        stopSensorMonitoring()
        
        // Stop location updates
        stopLocationUpdates()
        
        navigationListener?.onNavigationStateChanged(false)
    }

    private fun startSensorMonitoring() {
        accelerometer?.let { sensor ->
            sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        }
        gyroscope?.let { sensor ->
            sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        }
        magnetometer?.let { sensor ->
            sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }

    private fun stopSensorMonitoring() {
        sensorManager.unregisterListener(this)
        motionTimeout?.let { motionHandler.removeCallbacks(it) }
    }

    private fun createLocationRequest(): LocationRequest {
        return LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, UPDATE_INTERVAL_MOVING)
            .setMinUpdateIntervalMillis(FASTEST_INTERVAL)
            .setMaxUpdateDelayMillis(UPDATE_INTERVAL_MOVING * 2)
            .build()
    }

    private fun updateLocationRequestForMotion(inMotion: Boolean) {
        val interval = if (inMotion) UPDATE_INTERVAL_MOVING else UPDATE_INTERVAL_STATIONARY
        locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, interval)
            .setMinUpdateIntervalMillis(FASTEST_INTERVAL)
            .setMaxUpdateDelayMillis(interval * 2)
            .build()
        
        // Restart location updates with new settings
        if (isNavigationActive) {
            stopLocationUpdates()
            startLocationUpdates()
        }
    }

    private fun startLocationUpdates() {
        locationCallback = object : LocationCallback() {
            override fun onLocationResult(locationResult: LocationResult) {
                val startTime = System.currentTimeMillis()
                
                locationResult.lastLocation?.let { location ->
                    processLocationUpdate(location)
                    
                    // Calculate latency
                    val latency = System.currentTimeMillis() - startTime
                    updateCount++
                    totalLatency += latency
                    
                    if (updateCount % 10 == 0) {
                        val avgLatency = totalLatency / updateCount
                        navigationListener?.onPerformanceUpdate(avgLatency, location.accuracy)
                    }
                }
            }
        }

        try {
            fusedLocationClient.requestLocationUpdates(
                locationRequest,
                locationCallback!!,
                Looper.getMainLooper()
            )
        } catch (e: SecurityException) {
            android.util.Log.e(TAG, "Location permission not granted", e)
        }
    }

    private fun stopLocationUpdates() {
        locationCallback?.let { callback ->
            fusedLocationClient.removeLocationUpdates(callback)
        }
    }

    private fun processLocationUpdate(location: Location) {
        val currentTime = System.currentTimeMillis()
        
        // Apply Kalman filtering for smoother positioning
        val filteredLocation = applyKalmanFilter(location)
        
        // Calculate speed and bearing
        lastKnownLocation?.let { lastLoc ->
            currentSpeed = filteredLocation.speed
            if (currentSpeed < SPEED_THRESHOLD) {
                // Calculate speed from distance if GPS speed is unreliable
                val distance = lastLoc.distanceTo(filteredLocation)
                val timeDiff = (currentTime - lastUpdateTime) / 1000f
                if (timeDiff > 0) {
                    currentSpeed = distance / timeDiff
                }
            }
            
            currentBearing = lastLoc.bearingTo(filteredLocation)
        }
        
        lastKnownLocation = filteredLocation
        lastUpdateTime = currentTime
        
        // Notify listener
        navigationListener?.onLocationUpdate(
            filteredLocation,
            currentSpeed,
            currentBearing,
            filteredLocation.accuracy
        )
    }

    private fun applyKalmanFilter(location: Location): Location {
        val filteredLocation = Location(location)
        
        kalmanLatitude?.let { filter ->
            val filteredLat = filter.update(location.latitude)
            filteredLocation.latitude = filteredLat
        }
        
        kalmanLongitude?.let { filter ->
            val filteredLng = filter.update(location.longitude)
            filteredLocation.longitude = filteredLng
        }
        
        return filteredLocation
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                processAccelerometerData(event.values)
            }
            Sensor.TYPE_GYROSCOPE -> {
                processGyroscopeData(event.values)
            }
        }
    }

    private fun processAccelerometerData(values: FloatArray) {
        // Calculate acceleration magnitude (excluding gravity)
        val acceleration = sqrt(
            (values[0] - lastAcceleration[0]).pow(2) +
            (values[1] - lastAcceleration[1]).pow(2) +
            (values[2] - lastAcceleration[2]).pow(2)
        )
        
        lastAcceleration = values.clone()
        
        // Detect motion based on acceleration threshold
        if (acceleration > MOTION_THRESHOLD) {
            setMotionState(true)
        } else {
            // Set timeout to detect when motion stops
            scheduleMotionTimeout()
        }
    }

    private fun processGyroscopeData(values: FloatArray) {
        // Calculate angular velocity magnitude
        val angularVelocity = sqrt(
            values[0].pow(2) + values[1].pow(2) + values[2].pow(2)
        )
        
        lastGyroscope = values.clone()
        
        // Additional motion detection from rotation
        if (angularVelocity > 0.1f) { // rad/s threshold
            setMotionState(true)
        }
    }

    private fun setMotionState(inMotion: Boolean) {
        if (this.isInMotion != inMotion) {
            this.isInMotion = inMotion
            android.util.Log.d(TAG, "Motion state changed: $inMotion")
            
            // Update location request frequency based on motion
            updateLocationRequestForMotion(inMotion)
            
            navigationListener?.onMotionStateChanged(inMotion)
        }
        
        // Cancel any pending motion timeout
        motionTimeout?.let { motionHandler.removeCallbacks(it) }
    }

    private fun scheduleMotionTimeout() {
        motionTimeout?.let { motionHandler.removeCallbacks(it) }
        motionTimeout = Runnable {
            setMotionState(false)
        }
        motionHandler.postDelayed(motionTimeout!!, 3000) // 3 seconds timeout
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // Handle sensor accuracy changes if needed
    }

    /**
     * Simple Kalman filter for location smoothing
     */
    private class KalmanFilter(
        private val processNoise: Float,
        private val measurementNoise: Float
    ) {
        private var estimate = 0.0
        private var errorCovariance = 1.0
        private var isInitialized = false

        fun update(measurement: Double): Double {
            if (!isInitialized) {
                estimate = measurement
                isInitialized = true
                return estimate
            }

            // Prediction step
            errorCovariance += processNoise

            // Update step
            val kalmanGain = errorCovariance / (errorCovariance + measurementNoise)
            estimate += kalmanGain * (measurement - estimate)
            errorCovariance *= (1 - kalmanGain)

            return estimate
        }
    }
}