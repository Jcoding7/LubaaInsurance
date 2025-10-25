# Performance Metrics and Test Plan Template

Use this template to measure accuracy, responsiveness, and battery consumption of the GPS navigation app.

## Test Environment
- Device(s): model, OS version
- App build: version code/name, build type (debug/release)
- Network: Wi‑Fi/LTE/Offline
- Location mode: Balanced vs High Accuracy
- Update interval: 2s, 5s, 10s, 15s

## Metrics
- Location Accuracy
  - Mean/Median error (meters) vs ground truth
  - 50th/95th percentile accuracy
- Responsiveness
  - Time to first location fix (TTFF)
  - Camera follow latency (ms) from movement to map update
  - UI frame rate under movement (FPS)
- Battery Consumption
  - % per hour under various modes (Balanced vs High)
  - Energy use profile from Android Studio Profiler (mAh estimate)
- Reliability
  - Update dropouts (count/min)
  - GPS signal loss events and recovery time

## Procedures

### 1) Accuracy Measurement
- Choose a known set of points (e.g., survey markers or high-quality GNSS app)
- Stand still 2 minutes at each point; record app’s reported coordinates and accuracy
- Compute errors vs ground truth and summarise statistics

### 2) Responsiveness
- Start tracking and walk a simple route
- Measure:
  - TTFF: time from Start Tracking to first update
  - Camera latency: record with video at 60 FPS; measure delay between physical change and map update
  - Smoothness: visually assess camera motion and note stutters

### 3) Battery Profiling
- Tool: Android Studio Energy Profiler
- Session: 30 minutes tracking in each mode and interval
- Record battery delta from device settings and profiler graphs
- Note CPU/network usage and wakeups

### 4) Offline Behavior
- Preload a small area by viewing it online
- Switch to airplane mode
- Verify offline banner
- Move within the preloaded area; confirm cached tiles appear and route line draws

### 5) Failure Handling
- Disable GPS/location services mid-session; confirm status updates and resolution prompts
- Re-enable; verify recovery without app restart

## Acceptance Criteria (example)
- Accuracy: median error ≤ 10 m (Balanced), ≤ 5 m (High Accuracy)
- Responsiveness: TTFF ≤ 5 s; camera latency ≤ 300 ms
- Battery: ≤ 6%/hr (Balanced, 5s interval); ≤ 12%/hr (High, 5s interval)
- Offline: banner appears; previously viewed tiles render; route draws
- Reliability: no crashes; dropouts ≤ 1/min; recovery ≤ 10 s

## Reporting Template
- Scenario
- Settings (accuracy mode, interval)
- Metrics collected (tables/graphs)
- Observations and anomalies
- Device and environment notes
- Recommendations
