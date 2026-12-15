import 'dart:math' as math;

enum DualLayoutMode {
  pip('pip', 'PiP'),
  split('split', 'Split');

  const DualLayoutMode(this.id, this.label);
  final String id;
  final String label;
}

enum RecordingPhase {
  idle,
  recording,
  paused,
  saving,
}

enum OrientationMode {
  auto('auto', 'Auto'),
  portrait('portrait', 'Portrait'),
  landscape('landscape', 'Landscape');

  const OrientationMode(this.id, this.label);
  final String id;
  final String label;
}

class PipWindowRect {
  const PipWindowRect({
    required this.x,
    required this.y,
    required this.width,
    required this.height,
  });

  final double x;
  final double y;
  final double width;
  final double height;

  static const double minWidth = 0.18;
  static const double maxWidth = 0.56;
  static const double edgeMargin = 0.025;

  PipWindowRect copyWith({
    double? x,
    double? y,
    double? width,
    double? height,
  }) {
    return PipWindowRect(
      x: x ?? this.x,
      y: y ?? this.y,
      width: width ?? this.width,
      height: height ?? this.height,
    );
  }

  PipWindowRect movedBy(double dx, double dy) {
    final maxX = math.max<double>(edgeMargin, 1.0 - width - edgeMargin);
    final maxY = math.max<double>(edgeMargin, 1.0 - height - edgeMargin);
    final nextX = (x + dx).clamp(edgeMargin, maxX).toDouble();
    final nextY = (y + dy).clamp(edgeMargin, maxY).toDouble();
    return copyWith(x: nextX, y: nextY);
  }

  PipWindowRect resizedToWidth(double newWidth, double aspectRatio) {
    final clampedW = newWidth.clamp(minWidth, maxWidth).toDouble();
    final clampedH = (clampedW * aspectRatio).clamp(0.14, 0.52).toDouble();
    final maxX = math.max<double>(edgeMargin, 1.0 - clampedW - edgeMargin);
    final maxY = math.max<double>(edgeMargin, 1.0 - clampedH - edgeMargin);
    final nextX = x.clamp(edgeMargin, maxX).toDouble();
    final nextY = y.clamp(edgeMargin, maxY).toDouble();
    return PipWindowRect(
      x: nextX,
      y: nextY,
      width: clampedW,
      height: clampedH,
    );
  }

  PipWindowRect adaptedForOrientation({required bool isPortrait}) {
    // In portrait output (9:16), a 3:4 normalized PiP looks balanced;
    // in landscape output (16:9), adjust width/height proportionally.
    final nextW = (isPortrait ? width.clamp(minWidth, 0.48) : (width * 0.72).clamp(minWidth, 0.38)).toDouble();
    final nextH = (isPortrait ? (nextW * 0.88).clamp(0.16, 0.42) : (nextW * 1.15).clamp(0.20, 0.50)).toDouble();
    final maxX = math.max<double>(edgeMargin, 1.0 - nextW - edgeMargin);
    final maxY = math.max<double>(edgeMargin, 1.0 - nextH - edgeMargin);
    final nextX = x.clamp(edgeMargin, maxX).toDouble();
    final nextY = y.clamp(edgeMargin, maxY).toDouble();
    return PipWindowRect(
      x: nextX,
      y: nextY,
      width: nextW,
      height: nextH,
    );
  }
}

class ResolutionOption {
  const ResolutionOption({
    required this.id,
    required this.label,
    required this.width,
    required this.height,
    required this.bitrateBps,
  });

  final String id;
  final String label;
  final int width;
  final int height;
  final int bitrateBps;

  factory ResolutionOption.fromMap(Map<dynamic, dynamic> map) {
    return ResolutionOption(
      id: map['id'] as String? ?? '1080p',
      label: map['label'] as String? ?? 'FHD 1080p',
      width: (map['width'] as num?)?.toInt() ?? 1080,
      height: (map['height'] as num?)?.toInt() ?? 1920,
      bitrateBps: (map['bitrateBps'] as num?)?.toInt() ?? 14000000,
    );
  }

  @override
  bool operator ==(Object other) =>
      identical(this, other) ||
      other is ResolutionOption && runtimeType == other.runtimeType && id == other.id;

