import 'dart:async';
import 'package:flutter/material.dart';
import '../../core/theme/app_theme.dart';
import '../../models/camera_models.dart';
import '../../state/dual_camera_state.dart';
import '../widgets/pip_gesture_overlay.dart';
import '../widgets/recording_controls_bar.dart';
import '../widgets/top_creator_hud.dart';
import 'gallery_screen.dart';
import 'video_player_screen.dart';

class CameraScreen extends StatefulWidget {
  const CameraScreen({super.key, required this.state});

  final DualCameraState state;

  @override
  State<CameraScreen> createState() => _CameraScreenState();
}

class _CameraScreenState extends State<CameraScreen> with WidgetsBindingObserver {
  int _lastHandledToastToken = 0;
  GalleryVideo? _recentlySavedVideo;
  Timer? _toastTimer;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    widget.state.addListener(_onStateChanged);
    unawaited(widget.state.initialize());
  }

  @override
  void dispose() {
    _toastTimer?.cancel();
    widget.state.removeListener(_onStateChanged);
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState appState) {
    if (appState == AppLifecycleState.paused) {
      unawaited(widget.state.handleLifecyclePaused());
    } else if (appState == AppLifecycleState.resumed) {
      unawaited(widget.state.handleLifecycleResumed());
    }
  }

  void _onStateChanged() {
    if (!mounted) return;
    if (widget.state.savedToastToken != _lastHandledToastToken) {
      _lastHandledToastToken = widget.state.savedToastToken;
      _recentlySavedVideo = widget.state.latestVideo;
      _toastTimer?.cancel();
      _toastTimer = Timer(const Duration(seconds: 4), () {
        if (mounted) {
          setState(() => _recentlySavedVideo = null);
        }
      });
    }
    final err = widget.state.errorMessage;
    if (err != null) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (!mounted) return;
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text(err)),
        );
        widget.state.clearError();
      });
    }
  }

  Future<void> _openGallery() async {
    await widget.state.refreshGallery();
    if (!mounted) return;
    await Navigator.of(context).push(
      MaterialPageRoute<void>(
        builder: (_) => GalleryScreen(state: widget.state),
      ),
    );
  }

  void _openQualitySheet() {
    final caps = widget.state.capabilities;
    if (caps == null) return;
    showModalBottomSheet<void>(
      context: context,
      builder: (_) => ResolutionSettingsSheet(
        capabilities: caps,
        selectedResolutionId: widget.state.selectedResolutionId,
        selectedFps: widget.state.selectedFps,
        mirrorFront: widget.state.mirrorFront,
        onSelectResolution: (id) => unawaited(widget.state.selectResolution(id)),
        onSelectFps: (fps) => unawaited(widget.state.selectFps(fps)),
        onToggleMirrorFront: () => unawaited(widget.state.toggleMirrorFront()),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: widget.state,
      builder: (context, _) {
        final s = widget.state;

        if (s.isInitializing) {
          return const Scaffold(
            backgroundColor: AppColors.obsidian,
            body: Center(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  CircularProgressIndicator(color: AppColors.cyan),
                  SizedBox(height: 16),
                  Text(
                    'Initializing Dual Camera Hardware...',
                    style: TextStyle(
                      color: AppColors.textSecondary,
                      fontSize: 13,
                      fontWeight: FontWeight.w500,
                    ),
                  ),
                ],
              ),
            ),
          );
        }

        if (!s.permissions.camera) {
          return _PermissionPromptView(
            onGrant: () => unawaited(s.requestPermissionsAndStart()),
            onOpenSettings: () => unawaited(s.openSettings()),
          );
        }

        return Scaffold(
          backgroundColor: AppColors.obsidian,
          body: Stack(
            fit: StackFit.expand,
            children: [
              // Full-screen hardware dual-camera preview canvas
              _buildPreviewViewport(s),

              // Top creator HUD & unsupported device notice
              SafeArea(
                child: Padding(
                  padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 10),
                  child: Column(
                    mainAxisAlignment: MainAxisAlignment.spaceBetween,
                    children: [
                      Column(
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          TopCreatorHud(
                            recordingPhase: s.recordingPhase,
                            durationMs: s.recordingDurationMs,
                            audioLevel: s.audioLevel,
                            resolutionLabel: s.activeResolution.id.toUpperCase(),
                            fps: s.selectedFps,
                            orientationMode: s.orientationMode,
                            hasFlash: s.capabilities?.hasBackFlash ?? false,
                            isTorchEnabled: s.isTorchEnabled,
                            onOpenQualitySheet: _openQualitySheet,
                            onCycleOrientation: () => unawaited(s.cycleOrientationMode()),
                            onToggleTorch: () => unawaited(s.toggleTorch()),
                          ),
                          if (s.capabilities != null &&
                              !s.capabilities!.isConcurrentSupported &&
                              !s.unsupportedBannerDismissed)
                            Padding(
                              padding: const EdgeInsets.only(top: 10),
                              child: _UnsupportedDualBanner(
                                reason: s.capabilities!.unsupportedReason ??
                                    'Concurrent front & rear streaming is not supported on this hardware.',
                                onDismiss: s.dismissUnsupportedBanner,
                              ),
                            ),
                          if (_recentlySavedVideo != null)
                            Padding(
                              padding: const EdgeInsets.only(top: 10),
                              child: _SavedNotificationBanner(
                                video: _recentlySavedVideo!,
                                onView: () {
                                  final v = _recentlySavedVideo!;
                                  setState(() => _recentlySavedVideo = null);
                                  Navigator.of(context).push(
                                    MaterialPageRoute<void>(
                                      builder: (_) => VideoPlayerScreen(
                                        video: v,
                                        state: s,
                                      ),
                                    ),
                                  );
                                },
                              ),
                            ),
                        ],
                      ),

                      // Bottom recording dock
                      ConstrainedBox(
                        constraints: const BoxConstraints(maxWidth: 460),
                        child: RecordingControlsBar(
                          compact: MediaQuery.of(context).orientation == Orientation.landscape,
                          recordingPhase: s.recordingPhase,
                          layoutMode: s.layoutMode,
                          concurrentActive: s.concurrentActive,
                          isMuted: s.isMuted,
                          latestVideo: s.latestVideo,
                          onStartRecord: () => unawaited(s.startRecording()),
                          onPauseRecord: () => unawaited(s.pauseRecording()),
                          onResumeRecord: () => unawaited(s.resumeRecording()),
                          onStopRecord: () => unawaited(s.stopRecording()),
                          onLayoutChanged: (mode) => unawaited(s.setLayoutMode(mode)),
                          onSwapCameras: () => unawaited(s.swapCameras()),
                          onToggleMute: () => unawaited(s.toggleMute()),
                          onOpenGallery: _openGallery,
                        ),
                      ),
                    ],
                  ),
                ),
              ),
            ],
          ),
        );
      },
    );
  }

  Widget _buildPreviewViewport(DualCameraState s) {
    final texId = s.textureId;
    if (texId == null) {
      return const Center(
        child: Text(
          'Starting camera preview...',
          style: TextStyle(color: AppColors.textSecondary),
        ),
      );
    }

    final aspectRatio = s.outputWidth / (s.outputHeight == 0 ? 1 : s.outputHeight);

    return Center(
      child: AspectRatio(
        aspectRatio: aspectRatio,
        child: LayoutBuilder(
          builder: (context, constraints) {
            final pipIsFront = !s.swapped;
            return Stack(
              fit: StackFit.expand,
              children: [
                ClipRRect(
                  borderRadius: BorderRadius.circular(12),
                  child: Texture(textureId: texId),
                ),
                if (s.layoutMode == DualLayoutMode.pip && s.concurrentActive)
                  PipGestureOverlay(
                    pipRect: s.pipRect,
                    canvasWidth: constraints.maxWidth,
                    canvasHeight: constraints.maxHeight,
                    pipLabel: pipIsFront ? 'FRONT' : 'REAR',
                    isRecording: s.isRecordingOrPaused,
                    onPipChanged: s.updatePipRectLive,
                    onTapSwap: () => unawaited(s.swapCameras()),
                  ),
              ],
            );
          },
        ),
      ),
    );
  }
}

