package com.example.lubaainsurance

import android.Manifest
import android.content.IntentSender
import android.content.pm.PackageManager
import android.location.Location
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.util.Log
import android.view.View
import android.widget.TextView
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import com.google.android.gms.location.*
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.OnMapReadyCallback
import com.google.android.gms.maps.SupportMapFragment
import com.google.android.gms.maps.model.*
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.card.MaterialCardView
import kotlin.math.*

// Missing navigation system imports
import com.example.lubaainsurance.NavigationSystem
import com.example.lubaainsurance.HighPrecisionLocationProvider
import com.example.lubaainsurance.RealTimeLocationManager
import com.example.lubaainsurance.ErrorCorrectionAlgorithms
import com.example.lubaainsurance.PerformanceOptimizer
import com.example.lubaainsurance.DayNightModeManager

class MainActivity : AppCompatActivity(), OnMapReadyCallback, NavigationSystem.NavigationListener {

    companion object {
        private const val TAG = "MainActivity"
    }

    // Additional navigation components
    private lateinit var realTimeLocationManager: RealTimeLocationManager
    private lateinit var errorCorrectionAlgorithms: ErrorCorrectionAlgorithms
    private lateinit var performanceOptimizer: PerformanceOptimizer
    private lateinit var dayNightModeManager: DayNightModeManager

    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private lateinit var settingsClient: SettingsClient
    private var locationRequest: LocationRequest = buildLocationRequest()
    private lateinit var locationCallback: LocationCallback

    private var googleMap: GoogleMap? = null
    private var userMarker: Marker? = null
    private var accuracyCircle: Circle? = null
    // Route polyline to visualize movement (persists for offline viewing)
    private var routePolyline: Polyline? = null
    private val routePoints: MutableList<LatLng> = mutableListOf()

    private var tracking: Boolean = true
    private var follow: Boolean = true
    private var highAccuracy: Boolean = false
    private var updateIntervalMs: Long = 1000L // Increased to 1Hz for navigation
    private var minUpdateIntervalMs: Long = 500L // Reduced for better responsiveness

    private var lastLocation: Location? = null
    private var lastUpdateTime: Long = 0L

    // Navigation System Components
    private lateinit var navigationSystem: NavigationSystem
    private lateinit var highPrecisionLocationProvider: HighPrecisionLocationProvider
    private lateinit var mapRotationManager: MapRotationManager
    private lateinit var compassManager: CompassManager

    // UI Components
    private lateinit var tvOffline: TextView
    private lateinit var fabMyLocation: FloatingActionButton
    private lateinit var fabSettings: FloatingActionButton
    private lateinit var fabTrackingToggle: FloatingActionButton
    
    // Navigation UI Components
    private lateinit var navigationPanel: MaterialCardView
    private lateinit var tvSpeed: TextView
    private lateinit var tvHeading: TextView
    private lateinit var tvAccuracy: TextView
    private lateinit var tvNavigationStatus: TextView
    private lateinit var tvLocationSources: TextView
    private lateinit var ivNavigationStatus: ImageView
    private lateinit var motionIndicator: MaterialCardView
    private lateinit var tvMotionStatus: TextView
    private lateinit var ivMotionIcon: ImageView

    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var trafficEnabled: Boolean = false

    // Navigation state
    private var isNavigationActive: Boolean = false
    private var currentSpeed: Float = 0f
    private var currentHeading: Float = 0f
    private var currentAccuracy: Float = 0f
    private var isInMotion: Boolean = false

    private val statusHandler = android.os.Handler(Looper.getMainLooper())
    private val statusRunnable = object : Runnable {
        override fun run() {
            val currentTime = System.currentTimeMillis()
            if (tracking && (currentTime - lastUpdateTime) > 30000L) {
                updateNavigationStatus("Signal Lost", false)
            }
            statusHandler.postDelayed(this, 5000L)
        }
    }

