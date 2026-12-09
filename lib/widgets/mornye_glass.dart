import 'package:flutter/material.dart';
import 'package:liquid_glass_widgets/liquid_glass_widgets.dart';

import '../core/theme/mornye_tokens.dart';

/// El vidrio de Mornye, DE VERDAD.
///
/// A diferencia del port a Kotlin (que reescribió el vidrio en AGSL y eso
/// mataba el RenderThread del A07), aquí se usa el paquete
/// `liquid_glass_widgets` — el mismo que usa Mornye, **fijado en 1.23.0**
/// como él — con sus presets iOS 27 (`LiquidGlassSettings.ios27Light` /
/// `ios27Dark`). Mornye solo modifica el oscuro con `bodyShade: 0.55`
/// (sus etiquetas blancas necesitan oscurecer más el fondo); aquí se
/// hace lo mismo.
///
/// Dos cosas que estaban mal y lo hacían ver plano:
/// * La calidad: Mornye usa `GlassQuality.premium` en móvil (shader
///   completo con refracción dinámica y especular). Sin pasarla, el
///   paquete cae a `standard` (shader ligero, casi sin lente).
/// * El tinte: Mornye ajusta la opacidad por brillo — en oscuro
///   `alfa * 0.82` mezclado con negro 0.35, en claro `alfa * 0.88`
///   con mínimo 0.50. Aquí iba el tinte crudo.
///
/// Modos (Mornye §2.2):
/// * [MornyeGlass.navigation]: barra de pestañas (tinte 0.36 oscuro / 0.49 claro).
/// * [MornyeGlass.chrome]: mini reproductor (tinte 0.60 oscuro / 0.70 claro).
/// * [MornyeGlass.panel]: hojas y paneles (tinte 0.60, fuerte 0.80).
///
/// El tinte se aplica como velo encima del material del paquete, igual que
/// hace `MornyeGlass.build` en Mornye. Si `enabled` es false, no hay vidrio:
/// solo tinte opaco (nivel `flat` de Mornye).
class MornyeGlass extends StatelessWidget {
  const MornyeGlass({
    super.key,
    required this.child,
    this.radius = MornyeRadii.panel,
    this.mode = MornyeGlassMode.panel,
    this.strongTint = false,
    this.enabled = true,
  });

  const MornyeGlass.navigation({
    super.key,
    required this.child,
    this.radius = MornyeRadii.navBar,
    this.strongTint = false,
    this.enabled = true,
  }) : mode = MornyeGlassMode.navigation;

  const MornyeGlass.chrome({
    super.key,
    required this.child,
    this.radius = MornyeRadii.miniPlayer,
    this.strongTint = false,
    this.enabled = true,
  }) : mode = MornyeGlassMode.chrome;

  final Widget child;
  final double radius;
  final MornyeGlassMode mode;
  final bool strongTint;
  final bool enabled;

  LiquidGlassSettings _settings(Brightness brightness) {
    final base = brightness == Brightness.dark
        ? LiquidGlassSettings.ios27Dark.copyWith(bodyShade: 0.55)
        : LiquidGlassSettings.ios27Light;
    return base;
  }

  double _tintOpacity(Brightness brightness) {
    final dark = brightness == Brightness.dark;
    switch (mode) {
      case MornyeGlassMode.navigation:
        return dark
            ? MornyeTint.navigationDark
            : MornyeTint.navigationLight;
      case MornyeGlassMode.chrome:
        return dark ? MornyeTint.chromeDark : MornyeTint.chromeLight;
      case MornyeGlassMode.panel:
        return strongTint ? MornyeTint.panelStrong : MornyeTint.panel;
    }
  }

  /// Tinte final de Mornye: opacidad por modo, ajustada por brillo
  /// (oscuro: alfa * 0.82 sobre negro 0.35; claro: alfa * 0.88, mín. 0.50).
  Color _tintColor(BuildContext context, Brightness brightness) {
    final base = Theme.of(context).colorScheme.surfaceContainerHigh;
    final opacity = _tintOpacity(brightness);
    if (brightness == Brightness.dark) {
      final tinted = base.withValues(alpha: opacity * 0.82);
      return Color.alphaBlend(tinted, Colors.black.withValues(alpha: 0.35));
    }
    final alpha = (opacity * 0.88).clamp(0.50, 1.0);
    return base.withValues(alpha: alpha);
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final brightness = theme.brightness;
    final tintColor = _tintColor(context, brightness);
    if (!enabled) {
      // Nivel flat de Mornye: solo tinte opaco, sin blur ni lente.
      return Container(
        decoration: BoxDecoration(
          color: theme.colorScheme.surfaceContainerHigh,
          borderRadius: BorderRadius.circular(radius),
        ),
        child: child,
      );
    }
    // Mornye usa AdaptiveGlass del paquete con calidad premium en móvil
    // (shader completo: refracción paraxial + especular). Sin la calidad,
    // el paquete cae a standard (shader ligero) y el vidrio se ve plano.
    // LiquidGlass directo no se exporta en el paquete y en Skia no
    // dibujaría nada; AdaptiveGlass es lo que usa el propio Mornye.
    return AdaptiveGlass(
      shape: LiquidRoundedRectangle(borderRadius: radius),
      settings: _settings(brightness),
      quality: GlassQuality.premium,
      child: Container(
        decoration: BoxDecoration(
          color: tintColor,
          borderRadius: BorderRadius.circular(radius),
        ),
        child: child,
      ),
    );
  }
}

enum MornyeGlassMode { navigation, chrome, panel }
