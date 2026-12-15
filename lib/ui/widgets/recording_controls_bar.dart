import 'dart:io';
import 'package:flutter/material.dart';
import '../../core/theme/app_theme.dart';
import '../../models/camera_models.dart';

class RecordingControlsBar extends StatelessWidget {
  const RecordingControlsBar({
    super.key,
    required this.recordingPhase,
    required this.layoutMode,
    required this.concurrentActive,
    required this.isMuted,
    required this.showGrid,
    required this.hasFlash,
    required this.isTorchEnabled,
    required this.isPortraitOutput,
    required this.resolutionLabel,
    required this.fps,
    required this.latestVideo,
    required this.onStartRecord,
    required this.onPauseRecord,
    required this.onResumeRecord,
    required this.onStopRecord,
    required this.onLayoutChanged,
    required this.onSwapCameras,
    required this.onToggleMute,
    required this.onToggleGrid,
    required this.onToggleTorch,
    required this.onCycleOrientation,
    required this.onOpenQualitySheet,
    required this.onOpenGallery,
    this.compact = false,
  });

  final RecordingPhase recordingPhase;
  final DualLayoutMode layoutMode;
  final bool concurrentActive;
  final bool isMuted;
  final bool showGrid;
  final bool hasFlash;
  final bool isTorchEnabled;
  final bool isPortraitOutput;
  final String resolutionLabel;
  final int fps;
  final GalleryVideo? latestVideo;
  final VoidCallback onStartRecord;
  final VoidCallback onPauseRecord;
  final VoidCallback onResumeRecord;
  final VoidCallback onStopRecord;
  final ValueChanged<DualLayoutMode> onLayoutChanged;
  final VoidCallback onSwapCameras;
  final VoidCallback onToggleMute;
  final VoidCallback onToggleGrid;
  final VoidCallback onToggleTorch;
  final VoidCallback onCycleOrientation;
  final VoidCallback onOpenQualitySheet;
  final VoidCallback onOpenGallery;
  final bool compact;

  @override
  Widget build(BuildContext context) {
    final isIdle = recordingPhase == RecordingPhase.idle;
    final isRecording = recordingPhase == RecordingPhase.recording;
    final isPaused = recordingPhase == RecordingPhase.paused;
    final isSaving = recordingPhase == RecordingPhase.saving;
    final shutterOuter = compact ? 64.0 : 74.0;
    final shutterInnerIdle = compact ? 50.0 : 58.0;
    final shutterInnerStop = compact ? 24.0 : 28.0;

    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        // Floating translucent creator pill bar (inspired by pro Dual Vlog UI)
        Container(
          padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 7),
          decoration: BoxDecoration(
            color: Colors.black.withAlpha(140),
            borderRadius: BorderRadius.circular(28),
            border: Border.all(color: Colors.white.withAlpha(36)),
          ),
          child: SingleChildScrollView(
            scrollDirection: Axis.horizontal,
            child: Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                if (hasFlash) ...[
                  _PillIconBtn(
                    icon: isTorchEnabled ? Icons.flash_on_rounded : Icons.flash_off_rounded,
                    active: isTorchEnabled,
                    activeColor: AppColors.amber,
                    tooltip: 'Flash',
                    onTap: onToggleTorch,
                  ),
                  const SizedBox(width: 8),
                ],
                _PillIconBtn(
                  icon: Icons.grid_on_rounded,
                  active: showGrid,
                  activeColor: Colors.white,
                  tooltip: 'Grid',
                  onTap: onToggleGrid,
                ),
                const SizedBox(width: 8),
                _PillTextBtn(
                  label: isPortraitOutput ? '9:16' : '16:9',
                  enabled: isIdle && !isSaving,
                  onTap: onCycleOrientation,
                ),
                const SizedBox(width: 8),
                _PillTextBtn(
                  label: '$resolutionLabel\n$fps',
                  enabled: isIdle && !isSaving,
                  onTap: onOpenQualitySheet,
                ),
                const SizedBox(width: 8),
                if (concurrentActive) ...[
                  _PillIconBtn(
                    icon: Icons.picture_in_picture_alt_rounded,
                    active: layoutMode == DualLayoutMode.pip,
                    activeColor: AppColors.amber,
                    tooltip: 'Picture-in-Picture',
                    onTap: () => onLayoutChanged(DualLayoutMode.pip),
                  ),
                  const SizedBox(width: 6),
                  _PillIconBtn(
                    icon: Icons.splitscreen_rounded,
                    active: layoutMode == DualLayoutMode.split,
                    activeColor: AppColors.amber,
                    tooltip: 'Split Screen',
                    onTap: () => onLayoutChanged(DualLayoutMode.split),
                  ),
                  const SizedBox(width: 8),
                ],
                _PillIconBtn(
                  icon: isMuted ? Icons.mic_off_rounded : Icons.mic_rounded,
                  active: !isMuted,
                  activeColor: AppColors.cyan,
                  tooltip: isMuted ? 'Unmute Mic' : 'Mute Mic',
                  onTap: onToggleMute,
                ),
              ],
            ),
          ),
        ),
        SizedBox(height: compact ? 10 : 16),

        // Bottom shutter row: Gallery | Record/Stop (+ Pause/Resume) | Camera Swap
        Padding(
          padding: const EdgeInsets.symmetric(horizontal: 10),
          child: Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              // Gallery thumbnail
              Opacity(
                opacity: (isIdle && !isSaving) ? 1.0 : 0.4,
                child: GestureDetector(
                  onTap: (isIdle && !isSaving) ? onOpenGallery : null,
                  child: Container(
                    width: compact ? 44 : 50,
                    height: compact ? 44 : 50,
                    decoration: BoxDecoration(
                      color: AppColors.surfaceElevated,
                      shape: BoxShape.circle,
                      border: Border.all(color: Colors.white30, width: 1.5),
                    ),
                    clipBehavior: Clip.antiAlias,
                    child: _buildGalleryThumb(),
                  ),
                ),
              ),

              // Center shutter + pause/resume
              Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  if (isRecording || isPaused) ...[
                    _PauseResumePill(
                      isPaused: isPaused,
                      onTap: isPaused ? onResumeRecord : onPauseRecord,
                    ),
                    const SizedBox(width: 16),
                  ],
                  GestureDetector(
                    onTap: isSaving
                        ? null
                        : (isIdle ? onStartRecord : onStopRecord),
                    child: Container(
                      width: shutterOuter,
                      height: shutterOuter,
                      decoration: BoxDecoration(
                        shape: BoxShape.circle,
                        color: Colors.white.withAlpha(235),
                        border: Border.all(
                          color: isSaving ? AppColors.textSecondary : Colors.white,
                          width: 3,
                        ),
                      ),
                      alignment: Alignment.center,
                      child: isSaving
                          ? const SizedBox(
                              width: 26,
                              height: 26,
                              child: CircularProgressIndicator(
                                strokeWidth: 3,
                                color: AppColors.crimson,
                              ),
                            )
                          : AnimatedContainer(
                              duration: const Duration(milliseconds: 200),
                              curve: Curves.easeOutCubic,
                              width: isIdle ? shutterInnerIdle : shutterInnerStop,
                              height: isIdle ? shutterInnerIdle : shutterInnerStop,
                              decoration: BoxDecoration(
                                color: AppColors.crimson,
                                borderRadius: BorderRadius.circular(isIdle ? 30 : 7),
                              ),
                            ),
                    ),
                  ),
                ],
              ),

              // Swap cameras button
              GestureDetector(
                onTap: onSwapCameras,
                child: Container(
                  width: compact ? 44 : 50,
                  height: compact ? 44 : 50,
                  decoration: BoxDecoration(
                    color: Colors.black.withAlpha(135),
                    shape: BoxShape.circle,
                    border: Border.all(color: Colors.white24),
                  ),
                  child: const Icon(
                    Icons.cameraswitch_rounded,
                    size: 22,
                    color: Colors.white,
                  ),
                ),
              ),
            ],
          ),
        ),
      ],
    );
  }

  Widget _buildGalleryThumb() {
    final thumb = latestVideo?.thumbnailPath;
    if (thumb != null && File(thumb).existsSync()) {
      return Stack(
        fit: StackFit.expand,
        children: [
          Image.file(File(thumb), fit: BoxFit.cover),
          Container(
            alignment: Alignment.center,
            color: Colors.black.withAlpha(55),
            child: const Icon(
              Icons.play_arrow_rounded,
              size: 20,
              color: Colors.white,
            ),
          ),
        ],
      );
    }
    return const Icon(
      Icons.video_library_rounded,
      color: AppColors.textSecondary,
      size: 22,
    );
  }
}