    private val locationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val fineGranted = result[Manifest.permission.ACCESS_FINE_LOCATION] ?: false
            val coarseGranted = result[Manifest.permission.ACCESS_COARSE_LOCATION] ?: false
            if (fineGranted || coarseGranted) {
                enableMyLocation()
                ensureLocationSettingsAndStartUpdates()
            } else {
                // Note: Status message removed as UI element no longer exists
            }
        }

    private val resolutionForResultLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
            if (res.resultCode == RESULT_OK) {
                startLocationUpdates()
            } else {
                // Note: Status message removed as UI element no longer exists
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        settingsClient = LocationServices.getSettingsClient(this)

        // Initialize UI components
        initializeUIComponents()

        // Initialize navigation systems
        initializeNavigationSystems()

        // Load traffic preference
        loadTrafficPreference()

        setupMapFragment()
        setupLocationCallback()
        setupUiControls()
        observeNetworkConnectivity()

        // Load any persisted route points
        loadRoutePoints()
        // Start periodic status checks (e.g., GPS signal loss)
        statusHandler.postDelayed(statusRunnable, 5000L)
    }

    private fun initializeUIComponents() {
        tvOffline = findViewById(R.id.tvOffline)
        fabMyLocation = findViewById(R.id.fabMyLocation)
        fabSettings = findViewById(R.id.fabSettings)
        fabTrackingToggle = findViewById(R.id.fabTrackingToggle)
        
        // Navigation UI components
        navigationPanel = findViewById(R.id.navigationPanel)
        tvSpeed = findViewById(R.id.tvSpeed)
        tvHeading = findViewById(R.id.tvHeading)
        tvAccuracy = findViewById(R.id.tvAccuracy)
        tvNavigationStatus = findViewById(R.id.tvNavigationStatus)
        tvLocationSources = findViewById(R.id.tvLocationSources)
        ivNavigationStatus = findViewById(R.id.ivNavigationStatus)
        motionIndicator = findViewById(R.id.motionIndicator)
        tvMotionStatus = findViewById(R.id.tvMotionStatus)
        ivMotionIcon = findViewById(R.id.ivMotionIcon)
    }

    private fun initializeNavigationSystems() {
        try {
            // Initialize navigation system with null check
            if (::fusedLocationClient.isInitialized) {
                navigationSystem = NavigationSystem(this, fusedLocationClient)
                navigationSystem.setNavigationListener(this)
            } else {
                throw IllegalStateException("FusedLocationClient not initialized")
            }

            // Initialize high precision location provider
            highPrecisionLocationProvider = HighPrecisionLocationProvider(this)

            // Initialize real-time location manager
            realTimeLocationManager = RealTimeLocationManager(this, navigationSystem, highPrecisionLocationProvider)

            // Initialize error correction algorithms
            errorCorrectionAlgorithms = ErrorCorrectionAlgorithms()

            // Initialize performance optimizer
            performanceOptimizer = PerformanceOptimizer(this)

            // Initialize day/night mode manager
            dayNightModeManager = DayNightModeManager(this)

            // Initialize map rotation manager
            mapRotationManager = MapRotationManager()
            mapRotationManager.setRotationListener(object : MapRotationManager.RotationListener {
                override fun onRotationUpdate(bearing: Float, isSmooth: Boolean) {
                    // Update heading display
                    runOnUiThread {
                        tvHeading.text = "Bearing: ${bearing.toInt()}°"
                    }
                }

                override fun onRotationError(error: String) {
                    runOnUiThread {
                        showToast("Map rotation error: $error")
                    }
                }
            })

            // Initialize compass manager
            compassManager = CompassManager(this)
            compassManager.setCompassListener(object : CompassManager.CompassListener {
                override fun onBearingChanged(bearing: Float, accuracy: Int) {
                    // Update map rotation manager with compass bearing
                    mapRotationManager.updateCompassBearing(bearing)
                }

                override fun onCompassError(error: String) {
                    runOnUiThread {
                        showToast("Compass error: $error")
                    }
                }
            })

        } catch (e: Exception) {
            showToast("Failed to initialize navigation system: ${e.message}")
        }
    }

    private fun setupMapFragment() {
        val mapFragment = supportFragmentManager.findFragmentById(R.id.mapFragment) as SupportMapFragment
        mapFragment.getMapAsync(this)
    }

    override fun onMapReady(map: GoogleMap) {
        googleMap = map
        
        // Initialize map rotation manager with the map
        mapRotationManager.initialize(map)
        
        // Initialize components that need the map
        performanceOptimizer.initialize(map, PerformanceOptimizer.PerformanceSettings())
        dayNightModeManager.initialize(map, DayNightModeManager.DisplayMode.AUTO)
        
        googleMap?.uiSettings?.isMyLocationButtonEnabled = true
        googleMap?.uiSettings?.isCompassEnabled = true
        googleMap?.uiSettings?.isZoomControlsEnabled = false

        // Disable follow if user starts to move the map manually
        googleMap?.setOnCameraMoveStartedListener { reason ->
            if (reason == GoogleMap.OnCameraMoveStartedListener.REASON_GESTURE) {
                follow = false
                // Note: Status message removed as UI element no longer exists
            }
        }

        // Enable my location layer if permission granted
        enableMyLocation()

        // Initialize traffic layer based on saved preference
        googleMap?.isTrafficEnabled = trafficEnabled

        // Draw existing route if available
        if (routePoints.isNotEmpty()) {
            routePolyline = googleMap?.addPolyline(
                PolylineOptions()
                    .addAll(routePoints)
                    .color(0xFF007BFF.toInt())
                    .width(8f)
                    .geodesic(true)
            )
            // Move camera to last point
            val last = routePoints.last()
            googleMap?.moveCamera(CameraUpdateFactory.newLatLngZoom(last, 14f))
        }

        // Start updates after map is ready
        ensureLocationSettingsAndStartUpdates()
    }

    private fun enableMyLocation() {
        if (ActivityCompat.checkSelfPermission(
                this, Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED || ActivityCompat.checkSelfPermission(
                this, Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            googleMap?.isMyLocationEnabled = true
        } else {
            // Request permission
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    private fun buildLocationRequest(): LocationRequest {
        return LocationRequest.Builder(updateIntervalMs)
            .setMinUpdateIntervalMillis(minUpdateIntervalMs)
            .setMaxUpdateDelayMillis(updateIntervalMs)
            .setPriority(if (highAccuracy) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY)
            .build()
    }

    private fun setupLocationCallback() {
        locationCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val location = result.lastLocation
                if (location == null) {
                    android.util.Log.w(TAG, "Received null location in callback")
                    return
                }
                
                lastLocation = location
                lastUpdateTime = System.currentTimeMillis()

                val latLng = LatLng(location.latitude, location.longitude)

                // Update marker with null check for googleMap
                googleMap?.let { map ->
                    if (userMarker == null) {
                        userMarker = map.addMarker(
                            MarkerOptions()
                                .position(latLng)
                                .title("You")
                                .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE))
                        )
                    } else {
                        userMarker?.position = latLng
                    }

                    // Update accuracy circle
                    val radius = location.accuracy.toDouble()
                    if (accuracyCircle == null) {
                        accuracyCircle = map.addCircle(
                            CircleOptions()
                                .center(latLng)
                                .radius(radius)
                                .strokeColor(0x55007BFF)
                                .fillColor(0x22007BFF)
                                .strokeWidth(2f)
                        )
                    } else {
                        accuracyCircle?.center = latLng
                        accuracyCircle?.radius = radius
                    }
                } ?: run {
                    android.util.Log.w(TAG, "GoogleMap is null, cannot update location markers")
                }

                // Append to route and update polyline
                routePoints.add(latLng)
                // Keep last 1000 points to limit memory
                if (routePoints.size > 1000) {
                    routePoints.removeAt(0)
                }
                if (routePolyline == null) {
                    routePolyline = googleMap?.addPolyline(
                        PolylineOptions()
                            .addAll(routePoints)
                            .color(0xFF007BFF.toInt())
                            .width(8f)
                            .geodesic(true)
                    )
                } else {
                    routePolyline?.points = routePoints
                }
                // Persist route
                saveRoutePoints()

                // Note: UI text updates removed as elements no longer exist

                // Smooth camera follow with enhanced rotation
                if (follow) {
                    val speed = location.speed ?: 0f
                    
                    // Use MapRotationManager for enhanced rotation
                    mapRotationManager.updateRotation(location, speed)
                    
                    // Note: Camera positioning is now handled by MapRotationManager
                    // The old bearing computation and camera animation is replaced
                }
            }
        }
    }

    private fun computeBearing(prev: Location?, curr: Location): Float {
        return if (prev != null) {
            try {
                prev.bearingTo(curr)
            } catch (e: Exception) {
                0f
            }
        } else 0f
    }

    private fun setupUiControls() {
        fabMyLocation.setOnClickListener {
            lastLocation?.let { loc ->
                val latLng = LatLng(loc.latitude, loc.longitude)
                follow = true
                googleMap?.animateCamera(CameraUpdateFactory.newLatLngZoom(latLng, 16f))
            }
        }

        fabTrackingToggle.setOnClickListener {
            // Toggle traffic on single tap
            setTrafficEnabled(!trafficEnabled)
            
            // Update button icon based on traffic state
            if (trafficEnabled) {
                fabTrackingToggle.setImageResource(android.R.drawable.ic_media_pause)
            } else {
                fabTrackingToggle.setImageResource(android.R.drawable.ic_media_play)
            }
        }

        fabSettings.setOnClickListener {
            showSettingsDialog()
        }
    }

    private fun showSettingsDialog() {
        try {
            val dialogView = layoutInflater.inflate(R.layout.dialog_settings, null)
            val switchAccuracy = dialogView.findViewById<MaterialSwitch>(R.id.switchHighAccuracy)
            val sliderInterval = dialogView.findViewById<Slider>(R.id.sliderInterval)

            // Configure slider range and step with proper validation
            try {
                // Set range first
                sliderInterval.valueFrom = 2f
                sliderInterval.valueTo = 15f
                sliderInterval.stepSize = 1f
                
                // Validate and set current value
                val currentIntervalSeconds = (updateIntervalMs / 1000f).coerceIn(2f, 15f)
                
                // Ensure the value is valid for the slider configuration
                if (currentIntervalSeconds >= sliderInterval.valueFrom && 
                    currentIntervalSeconds <= sliderInterval.valueTo) {
                    sliderInterval.value = currentIntervalSeconds
                } else {
                    // Fallback to default value if current value is invalid
                    sliderInterval.value = 5f
                    Log.w(TAG, "Invalid slider value, using default: 5 seconds")
                }
                
                switchAccuracy.isChecked = highAccuracy
                
            } catch (e: IllegalArgumentException) {
                Log.e(TAG, "Slider configuration error: ${e.message}")
                // Set safe default values
                sliderInterval.valueFrom = 2f
                sliderInterval.valueTo = 15f
                sliderInterval.stepSize = 1f
                sliderInterval.value = 5f
                switchAccuracy.isChecked = false
            }

            MaterialAlertDialogBuilder(this)
                .setTitle("Settings")
                .setView(dialogView)
                .setPositiveButton("Apply") { _, _ ->
                    try {
                        highAccuracy = switchAccuracy.isChecked
                        val sliderValue = sliderInterval.value.coerceIn(2f, 15f)
                        updateIntervalMs = (sliderValue.toLong() * 1000L).coerceAtLeast(2000L)
                        minUpdateIntervalMs = (updateIntervalMs / 2)

                        // Rebuild request and restart updates if tracking
                        locationRequest = buildLocationRequest()
                        if (tracking) {
                            stopLocationUpdates()
                            ensureLocationSettingsAndStartUpdates()
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Error applying settings: ${e.message}")
                        showToast("Error applying settings")
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
                
        } catch (e: Exception) {
            Log.e(TAG, "Error showing settings dialog: ${e.message}")
            showToast("Error opening settings")
        }
    }

    private fun ensureLocationSettingsAndStartUpdates() {
        if (!hasLocationPermission()) {
            enableMyLocation()
            return
        }
        val settingsRequest = LocationSettingsRequest.Builder()
            .addLocationRequest(locationRequest)
            .setAlwaysShow(true)
            .build()
        settingsClient.checkLocationSettings(settingsRequest)
            .addOnSuccessListener {
                startLocationUpdates()
            }
            .addOnFailureListener { exception ->
                if (exception is ResolvableApiException) {
                    try {
                        val intentSenderRequest = IntentSenderRequest.Builder(exception.resolution.intentSender).build()
                        resolutionForResultLauncher.launch(intentSenderRequest)
                    } catch (sendEx: IntentSender.SendIntentException) {
                        // Note: Status message removed as UI element no longer exists
                    }
                } else {
                    // Note: Status message removed as UI element no longer exists
                }
            }
    }

    private fun startLocationUpdates() {
        if (!hasLocationPermission()) return
        locationRequest = buildLocationRequest()
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            fusedLocationClient.requestLocationUpdates(locationRequest, locationCallback, Looper.getMainLooper())
        }
        // Note: Status message removed as UI element no longer exists
    }

    private fun stopLocationUpdates() {
        fusedLocationClient.removeLocationUpdates(locationCallback)
    }

    private fun hasLocationPermission(): Boolean {
        return ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    private fun observeNetworkConnectivity() {
        val cm = getSystemService(ConnectivityManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            networkCallback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    runOnUiThread { tvOffline.visibility = View.GONE }
                }

                override fun onLost(network: Network) {
                    runOnUiThread { tvOffline.visibility = View.VISIBLE }
                }
            }
            cm.registerDefaultNetworkCallback(networkCallback!!)
        }
    }

    override fun onResume() {
        super.onResume()
        
        // Start compass monitoring
        if (::compassManager.isInitialized) {
            compassManager.startListening()
        }
        
        if (tracking) ensureLocationSettingsAndStartUpdates()
    }

    override fun onPause() {
        super.onPause()
        
        // Stop compass monitoring
        if (::compassManager.isInitialized) {
            compassManager.stopListening()
        }
        
        stopLocationUpdates()
    }

    override fun onDestroy() {
        super.onDestroy()
        
        // Stop location updates first
        stopLocationUpdates()
        
        // Clean up map rotation manager
        if (::mapRotationManager.isInitialized) {
            try {
                mapRotationManager.destroy()
            } catch (e: Exception) {
                android.util.Log.e(TAG, "Error destroying map rotation manager", e)
            }
        }
        
        // Clean up compass manager
        if (::compassManager.isInitialized) {
            try {
                compassManager.stopListening()
            } catch (e: Exception) {
                android.util.Log.e(TAG, "Error stopping compass manager", e)
            }
        }
        
        // Stop navigation systems
        if (::navigationSystem.isInitialized) {
            try {
                navigationSystem.stopNavigation()
            } catch (e: Exception) {
                android.util.Log.e(TAG, "Error stopping navigation system", e)
            }
        }
        
        if (::highPrecisionLocationProvider.isInitialized) {
            try {
                highPrecisionLocationProvider.stopHighPrecisionTracking()
            } catch (e: Exception) {
                android.util.Log.e(TAG, "Error stopping high precision location provider", e)
            }
        }
        
        if (::realTimeLocationManager.isInitialized) {
            try {
                realTimeLocationManager.stopRealTimeUpdates()
            } catch (e: Exception) {
                android.util.Log.e(TAG, "Error stopping real-time location manager", e)
            }
        }
        
        if (::performanceOptimizer.isInitialized) {
            try {
                performanceOptimizer.cleanup()
            } catch (e: Exception) {
                android.util.Log.e(TAG, "Error cleaning up performance optimizer", e)
            }
        }
        
        if (::dayNightModeManager.isInitialized) {
            try {
                dayNightModeManager.cleanup()
            } catch (e: Exception) {
                android.util.Log.e(TAG, "Error cleaning up day/night mode manager", e)
            }
        }
        
        // Clean up existing resources
        try {
            statusHandler.removeCallbacks(statusRunnable)
        } catch (e: Exception) {
            android.util.Log.e(TAG, "Error removing status handler callbacks", e)
        }
        
        try {
            networkCallback?.let { callback ->
                val connectivityManager = getSystemService(ConnectivityManager::class.java)
                connectivityManager?.unregisterNetworkCallback(callback)
            }
        } catch (e: Exception) {
            android.util.Log.e(TAG, "Error unregistering network callback", e)
        }
        
        try {
            saveRoutePoints()
        } catch (e: Exception) {
            android.util.Log.e(TAG, "Error saving route points", e)
        }
    }

    private fun saveRoutePoints() {
        try {
            val sb = StringBuilder()
            sb.append("[")
            for ((i, p) in routePoints.withIndex()) {
                sb.append("{\"lat\":").append(p.latitude).append(",\"lng\":").append(p.longitude).append("}")
                if (i < routePoints.size - 1) sb.append(",")
            }
            sb.append("]")
            val prefs = getSharedPreferences("navigation_prefs", MODE_PRIVATE)
            prefs.edit().putString("route_points", sb.toString()).apply()
        } catch (_: Exception) { }
    }

    private fun loadRoutePoints() {
        try {
            val prefs = getSharedPreferences("navigation_prefs", MODE_PRIVATE)
            val json = prefs.getString("route_points", null) ?: return
            val list = mutableListOf<LatLng>()
            var idx = 0
            while (idx < json.length) {
                val start = json.indexOf('{', idx)
                if (start == -1) break
                val end = json.indexOf('}', start)
                if (end == -1) break
                val obj = json.substring(start + 1, end)
                val parts = obj.split(',')
                var lat = 0.0
                var lng = 0.0
                for (part in parts) {
                    val kv = part.split(":")
                    if (kv.size == 2) {
                        val key = kv[0].replace("\"", "").trim()
                        val value = kv[1].toDoubleOrNull()
                        if (key == "lat" && value != null) lat = value
                        if (key == "lng" && value != null) lng = value
                    }
                }
                list.add(LatLng(lat, lng))
                idx = end + 1
            }
            routePoints.clear()
            routePoints.addAll(list)
        } catch (_: Exception) { }
    }

    private fun loadTrafficPreference() {
        val prefs = getSharedPreferences("navigation_prefs", MODE_PRIVATE)
        trafficEnabled = prefs.getBoolean("traffic_enabled", false)
    }

    private fun saveTrafficPreference() {
        val prefs = getSharedPreferences("navigation_prefs", MODE_PRIVATE)
        prefs.edit().putBoolean("traffic_enabled", trafficEnabled).apply()
    }

    private fun isNetworkAvailable(): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java)
        val activeNetwork = cm.activeNetwork
        return activeNetwork != null && cm.getNetworkCapabilities(activeNetwork) != null
    }

    private fun setTrafficEnabled(enabled: Boolean) {
        try {
            if (trafficEnabled == enabled) {
                return
            }
            trafficEnabled = enabled
            googleMap?.let { map ->
                if (map.isTrafficEnabled != enabled) {
                    map.isTrafficEnabled = enabled
                }
            }
            saveTrafficPreference()
        } catch (e: Exception) {
            // Rollback state on error
            trafficEnabled = !enabled
        }
    }

    // NavigationSystem.NavigationListener implementation
    override fun onLocationUpdate(location: Location, speed: Float, bearing: Float, accuracy: Float) {
        runOnUiThread {
            currentAccuracy = accuracy
            currentSpeed = speed
            currentHeading = bearing
            
            updateLocationDisplay(location, accuracy, listOf("NavigationSystem"))
            
            // Process location through error correction
            val correctedLocationResult = errorCorrectionAlgorithms.processLocation(location)
            val correctedLocation = correctedLocationResult.location
            
            // Update real-time location manager
            realTimeLocationManager.addLocationUpdate(correctedLocation, accuracy, listOf("NavigationSystem"))
            
            // Optimize performance based on location data
            performanceOptimizer.updateLocation(correctedLocation, speed)
            
            // Update map if available
            googleMap?.let { map ->
                val latLng = LatLng(correctedLocation.latitude, correctedLocation.longitude)
                
                // Update user marker
                if (userMarker == null) {
                    userMarker = map.addMarker(
                        MarkerOptions()
                            .position(latLng)
                            .title("Current Location")
                            .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_BLUE))
                    )
                } else {
                    userMarker?.position = latLng
                }
                
                // Update accuracy circle
                accuracyCircle?.remove()
                accuracyCircle = map.addCircle(
                    CircleOptions()
                        .center(latLng)
                        .radius(accuracy.toDouble())
                        .strokeColor(0x550000FF)
                        .fillColor(0x220000FF)
                        .strokeWidth(2f)
                )
                
                // Add to route points
                routePoints.add(latLng)
                updateRoutePolyline()
                
                // Move camera if following
                if (follow) {
                    map.animateCamera(
                        CameraUpdateFactory.newLatLngZoom(latLng, 18f),
                        1000,
                        null
                    )
                }
            }
            
            lastLocation = correctedLocation
            lastUpdateTime = System.currentTimeMillis()
        }
    }

    override fun onMotionStateChanged(inMotion: Boolean) {
        runOnUiThread {
            isInMotion = inMotion
            
            updateMotionDisplay(inMotion, currentSpeed)
            
            // Update real-time location manager with motion data
            realTimeLocationManager.onMotionStateChanged(inMotion)
            
            // Adjust location update frequency based on motion
            if (inMotion && !highAccuracy) {
                startHighFrequencyUpdates()
            } else if (!inMotion && highAccuracy) {
                stopHighFrequencyUpdates()
            }
        }
    }

    override fun onNavigationStateChanged(active: Boolean) {
        runOnUiThread {
            updateNavigationStatus(if (active) "Navigation Active" else "Navigation Inactive", active)
        }
    }

    override fun onPerformanceUpdate(latency: Long, accuracy: Float) {
        runOnUiThread {
            // Update performance metrics display if needed
            android.util.Log.d(TAG, "Performance update - Latency: ${latency}ms, Accuracy: ${accuracy}m")
        }
    }

    private fun onNavigationError(error: String, severity: String) {
        runOnUiThread {
            android.util.Log.e(TAG, "Navigation error: $error (Severity: $severity)")
            
            when (severity) {
                "LOW" -> {
                    // Log only, continue operation
                    showToast("Minor navigation issue detected")
                }
                "MEDIUM" -> {
                    // Show warning to user
                    showToast("Navigation accuracy may be reduced")
                }
                "HIGH" -> {
                    // Show error dialog and attempt recovery
                    showToast("Navigation Error: $error")
                    // Restart navigation system
                    navigationSystem.stopNavigation()
                    initializeNavigationSystems()
                }
                "CRITICAL" -> {
                    // Stop navigation and show critical error
                    navigationSystem.stopNavigation()
                    showToast("Critical Navigation Error: $error")
                    finish()
                }
            }
        }
    }

    private fun showToast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun updateLocationDisplay(location: Location, accuracy: Float, sources: List<String>) {
        tvAccuracy.text = String.format("%.1f", accuracy)
        tvLocationSources.text = sources.joinToString("+")
        
        // Update accuracy color based on precision
        val accuracyColor = when {
            accuracy <= 3f -> android.R.color.holo_green_dark
            accuracy <= 10f -> android.R.color.holo_orange_dark
            else -> android.R.color.holo_red_dark
        }
        tvAccuracy.setTextColor(getColor(accuracyColor))
    }

    private fun updateMotionDisplay(isMoving: Boolean, speed: Float) {
        if (isMoving) {
            tvMotionStatus.text = "Moving"
            ivMotionIcon.setImageResource(android.R.drawable.ic_media_play)
            tvMotionStatus.setTextColor(getColor(android.R.color.holo_green_dark))
        } else {
            tvMotionStatus.text = "Stationary"
            ivMotionIcon.setImageResource(android.R.drawable.ic_media_pause)
            tvMotionStatus.setTextColor(getColor(android.R.color.darker_gray))
        }
    }

    private fun updateSpeedAndHeading(speed: Float, heading: Float) {
        // Convert m/s to km/h
        val speedKmh = speed * 3.6f
        tvSpeed.text = String.format("%.0f", speedKmh)
        
        // Convert heading to compass direction
        val directions = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        val index = ((heading + 22.5f) / 45f).toInt() % 8
        tvHeading.text = directions[index]
    }

    private fun updateNavigationStatus(status: String, isActive: Boolean) {
        tvNavigationStatus.text = status
        isNavigationActive = isActive
        
        val statusIcon = if (isActive) {
            android.R.drawable.presence_online
        } else {
            android.R.drawable.presence_offline
        }
        ivNavigationStatus.setImageResource(statusIcon)
    }

    private fun startHighFrequencyUpdates() {
        if (!isNavigationActive) {
            isNavigationActive = true
            updateNavigationStatus("Navigation Active", true)
            
            // Increase location update frequency
            locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 500L)
                .setMinUpdateIntervalMillis(250L)
                .setMaxUpdateDelayMillis(1000L)
                .build()
            
            if (hasLocationPermission()) {
                fusedLocationClient.removeLocationUpdates(locationCallback)
                if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                    ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                    fusedLocationClient.requestLocationUpdates(locationRequest, locationCallback, Looper.getMainLooper())
                }
            }
        }
    }

    private fun stopHighFrequencyUpdates() {
        if (isNavigationActive) {
            isNavigationActive = false
            updateNavigationStatus("Navigation Inactive", false)
            
            // Return to normal update frequency
            locationRequest = buildLocationRequest()
            
            if (hasLocationPermission()) {
                fusedLocationClient.removeLocationUpdates(locationCallback)
                if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                    ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                    fusedLocationClient.requestLocationUpdates(locationRequest, locationCallback, Looper.getMainLooper())
                }
            }
        }
    }

    private fun updateRoutePolyline() {
        googleMap?.let { map ->
            routePolyline?.remove()
            if (routePoints.size > 1) {
                routePolyline = map.addPolyline(
                    PolylineOptions()
                        .addAll(routePoints)
                        .color(0xFF2196F3.toInt())
                        .width(8f)
                        .geodesic(true)
                )
            }
        }
    }
}