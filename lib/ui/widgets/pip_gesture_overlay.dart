import 'package:flutter/material.dart';
import '../../core/theme/app_theme.dart';
import '../../models/camera_models.dart';

class PipGestureOverlay extends StatefulWidget {
  const PipGestureOverlay({
    super.key,
    required this.pipRect,
    required this.canvasWidth,
    required this.canvasHeight,
    required this.pipLabel,
    required this.isRecording,
    required this.onPipChanged,
    required this.onTapSwap,
  });

  final PipWindowRect pipRect;
  final double canvasWidth;
  final double canvasHeight;
  final String pipLabel;
  final bool isRecording;
  final ValueChanged<PipWindowRect> onPipChanged;
  final VoidCallback onTapSwap;

  @override
  State<PipGestureOverlay> createState() => _PipGestureOverlayState();
}

class _PipGestureOverlayState extends State<PipGestureOverlay> {
  PipWindowRect? _scaleStartRect;
  Offset? _lastFocalPoint;

  @override
  Widget build(BuildContext context) {
    final left = widget.pipRect.x * widget.canvasWidth;
    final top = widget.pipRect.y * widget.canvasHeight;
    final width = widget.pipRect.width * widget.canvasWidth;
    final height = widget.pipRect.height * widget.canvasHeight;
    final aspectRatio = widget.pipRect.height / widget.pipRect.width;

    return Positioned(
      left: left,
      top: top,
      width: width,
      height: height,
      child: Stack(
        clipBehavior: Clip.none,
        children: [
          Positioned.fill(
            child: GestureDetector(
              behavior: HitTestBehavior.opaque,
              onTap: widget.onTapSwap,
              onScaleStart: (details) {
                _scaleStartRect = widget.pipRect;
                _lastFocalPoint = details.focalPoint;
              },
              onScaleUpdate: (details) {
                final baseRect = _scaleStartRect ?? widget.pipRect;
                final lastFocal = _lastFocalPoint ?? details.focalPoint;
                final delta = details.focalPoint - lastFocal;
                _lastFocalPoint = details.focalPoint;

                var updated = widget.pipRect;
                if ((details.scale - 1.0).abs() > 0.015) {
                  updated = baseRect.resizedToWidth(
                    baseRect.width * details.scale,
                    aspectRatio,
                  );
                }
                if (delta.distance > 0.2) {
                  updated = updated.movedBy(
                    delta.dx / widget.canvasWidth,
                    delta.dy / widget.canvasHeight,
                  );
                }
                widget.onPipChanged(updated);
              },
              onScaleEnd: (_) {
                _scaleStartRect = null;
                _lastFocalPoint = null;
              },
              child: Container(
                decoration: BoxDecoration(
                  borderRadius: BorderRadius.circular(14),
                  border: Border.all(
                    color: Colors.white.withAlpha(31),
                    width: 1,
                  ),
                ),
              ),
            ),
          ),
          // Minimal corner label
          Positioned(
            left: 8,
            top: 8,
            child: IgnorePointer(
              child: AnimatedOpacity(
                opacity: widget.isRecording ? 0.55 : 0.9,
                duration: const Duration(milliseconds: 200),
                child: Container(
                  padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 2),
                  decoration: BoxDecoration(
                    color: Colors.black.withAlpha(140),
                    borderRadius: BorderRadius.circular(6),
                  ),
                  child: Text(
                    widget.pipLabel,
                    style: const TextStyle(
                      fontSize: 9,
                      fontWeight: FontWeight.w700,
                      letterSpacing: 0.8,
                      color: AppColors.cyan,
                    ),
                  ),
                ),
              ),
            ),
          ),
          // Bottom-right resize handle
          Positioned(
            right: -6,
            bottom: -6,
            child: GestureDetector(
              behavior: HitTestBehavior.opaque,
              onPanUpdate: (details) {
                final newWidth =
                    widget.pipRect.width + (details.delta.dx / widget.canvasWidth);
                widget.onPipChanged(
                  widget.pipRect.resizedToWidth(newWidth, aspectRatio),
                );
              },
              child: Container(
                width: 28,
                height: 28,
                alignment: Alignment.center,
                decoration: BoxDecoration(
                  color: AppColors.surface.withAlpha(224),
                  shape: BoxShape.circle,
                  border: Border.all(
                    color: Colors.white.withAlpha(102),
                    width: 1.2,
                  ),
                  boxShadow: const [
                    BoxShadow(
                      color: Colors.black54,
                      blurRadius: 6,
                      offset: Offset(0, 2),
                    ),
                  ],
                ),
                child: const Icon(
                  Icons.open_in_full_rounded,
                  size: 13,
                  color: AppColors.textPrimary,
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }
}
