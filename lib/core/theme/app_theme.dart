import 'package:flutter/material.dart';

class AppColors {
  static const Color obsidian = Color(0xFF0A0B0F);
  static const Color surface = Color(0xFF141720);
  static const Color surfaceElevated = Color(0xFF1D2230);
  static const Color glassOverlay = Color(0xB811141D);
  static const Color borderSubtle = Color(0x26FFFFFF);
  static const Color textPrimary = Color(0xFFF8FAFC);
  static const Color textSecondary = Color(0xFF94A3B8);
  static const Color crimson = Color(0xFFFF3B5C);
  static const Color cyan = Color(0xFF00E5FF);
  static const Color emerald = Color(0xFF22C55E);
  static const Color amber = Color(0xFFF59E0B);
}

class AppTheme {
  static ThemeData dark() {
    const colorScheme = ColorScheme.dark(
      primary: AppColors.crimson,
      secondary: AppColors.cyan,
      surface: AppColors.surface,
      onPrimary: Colors.white,
      onSecondary: AppColors.obsidian,
      onSurface: AppColors.textPrimary,
      error: AppColors.crimson,
    );

    return ThemeData(
      useMaterial3: true,
      brightness: Brightness.dark,
      colorScheme: colorScheme,
      scaffoldBackgroundColor: AppColors.obsidian,
      appBarTheme: const AppBarTheme(
        backgroundColor: AppColors.obsidian,
        foregroundColor: AppColors.textPrimary,
        elevation: 0,
        centerTitle: false,
      ),
      bottomSheetTheme: const BottomSheetThemeData(
        backgroundColor: AppColors.surface,
        surfaceTintColor: Colors.transparent,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.vertical(top: Radius.circular(24)),
        ),
      ),
      snackBarTheme: SnackBarThemeData(
        backgroundColor: AppColors.surfaceElevated,
        contentTextStyle: const TextStyle(color: AppColors.textPrimary),
        behavior: SnackBarBehavior.floating,
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(14)),
      ),
    );
  }
}
