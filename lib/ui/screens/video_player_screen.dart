import 'dart:async';
import 'package:flutter/material.dart';
import 'package:video_player/video_player.dart';
import '../../core/theme/app_theme.dart';
import '../../core/utils/formatters.dart';
import '../../models/camera_models.dart';
import '../../state/dual_camera_state.dart';

class VideoPlayerScreen extends StatefulWidget {
  const VideoPlayerScreen({
    super.key,
    required this.video,
    required this.state,
  });

  final GalleryVideo video;
  final DualCameraState state;

  @override
  State<VideoPlayerScreen> createState() => _VideoPlayerScreenState();
}

class _VideoPlayerScreenState extends State<VideoPlayerScreen> {
  late final VideoPlayerController _controller;
  bool _initialized = false;
  bool _hasError = false;
  bool _isMuted = false;

  @override
  void initState() {
    super.initState();
    _controller = VideoPlayerController.contentUri(Uri.parse(widget.video.uri));
    unawaited(_initPlayer());
  }

  Future<void> _initPlayer() async {
    try {
      await _controller.initialize();
      await _controller.setLooping(true);
      await _controller.play();
      _controller.addListener(_onPlayerTick);
      if (mounted) {
        setState(() => _initialized = true);
      }
    } catch (_) {
      if (mounted) {
        setState(() => _hasError = true);
      }
    }
  }

  void _onPlayerTick() {
    if (mounted) setState(() {});
  }

  @override
  void dispose() {
    _controller.removeListener(_onPlayerTick);
    unawaited(_controller.dispose());
    super.dispose();
  }

  Future<void> _togglePlayPause() async {
    if (_controller.value.isPlaying) {
      await _controller.pause();
    } else {
      await _controller.play();
    }
  }

  Future<void> _toggleMute() async {
    _isMuted = !_isMuted;
    await _controller.setVolume(_isMuted ? 0.0 : 1.0);
    setState(() {});
  }

  Future<void> _confirmDelete() async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        backgroundColor: AppColors.surface,
        title: const Text('Delete Recording?'),
        content: Text(
          'Remove ${widget.video.displayName} from Movies/DualCreatorCamera/?',
          style: const TextStyle(color: AppColors.textSecondary),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(ctx, false),
            child: const Text('Cancel'),
          ),
          FilledButton(
            style: FilledButton.styleFrom(backgroundColor: AppColors.crimson),
            onPressed: () => Navigator.pop(ctx, true),
            child: const Text('Delete'),
          ),
        ],
      ),
    );
    if (confirmed == true) {
      final deleted = await widget.state.deleteVideo(widget.video);
      if (mounted && deleted) {
        Navigator.of(context).pop();
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    final value = _controller.value;
    final durationMs = value.duration.inMilliseconds;
    final positionMs = value.position.inMilliseconds.clamp(0, durationMs > 0 ? durationMs : 1);

    return Scaffold(
      backgroundColor: AppColors.obsidian,
      appBar: AppBar(
        backgroundColor: Colors.black.withAlpha(153),
        title: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(
              widget.video.displayName,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: const TextStyle(fontSize: 15, fontWeight: FontWeight.w700),
            ),
            Text(
              '${widget.video.width}×${widget.video.height} • ${formatFileSize(widget.video.sizeBytes)}',
              style: const TextStyle(fontSize: 11, color: AppColors.textSecondary),
            ),
          ],
        ),
        actions: [
          IconButton(
            tooltip: 'Share',
            icon: const Icon(Icons.share_rounded),
            onPressed: () => unawaited(widget.state.shareVideo(widget.video)),
          ),
          IconButton(
            tooltip: 'Delete',
            icon: const Icon(Icons.delete_outline_rounded, color: AppColors.crimson),
            onPressed: _confirmDelete,
          ),
        ],
      ),
      body: Column(
        children: [
          Expanded(
            child: Center(
              child: _hasError
                  ? const Text(
                      'Unable to play this video file.',
                      style: TextStyle(color: AppColors.textSecondary),
                    )
                  : !_initialized
                      ? const CircularProgressIndicator(color: AppColors.cyan)
                      : GestureDetector(
                          onTap: () => unawaited(_togglePlayPause()),
                          child: Stack(
                            alignment: Alignment.center,
                            children: [
                              AspectRatio(
                                aspectRatio: value.aspectRatio > 0 ? value.aspectRatio : 9 / 16,
                                child: VideoPlayer(_controller),
                              ),
                              if (!value.isPlaying)
                                Container(
                                  width: 68,
                                  height: 68,
                                  decoration: BoxDecoration(
                                    color: Colors.black.withAlpha(140),
                                    shape: BoxShape.circle,
                                  ),
                                  child: const Icon(
                                    Icons.play_arrow_rounded,
                                    size: 40,
                                    color: Colors.white,
                                  ),
                                ),
                            ],
                          ),
                        ),
            ),
          ),
          if (_initialized)
            SafeArea(
              top: false,
              child: Container(
                margin: const EdgeInsets.fromLTRB(16, 8, 16, 16),
                padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 10),
                decoration: BoxDecoration(
                  color: AppColors.surface,
                  borderRadius: BorderRadius.circular(20),
                  border: Border.all(color: AppColors.borderSubtle),
                ),
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    SliderTheme(
                      data: SliderTheme.of(context).copyWith(
                        trackHeight: 3,
                        thumbShape: const RoundSliderThumbShape(enabledThumbRadius: 6),
                        activeTrackColor: AppColors.crimson,
                        inactiveTrackColor: Colors.white12,
                        thumbColor: AppColors.crimson,
                      ),
                      child: Slider(
                        value: durationMs > 0 ? positionMs.toDouble() : 0.0,
                        max: durationMs > 0 ? durationMs.toDouble() : 1.0,
                        onChanged: (val) {
                          unawaited(_controller.seekTo(Duration(milliseconds: val.round())));
                        },
                      ),
                    ),
                    Row(
                      mainAxisAlignment: MainAxisAlignment.spaceBetween,
                      children: [
                        Text(
                          formatDurationMs(positionMs),
                          style: const TextStyle(
                            fontSize: 12,
                            fontFeatures: [FontFeature.tabularFigures()],
                            color: AppColors.textSecondary,
                          ),
                        ),
                        Row(
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            IconButton(
                              icon: Icon(
                                _isMuted ? Icons.volume_off_rounded : Icons.volume_up_rounded,
                                color: AppColors.textPrimary,
                              ),
                              onPressed: () => unawaited(_toggleMute()),
                            ),
                            IconButton(
                              icon: Icon(
                                value.isPlaying ? Icons.pause_circle_filled_rounded : Icons.play_circle_filled_rounded,
                                size: 36,
                                color: AppColors.crimson,
                              ),
                              onPressed: () => unawaited(_togglePlayPause()),
                            ),
                          ],
                        ),
                        Text(
                          formatDurationMs(durationMs),
                          style: const TextStyle(
                            fontSize: 12,
                            fontFeatures: [FontFeature.tabularFigures()],
                            color: AppColors.textSecondary,
                          ),
                        ),
                      ],
                    ),
                  ],
                ),
              ),
            ),
        ],
      ),
    );
  }
}
