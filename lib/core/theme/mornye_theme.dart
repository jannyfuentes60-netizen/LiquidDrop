// Copyright 2026 zarzet — SPDX-License-Identifier: LGPL-3.0-only
//
// Helper local con SOLO lo que el vidrio vendoreado de Mornye necesita de
// `mornye_theme.dart` (NO se vendorea ese archivo entero: trae acentos,
// fuentes, temas completos y dependencias de escritorio).
//
// Valores copiados literales de Mornye commit a5ee06b1, v5.5.1+182
// (`lib/theme/mornye_theme.dart`, `lib/models/theme_settings.dart:36`):
// claridad por defecto 0.75, outlines por defecto true,
// navigationOpacity 0.36 oscuro / 0.49 claro (0.24 con chromeSurface),
// chromeOpacity 0.60 oscuro / 0.70 claro (0.36 con chromeSurface).
import 'package:flutter/material.dart';

/// Claridad de vidrio por defecto de Mornye
/// (`lib/models/theme_settings.dart:36`).
const double kDefaultMornyeGlassClarity = 0.75;

/// Extensión de tema mínima de Mornye: solo `chromeSurface` (color de la
/// portada que tiñe el chrome), `glassClarity` y `glassOutlines`.
/// Sin acentos, fuentes ni temas completos (eso vive en `PocoyiTheme`).
@immutable
class MornyeTheme extends ThemeExtension<MornyeTheme> {
  const MornyeTheme({
    this.chromeSurface,
    this.glassClarity = kDefaultMornyeGlassClarity,
    this.glassOutlines = true,
  });

  final Color? chromeSurface;
  final double glassClarity;
  final bool glassOutlines;

  static double glassClarityOf(BuildContext context) =>
      Theme.of(context).extension<MornyeTheme>()?.glassClarity ??
      kDefaultMornyeGlassClarity;

  // El panel de vidrio fuera de pantalla tiene MediaQuery pero no View.
  // (Mornye lee además `MediaQuery.reduceMotionOf`, que no existe en
  // este Flutter: aquí solo se usa el ajuste de animaciones.)
  static bool glassReduceMotionOf(BuildContext context) =>
      MediaQuery.disableAnimationsOf(context);

  static bool glassOutlinesOf(BuildContext context) =>
      Theme.of(context).extension<MornyeTheme>()?.glassOutlines ?? true;

  /// Un solo relleno translúcido para controles dentro de una superficie
  /// de vidrio existente.
  static Color controlFill(BuildContext context, {bool enabled = true}) {
    final theme = Theme.of(context);
    return theme.colorScheme.onSurface.withValues(
      alpha: !enabled
          ? 0.04
          : theme.brightness == Brightness.dark
          ? 0.10
          : 0.07,
    );
  }

  static double chromeOpacity(BuildContext context) {
    final theme = Theme.of(context);
    if (theme.extension<MornyeTheme>()?.chromeSurface != null) return 0.36;
    // El vidrio claro necesita más relleno para que los subtítulos oscuros
    // se lean sobre negro.
    return theme.brightness == Brightness.dark ? 0.60 : 0.70;
  }

  static double navigationOpacity(BuildContext context) {
    final theme = Theme.of(context);
    if (theme.extension<MornyeTheme>()?.chromeSurface != null) return 0.24;
    return theme.brightness == Brightness.dark ? 0.36 : 0.49;
  }

  @override
  MornyeTheme copyWith({
    Color? chromeSurface,
    double? glassClarity,
    bool? glassOutlines,
  }) => MornyeTheme(
    chromeSurface: chromeSurface ?? this.chromeSurface,
    glassClarity: glassClarity ?? this.glassClarity,
    glassOutlines: glassOutlines ?? this.glassOutlines,
  );

  @override
  MornyeTheme lerp(ThemeExtension<MornyeTheme>? other, double t) {
    if (other is! MornyeTheme) return this;
    return MornyeTheme(
      chromeSurface: Color.lerp(chromeSurface, other.chromeSurface, t),
      glassClarity: glassClarity + (other.glassClarity - glassClarity) * t,
      glassOutlines: t < 0.5 ? glassOutlines : other.glassOutlines,
    );
  }
}

extension MornyeThemeContext on BuildContext {
  bool get isMornye => Theme.of(this).extension<MornyeTheme>() != null;
}
