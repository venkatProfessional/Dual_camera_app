import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'core/theme/app_theme.dart';
import 'state/dual_camera_state.dart';
import 'ui/screens/camera_screen.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  SystemChrome.setSystemUIOverlayStyle(
    const SystemUiOverlayStyle(
      statusBarColor: Colors.transparent,
      statusBarIconBrightness: Brightness.light,
      systemNavigationBarColor: AppColors.obsidian,
      systemNavigationBarIconBrightness: Brightness.light,
    ),
  );
  runApp(const DualCreatorCameraApp());
}

class DualCreatorCameraApp extends StatefulWidget {
  const DualCreatorCameraApp({super.key});

  @override
  State<DualCreatorCameraApp> createState() => _DualCreatorCameraAppState();
}

class _DualCreatorCameraAppState extends State<DualCreatorCameraApp> {
  final DualCameraState _cameraState = DualCameraState();

  @override
  void dispose() {
    _cameraState.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'DualCreator Camera',
      debugShowCheckedModeBanner: false,
      theme: AppTheme.dark(),
      home: CameraScreen(state: _cameraState),
    );
  }
}
