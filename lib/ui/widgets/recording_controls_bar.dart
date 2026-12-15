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
    required this.latestVideo,
    required this.onStartRecord,
    required this.onPauseRecord,
    required this.onResumeRecord,
    required this.onStopRecord,
    required this.onLayoutChanged,
    required this.onSwapCameras,
    required this.onToggleMute,
    required this.onOpenGallery,
    this.compact = false,
  });

  final RecordingPhase recordingPhase;
  final DualLayoutMode layoutMode;
  final bool concurrentActive;
  final bool isMuted;
  final GalleryVideo? latestVideo;
  final VoidCallback onStartRecord;
  final VoidCallback onPauseRecord;
  final VoidCallback onResumeRecord;
  final VoidCallback onStopRecord;
  final ValueChanged<DualLayoutMode> onLayoutChanged;
  final VoidCallback onSwapCameras;
  final VoidCallback onToggleMute;
  final VoidCallback onOpenGallery;
  final bool compact;

  @override
  Widget build(BuildContext context) {
    final isIdle = recordingPhase == RecordingPhase.idle;
    final isRecording = recordingPhase == RecordingPhase.recording;
    final isPaused = recordingPhase == RecordingPhase.paused;
    final isSaving = recordingPhase == RecordingPhase.saving;
    final shutterOuter = compact ? 64.0 : 76.0;
    final shutterInnerIdle = compact ? 50.0 : 60.0;
    final shutterInnerStop = compact ? 24.0 : 30.0;

    return Container(
      padding: EdgeInsets.symmetric(horizontal: 16, vertical: compact ? 8 : 14),
      decoration: BoxDecoration(
        color: AppColors.glassOverlay,
        borderRadius: BorderRadius.circular(28),
        border: Border.all(color: AppColors.borderSubtle),
      ),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          // Secondary layout & mic bar
          Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              if (concurrentActive)
                Container(
                  padding: const EdgeInsets.all(3),
                  decoration: BoxDecoration(
                    color: Colors.black.withAlpha(115),
                    borderRadius: BorderRadius.circular(20),
                    border: Border.all(color: AppColors.borderSubtle),
                  ),
                  child: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      _LayoutChip(
                        icon: Icons.picture_in_picture_alt_rounded,
                        label: 'PiP',
                        selected: layoutMode == DualLayoutMode.pip,
                        onTap: () => onLayoutChanged(DualLayoutMode.pip),
                      ),
                      _LayoutChip(
                        icon: Icons.splitscreen_rounded,
                        label: 'Split',
                        selected: layoutMode == DualLayoutMode.split,
                        onTap: () => onLayoutChanged(DualLayoutMode.split),
                      ),
                    ],
                  ),
                )
              else
                Container(
                  padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
                  decoration: BoxDecoration(
                    color: Colors.black.withAlpha(102),
                    borderRadius: BorderRadius.circular(16),
                  ),
                  child: const Text(
                    'Single Cam Mode',
                    style: TextStyle(
                      fontSize: 11,
                      fontWeight: FontWeight.w600,
                      color: AppColors.textSecondary,
                    ),
                  ),
                ),
              Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  _CircleActionButton(
                    icon: isMuted ? Icons.mic_off_rounded : Icons.mic_rounded,
                    active: isMuted,
                    activeColor: AppColors.amber,
                    tooltip: isMuted ? 'Unmute mic' : 'Mute mic',
                    onTap: onToggleMute,
                  ),
                  const SizedBox(width: 10),
                  _CircleActionButton(
                    icon: Icons.cameraswitch_rounded,
                    tooltip: 'Swap cameras',
                    onTap: onSwapCameras,
                  ),
                ],
              ),
            ],
          ),
          SizedBox(height: compact ? 8 : 16),
          // Primary shutter / pause / gallery row
          Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              // Gallery thumbnail
              Opacity(
                opacity: (isIdle && !isSaving) ? 1.0 : 0.4,
                child: GestureDetector(
                  onTap: (isIdle && !isSaving) ? onOpenGallery : null,
                  child: Container(
                    width: compact ? 44 : 52,
                    height: compact ? 44 : 52,
                    decoration: BoxDecoration(
                      color: AppColors.surfaceElevated,
                      borderRadius: BorderRadius.circular(14),
                      border: Border.all(color: Colors.white24, width: 1.5),
                    ),
                    clipBehavior: Clip.antiAlias,
                    child: _buildGalleryThumb(),
                  ),
                ),
              ),

              // Center Record / Stop / Pause controls
              Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  if (isRecording || isPaused) ...[
                    _PauseResumePill(
                      isPaused: isPaused,
                      onTap: isPaused ? onResumeRecord : onPauseRecord,
                    ),
                    const SizedBox(width: 18),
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
                        border: Border.all(
                          color: isSaving ? AppColors.textSecondary : Colors.white,
                          width: 3.5,
                        ),
                      ),
                      alignment: Alignment.center,
                      child: isSaving
                          ? const SizedBox(
                              width: 28,
                              height: 28,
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
                                borderRadius: BorderRadius.circular(isIdle ? 30 : 8),
                                boxShadow: [
                                  BoxShadow(
                                    color: AppColors.crimson.withAlpha(115),
                                    blurRadius: 16,
                                  ),
                                ],
                              ),
                            ),
                    ),
                  ),
                ],
              ),

              // Right spacer / status mirror to keep record button centered
              SizedBox(
                width: 52,
                child: isSaving
                    ? const Text(
                        'Saving',
                        textAlign: TextAlign.center,
                        style: TextStyle(
                          fontSize: 11,
                          fontWeight: FontWeight.w600,
                          color: AppColors.textSecondary,
                        ),
                      )
                    : const SizedBox.shrink(),
              ),
            ],
          ),
        ],
      ),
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
            alignment: Alignment.bottomRight,
            padding: const EdgeInsets.all(4),
            child: const Icon(
              Icons.play_circle_filled_rounded,
              size: 16,
              color: Colors.white,
            ),
          ),
        ],
      );
    }
    return const Icon(
      Icons.video_library_rounded,
      color: AppColors.textSecondary,
      size: 24,
    );
  }
}