  @override
  int get hashCode => id.hashCode;
}

class CameraCapabilities {
  const CameraCapabilities({
    required this.isConcurrentSupported,
    required this.unsupportedReason,
    required this.hasBackFlash,
    required this.supportedResolutions,
    required this.supportedFps,
    required this.deviceModel,
    required this.sdkInt,
  });

  final bool isConcurrentSupported;
  final String? unsupportedReason;
  final bool hasBackFlash;
  final List<ResolutionOption> supportedResolutions;
  final List<int> supportedFps;
  final String deviceModel;
  final int sdkInt;

  factory CameraCapabilities.fromMap(Map<dynamic, dynamic> map) {
    final resList = (map['supportedResolutions'] as List<dynamic>? ?? const [])
        .whereType<Map<dynamic, dynamic>>()
        .map(ResolutionOption.fromMap)
        .toList();
    final fpsList = (map['supportedFps'] as List<dynamic>? ?? const [30])
        .whereType<num>()
        .map((e) => e.toInt())
        .toList();

    return CameraCapabilities(
      isConcurrentSupported: map['isConcurrentSupported'] as bool? ?? false,
      unsupportedReason: map['unsupportedReason'] as String?,
      hasBackFlash: map['hasBackFlash'] as bool? ?? false,
      supportedResolutions: resList.isNotEmpty
          ? resList
          : const [
              ResolutionOption(
                id: '1080p',
                label: 'FHD 1080p',
                width: 1080,
                height: 1920,
                bitrateBps: 14000000,
              ),
            ],
      supportedFps: fpsList.isNotEmpty ? fpsList : const [30],
      deviceModel: map['deviceModel'] as String? ?? 'Android Device',
      sdkInt: (map['sdkInt'] as num?)?.toInt() ?? 30,
    );
  }
}

class PermissionStatus {
  const PermissionStatus({
    required this.camera,
    required this.audio,
    required this.storage,
    required this.notifications,
  });

  final bool camera;
  final bool audio;
  final bool storage;
  final bool notifications;

  bool get allRequired => camera && audio;

  factory PermissionStatus.fromMap(Map<dynamic, dynamic> map) {
    return PermissionStatus(
      camera: map['camera'] as bool? ?? false,
      audio: map['audio'] as bool? ?? false,
      storage: map['storage'] as bool? ?? false,
      notifications: map['notifications'] as bool? ?? false,
    );
  }
}

class GalleryVideo {
  const GalleryVideo({
    required this.id,
    required this.uri,
    required this.displayName,
    required this.durationMs,
    required this.width,
    required this.height,
    required this.sizeBytes,
    required this.dateAddedMs,
    required this.thumbnailPath,
    required this.relativePath,
  });

  final int id;
  final String uri;
  final String displayName;
  final int durationMs;
  final int width;
  final int height;
  final int sizeBytes;
  final int dateAddedMs;
  final String? thumbnailPath;
  final String relativePath;

  String get resolutionTag {
    final shortSide = math.min(width, height);
    if (shortSide >= 2160) return '4K';
    if (shortSide >= 1440) return '1440p';
    if (shortSide >= 1080) return '1080p';
    if (shortSide >= 720) return '720p';
    return '${width}x$height';
  }

  factory GalleryVideo.fromMap(Map<dynamic, dynamic> map) {
    return GalleryVideo(
      id: (map['id'] as num?)?.toInt() ?? 0,
      uri: map['uri'] as String? ?? '',
      displayName: map['displayName'] as String? ?? 'DualCreator.mp4',
      durationMs: (map['durationMs'] as num?)?.toInt() ?? 0,
      width: (map['width'] as num?)?.toInt() ?? 1080,
      height: (map['height'] as num?)?.toInt() ?? 1920,
      sizeBytes: (map['sizeBytes'] as num?)?.toInt() ?? 0,
      dateAddedMs: (map['dateAddedMs'] as num?)?.toInt() ?? 0,
      thumbnailPath: map['thumbnailPath'] as String?,
      relativePath: map['relativePath'] as String? ?? 'Movies/DualCreatorCamera',
    );
  }
}
