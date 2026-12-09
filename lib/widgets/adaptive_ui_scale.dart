// Copyright 2026 zarzet — SPDX-License-Identifier: LGPL-3.0-only
//
// Mínimo de `utils/adaptive_layout.dart` de Mornye que necesita
// `GlassWindowSpace`: solo el InheritedWidget con la escala de UI.
// NO se vendorea el archivo entero (AdaptiveUiScaler, ScaledDragProxy,
// tamaños de tablet/TV y reglas de layout de Mornye no se usan aquí:
// la app no escala la interfaz).
import 'package:flutter/widgets.dart';

/// Escala de interfaz; 1 fuera de un [AdaptiveUiScaler] (que no existe
/// en esta app, así que siempre es 1 y el vidrio no se reescala).
class AdaptiveUiScale extends InheritedWidget {
  const AdaptiveUiScale({
    super.key,
    required this.scale,
    this.userScale = 1,
    required super.child,
  });

  final double scale;

  /// La parte de [scale] que es el ajuste de tamaño de interfaz.
  final double userScale;

  /// 1 fuera de un [AdaptiveUiScaler].
  static double of(BuildContext context) =>
      context.dependOnInheritedWidgetOfExactType<AdaptiveUiScale>()?.scale ??
      1;

  /// El ajuste de tamaño de interfaz; 1 fuera de un [AdaptiveUiScaler].
  static double userOf(BuildContext context) =>
      context
          .dependOnInheritedWidgetOfExactType<AdaptiveUiScale>()
          ?.userScale ??
      1;

  @override
  bool updateShouldNotify(AdaptiveUiScale oldWidget) =>
      scale != oldWidget.scale || userScale != oldWidget.userScale;
}
