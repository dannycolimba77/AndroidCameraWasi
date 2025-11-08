# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

AndroidCameraWasi is a real-time object detection Android app focused on identifying security threats. The app uses CameraX for camera management, TensorFlow Lite for on-device person detection using MobileNetV1 model, and Firebase Firestore to automatically send alerts when continuous detections are identified.

**Key Features**:
- Real-time person detection with bounding boxes
- Automatic alert generation when objects detected for X consecutive frames
- Firebase Firestore integration for incident reporting
- Compatible with WasiOperator dashboard for real-time monitoring

## Build Commands

```bash
# Build the project
./gradlew build

# Clean build
./gradlew clean build

# Run on connected device/emulator
./gradlew installDebug

# Run unit tests
./gradlew test

# Run instrumented tests
./gradlew connectedAndroidTest

# Run a single test class
./gradlew test --tests com.example.camerawasi.ExampleUnitTest

# Build release APK
./gradlew assembleRelease
```

## Project Configuration

- **Min SDK**: 24 (Android 7.0)
- **Target SDK**: 36
- **Java Version**: 11
- **Build Features**: View Binding and ML Model Binding enabled

## Architecture Overview

### Navigation Flow

The app uses Jetpack Navigation Component with the following flow:

1. **PermissionFragment** (start destination) → Requests CAMERA and RECORD_AUDIO permissions
2. **DetectionFragment** → Camera preview with real-time object detection

Navigation is defined in `app/src/main/res/navigation/nav_graph.xml` and uses Safe Args for type-safe navigation.

### Core Components

#### 1. Detection Pipeline (DetectionFragment.kt:32)

- **CameraX Setup**: Uses back camera with 4:3 aspect ratio for optimal model performance
- **Image Analysis**: Processes frames using `STRATEGY_KEEP_ONLY_LATEST` backpressure strategy
- **Output Format**: RGBA_8888 for TensorFlow Lite compatibility
- **Threading**: Single thread executor for camera operations
- **Rotation Handling**: Automatically rebinds camera use cases on configuration changes (DetectionFragment.kt:152)

#### 2. Object Detection (ObjectDetectorHelper.kt:14)

- **Models**: Supports MobileNetV1 (default) and EfficientDet-Lite0
- **Location**: Models stored in `app/src/main/assets/`
- **Filter**: Only detects "person" class via label allow list (ObjectDetectorHelper.kt:46)
- **Delegates**: CPU (default) and NNAPI hardware acceleration
- **Default Settings**:
  - Threshold: 0.5
  - Max Results: 10
  - Threads: 2

#### 3. Visualization (OverlayView.kt:17)

- Custom View that draws bounding boxes over detected objects
- Automatically scales bounding boxes to match preview dimensions
- Displays label and confidence score for each detection

#### 4. ViewModel Pattern

DetectionViewModel exists but is currently unimplemented. When implementing features, consider using it for:
- Managing camera/detection state
- Handling configuration changes
- Storing detection results/statistics

### Key Dependencies

- **CameraX**: 1.1.0-beta01 (core, camera2, lifecycle, video, extensions)
- **TensorFlow Lite**: 0.4.0 (task-vision, support, metadata)
- **Lifecycle**: 2.9.4 (ViewModel, LiveData)
- **Navigation**: 2.9.5 (fragment, ui with Safe Args)
- **Firebase**: 32.7.0 BOM (Firestore)
- **Play Services**: 21.1.0 (Location)
- **Coroutines**: 1.7.3 (Android, Play Services)

### 5. Firebase Alert System

The app automatically sends alerts to Firebase Firestore when continuous detections exceed configured thresholds.

#### Alert Detection Manager (AlertDetectionManager.kt)

Responsible for accumulating detections and triggering alerts:
- Tracks consecutive frames where target object is detected
- Monitors detection confidence levels
- Implements cooldown period to prevent duplicate alerts
- Configurable thresholds per object type

**Default Configuration for Person Detection**:
```kotlin
framesThreshold = 15        // 15 consecutive frames
minConfidence = 0.6         // 60% confidence minimum
cooldownPeriodMs = 30_000   // 30 seconds between alerts
```

#### Firebase Alert Service (FirebaseAlertService.kt)

Handles communication with Firebase Firestore:
- Obtains device location via LocationHelper
- Generates unique device ID (Android ID or UUID)
- Constructs alert data compatible with WasiOperator dashboard
- Sends to `incidents` collection in Firestore

**Alert Data Structure**:
```json
{
  "type": "suspicious",
  "priority": "medium",
  "status": "pending",
  "description": "Persona detectada continuamente",
  "location": { "lat": -0.1807, "lng": -78.4678 },
  "reportedBy": "Cámara Android <device-id>",
  "reportedAt": Timestamp,
  "detectionDetails": {
    "confidence": 0.85,
    "framesDetected": 15,
    "detectionDuration": 0.5,
    "detectedObject": "person"
  },
  "deviceInfo": {
    "deviceId": "unique-id",
    "model": "Device Model",
    "manufacturer": "Manufacturer"
  }
}
```

#### Location Helper (LocationHelper.kt)

GPS location management:
- Uses FusedLocationProviderClient for accurate location
- Checks and requests location permissions
- Fallback to last known location if current unavailable
- Returns LocationData with coordinates and optional address

