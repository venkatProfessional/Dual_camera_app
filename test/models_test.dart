import 'package:flutter_test/flutter_test.dart';
import 'package:dual_creator_camera/core/utils/formatters.dart';
import 'package:dual_creator_camera/models/camera_models.dart';

void main() {
  group('PipWindowRect', () {
    test('movedBy clamps within safe margins', () {
      const rect = PipWindowRect(x: 0.6, y: 0.1, width: 0.3, height: 0.25);
      final movedFarRight = rect.movedBy(0.5, 0.9);
      expect(movedFarRight.x, closeTo(1.0 - 0.3 - PipWindowRect.edgeMargin, 1e-6));
      expect(movedFarRight.y, closeTo(1.0 - 0.25 - PipWindowRect.edgeMargin, 1e-6));

      final movedFarLeft = rect.movedBy(-1.0, -1.0);
      expect(movedFarLeft.x, PipWindowRect.edgeMargin);
      expect(movedFarLeft.y, PipWindowRect.edgeMargin);
    });

    test('resizedToWidth respects min/max bounds and preserves position safety', () {
      const rect = PipWindowRect(x: 0.7, y: 0.7, width: 0.25, height: 0.22);
      final grown = rect.resizedToWidth(0.8, 0.9);
      expect(grown.width, PipWindowRect.maxWidth);
      expect(grown.x + grown.width, lessThanOrEqualTo(1.0 - PipWindowRect.edgeMargin + 1e-6));

      final shrunk = rect.resizedToWidth(0.05, 0.9);
      expect(shrunk.width, PipWindowRect.minWidth);
    });
  });

  group('CameraCapabilities', () {
    test('parses supported resolutions and concurrent status from map', () {
      final caps = CameraCapabilities.fromMap({
        'isConcurrentSupported': true,
        'hasBackFlash': true,
        'deviceModel': 'Google Pixel 9',
        'sdkInt': 35,
        'supportedFps': [30, 60],
        'supportedResolutions': [
          {'id': '720p', 'label': 'HD 720p', 'width': 720, 'height': 1280, 'bitrateBps': 8000000},
          {'id': '1080p', 'label': 'FHD 1080p', 'width': 1080, 'height': 1920, 'bitrateBps': 14000000},
        ],
      });

      expect(caps.isConcurrentSupported, isTrue);
      expect(caps.hasBackFlash, isTrue);
      expect(caps.supportedFps, [30, 60]);
      expect(caps.supportedResolutions.length, 2);
      expect(caps.supportedResolutions.last.id, '1080p');
    });
  });

  group('Formatters', () {
    test('formats durations and file sizes accurately', () {
      expect(formatDurationMs(0), '00:00');
      expect(formatDurationMs(65000), '01:05');
      expect(formatDurationMs(3661000), '01:01:01');
      expect(formatFileSize(1536), '2 KB');
      expect(formatFileSize(2048), '2 KB');
      expect(formatFileSize(5 * 1024 * 1024), '5.0 MB');
    });
  });
}
