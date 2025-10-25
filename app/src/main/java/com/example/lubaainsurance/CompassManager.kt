package com.example.lubaainsurance

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.*

/**
 * Compass manager that provides accurate compass bearing data
 * for map rotation compass correction functionality.
 */
class CompassManager(private val context: Context) : SensorEventListener {
    
    companion object {
        private const val TAG = "CompassManager"
        private const val ALPHA = 0.15f // Low-pass filter constant
        private const val COMPASS_UPDATE_THRESHOLD = 2.0f // Degrees
    }
    
    private val sensorManager: SensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accelerometer: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val magnetometer: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
    
    private val accelerometerReading = FloatArray(3)
    private val magnetometerReading = FloatArray(3)
    private val rotationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)
    
    private var currentBearing: Float = 0f
    private var lastBearing: Float = 0f
    private var isListening: Boolean = false
    
    // Callbacks
    interface CompassListener {
        fun onBearingChanged(bearing: Float, accuracy: Int)
        fun onCompassError(error: String)
    }
    
    private var compassListener: CompassListener? = null
    
    /**
     * Set compass listener for bearing updates
     */
    fun setCompassListener(listener: CompassListener) {
        this.compassListener = listener
    }
    
    /**
     * Start compass monitoring
     */
    fun startListening(): Boolean {
        if (isListening) return true
        
        val accelerometerAvailable = accelerometer?.let { sensor ->
            sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
        } ?: false
        
        val magnetometerAvailable = magnetometer?.let { sensor ->
            sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
        } ?: false
        
        isListening = accelerometerAvailable && magnetometerAvailable
        
        if (!isListening) {
            compassListener?.onCompassError("Compass sensors not available")
        }
        
        return isListening
    }
    
    /**
     * Stop compass monitoring
     */
    fun stopListening() {
        if (!isListening) return
        
        sensorManager.unregisterListener(this)
        isListening = false
    }
    
    /**
     * Get current compass bearing
     */
    fun getCurrentBearing(): Float = currentBearing
    
    /**
     * Check if compass is available
     */
    fun isCompassAvailable(): Boolean {
        return accelerometer != null && magnetometer != null
    }
    
    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                // Apply low-pass filter to reduce noise
                accelerometerReading[0] = ALPHA * accelerometerReading[0] + (1 - ALPHA) * event.values[0]
                accelerometerReading[1] = ALPHA * accelerometerReading[1] + (1 - ALPHA) * event.values[1]
                accelerometerReading[2] = ALPHA * accelerometerReading[2] + (1 - ALPHA) * event.values[2]
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                // Apply low-pass filter to reduce noise
                magnetometerReading[0] = ALPHA * magnetometerReading[0] + (1 - ALPHA) * event.values[0]
                magnetometerReading[1] = ALPHA * magnetometerReading[1] + (1 - ALPHA) * event.values[1]
                magnetometerReading[2] = ALPHA * magnetometerReading[2] + (1 - ALPHA) * event.values[2]
            }
        }
        
        updateBearing()
    }
    
    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {
        // Handle accuracy changes if needed
        when (sensor.type) {
            Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_MAGNETIC_FIELD -> {
                if (accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE) {
                    compassListener?.onCompassError("Compass accuracy unreliable")
                }
            }
        }
    }
    
    /**
     * Update bearing calculation
     */
    private fun updateBearing() {
        // Calculate rotation matrix
        val success = SensorManager.getRotationMatrix(
            rotationMatrix,
            null,
            accelerometerReading,
            magnetometerReading
        )
        
        if (success) {
            // Get orientation angles
            SensorManager.getOrientation(rotationMatrix, orientationAngles)
            
            // Convert azimuth from radians to degrees
            val azimuthRadians = orientationAngles[0]
            var azimuthDegrees = Math.toDegrees(azimuthRadians.toDouble()).toFloat()
            
            // Normalize to 0-360 degrees
            azimuthDegrees = (azimuthDegrees + 360) % 360
            
            // Check if bearing change is significant enough to update
            val bearingDifference = abs(azimuthDegrees - lastBearing)
            val normalizedDifference = minOf(bearingDifference, 360 - bearingDifference)
            
            if (normalizedDifference >= COMPASS_UPDATE_THRESHOLD) {
                currentBearing = azimuthDegrees
                lastBearing = azimuthDegrees
                
                // Notify listener
                compassListener?.onBearingChanged(currentBearing, SensorManager.SENSOR_STATUS_ACCURACY_HIGH)
            }
        }
    }
    
    /**
     * Calibrate compass (placeholder for future implementation)
     */
    fun calibrateCompass() {
        // Reset readings
        accelerometerReading.fill(0f)
        magnetometerReading.fill(0f)
        currentBearing = 0f
        lastBearing = 0f
    }
    
    /**
     * Get compass accuracy status
     */
    fun getAccuracyStatus(): String {
        return when {
            !isCompassAvailable() -> "Unavailable"
            !isListening -> "Not started"
            else -> "Normal"
        }
    }
}