#### Integration Flow

```
Camera Frame → ObjectDetectorHelper → DetectionFragment.onResults()
                                              ↓
                                    AlertDetectionManager.processDetections()
                                              ↓
                              Consecutive frames >= threshold?
                                              ↓ YES
                              Cooldown period expired?
                                              ↓ YES
                                    handleAlertTriggered()
                                              ↓
                              FirebaseAlertService.sendAlert()
                                              ↓
                              LocationHelper.getLocation()
                                              ↓
                              Firestore.collection("incidents").add()
                                              ↓
                              WasiOperator Dashboard (real-time update)
```

## Development Guidelines

### Firebase Setup

**IMPORTANT**: Before running the app, you must add `google-services.json`:

1. Download from Firebase Console
2. Place in `app/google-services.json`
3. See `FIREBASE_SETUP.md` for complete setup instructions

Without this file, the app will build but Firebase features will not work.

### Working with Object Detection

- Detection runs on every frame via ImageAnalysis analyzer (DetectionFragment.kt:123)
- Image preprocessing includes rotation correction (ObjectDetectorHelper.kt:95)
- To add new detection classes, modify the `setLabelAllowList` in ObjectDetectorHelper.kt:46
- To switch models, update `currentModel` parameter in ObjectDetectorHelper initialization

### Permission Handling

PermissionFragment handles runtime permissions before camera access:
- Camera (required)
- Record Audio (required)
- Fine Location (required for Firebase alerts)
- Coarse Location (required for Firebase alerts)

The companion object provides `hasPermissions()` utility for checking permission state elsewhere in the app.

### Configuring Alert Thresholds

Alert behavior can be customized in `DetectionFragment.kt` by modifying the `alertConfig`:

```kotlin
// Current default (person detection)
private val alertConfig = AlertConfig.personDetection()

// Custom configuration
private val alertConfig = AlertConfig(
    detectedObject = "person",
    framesThreshold = 20,           // Require 20 consecutive frames
    minConfidence = 0.7f,           // Require 70% confidence
    cooldownPeriodMs = 60_000,      // 1 minute cooldown
    incidentType = IncidentType.SUSPICIOUS,
    priority = Priority.HIGH,
    description = "Custom alert description"
)
```

**Pre-configured Alert Types** (in `AlertConfig.kt`):
- `AlertConfig.personDetection()` - Default for person detection
- `AlertConfig.weaponDetection()` - Future use for weapon detection
- `AlertConfig.violenceDetection()` - Future use for violence detection

**Incident Types** (affects dashboard display):
- `ROBBERY` - High priority, red marker
- `MEDICAL` - High priority, blue marker
- `FIRE` - High priority, orange marker
- `DOMESTIC` - High priority, yellow marker
- `VANDALISM` - Medium priority, purple marker
- `SUSPICIOUS` - Medium priority, gray marker (default for person)
- `OTHER` - Low priority, gray marker

### Adding New TFLite Models

1. Place `.tflite` file in `app/src/main/assets/`
2. Add model constant in ObjectDetectorHelper.kt:120
3. Add case in model selection logic (ObjectDetectorHelper.kt:63)
4. Update label allow list if detecting different object classes

### Camera Configuration

The camera is configured for 4:3 aspect ratio to match TensorFlow Lite model input requirements. Changing this requires coordinating:
- ResolutionSelector in DetectionFragment.kt:100
- Model input dimensions
- OverlayView scaling calculations

### Threading Model

- **Main Thread**: UI updates, camera binding
- **Camera Executor**: Image analysis and detection processing
- **Results Callback**: Returns to main thread via `runOnUiThread` (DetectionFragment.kt:173)

## Project Structure

```
app/src/main/
├── assets/                          # TFLite models
│   ├── mobilenetv1.tflite          # Default person detection model
│   └── efficientdet-lite0.tflite   # Alternative detection model
├── java/com/example/camerawasi/
│   ├── MainActivity.kt              # Navigation host
│   ├── views/
│   │   ├── PermissionFragment.kt   # Permission requests (Camera, Audio, Location)
│   │   └── DetectionFragment.kt    # Camera + detection + Firebase integration
│   ├── viewmodel/
│   │   └── DetectionViewModel.kt   # (Currently unimplemented)
│   ├── detection/
│   │   ├── ObjectDetectorHelper.kt # TFLite wrapper
│   │   └── OverlayView.kt         # Bounding box rendering
│   ├── services/                    # Firebase and alert services
│   │   ├── FirebaseAlertService.kt # Firestore integration
│   │   ├── AlertDetectionManager.kt # Detection threshold logic
│   │   └── LocationHelper.kt       # GPS location handling
│   └── models/                      # Data models
│       ├── AlertConfig.kt          # Alert configuration
│       ├── AlertData.kt            # Firestore data structure
│       ├── IncidentType.kt         # Incident type enum
│       └── Priority.kt             # Priority level enum
└── res/
    ├── layout/
    │   └── fragment_detection.xml  # Detection UI with alert status card
    └── navigation/
        └── nav_graph.xml           # Navigation graph
```

## Important Files

- `FIREBASE_SETUP.md` - Complete Firebase setup instructions
- `google-services.json` - Firebase configuration (must be added by user)
- `docs/` - WasiOperator integration documentation
