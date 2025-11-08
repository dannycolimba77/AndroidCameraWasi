# Firebase Setup Guide - Android CameraWasi

## Overview
This app now integrates with Firebase Firestore to automatically send alerts when continuous detection is detected (e.g., person detected for 15 consecutive frames).

## Prerequisites
- A Firebase project (use the existing "wasioperator" project or create a new one)
- Android Studio

---

## Step 1: Add google-services.json

1. Go to [Firebase Console](https://console.firebase.google.com)
2. Select your project (or create a new one)
3. Go to **Project Settings** (gear icon)
4. Scroll down to "Your apps"
5. Click "Add app" → Select **Android**
6. Register your app with package name: `com.example.camerawasi`
7. Download the `google-services.json` file
8. Place it in: `app/google-services.json`

**IMPORTANT**: The `google-services.json` file must be in the `app/` folder, not the root folder!

```
AndroidCameraWasi/
  ├── app/
  │   ├── google-services.json  ← HERE!
  │   ├── build.gradle.kts
  │   └── src/
  └── build.gradle.kts
```

---

## Step 2: Enable Firestore

1. In Firebase Console, go to **Firestore Database**
2. Click **Create database**
3. Choose **Start in test mode** (for development)
4. Select a location (choose closest to your users)
5. Click **Enable**

---

## Step 3: Configure Firestore Security Rules

Go to **Firestore Database** → **Rules** and paste:

```javascript
rules_version = '2';
service cloud.firestore {
  match /databases/{database}/documents {

    // Allow anyone to create incidents (alerts)
    match /incidents/{incidentId} {
      allow create: if true;
      allow read, update: if true;  // For development only
      allow delete: if false;
    }

    // For production, use:
    // match /incidents/{incidentId} {
    //   allow create: if true;  // Allow cameras to create alerts
    //   allow read, update: if request.auth != null &&
    //     request.auth.token.role == 'operator';
    //   allow delete: if false;
    // }
  }
}
```

Click **Publish**

---

## Step 4: Build and Run

```bash
# Sync Gradle
./gradlew build

# Install on device
./gradlew installDebug
```

---

## How It Works

### Detection Configuration

Default configuration for person detection:
- **Frames Threshold**: 15 consecutive frames
- **Min Confidence**: 0.6 (60%)
- **Cooldown**: 30 seconds (prevents duplicate alerts)
- **Incident Type**: "suspicious"
- **Priority**: "medium"

### What Gets Sent to Firebase

When a person is detected for 15 consecutive frames, the following document is created in Firestore:

```json
{
  "type": "suspicious",
  "priority": "medium",
  "status": "pending",
  "description": "Persona detectada continuamente",
  "location": {
    "lat": -0.1807,
    "lng": -78.4678,
    "address": null
  },
  "reportedBy": "Cámara Android <device-id>",
  "reportedAt": "2024-01-15T10:30:00Z",
  "detectionDetails": {
    "confidence": 0.85,
    "framesDetected": 15,
    "detectionDuration": 0.5,
    "detectedObject": "person"
  },
  "deviceInfo": {
    "deviceId": "unique-device-id",
    "model": "Samsung Galaxy S21",
    "manufacturer": "Samsung"
  }
}
```

---

## Customizing Detection Thresholds

You can modify detection parameters in `DetectionFragment.kt`:

```kotlin
// Change to custom configuration
private val alertConfig = AlertConfig(
    detectedObject = "person",
    framesThreshold = 20,        // Increase to reduce false positives
    minConfidence = 0.7f,        // Require higher confidence
    cooldownPeriodMs = 60_000,   // 1 minute cooldown
    incidentType = IncidentType.SUSPICIOUS,
    priority = Priority.HIGH,
    description = "Custom alert description"
)
```

### Pre-configured Options

```kotlin
// For person detection (default)
private val alertConfig = AlertConfig.personDetection()

// For weapon detection (future use)
private val alertConfig = AlertConfig.weaponDetection()

// For violence detection (future use)
private val alertConfig = AlertConfig.violenceDetection()
```

---

## UI Indicators

The app shows real-time detection status:

- **Bottom Card**: Shows detection progress
- **Progress Bar**: Fills up as consecutive frames are detected
- **Status Text**: Shows current state
- **Alert Notification**: Card turns red when alert is sent

---

## Testing

### Test Firebase Connection

Add this to `DetectionFragment.kt` temporarily to test:

```kotlin
// In onViewCreated, add:
lifecycleScope.launch {
    val testResult = firebaseAlertService.sendTestAlert()
    Log.d(TAG, "Test alert sent: $testResult")
}
```

Check Firebase Console → Firestore Database → incidents collection to see if the test alert appears.

---

## Troubleshooting

### Problem: "google-services.json not found"

**Solution**:
- Make sure `google-services.json` is in `app/` folder
- Run `./gradlew clean`
- Sync Gradle files

### Problem: "Location permission required"

**Solution**:
- Grant location permission when app requests it
- Go to Android Settings → Apps → CameraWasi → Permissions
- Enable Location

### Problem: "Failed to send alert to Firebase"

**Solutions**:
1. Check internet connection
2. Verify Firestore is enabled in Firebase Console
3. Check Firestore security rules allow writes
4. Check Logcat for detailed error messages

### Problem: Alerts not appearing in dashboard

**Solutions**:
1. Verify document is created in Firestore Console
2. Check that `status` field is "pending"
3. Ensure coordinates are in correct format (numbers, not strings)
4. Check that dashboard is listening to correct collection

---

## Future Enhancements

To add weapon or violence detection:

1. Add new TFLite model to `app/src/main/assets/`
2. Update ObjectDetectorHelper to load new model
3. Change alertConfig to use weapon/violence detection:

```kotlin
private val alertConfig = AlertConfig.weaponDetection()
```

---

## Production Checklist

Before deploying to production:

- [ ] Update Firestore security rules (remove `allow: if true`)
- [ ] Add proper authentication
- [ ] Test on multiple devices
- [ ] Adjust detection thresholds based on testing
- [ ] Set up Firebase App Check for abuse prevention
- [ ] Monitor Firebase usage/costs
- [ ] Add analytics for detection rates

---

## Support

For issues related to:
- **Firebase**: Check [Firebase Docs](https://firebase.google.com/docs)
- **Detection logic**: See `AlertDetectionManager.kt`
- **Firebase integration**: See `FirebaseAlertService.kt`

---

## Architecture Summary

```
Detection Flow:
  Camera Frame → ObjectDetectorHelper → DetectionFragment
                                              ↓
                                    AlertDetectionManager
                                    (accumulates frames)
                                              ↓
                                    Threshold reached?
                                              ↓ YES
                                    FirebaseAlertService
                                              ↓
                                    Get Location → Send to Firestore
                                              ↓
                                    WasiOperator Dashboard
```

---

## Important Files

- `app/build.gradle.kts` - Firebase dependencies
- `FirebaseAlertService.kt` - Sends alerts to Firestore
- `AlertDetectionManager.kt` - Detection threshold logic
- `LocationHelper.kt` - GPS location handling
- `DetectionFragment.kt` - Main integration point
- `models/AlertConfig.kt` - Configuration options

---

**Last Updated**: 2025-01-28