class _PillIconBtn extends StatelessWidget {
  const _PillIconBtn({
    required this.icon,
    required this.active,
    required this.activeColor,
    required this.tooltip,
    required this.onTap,
  });

  final IconData icon;
  final bool active;
  final Color activeColor;
  final String tooltip;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return Tooltip(
      message: tooltip,
      child: GestureDetector(
        onTap: onTap,
        child: Container(
          width: 34,
          height: 34,
          decoration: BoxDecoration(
            color: active ? activeColor.withAlpha(48) : Colors.transparent,
            shape: BoxShape.circle,
            border: Border.all(
              color: active ? activeColor.withAlpha(180) : Colors.transparent,
            ),
          ),
          child: Icon(
            icon,
            size: 18,
            color: active ? activeColor : Colors.white70,
          ),
        ),
      ),
    );
  }
}

class _PillTextBtn extends StatelessWidget {
  const _PillTextBtn({
    required this.label,
    required this.enabled,
    required this.onTap,
  });

  final String label;
  final bool enabled;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return Opacity(
      opacity: enabled ? 1.0 : 0.45,
      child: GestureDetector(
        onTap: enabled ? onTap : null,
        child: Container(
          padding: const EdgeInsets.symmetric(horizontal: 9, vertical: 4),
          decoration: BoxDecoration(
            color: Colors.white.withAlpha(20),
            borderRadius: BorderRadius.circular(14),
          ),
          child: Text(
            label,
            textAlign: TextAlign.center,
            style: const TextStyle(
              fontSize: 10.5,
              height: 1.1,
              fontWeight: FontWeight.w700,
              color: Colors.white,
            ),
          ),
        ),
      ),
    );
  }
}

class _PauseResumePill extends StatelessWidget {
  const _PauseResumePill({
    required this.isPaused,
    required this.onTap,
  });

  final bool isPaused;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final color = isPaused ? AppColors.emerald : AppColors.amber;
    return GestureDetector(
      onTap: onTap,
      child: Container(
        padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 10),
        decoration: BoxDecoration(
          color: color.withAlpha(46),
          borderRadius: BorderRadius.circular(24),
          border: Border.all(color: color.withAlpha(166)),
        ),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            Icon(
              isPaused ? Icons.play_arrow_rounded : Icons.pause_rounded,
              color: color,
              size: 20,
            ),
            const SizedBox(width: 4),
            Text(
              isPaused ? 'Resume' : 'Pause',
              style: TextStyle(
                color: color,
                fontSize: 12,
                fontWeight: FontWeight.w700,
              ),
            ),
          ],
        ),
      ),
    );
  }
}
