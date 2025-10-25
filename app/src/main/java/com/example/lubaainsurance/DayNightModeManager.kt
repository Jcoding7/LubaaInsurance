package com.example.lubaainsurance

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.util.Log
import androidx.appcompat.app.AppCompatDelegate
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.model.MapStyleOptions
import kotlinx.coroutines.*
import java.util.*

/**
 * Day/Night mode manager for optimal visibility in different lighting conditions
 */
class DayNightModeManager(
    private val context: Context
) : SensorEventListener {
    
    companion object {
        private const val TAG = "DayNightModeManager"
        private const val LIGHT_THRESHOLD_NIGHT = 10f // lux
        private const val LIGHT_THRESHOLD_DAY = 50f // lux
        private const val SUNSET_SUNRISE_BUFFER_MINUTES = 30
        private const val AUTO_SWITCH_DELAY_MS = 5000L // 5 seconds delay for auto-switching
    }
    
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT)
    
    private var googleMap: GoogleMap? = null
    private var currentMode = DisplayMode.AUTO
    private var currentTheme = Theme.DAY
    private var lastLightReading = 0f
    private var lastModeSwitch = 0L
    private var currentLocation: Location? = null
    
    // Listeners
    private val listeners = mutableSetOf<DayNightModeListener>()
    
    interface DayNightModeListener {
        fun onThemeChanged(theme: Theme, reason: SwitchReason)
        fun onModeChanged(mode: DisplayMode)
    }
    
    enum class DisplayMode {
        AUTO,      // Automatic based on sensors and time
        DAY,       // Force day mode
        NIGHT,     // Force night mode
        SYSTEM     // Follow system theme
    }
    
    enum class Theme {
        DAY,
        NIGHT
    }
    
    enum class SwitchReason {
        MANUAL,
        LIGHT_SENSOR,
        TIME_BASED,
        SYSTEM_SETTING,
        LOCATION_BASED
    }
    
    // Map styles for different themes
    private val dayMapStyle = """
        [
            {
                "featureType": "all",
                "stylers": [
                    { "saturation": -10 },
                    { "lightness": 10 }
                ]
            },
            {
                "featureType": "road",
                "stylers": [
                    { "color": "#ffffff" },
                    { "weight": 1.5 }
                ]
            },
            {
                "featureType": "water",
                "stylers": [
                    { "color": "#4285f4" }
                ]
            }
        ]
    """.trimIndent()
    
    private val nightMapStyle = """
        [
            {
                "featureType": "all",
                "elementType": "geometry",
                "stylers": [
                    { "color": "#242f3e" }
                ]
            },
            {
                "featureType": "all",
                "elementType": "labels.text.stroke",
                "stylers": [
                    { "color": "#242f3e" }
                ]
            },
            {
                "featureType": "all",
                "elementType": "labels.text.fill",
                "stylers": [
                    { "color": "#746855" }
                ]
            },
            {
                "featureType": "road",
                "elementType": "geometry",
                "stylers": [
                    { "color": "#38414e" }
                ]
            },
            {
                "featureType": "road",
                "elementType": "geometry.stroke",
                "stylers": [
                    { "color": "#212a37" }
                ]
            },
            {
                "featureType": "road",
                "elementType": "labels.text.fill",
                "stylers": [
                    { "color": "#9ca5b3" }
                ]
            },
            {
                "featureType": "road.highway",
                "elementType": "geometry",
                "stylers": [
                    { "color": "#746855" }
                ]
            },
            {
                "featureType": "road.highway",
                "elementType": "geometry.stroke",
                "stylers": [
                    { "color": "#1f2835" }
                ]
            },
            {
                "featureType": "road.highway",
                "elementType": "labels.text.fill",
                "stylers": [
                    { "color": "#f3d19c" }
                ]
            },
            {
                "featureType": "water",
                "elementType": "geometry",
                "stylers": [
                    { "color": "#17263c" }
                ]
            },
            {
                "featureType": "water",
                "elementType": "labels.text.fill",
                "stylers": [
                    { "color": "#515c6d" }
                ]
            },
            {
                "featureType": "water",
                "elementType": "labels.text.stroke",
                "stylers": [
                    { "color": "#17263c" }
                ]
            }
        ]
    """.trimIndent()
    
    fun initialize(map: GoogleMap, initialMode: DisplayMode = DisplayMode.AUTO) {
        googleMap = map
        currentMode = initialMode
        
        // Register light sensor if available
        lightSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
            android.util.Log.i(TAG, "Light sensor registered")
        } ?: android.util.Log.w(TAG, "Light sensor not available")
        
        // Apply initial theme
        applyInitialTheme()
        
        // Start monitoring for auto mode
        if (currentMode == DisplayMode.AUTO) {
            startAutoModeMonitoring()
        }
        
        android.util.Log.i(TAG, "Day/Night mode manager initialized with mode: $currentMode")
    }
    
    fun addListener(listener: DayNightModeListener) {
        listeners.add(listener)
    }
    
    fun removeListener(listener: DayNightModeListener) {
        listeners.remove(listener)
    }
    
    fun setDisplayMode(mode: DisplayMode) {
        if (currentMode == mode) return
        
        currentMode = mode
        
        when (mode) {
            DisplayMode.AUTO -> {
                startAutoModeMonitoring()
                determineThemeAutomatically()
            }
            DisplayMode.DAY -> {
                stopAutoModeMonitoring()
                switchToTheme(Theme.DAY, SwitchReason.MANUAL)
            }
            DisplayMode.NIGHT -> {
                stopAutoModeMonitoring()
                switchToTheme(Theme.NIGHT, SwitchReason.MANUAL)
            }
            DisplayMode.SYSTEM -> {
                stopAutoModeMonitoring()
                followSystemTheme()
            }
        }
        
        notifyModeChanged(mode)
        android.util.Log.i(TAG, "Display mode changed to: $mode")
    }
    
    fun updateLocation(location: Location) {
        currentLocation = location
        
        if (currentMode == DisplayMode.AUTO) {
            // Re-evaluate theme based on new location
            scope.launch {
                delay(1000) // Small delay to avoid frequent updates
                determineThemeAutomatically()
            }
        }
    }
    
    private fun applyInitialTheme() {
        val theme = when (currentMode) {
            DisplayMode.DAY -> Theme.DAY
            DisplayMode.NIGHT -> Theme.NIGHT
            DisplayMode.SYSTEM -> getSystemTheme()
            DisplayMode.AUTO -> determineInitialTheme()
        }
        
        switchToTheme(theme, SwitchReason.MANUAL)
    }
    
    private fun determineInitialTheme(): Theme {
        // Check light sensor first
        if (lastLightReading > 0) {
            return if (lastLightReading < LIGHT_THRESHOLD_NIGHT) Theme.NIGHT else Theme.DAY
        }
        
        // Fall back to time-based determination
        return if (isNightTime()) Theme.NIGHT else Theme.DAY
    }
    
    private fun startAutoModeMonitoring() {
        scope.launch {
            while (currentMode == DisplayMode.AUTO) {
                determineThemeAutomatically()
                delay(30000) // Check every 30 seconds
            }
        }
    }
    
    private fun stopAutoModeMonitoring() {
        // Coroutine will stop automatically when currentMode changes
    }
    
    private fun determineThemeAutomatically() {
        val newTheme = when {
            // Priority 1: Light sensor (if available and reliable)
            lightSensor != null && lastLightReading > 0 -> {
                if (lastLightReading < LIGHT_THRESHOLD_NIGHT) {
                    Theme.NIGHT
                } else if (lastLightReading > LIGHT_THRESHOLD_DAY) {
                    Theme.DAY
                } else {
                    currentTheme // Keep current if in transition zone
                }
            }
            
            // Priority 2: Location-based sunset/sunrise
            currentLocation != null -> {
                if (isNightTimeAtLocation(currentLocation!!)) Theme.NIGHT else Theme.DAY
            }
            
            // Priority 3: System time
            else -> {
                if (isNightTime()) Theme.NIGHT else Theme.DAY
            }
        }
        
        if (newTheme != currentTheme) {
            val reason = when {
                lightSensor != null && lastLightReading > 0 -> SwitchReason.LIGHT_SENSOR
                currentLocation != null -> SwitchReason.LOCATION_BASED
                else -> SwitchReason.TIME_BASED
            }
            
            switchToTheme(newTheme, reason)
        }
    }
    
    private fun followSystemTheme() {
        val systemTheme = getSystemTheme()
        switchToTheme(systemTheme, SwitchReason.SYSTEM_SETTING)
    }
    
    private fun getSystemTheme(): Theme {
        val nightModeFlags = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return when (nightModeFlags) {
            Configuration.UI_MODE_NIGHT_YES -> Theme.NIGHT
            Configuration.UI_MODE_NIGHT_NO -> Theme.DAY
            else -> if (isNightTime()) Theme.NIGHT else Theme.DAY
        }
    }
    
    private fun switchToTheme(theme: Theme, reason: SwitchReason) {
        if (currentTheme == theme) return
        
        // Prevent rapid switching
        val currentTime = System.currentTimeMillis()
        if (currentTime - lastModeSwitch < AUTO_SWITCH_DELAY_MS && reason != SwitchReason.MANUAL) {
            return
        }
        
        currentTheme = theme
        lastModeSwitch = currentTime
        
        // Apply theme to map
        applyMapTheme(theme)
        
        // Apply theme to system UI
        applySystemTheme(theme)
        
        // Notify listeners
        notifyThemeChanged(theme, reason)
        android.util.Log.i(TAG, "Theme switched to: $theme (reason: $reason)")
    }
    
    private fun applyMapTheme(theme: Theme) {
        googleMap?.let { map ->
            try {
                val styleOptions = when (theme) {
                    Theme.DAY -> MapStyleOptions(dayMapStyle)
                    Theme.NIGHT -> MapStyleOptions(nightMapStyle)
                }
                
                map.setMapStyle(styleOptions)
                
                // Adjust map UI for theme
                map.uiSettings.apply {
                    // Map controls are automatically themed by the system
                }
                
            } catch (e: Exception) {
            android.util.Log.e(TAG, "Error applying map theme", e)
        }
        }
    }
    
    private fun applySystemTheme(theme: Theme) {
        val nightMode = when (theme) {
            Theme.DAY -> AppCompatDelegate.MODE_NIGHT_NO
            Theme.NIGHT -> AppCompatDelegate.MODE_NIGHT_YES
        }
        
        // Only apply if different from current system setting
        if (AppCompatDelegate.getDefaultNightMode() != nightMode) {
            AppCompatDelegate.setDefaultNightMode(nightMode)
        }
    }
    
    private fun isNightTime(): Boolean {
        val calendar = Calendar.getInstance()
        val hour = calendar.get(Calendar.HOUR_OF_DAY)
        
        // Simple time-based check (6 PM to 6 AM)
        return hour < 6 || hour >= 18
    }
    
    private fun isNightTimeAtLocation(location: Location): Boolean {
        // This is a simplified implementation
        // In a real app, you'd use a library like SunriseSunsetCalculator
        // or call a web service to get accurate sunrise/sunset times
        
        val calendar = Calendar.getInstance()
        val hour = calendar.get(Calendar.HOUR_OF_DAY)
        val minute = calendar.get(Calendar.MINUTE)
        val totalMinutes = hour * 60 + minute
        
        // Rough approximation based on latitude
        val latitude = location.latitude
        val sunriseMinutes = when {
            latitude > 60 -> 480 // 8:00 AM (high latitude)
            latitude > 40 -> 420 // 7:00 AM (mid latitude)
            latitude > 20 -> 360 // 6:00 AM (low latitude)
            else -> 360 // 6:00 AM (equatorial)
        }
        
        val sunsetMinutes = when {
            latitude > 60 -> 1080 // 6:00 PM (high latitude)
            latitude > 40 -> 1140 // 7:00 PM (mid latitude)
            latitude > 20 -> 1080 // 6:00 PM (low latitude)
            else -> 1080 // 6:00 PM (equatorial)
        }
        
        // Add buffer time
        val nightStartMinutes = sunsetMinutes - SUNSET_SUNRISE_BUFFER_MINUTES
        val nightEndMinutes = sunriseMinutes + SUNSET_SUNRISE_BUFFER_MINUTES
        
        return totalMinutes < nightEndMinutes || totalMinutes > nightStartMinutes
    }
    
    private fun notifyThemeChanged(theme: Theme, reason: SwitchReason) {
        listeners.forEach { listener ->
            try {
                listener.onThemeChanged(theme, reason)
            } catch (e: Exception) {
            android.util.Log.e(TAG, "Error notifying theme change listener", e)
        }
        }
    }
    
    private fun notifyModeChanged(mode: DisplayMode) {
        listeners.forEach { listener ->
            try {
                listener.onModeChanged(mode)
            } catch (e: Exception) {
            android.util.Log.e(TAG, "Error notifying mode change listener", e)
        }
        }
    }
    
    // SensorEventListener implementation
    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type == Sensor.TYPE_LIGHT) {
            lastLightReading = event.values[0]
            
            if (currentMode == DisplayMode.AUTO) {
                // Determine if we should switch themes based on light level
                val shouldBeNight = lastLightReading < LIGHT_THRESHOLD_NIGHT
                val shouldBeDay = lastLightReading > LIGHT_THRESHOLD_DAY
                
                when {
                    shouldBeNight && currentTheme == Theme.DAY -> {
                        switchToTheme(Theme.NIGHT, SwitchReason.LIGHT_SENSOR)
                    }
                    shouldBeDay && currentTheme == Theme.NIGHT -> {
                        switchToTheme(Theme.DAY, SwitchReason.LIGHT_SENSOR)
                    }
                }
            }
            
            android.util.Log.v(TAG, "Light sensor reading: ${lastLightReading} lux")
        }
    }
    
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        android.util.Log.d(TAG, "Light sensor accuracy changed: $accuracy")
    }
    
    fun getCurrentTheme(): Theme = currentTheme
    
    fun getCurrentMode(): DisplayMode = currentMode
    
    fun getCurrentLightLevel(): Float = lastLightReading
    
    fun getThemeColors(): Map<String, Int> {
        return when (currentTheme) {
            Theme.DAY -> mapOf(
                "primary" to Color.parseColor("#1976D2"),
                "primaryVariant" to Color.parseColor("#1565C0"),
                "secondary" to Color.parseColor("#03DAC6"),
                "background" to Color.parseColor("#FFFFFF"),
                "surface" to Color.parseColor("#FFFFFF"),
                "onPrimary" to Color.parseColor("#FFFFFF"),
                "onSecondary" to Color.parseColor("#000000"),
                "onBackground" to Color.parseColor("#000000"),
                "onSurface" to Color.parseColor("#000000")
            )
            Theme.NIGHT -> mapOf(
                "primary" to Color.parseColor("#BB86FC"),
                "primaryVariant" to Color.parseColor("#3700B3"),
                "secondary" to Color.parseColor("#03DAC6"),
                "background" to Color.parseColor("#121212"),
                "surface" to Color.parseColor("#1E1E1E"),
                "onPrimary" to Color.parseColor("#000000"),
                "onSecondary" to Color.parseColor("#000000"),
                "onBackground" to Color.parseColor("#FFFFFF"),
                "onSurface" to Color.parseColor("#FFFFFF")
            )
        }
    }
    
    fun cleanup() {
        scope.cancel()
        lightSensor?.let {
            sensorManager.unregisterListener(this)
        }
        listeners.clear()
    }
}