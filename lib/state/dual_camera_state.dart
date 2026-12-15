import 'dart:async';
import 'package:flutter/foundation.dart';
import '../models/camera_models.dart';
import '../services/dual_camera_channel.dart';

class DualCameraState extends ChangeNotifier {
  DualCameraState({DualCameraChannel? channel})
      : _channel = channel ?? DualCameraChannel();

  final DualCameraChannel _channel;
  StreamSubscription<Map<String, dynamic>>? _eventSub;

  bool isInitializing = true;
  bool isStartingPreview = false;
  PermissionStatus permissions = const PermissionStatus(
    camera: false,
    audio: false,
    storage: false,
    notifications: false,
  );
  CameraCapabilities? capabilities;
  bool concurrentActive = false;
  bool unsupportedBannerDismissed = false;
  String? errorMessage;

  int? textureId;
  int outputWidth = 1080;
  int outputHeight = 1920;

  DualLayoutMode layoutMode = DualLayoutMode.pip;
  bool swapped = false;
  bool mirrorFront = true;
  bool showGrid = true;
  PipWindowRect pipRect = const PipWindowRect(
    x: 0.60,
    y: 0.14,
    width: 0.33,
    height: 0.34,
  );

  String selectedResolutionId = '1080p';
  int selectedFps = 30;
  OrientationMode orientationMode = OrientationMode.portrait;
  bool isPortraitOutput = true;

  bool isTorchEnabled = false;
  bool isMuted = false;

  RecordingPhase recordingPhase = RecordingPhase.idle;
  int recordingDurationMs = 0;
  double audioLevel = 0.0;

  List<GalleryVideo> galleryVideos = const [];
  bool isLoadingGallery = false;
  String? savedToastMessage;
  int savedToastToken = 0;

  bool get isRecordingOrPaused =>
      recordingPhase == RecordingPhase.recording ||
      recordingPhase == RecordingPhase.paused;

  GalleryVideo? get latestVideo =>
      galleryVideos.isNotEmpty ? galleryVideos.first : null;

  ResolutionOption get activeResolution {
    final list = capabilities?.supportedResolutions ?? const [];
    return list.firstWhere(
      (r) => r.id == selectedResolutionId,
      orElse: () => list.isNotEmpty
          ? list.first
          : const ResolutionOption(
              id: '1080p',
              label: 'FHD 1080p',
              width: 1080,
              height: 1920,
              bitrateBps: 14000000,
            ),
    );
  }

  Future<void> initialize() async {
    isInitializing = true;
    errorMessage = null;
    notifyListeners();

    _eventSub ??= _channel.events.listen(_handleNativeEvent);

    try {
      permissions = await _channel.checkPermissions();
      if (!permissions.camera) {
        permissions = await _channel.requestPermissions();
      }
      if (!permissions.camera) {
        isInitializing = false;
        notifyListeners();
        return;
      }

      await _startEngine();
      await refreshGallery();
    } catch (e) {
      errorMessage = e.toString();
    } finally {
      isInitializing = false;
      notifyListeners();
    }
  }

  Future<void> requestPermissionsAndStart() async {
    errorMessage = null;
    permissions = await _channel.requestPermissions();
    notifyListeners();
    if (permissions.camera) {
      isInitializing = true;
      notifyListeners();
      try {
        await _startEngine();
        await refreshGallery();
      } catch (e) {
        errorMessage = e.toString();
      } finally {
        isInitializing = false;
        notifyListeners();
      }
    }
  }

  Future<void> openSettings() => _channel.openAppSettings();

  Future<void> _startEngine() async {
    if (isStartingPreview) return;
    isStartingPreview = true;
    try {
      final caps = await _channel.checkCapabilities();
      capabilities = caps;
      if (!caps.supportedResolutions.any((r) => r.id == selectedResolutionId)) {
        selectedResolutionId = caps.supportedResolutions.last.id;
      }
      if (!caps.supportedFps.contains(selectedFps)) {
        selectedFps = caps.supportedFps.first;
      }

      await _channel.setOrientationMode(orientationMode);
      final result = await _channel.startPreview(
        resolutionId: selectedResolutionId,
        fps: selectedFps,
        portrait: isPortraitOutput,
        allowSingleFallback: true,
      );
      textureId = result.textureId;
      outputWidth = result.outputWidth;
      outputHeight = result.outputHeight;
      selectedFps = result.fps;
      selectedResolutionId = result.resolutionId;
      concurrentActive = result.concurrentActive;
      capabilities = result.capabilities;
      await _syncLayoutToNative();
    } finally {
      isStartingPreview = false;
    }
  }

