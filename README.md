# EyeControl

Android accessibility app for hands-free phone control. It uses CameraX, MediaPipe Face Landmarker, Jetpack Compose and Android Accessibility. EyeControl targets Android 17 (API 37) and supports Android 8 (API 26) and later.

## Getting started

Install the signed APK from [GitHub Releases](https://github.com/Lubara7/EYE-CONTROL/releases). Open EyeControl, enable its Android accessibility service, and choose a control mode on the main screen. Tap **Start** and grant camera access.

- **Head.** The default on a fresh install is scrolling. Face forward, then turn left or right to swipe in that direction. Dip your chin for the next page or video and lift it for the previous one. The gesture fires on the outward movement. Return to center to prepare another. Inside EyeControl the arrow lets you practice before opening an app.
- **Eyes.** Follow the nine calibration targets the first time, then look at an item. Hold until the ring fills to select it, or choose double blink in Settings. Saved gaze calibration and mode preferences carry over.
- **TikTok.** In a recognized portrait feed, look at the middle, then hold near the bottom center for the next video or the top center for the previous one. Look back at the middle between videos. Ordinary viewing in the middle leaves playback alone in dwell mode. Double blink can still select playback directly. The original side controls remain accessible. Feed recognition uses the player or actions exposed by TikTok to Android Accessibility.
- **Head pointer.** For pointing and clicking with head movement, enable **Head pointer** in Settings. This also exposes the pointer adjustments and the floating menu.
- **Pause and stop.** Use the main screen or notification. The Quick Settings tile stops the camera, as does turning the screen off.

For sideloaded apps, Android may require **Allow restricted settings** in the app info menu before enabling Accessibility. EyeControl Settings links to Android's app and battery pages for camera permissions and manufacturer-specific background settings. [Android restricted settings help](https://support.google.com/android/answer/12623953)

## Interface

The session panel, mode selector and settings use a native AGSL adaptation of Glisse's rounded bevel and color dispersion. The shader samples the EyeControl backdrop. Older Android releases use a tonal glass treatment, and the accessibility overlay uses translucent surfaces over other apps. Buttons and transitions use Jetpack Compose Material 3 Expressive. [Glisse optics](https://github.com/0kzh/glisse/blob/a692109f74b993beedf9168ed447d4084237d1dd/src/internal/optics.ts) · [Glisse MIT license](app/src/main/assets/licenses/glisse-mit.txt) · [Material 3 in Compose](https://developer.android.com/develop/ui/compose/designsystems/material3)

## Head-tracking research

- **JEOresearch EyeTracker.** The lightweight pupil detector fits ellipses from image contours, with a faster variant that is more sensitive to illumination. The webcam prototype combines Face Mesh iris landmarks with a local head frame estimated by PCA of nose landmarks. It stabilizes axis signs against a reference frame, smooths gaze directions with a sample buffer, and records center offsets when the user calibrates. The useful design is a stable reference orientation with explicit centering. EyeControl takes its orientation from the existing Face Landmarker transform. [Webcam prototype](https://github.com/JEOresearch/EyeTracker/blob/b1fbb6627315f8be4d57ca6487d763c095f478c7/Webcam3DTracker/MonitorTracking.py) · [Pupil detector](https://github.com/JEOresearch/EyeTracker/blob/b1fbb6627315f8be4d57ca6487d763c095f478c7/OrloskyPupilDetectorLite.py)
- **EyeTrax.** The webcam pipeline centers landmarks at the outer-eye midpoint and rotates them into an eye-and-forehead basis. It scales by inter-eye distance, appends orientation to iris features, and estimates blinks from eye aspect ratios. Ridge regression and the adaptive calibration target screen gaze, with optional Kalman and EMA smoothing downstream. EyeControl uses the distinction between calibrated screen gaze and raw head orientation. [Landmark and pose features](https://github.com/ck-zhang/eyetrax/blob/84e13a16af168ac7c383f7d50ec901cd6c0ad61d/src/eyetrax/gaze.py) · [Calibration](https://github.com/ck-zhang/eyetrax/blob/84e13a16af168ac7c383f7d50ec901cd6c0ad61d/src/eyetrax/calibration/adaptive.py) · [Filter](https://github.com/ck-zhang/eyetrax/blob/84e13a16af168ac7c383f7d50ec901cd6c0ad61d/src/eyetrax/filters/kalman_ema.py)
- **GazeTracking.** dlib locates the face and 68 landmarks. OpenCV crops each eye and uses calibrated thresholding, contour selection, and image moments to locate the pupil. The left and right classifications are pupil ratios relative to each eye. These are useful for interpreting where the eyes look, while the Android gesture uses yaw in the face transform. [Gaze classification](https://github.com/antoinelame/GazeTracking/blob/fce71359acd5ce6843630eaf3b85558a734b0dfe/gaze_tracking/gaze_tracking.py) · [Pupil extraction](https://github.com/antoinelame/GazeTracking/blob/fce71359acd5ce6843630eaf3b85558a734b0dfe/gaze_tracking/pupil.py)
- **Beam Eye Tracker for ETS2.** The public guide documents head-device emulation, separate head-only and gaze-only profiles, and per-axis tuning. The OpenTrack guide describes recentering and yaw dead zones. These are product controls. EyeControl recognizes an outward turn and requires a return to center before a second swipe. [ETS2 setup and profiles](https://beam.eyeware.tech/games/euro-truck-simulator-2/) · [OpenTrack extension](https://beam.eyeware.tech/opentrack/)
- **OpenTrack.** The neural-network tracker estimates head pose from camera input. The pipeline applies centering, filtering and axis mapping before forwarding pose to an output protocol. The Accela filter applies different dead zones to rotation and translation. EyeControl similarly centers head pose and uses separate thresholds for leaving and returning to center to dispatch one Android touch gesture per excursion. [Tracking pipeline](https://github.com/opentrack/opentrack/blob/4e9ee774ed87d38a0167c8ee3d620c0bb3b26bd6/logic/pipeline.cpp) · [Neural-network tracker](https://github.com/opentrack/opentrack/blob/4e9ee774ed87d38a0167c8ee3d620c0bb3b26bd6/tracker-neuralnet/ftnoir_tracker_neuralnet.cpp) · [Accela filter](https://github.com/opentrack/opentrack/blob/4e9ee774ed87d38a0167c8ee3d620c0bb3b26bd6/filter-accela/ftnoir_filter_accela.cpp)

## Build and verification

With JDK 21, Android SDK Platform 37.1 and Build Tools 36.0.0 installed:

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Gradle downloads Google’s Face Landmarker model and verifies a pinned SHA-256 before embedding it. An offline build can use `EYECONTROL_MODEL_FILE` with the same model and checksum. The app does not request the network permission and does not persist camera frames or face landmarks. Preferences and calibration coefficients stay in app-private storage.

For a signed build, set `EYECONTROL_KEYSTORE` to the release PKCS#12 path and `EYECONTROL_STORE_PASSWORD` to its password, then run `./gradlew :app:assembleRelease`. The key alias is `eyecontrol`. Retain the same key securely for future updates and increment the version code. The release certificate SHA-256 is `39582d9e0ac439504af64e34536fdaa20dd62068edc318f40ab432c154d9686f`.

GitHub Actions runs checks and assembles a debug artifact on pushes to main and pull requests. Manual runs also start an Android 15 emulator, exercise camera startup, pause and stop, then replay head poses and verify the resulting touch strokes in a separate test app. A manual release run on main uses the repository’s `EYECONTROL_KEYSTORE_B64` and `EYECONTROL_STORE_PASSWORD` secrets if configured. The workflow validates the signer before publishing. Release notes are in [RELEASE_NOTES.md](RELEASE_NOTES.md).


The release workflow also accepts a locally signed APK. Push a temporary commit whose parent is the tested source commit and whose tree has `EyeControl.apk` at its root. Run the workflow on main with `publish`, `signed_apk_commit` and `signed_apk_sha256`. The workflow checks the digest, signing certificate, package version and permissions before uploading. If the APK was built from an earlier commit on main, push the version tag at that commit before running the workflow. The workflow can resume a draft release for the same source commit.

## System references

- Apple documents moving-target calibration, dwell, pointer smoothing, snap-to-item and the action menu. [Eye Tracking user guide](https://support.apple.com/en-sa/guide/iphone/iph66057d0f6/26/ios/26) · [Apple demo](https://www.apple.com/newsroom/2024/05/apple-announces-new-accessibility-features-including-eye-tracking/)
- EyeControl uses translucent surfaces and elastic motion in its own layouts. [OPPO ColorOS 17](https://www.oppo.com/en/events/oppo-coloros17/)
- Adaptive Sleep uses system attention detection to manage screen timeout. EyeControl estimates gaze position through the front camera. [AOSP source](https://android.googlesource.com/platform/packages/apps/Settings/+/main/src/com/android/settings/display/AdaptiveSleepPreferenceController.java)
- Android documents the permission and startup rules used by EyeControl. [Camera foreground services](https://developer.android.com/develop/background-work/services/fgs/service-types#camera)
