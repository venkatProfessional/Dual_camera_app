import 'package:flutter/services.dart';
import '../models/camera_models.dart';

class StartPreviewResult {
  const StartPreviewResult({
    required this.textureId,
    required this.outputWidth,
    required this.outputHeight,
    required this.fps,
    required this.resolutionId,
    required this.concurrentActive,
    required this.capabilities,
  });

  final int textureId;
  final int outputWidth;
  final int outputHeight;
  final int fps;
  final String resolutionId;
  final bool concurrentActive;
  final CameraCapabilities capabilities;
}

class DualCameraChannel {
  static const MethodChannel _method = MethodChannel('com.dualcreator.camera/methods');
  static const EventChannel _events = EventChannel('com.dualcreator.camera/events');

  Stream<Map<String, dynamic>> get events => _events.receiveBroadcastStream().map(
        (event) => Map<String, dynamic>.from(event as Map),
      );

  Future<PermissionStatus> checkPermissions() async {
    final map = await _method.invokeMapMethod<dynamic, dynamic>('checkPermissions');
    return PermissionStatus.fromMap(map ?? const {});
  }

  Future<PermissionStatus> requestPermissions() async {
    final map = await _method.invokeMapMethod<dynamic, dynamic>('requestPermissions');
    return PermissionStatus.fromMap(map ?? const {});
  }

  Future<void> openAppSettings() async {
    await _method.invokeMethod<void>('openAppSettings');
  }

  Future<CameraCapabilities> checkCapabilities() async {
    final map = await _method.invokeMapMethod<dynamic, dynamic>('checkCapabilities');
    return CameraCapabilities.fromMap(map ?? const {});
  }

  Future<StartPreviewResult> startPreview({
    required String resolutionId,
    required int fps,
    required bool portrait,
    bool allowSingleFallback = true,
  }) async {
    final map = await _method.invokeMapMethod<dynamic, dynamic>('startPreview', {
      'resolutionId': resolutionId,
      'fps': fps,
      'portrait': portrait,
      'allowSingleFallback': allowSingleFallback,
    });
    final data = map ?? const {};
    return StartPreviewResult(
      textureId: (data['textureId'] as num).toInt(),
      outputWidth: (data['outputWidth'] as num).toInt(),
      outputHeight: (data['outputHeight'] as num).toInt(),
      fps: (data['fps'] as num).toInt(),
      resolutionId: data['resolutionId'] as String,
      concurrentActive: data['concurrentActive'] as bool? ?? false,
      capabilities: CameraCapabilities.fromMap(
        data['capabilities'] as Map<dynamic, dynamic>? ?? const {},
      ),
    );
  }

  Future<void> stopPreview() async {
    await _method.invokeMethod<void>('stopPreview');
  }

  Future<void> updateLayout({
    DualLayoutMode? layoutMode,
    bool? swapped,
    PipWindowRect? pipRect,
    bool? mirrorFront,
  }) async {
    await _method.invokeMethod<void>('updateLayout', {
      if (layoutMode != null) 'layoutMode': layoutMode.id,
      if (swapped != null) 'swapped': swapped,
      if (pipRect != null) ...{
        'pipX': pipRect.x,
        'pipY': pipRect.y,
        'pipW': pipRect.width,
        'pipH': pipRect.height,
      },
      if (mirrorFront != null) 'mirrorFront': mirrorFront,
    });
  }

  Future<Map<String, dynamic>> updateStreamConfig({
    String? resolutionId,
    int? fps,
    bool? portrait,
  }) async {
    final map = await _method.invokeMapMethod<dynamic, dynamic>('updateStreamConfig', {
      if (resolutionId != null) 'resolutionId': resolutionId,
      if (fps != null) 'fps': fps,
      if (portrait != null) 'portrait': portrait,
    });
    return Map<String, dynamic>.from(map ?? const {});
  }

  Future<int> setOrientationMode(OrientationMode mode) async {
    final deg = await _method.invokeMethod<int>('setOrientationMode', {
      'mode': mode.id,
    });
    return deg ?? 0;
  }

  Future<bool> setTorch(bool enabled) async {
    final result = await _method.invokeMethod<bool>('setTorch', {'enabled': enabled});
    return result ?? false;
  }

  Future<bool> setAudioMuted(bool muted) async {
    final result = await _method.invokeMethod<bool>('setAudioMuted', {'muted': muted});
    return result ?? false;
  }

  Future<void> focusAt(double x, double y) async {
    await _method.invokeMethod<void>('focusAt', {'x': x, 'y': y});
  }

  Future<void> startRecording() async {
    await _method.invokeMethod<void>('startRecording');
  }

  Future<void> pauseRecording() async {
    await _method.invokeMethod<void>('pauseRecording');
  }

  Future<void> resumeRecording() async {
    await _method.invokeMethod<void>('resumeRecording');
  }

  Future<GalleryVideo> stopRecording() async {
    final map = await _method.invokeMapMethod<dynamic, dynamic>('stopRecording');
    return GalleryVideo.fromMap(map ?? const {});
  }

  Future<List<GalleryVideo>> getGalleryVideos() async {
    final list = await _method.invokeListMethod<dynamic>('getGalleryVideos');
    return (list ?? const [])
        .whereType<Map<dynamic, dynamic>>()
        .map(GalleryVideo.fromMap)
        .toList();
  }

  Future<bool> deleteGalleryVideo(String uri) async {
    final deleted = await _method.invokeMethod<bool>('deleteGalleryVideo', {'uri': uri});
    return deleted ?? false;
  }

  Future<void> shareVideo(String uri) async {
    await _method.invokeMethod<void>('shareVideo', {'uri': uri});
  }
}
