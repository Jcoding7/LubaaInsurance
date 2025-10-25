package com.example.lubaainsurance

import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.location.GnssMeasurementsEvent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telephony.CellInfo
import android.telephony.TelephonyManager
import android.util.Log
import com.google.android.gms.location.*
import kotlin.math.*

/**
 * High-precision location provider combining GPS, GLONASS, and cellular triangulation
 * Targets 3-meter accuracy under optimal conditions
 */
class HighPrecisionLocationProvider(private val context: Context) {

    companion object {
        private const val TAG = "HighPrecisionLocation"
        private const val MIN_ACCURACY_METERS = 3.0f
        private const val MAX_ACCURACY_METERS = 50.0f
        private const val LOCATION_TIMEOUT_MS = 30000L // 30 seconds
        private const val GNSS_MEASUREMENT_TIMEOUT = 10000L // 10 seconds
        private const val CELLULAR_WEIGHT = 0.1f // Lower weight for cellular data
        private const val GPS_WEIGHT = 0.7f
        private const val NETWORK_WEIGHT = 0.2f
    }

    private val fusedLocationClient = LocationServices.getFusedLocationProviderClient(context)
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val telephonyManager = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
    
    private var locationCallback: LocationCallback? = null
    private var precisionListener: PrecisionLocationListener? = null
    private val handler = Handler(Looper.getMainLooper())
    
    // Location fusion data
    private var lastGpsLocation: Location? = null
    private var lastNetworkLocation: Location? = null
    private var lastFusedLocation: Location? = null
    private var cellularLocationEstimate: Location? = null
    
    // Error correction
    private val locationHistory = mutableListOf<Location>()
    private val maxHistorySize = 10
    
    interface PrecisionLocationListener {
        fun onHighPrecisionLocation(location: Location, accuracy: Float, sources: List<String>)
        fun onAccuracyImproved(oldAccuracy: Float, newAccuracy: Float)
        fun onLocationSourcesChanged(availableSources: List<String>)
    }

    fun setPrecisionLocationListener(listener: PrecisionLocationListener) {
        this.precisionListener = listener
    }

    fun startHighPrecisionTracking() {
        android.util.Log.d(TAG, "Starting high-precision location tracking")
        
        // Configure high-precision location request
        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
            .setMinUpdateIntervalMillis(500L)
            .setMaxUpdateDelayMillis(2000L)
            .setWaitForAccurateLocation(true)
            .build()

        locationCallback = object : LocationCallback() {
            override fun onLocationResult(locationResult: LocationResult) {
                locationResult.locations.forEach { location ->
                    processLocationUpdate(location)
                }
            }

            override fun onLocationAvailability(availability: LocationAvailability) {
                android.util.Log.d(TAG, "Location availability: ${availability.isLocationAvailable}")
                updateAvailableSources()
            }
        }

        try {
            // Start fused location updates
            fusedLocationClient.requestLocationUpdates(
                locationRequest,
                locationCallback!!,
                Looper.getMainLooper()
            )
            
            // Start additional location sources
            startGnssTracking()
            startNetworkLocationTracking()
            startCellularLocationEstimation()
            
        } catch (e: SecurityException) {
            android.util.Log.e(TAG, "Location permission not granted", e)
        }
    }

    fun stopHighPrecisionTracking() {
        android.util.Log.d(TAG, "Stopping high-precision location tracking")
        
        locationCallback?.let { callback ->
            fusedLocationClient.removeLocationUpdates(callback)
        }
        
        stopGnssTracking()
        locationHistory.clear()
    }