  Future<void> handleLifecyclePaused() async {
    if (isRecordingOrPaused) {
      await pauseRecording();
    }
    try {
      await _channel.stopPreview();
    } catch (_) {}
  }

  Future<void> handleLifecycleResumed() async {
    if (!permissions.camera || isInitializing) return;
    try {
      await _startEngine();
      notifyListeners();
    } catch (e) {
      errorMessage = e.toString();
      notifyListeners();
    }
  }

  Future<void> setLayoutMode(DualLayoutMode mode) async {
    if (layoutMode == mode) return;
    layoutMode = mode;
    notifyListeners();
    await _syncLayoutToNative();
  }

  Future<void> swapCameras() async {
    swapped = !swapped;
    notifyListeners();
    await _syncLayoutToNative();
  }

  Future<void> toggleMirrorFront() async {
    mirrorFront = !mirrorFront;
    notifyListeners();
    await _syncLayoutToNative();
  }

  void toggleGrid() {
    showGrid = !showGrid;
    notifyListeners();
  }

  Future<void> focusAt(double nx, double ny) => _channel.focusAt(nx, ny);

  void updatePipRectLive(PipWindowRect nextRect) {
    pipRect = nextRect;
    notifyListeners();
    unawaited(_channel.updateLayout(pipRect: pipRect));
  }

  Future<void> selectResolution(String resolutionId) async {
    if (isRecordingOrPaused || selectedResolutionId == resolutionId) return;
    selectedResolutionId = resolutionId;
    notifyListeners();
    try {
      final res = await _channel.updateStreamConfig(resolutionId: resolutionId);
      outputWidth = (res['outputWidth'] as num?)?.toInt() ?? outputWidth;
      outputHeight = (res['outputHeight'] as num?)?.toInt() ?? outputHeight;
      notifyListeners();
    } catch (e) {
      errorMessage = e.toString();
      notifyListeners();
    }
  }

  Future<void> selectFps(int fps) async {
    if (isRecordingOrPaused || selectedFps == fps) return;
    selectedFps = fps;
    notifyListeners();
    try {
      await _channel.updateStreamConfig(fps: fps);
    } catch (e) {
      errorMessage = e.toString();
      notifyListeners();
    }
  }

  Future<void> cycleOrientationMode() async {
    if (isRecordingOrPaused) return;
    final next = switch (orientationMode) {
      OrientationMode.portrait => OrientationMode.landscape,
      OrientationMode.landscape => OrientationMode.auto,
      OrientationMode.auto => OrientationMode.portrait,
    };
    await setOrientationMode(next);
  }

  Future<void> setOrientationMode(OrientationMode mode) async {
    if (isRecordingOrPaused) return;
    orientationMode = mode;
    await _channel.setOrientationMode(mode);

    final nextPortrait = switch (mode) {
      OrientationMode.portrait => true,
      OrientationMode.landscape => false,
      OrientationMode.auto => isPortraitOutput,
    };
    await _applyOutputOrientation(nextPortrait);
  }

  Future<void> _applyOutputOrientation(bool portrait) async {
    if (isPortraitOutput == portrait) return;
    isPortraitOutput = portrait;
    pipRect = pipRect.adaptedForOrientation(isPortrait: portrait);
    notifyListeners();
    try {
      final res = await _channel.updateStreamConfig(portrait: portrait);
      outputWidth = (res['outputWidth'] as num?)?.toInt() ?? outputWidth;
      outputHeight = (res['outputHeight'] as num?)?.toInt() ?? outputHeight;
      await _syncLayoutToNative();
      notifyListeners();
    } catch (e) {
      errorMessage = e.toString();
      notifyListeners();
    }
  }

  Future<void> toggleTorch() async {
    if (!(capabilities?.hasBackFlash ?? false)) return;
    final next = !isTorchEnabled;
    isTorchEnabled = await _channel.setTorch(next);
    notifyListeners();
  }

