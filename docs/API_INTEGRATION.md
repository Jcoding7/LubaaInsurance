# Google Maps + Fused Location Integration Guide

This document explains how to integrate Google Maps SDK for Android and Fused Location Provider into the LubaaInsurance Android app for real-time GPS tracking.

## Prerequisites
- Android Studio hedgehog/Koala or newer
- Google Cloud project with billing enabled
- Enable "Maps SDK for Android" in Google Cloud Console
- Create an Android-restricted API key

## Create and Restrict your API Key
1. Go to Google Cloud Console → APIs & Services → Credentials
2. Create API Key
3. Restrict Key:
   - Application restrictions: Android apps
   - Package name: `com.example.lubaainsurance`
   - SHA-1 certificate fingerprint: run
     - Debug: `./gradlew signingReport` and copy the debug SHA-1
     - Or: `keytool -list -v -alias androiddebugkey -keystore ~/.android/debug.keystore -storepass android -keypass android`
   - API restrictions: enable only Maps SDK for Android (optional but recommended)
4. Save the key and keep it secret.

## Add the API key to the app
- Put the key in `app/src/main/res/values/google_maps_api.xml`:

```xml
<resources>
    <string name="google_maps_key">YOUR_ANDROID_RESTRICTED_API_KEY_HERE</string>
</resources>
```

- In `AndroidManifest.xml`, ensure:

```xml
<application>
    <meta-data
        android:name="com.google.android.geo.API_KEY"
        android:value="@string/google_maps_key"/>
</application>
```

## Dependencies
This project uses Gradle Version Catalog (libs.versions.toml). We added:

- `playServicesMaps = "18.2.0"`
- `playServicesLocation = "21.3.0"`

Libraries:
- `play.services.maps = { group = "com.google.android.gms", name = "play-services-maps", version.ref = "playServicesMaps" }`
- `play.services.location = { group = "com.google.android.gms", name = "play-services-location", version.ref = "playServicesLocation" }`

Usage in `app/build.gradle.kts`:

```kotlin
dependencies {
    implementation(libs.play.services.maps)
    implementation(libs.play.services.location)
}
```

## Minimum and Target SDK
- minSdk = 24
- targetSdk/compileSdk = 36
- Java/Kotlin compatibility: Java 11

## Required Permissions (AndroidManifest)
```xml
<uses-permission android:name="android.permission.ACCESS_FINE_LOCATION"/>
<uses-permission android:name="android.permission.ACCESS_COARSE_LOCATION"/>
<uses-permission android:name="android.permission.INTERNET"/>
<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE"/>
```

## Core Implementation Highlights
- Map UI: `SupportMapFragment` in `activity_main.xml`
- Location: `FusedLocationProviderClient` provides balanced/efficient updates
- Runtime permissions: `ActivityResultContracts.RequestMultiplePermissions()`
- Location settings resolution: `SettingsClient.checkLocationSettings()` with `ResolvableApiException`
- Camera behavior: Smooth follow with tilt/bearing and dynamic zoom based on speed
- Accuracy indicator: `Circle` around current position
- Route polyline: Live path is drawn and persisted locally (SharedPreferences) for offline viewing
- Offline banner: Connectivity listener shows a banner when network is unavailable
- Settings dialog: Toggle High Accuracy, adjust update interval via Slider

## Offline Map Behavior
- Google Maps SDK caches tiles automatically, but there is no supported API to prefetch or permanently cache tiles offline.
- When offline, previously viewed areas may render from cache; new areas might not load.
- Our app persists the user’s route polyline and last camera position so the path remains visible offline.
- If robust offline maps are required, consider providers that support offline packs (e.g., Mapbox). Ensure licensing and terms compliance.

## Battery Optimization
- Default mode uses `PRIORITY_BALANCED_POWER_ACCURACY` with 5s interval / 2s fastest
- High accuracy mode (optional) uses `PRIORITY_HIGH_ACCURACY` and increases battery usage
- User-adjustable update interval (2–15 seconds)

## Testing
- Build: `./gradlew assembleDebug`
- Basic UI instrumentation test: `MainActivityTest` ensures core views exist
- Manual testing: Validate permission flows, map rendering, tracking behavior, offline banner, settings adjustments

## Security and Key Management
- Never commit a real, unrestricted API key to source control
- Restrict by package + SHA-1 and API usage in GCP
- Rotate keys periodically and monitor usage via GCP quotas

## References
- Google Maps SDK for Android: https://developers.google.com/maps/documentation/android-sdk
- Fused Location Provider: https://developer.android.com/training/location
- Location Settings API: https://developers.google.com/android/reference/com/google/android/gms/location/SettingsClient