    private fun startGnssTracking() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                // Enable GNSS measurements for enhanced accuracy
                locationManager.registerGnssMeasurementsCallback(
                    object : GnssMeasurementsEvent.Callback() {
                        override fun onGnssMeasurementsReceived(eventArgs: GnssMeasurementsEvent) {
                            processGnssMeasurements(eventArgs)
                        }
                    },
                    handler
                )
            } catch (e: SecurityException) {
                android.util.Log.w(TAG, "GNSS measurements not available", e)
            }
        }
    }

    private fun stopGnssTracking() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                locationManager.unregisterGnssMeasurementsCallback(
                    object : GnssMeasurementsEvent.Callback() {}
                )
            } catch (e: Exception) {
                android.util.Log.w(TAG, "Error stopping GNSS tracking", e)
            }
        }
    }

    private fun startNetworkLocationTracking() {
        // Network location is typically handled by FusedLocationProvider
        // but we can add additional network-based positioning here
    }

    private fun startCellularLocationEstimation() {
        try {
            // Get cellular tower information for triangulation
            val cellInfos = telephonyManager.allCellInfo
            if (cellInfos != null && cellInfos.isNotEmpty()) {
                estimateLocationFromCellTowers(cellInfos)
            }
        } catch (e: SecurityException) {
            android.util.Log.w(TAG, "Cellular location estimation not available", e)
        }
    }

    private fun processLocationUpdate(location: Location) {
        // Store location by provider type
        when (location.provider) {
            LocationManager.GPS_PROVIDER -> lastGpsLocation = location
            LocationManager.NETWORK_PROVIDER -> lastNetworkLocation = location
            "fused" -> lastFusedLocation = location
        }

        // Add to history for error correction
        addToLocationHistory(location)

        // Apply error correction and fusion
        val correctedLocation = applyErrorCorrection(location)
        val fusedLocation = fuseLocationSources(correctedLocation)

        // Check if we've achieved target accuracy
        if (fusedLocation.accuracy <= MIN_ACCURACY_METERS) {
            android.util.Log.d(TAG, "High precision achieved: ${fusedLocation.accuracy}m")
        }

        // Notify listener
        val sources = getActiveSources()
        precisionListener?.onHighPrecisionLocation(fusedLocation, fusedLocation.accuracy, sources)
    }

    private fun addToLocationHistory(location: Location) {
        locationHistory.add(location)
        if (locationHistory.size > maxHistorySize) {
            locationHistory.removeAt(0)
        }
    }

    private fun applyErrorCorrection(location: Location): Location {
        if (locationHistory.size < 3) {
            return location
        }

        val correctedLocation = Location(location)

        // Apply median filter to reduce noise
        val latitudes = locationHistory.map { it.latitude }.sorted()
        val longitudes = locationHistory.map { it.longitude }.sorted()
        
        val medianLat = latitudes[latitudes.size / 2]
        val medianLng = longitudes[longitudes.size / 2]

        // Weighted average with median filter
        val weight = 0.3f
        correctedLocation.latitude = location.latitude * (1 - weight) + medianLat * weight
        correctedLocation.longitude = location.longitude * (1 - weight) + medianLng * weight

        // Improve accuracy estimate based on consistency
        val consistency = calculateLocationConsistency()
        correctedLocation.accuracy = location.accuracy * (1 - consistency * 0.5f)

        return correctedLocation
    }

    private fun calculateLocationConsistency(): Float {
        if (locationHistory.size < 3) return 0f

        val recent = locationHistory.takeLast(3)
        val distances = mutableListOf<Float>()

        for (i in 0 until recent.size - 1) {
            distances.add(recent[i].distanceTo(recent[i + 1]))
        }

        val avgDistance = distances.average().toFloat()
        val maxConsistentDistance = 10f // meters

        return (maxConsistentDistance - avgDistance.coerceAtMost(maxConsistentDistance)) / maxConsistentDistance
    }

    private fun fuseLocationSources(primaryLocation: Location): Location {
        val fusedLocation = Location(primaryLocation)
        
        // Weighted fusion of available location sources
        var totalWeight = GPS_WEIGHT
        var weightedLat = primaryLocation.latitude * GPS_WEIGHT
        var weightedLng = primaryLocation.longitude * GPS_WEIGHT
        var weightedAccuracy = primaryLocation.accuracy * GPS_WEIGHT

        // Add network location if available and recent
        lastNetworkLocation?.let { networkLoc ->
            if (System.currentTimeMillis() - networkLoc.time < 10000) { // 10 seconds
                totalWeight += NETWORK_WEIGHT
                weightedLat += networkLoc.latitude * NETWORK_WEIGHT
                weightedLng += networkLoc.longitude * NETWORK_WEIGHT
                weightedAccuracy += networkLoc.accuracy * NETWORK_WEIGHT
            }
        }

        // Add cellular estimate if available
        cellularLocationEstimate?.let { cellLoc ->
            if (System.currentTimeMillis() - cellLoc.time < 30000) { // 30 seconds
                totalWeight += CELLULAR_WEIGHT
                weightedLat += cellLoc.latitude * CELLULAR_WEIGHT
                weightedLng += cellLoc.longitude * CELLULAR_WEIGHT
                weightedAccuracy += cellLoc.accuracy * CELLULAR_WEIGHT
            }
        }

        // Calculate weighted average
        fusedLocation.latitude = weightedLat / totalWeight
        fusedLocation.longitude = weightedLng / totalWeight
        fusedLocation.accuracy = weightedAccuracy / totalWeight

        return fusedLocation
    }

    private fun processGnssMeasurements(eventArgs: GnssMeasurementsEvent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val measurements = eventArgs.measurements
            
            // Count satellites and calculate DOP (Dilution of Precision)
            val satelliteCount = measurements.size
            val uniqueConstellations = mutableSetOf<Int>()
            measurements.forEach { uniqueConstellations.add(it.constellationType) }
            val constellationCount = uniqueConstellations.size
            
            android.util.Log.d(TAG, "GNSS: $satelliteCount satellites, constellations: $uniqueConstellations")
            
            // Use GNSS data to improve accuracy estimation
            // More satellites and diverse constellations = better accuracy
            val accuracyImprovement = calculateGnssAccuracyImprovement(satelliteCount, constellationCount)
            
            lastGpsLocation?.let { location ->
                val improvedLocation = Location(location)
                improvedLocation.accuracy = location.accuracy * accuracyImprovement
                
                if (improvedLocation.accuracy < location.accuracy) {
                    precisionListener?.onAccuracyImproved(location.accuracy, improvedLocation.accuracy)
                }
            }
        }
    }

    private fun calculateGnssAccuracyImprovement(satelliteCount: Int, constellationCount: Int): Float {
        // More satellites and constellations improve accuracy
        val satelliteFactor = (satelliteCount.coerceAtMost(20) / 20f) * 0.5f + 0.5f
        val constellationFactor = (constellationCount.coerceAtMost(4) / 4f) * 0.3f + 0.7f
        
        return satelliteFactor * constellationFactor
    }

    private fun estimateLocationFromCellTowers(cellInfos: List<CellInfo>) {
        // Simplified cellular triangulation
        // In a real implementation, this would use a database of cell tower locations
        
        if (cellInfos.size >= 3) {
            // Create a rough estimate based on serving cell
            val servingCell = cellInfos.firstOrNull { it.isRegistered }
            
            servingCell?.let { cell ->
                // This is a placeholder - real implementation would need cell tower database
                val estimatedLocation = Location("cellular")
                estimatedLocation.time = System.currentTimeMillis()
                estimatedLocation.accuracy = 500f // Cellular accuracy is typically poor
                
                cellularLocationEstimate = estimatedLocation
            }
        }
    }

    private fun getActiveSources(): List<String> {
        val sources = mutableListOf<String>()
        
        if (lastGpsLocation != null && System.currentTimeMillis() - lastGpsLocation!!.time < 10000) {
            sources.add("GPS")
        }
        if (lastNetworkLocation != null && System.currentTimeMillis() - lastNetworkLocation!!.time < 10000) {
            sources.add("Network")
        }
        if (cellularLocationEstimate != null && System.currentTimeMillis() - cellularLocationEstimate!!.time < 30000) {
            sources.add("Cellular")
        }
        
        return sources
    }

    private fun updateAvailableSources() {
        val sources = getActiveSources()
        precisionListener?.onLocationSourcesChanged(sources)
    }

    fun getCurrentAccuracy(): Float {
        return listOfNotNull(lastGpsLocation, lastNetworkLocation, lastFusedLocation)
            .minByOrNull { it.accuracy }?.accuracy ?: Float.MAX_VALUE
    }

    fun isHighPrecisionAvailable(): Boolean {
        return getCurrentAccuracy() <= MIN_ACCURACY_METERS
    }
}