import 'package:flutter/material.dart';
import '../../core/theme/app_theme.dart';
import '../../core/utils/formatters.dart';
import '../../models/camera_models.dart';

class TopCreatorHud extends StatelessWidget {
  const TopCreatorHud({
    super.key,
    required this.recordingPhase,
    required this.durationMs,
    required this.audioLevel,
    required this.resolutionLabel,
    required this.fps,
    required this.orientationMode,
    required this.hasFlash,
    required this.isTorchEnabled,
    required this.onOpenQualitySheet,
    required this.onCycleOrientation,
    required this.onToggleTorch,
  });

  final RecordingPhase recordingPhase;
  final int durationMs;
  final double audioLevel;
  final String resolutionLabel;
  final int fps;
  final OrientationMode orientationMode;
  final bool hasFlash;
  final bool isTorchEnabled;
  final VoidCallback onOpenQualitySheet;
  final VoidCallback onCycleOrientation;
  final VoidCallback onToggleTorch;

  @override
  Widget build(BuildContext context) {
    final isRecording = recordingPhase == RecordingPhase.recording;
    final isPaused = recordingPhase == RecordingPhase.paused;
    final isLocked = isRecording || isPaused || recordingPhase == RecordingPhase.saving;

    return Row(
      mainAxisAlignment: MainAxisAlignment.spaceBetween,
      children: [
        // Left: Quality pill or Recording Timer
        if (isRecording || isPaused)
          _RecordingTimerPill(
            isPaused: isPaused,
            durationMs: durationMs,
            audioLevel: audioLevel,
          )
        else
          GestureDetector(
            onTap: onOpenQualitySheet,
            child: Container(
              padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
              decoration: BoxDecoration(
                color: AppColors.glassOverlay,
                borderRadius: BorderRadius.circular(20),
                border: Border.all(color: AppColors.borderSubtle),
              ),
              child: Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Container(
                    width: 7,
                    height: 7,
                    decoration: const BoxDecoration(
                      color: AppColors.cyan,
                      shape: BoxShape.circle,
                    ),
                  ),
                  const SizedBox(width: 8),
                  Text(
                    '$resolutionLabel • ${fps}fps',
                    style: const TextStyle(
                      fontSize: 12,
                      fontWeight: FontWeight.w700,
                      color: AppColors.textPrimary,
                    ),
                  ),
                  const SizedBox(width: 4),
                  const Icon(
                    Icons.keyboard_arrow_down_rounded,
                    size: 16,
                    color: AppColors.textSecondary,
                  ),
                ],
              ),
            ),
          ),

        // Right: Orientation + Flash
        Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            Opacity(
              opacity: isLocked ? 0.5 : 1.0,
              child: GestureDetector(
                onTap: isLocked ? null : onCycleOrientation,
                child: Container(
                  padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 8),
                  decoration: BoxDecoration(
                    color: AppColors.glassOverlay,
                    borderRadius: BorderRadius.circular(20),
                    border: Border.all(color: AppColors.borderSubtle),
                  ),
                  child: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Icon(
                        switch (orientationMode) {
                          OrientationMode.portrait => Icons.stay_current_portrait_rounded,
                          OrientationMode.landscape => Icons.stay_current_landscape_rounded,
                          OrientationMode.auto => Icons.screen_rotation_rounded,
                        },
                        size: 15,
                        color: AppColors.textPrimary,
                      ),
                      const SizedBox(width: 5),
                      Text(
                        orientationMode.label,
                        style: const TextStyle(
                          fontSize: 11,
                          fontWeight: FontWeight.w600,
                          color: AppColors.textPrimary,
                        ),
                      ),
                    ],
                  ),
                ),
              ),
            ),
            if (hasFlash) ...[
              const SizedBox(width: 8),
              GestureDetector(
                onTap: onToggleTorch,
                child: Container(
                  width: 36,
                  height: 36,
                  decoration: BoxDecoration(
                    color: isTorchEnabled
                        ? AppColors.amber.withAlpha(64)
                        : AppColors.glassOverlay,
                    shape: BoxShape.circle,
                    border: Border.all(
                      color: isTorchEnabled
                          ? AppColors.amber.withAlpha(204)
                          : AppColors.borderSubtle,
                    ),
                  ),
                  child: Icon(
                    isTorchEnabled ? Icons.flash_on_rounded : Icons.flash_off_rounded,
                    size: 18,
                    color: isTorchEnabled ? AppColors.amber : AppColors.textPrimary,
                  ),
                ),
              ),
            ],
          ],
        ),
      ],
    );
  }
}

class _RecordingTimerPill extends StatelessWidget {
  const _RecordingTimerPill({
    required this.isPaused,
    required this.durationMs,
    required this.audioLevel,
  });

  final bool isPaused;
  final int durationMs;
  final double audioLevel;