class _LayoutChip extends StatelessWidget {
  const _LayoutChip({
    required this.icon,
    required this.label,
    required this.selected,
    required this.onTap,
  });

  final IconData icon;
  final String label;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return GestureDetector(
      onTap: onTap,
      child: AnimatedContainer(
        duration: const Duration(milliseconds: 180),
        padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 6),
        decoration: BoxDecoration(
          color: selected ? AppColors.cyan.withAlpha(51) : Colors.transparent,
          borderRadius: BorderRadius.circular(16),
          border: Border.all(
            color: selected ? AppColors.cyan.withAlpha(153) : Colors.transparent,
          ),
        ),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            Icon(
              icon,
              size: 15,
              color: selected ? AppColors.cyan : AppColors.textSecondary,
            ),
            const SizedBox(width: 5),
            Text(
              label,
              style: TextStyle(
                fontSize: 12,
                fontWeight: FontWeight.w700,
                color: selected ? AppColors.cyan : AppColors.textSecondary,
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _CircleActionButton extends StatelessWidget {
  const _CircleActionButton({
    required this.icon,
    required this.tooltip,
    required this.onTap,
    this.active = false,
    this.activeColor = AppColors.cyan,
  });

  final IconData icon;
  final String tooltip;
  final VoidCallback onTap;
  final bool active;
  final Color activeColor;

  @override
  Widget build(BuildContext context) {
    return Tooltip(
      message: tooltip,
      child: GestureDetector(
        onTap: onTap,
        child: Container(
          width: 40,
          height: 40,
          decoration: BoxDecoration(
            color: active
                ? activeColor.withAlpha(56)
                : Colors.black.withAlpha(115),
            shape: BoxShape.circle,
            border: Border.all(
              color: active ? activeColor.withAlpha(179) : AppColors.borderSubtle,
            ),
          ),
          child: Icon(
            icon,
            size: 20,
            color: active ? activeColor : AppColors.textPrimary,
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
