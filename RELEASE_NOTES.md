# EyeControl 1.0

- Front-camera eye tracking with MediaPipe Face Landmarker, both irises, head-pose compensation, and adaptive cursor smoothing. Frame processing stays on the device.
- Moving-target calibration, profile storage by display orientation and geometry, and automatic recalibration after substantial position changes.
- Dwell taps with a progress ring, target highlighting, scrolling, four swipe directions, and a floating menu with Back, Home, and Recents.
- TikTok feed mode with configurable previous/next zones, return-to-center gating, and floating controls for like, comments, and playback when the feed and controls are identifiable.
- Jetpack Compose settings in English and Russian, system accent colors, light and dark themes, diagnostics, and processing-rate controls.
- Camera foreground notification with Stop, a Quick Settings tile and screen-off shutdown.

Install `EyeControl-v1.0.apk`, enable EyeControl under Android Accessibility, and return to the app to start tracking. Allow front camera access and follow the calibration targets with both eyes.

Hardware tracking accuracy, background behavior, and TikTok controls vary by device and app version. A physical OnePlus 15R and the original TikTok app are outside the automated test coverage.
