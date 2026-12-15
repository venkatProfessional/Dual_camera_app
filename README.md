# DualCreator Camera

A Flutter + native Android Kotlin dual-camera creator recording application supporting simultaneous front and rear camera previews, live Picture-in-Picture (draggable & resizable), Split-Screen recording, synchronized microphone audio, pause/resume recording, and automatic Gallery saving via Android `MediaStore`.

## Architecture

### Flutter (`lib/`)
- `lib/main.dart`: App entrypoint and dark edge-to-edge theme setup.
- `lib/models/camera_models.dart`: Immutable domain models (`PipWindowRect`, `CameraCapabilities`, `ResolutionOption`, `GalleryVideo`, `RecordingPhase`, `DualLayoutMode`).
- `lib/services/dual_camera_channel.dart`: Typed `MethodChannel` (`com.dualcreator.camera/methods`) and `EventChannel` (`com.dualcreator.camera/events`) bridge.
- `lib/state/dual_camera_state.dart`: `ChangeNotifier` state coordinator for camera lifecycle, live PiP drag/resize updates, orientation switching, recording state, and gallery management.
- `lib/ui/`: Dark creator HUD (`top_creator_hud.dart`), bottom recording dock (`recording_controls_bar.dart`), interactive PiP gesture layer (`pip_gesture_overlay.dart`), `camera_screen.dart`, `gallery_screen.dart`, and `video_player_screen.dart`.

### Native Android (`android/app/src/main/kotlin/com/dualcreator/camera/`)
- `CameraCapabilityDetector.kt`: Uses `CameraManager.concurrentCameraIds` (API 30+) and `MediaCodecList` to detect simultaneous front+rear hardware support, capture sizes, supported resolutions (720p/1080p/1440p/4K), and FPS (30/60).
- `DualCameraGlRenderer.kt`: Dedicated `EGL14` / OpenGL ES 2.0 compositor drawing both hardware `SurfaceTexture` OES streams into Flutter's `SurfaceTextureEntry` and `MediaCodec`'s encoder `InputSurface` with aspect-fill cropping, sensor rotation, front-camera mirroring, rounded PiP borders, and Split-Screen layout.
- `DualVideoRecorder.kt`: Synchronized H.264 video + AAC-LC (`AudioRecord`) + `MediaMuxer` recorder sharing a single monotonic clock with pause/resume duration subtraction.
- `DualCameraController.kt`: Camera2 concurrent session lifecycle manager with automatic 720p fallback on strict HALs and graceful single-camera fallback on unsupported devices.
- `MediaStoreGalleryManager.kt`: Saves completed MP4 recordings directly to `Movies/DualCreatorCamera/` via `MediaStore`, generates thumbnails, queries saved videos, and posts a `"Video saved successfully"` notification.
- `MainActivity.kt`: Runtime permissions (`CAMERA`, `RECORD_AUDIO`, `POST_NOTIFICATIONS`, `READ_MEDIA_VIDEO`), orientation tracking, and Flutter channel handlers.

## Build & Export APK

Requires Flutter SDK (3.24+ / Dart 3.4+) and Android SDK (API 35, JDK 17):

```bash
flutter pub get
flutter analyze
flutter test
flutter build apk --release
```

The release APK will be generated at:
`build/app/outputs/flutter-apk/app-release.apk`

Install directly onto a connected physical Android device (Android 11+ recommended for hardware concurrent cameras):

```bash
flutter install --release
```