class _PermissionPromptView extends StatelessWidget {
  const _PermissionPromptView({
    required this.onGrant,
    required this.onOpenSettings,
  });

  final VoidCallback onGrant;
  final VoidCallback onOpenSettings;

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: AppColors.obsidian,
      body: SafeArea(
        child: Center(
          child: Padding(
            padding: const EdgeInsets.all(28),
            child: Container(
              padding: const EdgeInsets.all(24),
              decoration: BoxDecoration(
                color: AppColors.surface,
                borderRadius: BorderRadius.circular(24),
                border: Border.all(color: AppColors.borderSubtle),
              ),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Container(
                    width: 64,
                    height: 64,
                    decoration: BoxDecoration(
                      color: AppColors.crimson.withAlpha(38),
                      shape: BoxShape.circle,
                    ),
                    child: const Icon(
                      Icons.videocam_rounded,
                      color: AppColors.crimson,
                      size: 32,
                    ),
                  ),
                  const SizedBox(height: 18),
                  const Text(
                    'Camera & Mic Access Required',
                    textAlign: TextAlign.center,
                    style: TextStyle(
                      fontSize: 20,
                      fontWeight: FontWeight.w700,
                      color: AppColors.textPrimary,
                    ),
                  ),
                  const SizedBox(height: 10),
                  const Text(
                    'DualCreator Camera needs access to your front and rear cameras, microphone, and media storage to record synchronized videos directly to your Gallery.',
                    textAlign: TextAlign.center,
                    style: TextStyle(
                      fontSize: 13,
                      height: 1.45,
                      color: AppColors.textSecondary,
                    ),
                  ),
                  const SizedBox(height: 22),
                  SizedBox(
                    width: double.infinity,
                    child: FilledButton(
                      style: FilledButton.styleFrom(
                        backgroundColor: AppColors.crimson,
                        foregroundColor: Colors.white,
                        padding: const EdgeInsets.symmetric(vertical: 14),
                        shape: RoundedRectangleBorder(
                          borderRadius: BorderRadius.circular(14),
                        ),
                      ),
                      onPressed: onGrant,
                      child: const Text(
                        'Grant Permissions',
                        style: TextStyle(fontWeight: FontWeight.w700),
                      ),
                    ),
                  ),
                  const SizedBox(height: 10),
                  TextButton(
                    onPressed: onOpenSettings,
                    child: const Text(
                      'Open System Settings',
                      style: TextStyle(color: AppColors.textSecondary),
                    ),
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class _UnsupportedDualBanner extends StatelessWidget {
  const _UnsupportedDualBanner({
    required this.reason,
    required this.onDismiss,
  });

  final String reason;
  final VoidCallback onDismiss;

  @override
  Widget build(BuildContext context) {
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
      decoration: BoxDecoration(
        color: AppColors.amber.withAlpha(41),
        borderRadius: BorderRadius.circular(14),
        border: Border.all(color: AppColors.amber.withAlpha(128)),
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          const Icon(Icons.info_outline_rounded, color: AppColors.amber, size: 18),
          const SizedBox(width: 8),
          Expanded(
            child: Text(
              'Dual-camera unsupported on this device — running single hardware camera fallback. $reason',
              style: const TextStyle(
                fontSize: 11.5,
                height: 1.35,
                color: AppColors.textPrimary,
              ),
            ),
          ),
          GestureDetector(
            onTap: onDismiss,
            child: const Icon(Icons.close_rounded, color: AppColors.textSecondary, size: 18),
          ),
        ],
      ),
    );
  }
}

class _SavedNotificationBanner extends StatelessWidget {
  const _SavedNotificationBanner({
    required this.video,
    required this.onView,
  });

  final GalleryVideo video;
  final VoidCallback onView;

  @override
  Widget build(BuildContext context) {
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 10),
      decoration: BoxDecoration(
        color: AppColors.surfaceElevated.withAlpha(240),
        borderRadius: BorderRadius.circular(16),
        border: Border.all(color: AppColors.emerald.withAlpha(153)),
        boxShadow: const [
          BoxShadow(color: Colors.black54, blurRadius: 12, offset: Offset(0, 4)),
        ],
      ),
      child: Row(
        children: [
          const Icon(Icons.check_circle_rounded, color: AppColors.emerald, size: 20),
          const SizedBox(width: 10),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              mainAxisSize: MainAxisSize.min,
              children: [
                const Text(
                  'Video saved successfully',
                  style: TextStyle(
                    fontSize: 13,
                    fontWeight: FontWeight.w700,
                    color: AppColors.textPrimary,
                  ),
                ),
                Text(
                  'Movies/DualCreatorCamera/${video.displayName}',
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: const TextStyle(
                    fontSize: 11,
                    color: AppColors.textSecondary,
                  ),
                ),
              ],
            ),
          ),
          TextButton(
            onPressed: onView,
            child: const Text(
              'View',
              style: TextStyle(
                color: AppColors.cyan,
                fontWeight: FontWeight.w700,
              ),
            ),
          ),
        ],
      ),
    );
  }
}