  @override
  Widget build(BuildContext context) {
    final badgeColor = isPaused ? AppColors.amber : AppColors.crimson;
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 8),
      decoration: BoxDecoration(
        color: AppColors.glassOverlay,
        borderRadius: BorderRadius.circular(22),
        border: Border.all(color: badgeColor.withAlpha(166)),
      ),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          Container(
            width: 9,
            height: 9,
            decoration: BoxDecoration(
              color: badgeColor,
              shape: BoxShape.circle,
              boxShadow: [
                BoxShadow(
                  color: badgeColor.withAlpha(179),
                  blurRadius: 8,
                ),
              ],
            ),
          ),
          const SizedBox(width: 8),
          Text(
            isPaused ? 'PAUSED' : 'REC',
            style: TextStyle(
              fontSize: 11,
              fontWeight: FontWeight.w800,
              letterSpacing: 0.8,
              color: badgeColor,
            ),
          ),
          const SizedBox(width: 8),
          Text(
            formatDurationMs(durationMs),
            style: const TextStyle(
              fontSize: 14,
              fontWeight: FontWeight.w700,
              fontFeatures: [FontFeature.tabularFigures()],
              color: AppColors.textPrimary,
            ),
          ),
          const SizedBox(width: 10),
          // Live audio level meter
          SizedBox(
            width: 28,
            height: 6,
            child: ClipRRect(
              borderRadius: BorderRadius.circular(3),
              child: LinearProgressIndicator(
                value: audioLevel.clamp(0.05, 1.0),
                backgroundColor: Colors.white12,
                valueColor: AlwaysStoppedAnimation<Color>(
                  audioLevel > 0.8 ? AppColors.crimson : AppColors.emerald,
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }
}

class ResolutionSettingsSheet extends StatelessWidget {
  const ResolutionSettingsSheet({
    super.key,
    required this.capabilities,
    required this.selectedResolutionId,
    required this.selectedFps,
    required this.mirrorFront,
    required this.onSelectResolution,
    required this.onSelectFps,
    required this.onToggleMirrorFront,
  });

  final CameraCapabilities capabilities;
  final String selectedResolutionId;
  final int selectedFps;
  final bool mirrorFront;
  final ValueChanged<String> onSelectResolution;
  final ValueChanged<int> onSelectFps;
  final VoidCallback onToggleMirrorFront;

  @override
  Widget build(BuildContext context) {
    return SafeArea(
      child: Padding(
        padding: const EdgeInsets.fromLTRB(20, 14, 20, 24),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Center(
              child: Container(
                width: 40,
                height: 4,
                decoration: BoxDecoration(
                  color: Colors.white24,
                  borderRadius: BorderRadius.circular(2),
                ),
              ),
            ),
            const SizedBox(height: 16),
            const Text(
              'Video Capture Settings',
              style: TextStyle(
                fontSize: 18,
                fontWeight: FontWeight.w700,
                color: AppColors.textPrimary,
              ),
            ),
            const SizedBox(height: 4),
            Text(
              'Hardware profile: ${capabilities.deviceModel} (API ${capabilities.sdkInt})',
              style: const TextStyle(
                fontSize: 12,
                color: AppColors.textSecondary,
              ),
            ),
            const SizedBox(height: 18),
            const Text(
              'RESOLUTION',
              style: TextStyle(
                fontSize: 11,
                fontWeight: FontWeight.w700,
                letterSpacing: 1.0,
                color: AppColors.textSecondary,
              ),
            ),
            const SizedBox(height: 10),
            Wrap(
              spacing: 10,
              runSpacing: 10,
              children: capabilities.supportedResolutions.map((res) {
                final selected = res.id == selectedResolutionId;
                return ChoiceChip(
                  label: Text(res.label),
                  selected: selected,
                  selectedColor: AppColors.cyan.withAlpha(51),
                  backgroundColor: AppColors.surfaceElevated,
                  side: BorderSide(
                    color: selected ? AppColors.cyan : AppColors.borderSubtle,
                  ),
                  labelStyle: TextStyle(
                    color: selected ? AppColors.cyan : AppColors.textPrimary,
                    fontWeight: FontWeight.w600,
                  ),
                  onSelected: (_) {
                    onSelectResolution(res.id);
                    Navigator.pop(context);
                  },
                );
              }).toList(),
            ),
            const SizedBox(height: 18),
            const Text(
              'FRAME RATE',
              style: TextStyle(
                fontSize: 11,
                fontWeight: FontWeight.w700,
                letterSpacing: 1.0,
                color: AppColors.textSecondary,
              ),
            ),
            const SizedBox(height: 10),
            Wrap(
              spacing: 10,
              children: capabilities.supportedFps.map((fps) {
                final selected = fps == selectedFps;
                return ChoiceChip(
                  label: Text('$fps FPS'),
                  selected: selected,
                  selectedColor: AppColors.crimson.withAlpha(51),
                  backgroundColor: AppColors.surfaceElevated,
                  side: BorderSide(
                    color: selected ? AppColors.crimson : AppColors.borderSubtle,
                  ),
                  labelStyle: TextStyle(
                    color: selected ? AppColors.crimson : AppColors.textPrimary,
                    fontWeight: FontWeight.w600,
                  ),
                  onSelected: (_) {
                    onSelectFps(fps);
                    Navigator.pop(context);
                  },
                );
              }).toList(),
            ),
            const SizedBox(height: 14),
            SwitchListTile(
              contentPadding: EdgeInsets.zero,
              title: const Text(
                'Mirror Front Camera',
                style: TextStyle(
                  fontSize: 14,
                  fontWeight: FontWeight.w600,
                  color: AppColors.textPrimary,
                ),
              ),
              subtitle: const Text(
                'Keep selfie feed mirrored in both preview and saved video',
                style: TextStyle(fontSize: 12, color: AppColors.textSecondary),
              ),
              value: mirrorFront,
              activeThumbColor: AppColors.cyan,
              onChanged: (_) => onToggleMirrorFront(),
            ),
          ],
        ),
      ),
    );
  }
}