  Future<void> toggleMute() async {
    final next = !isMuted;
    isMuted = await _channel.setAudioMuted(next);
    notifyListeners();
  }

  Future<void> startRecording() async {
    if (recordingPhase != RecordingPhase.idle) return;
    errorMessage = null;
    try {
      recordingDurationMs = 0;
      recordingPhase = RecordingPhase.recording;
      notifyListeners();
      await _channel.startRecording();
    } catch (e) {
      recordingPhase = RecordingPhase.idle;
      errorMessage = 'Could not start recording: $e';
      notifyListeners();
    }
  }

  Future<void> pauseRecording() async {
    if (recordingPhase != RecordingPhase.recording) return;
    await _channel.pauseRecording();
    recordingPhase = RecordingPhase.paused;
    audioLevel = 0;
    notifyListeners();
  }

  Future<void> resumeRecording() async {
    if (recordingPhase != RecordingPhase.paused) return;
    await _channel.resumeRecording();
    recordingPhase = RecordingPhase.recording;
    notifyListeners();
  }

  Future<GalleryVideo?> stopRecording() async {
    if (!isRecordingOrPaused) return null;
    recordingPhase = RecordingPhase.saving;
    audioLevel = 0;
    notifyListeners();
    try {
      final saved = await _channel.stopRecording();
      recordingPhase = RecordingPhase.idle;
      recordingDurationMs = 0;
      savedToastMessage = 'Video saved successfully';
      savedToastToken++;
      galleryVideos = [saved, ...galleryVideos.where((v) => v.id != saved.id)];
      notifyListeners();
      return saved;
    } catch (e) {
      recordingPhase = RecordingPhase.idle;
      recordingDurationMs = 0;
      errorMessage = 'Failed to save recording: $e';
      notifyListeners();
      return null;
    }
  }

  Future<void> refreshGallery() async {
    isLoadingGallery = true;
    notifyListeners();
    try {
      galleryVideos = await _channel.getGalleryVideos();
    } catch (e) {
      errorMessage = 'Failed to load gallery: $e';
    } finally {
      isLoadingGallery = false;
      notifyListeners();
    }
  }

  Future<bool> deleteVideo(GalleryVideo video) async {
    final deleted = await _channel.deleteGalleryVideo(video.uri);
    if (deleted) {
      galleryVideos = galleryVideos.where((v) => v.uri != video.uri).toList();
      notifyListeners();
    }
    return deleted;
  }

  Future<void> shareVideo(GalleryVideo video) => _channel.shareVideo(video.uri);

  void dismissUnsupportedBanner() {
    unsupportedBannerDismissed = true;
    notifyListeners();
  }

  void clearError() {
    errorMessage = null;
    notifyListeners();
  }

  Future<void> _syncLayoutToNative() async {
    await _channel.updateLayout(
      layoutMode: layoutMode,
      swapped: swapped,
      pipRect: pipRect,
      mirrorFront: mirrorFront,
    );
  }

  void _handleNativeEvent(Map<String, dynamic> event) {
    final type = event['type'] as String?;
    switch (type) {
      case 'recordingStatus':
        final stateStr = event['state'] as String? ?? 'idle';
        final dur = (event['durationMs'] as num?)?.toInt() ?? 0;
        final level = (event['audioLevel'] as num?)?.toDouble() ?? 0.0;
        if (recordingPhase != RecordingPhase.saving) {
          recordingPhase = switch (stateStr) {
            'recording' => RecordingPhase.recording,
            'paused' => RecordingPhase.paused,
            _ => RecordingPhase.idle,
          };
          recordingDurationMs = dur;
          audioLevel = level;
          notifyListeners();
        }
        break;
      case 'orientationChanged':
        if (orientationMode == OrientationMode.auto && !isRecordingOrPaused) {
          final isPortrait = event['isPortrait'] as bool? ?? true;
          unawaited(_applyOutputOrientation(isPortrait));
        }
        break;
      case 'cameraError':
      case 'warning':
        errorMessage = event['message'] as String? ?? 'Camera warning';
        notifyListeners();
        break;
    }
  }

  @override
  void dispose() {
    _eventSub?.cancel();
    unawaited(_channel.stopPreview());
    super.dispose();
  }
}
