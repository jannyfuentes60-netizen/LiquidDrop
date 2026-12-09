import 'package:flutter/material.dart';
import 'package:liquid_glass_widgets/liquid_glass_widgets.dart';

import '../core/theme/mornye_tokens.dart';

/// El vidrio de Mornye, DE VERDAD.
///
/// A diferencia del port a Kotlin (que reescribió el vidrio en AGSL y eso
/// mataba el RenderThread del A07), aquí se usa el paquete
/// `liquid_glass_widgets` — el mismo que usa Mornye — con sus presets
/// iOS 27 (`LiquidGlassSettings.ios27Light` / `ios27Dark`). Mornye solo
/// modifica el oscuro con `bodyShade: 0.55` (sus etiquetas blancas
/// necesitan oscurecer más el fondo); aquí se hace lo mismo.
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

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final brightness = theme.brightness;
    final tintColor = theme.colorScheme.surfaceContainerHigh.withValues(
      alpha: _tintOpacity(brightness),
    );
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
    // AdaptiveGlass es la superficie pública del paquete: elige el mejor
    // camino según el renderer (Impeller → shader completo; Skia →
    // shader ligero; si falla, escarcha). LiquidGlass directo NO se
    // exporta en 1.26.1 y en Skia no dibujaría nada.
    return AdaptiveGlass(
      shape: LiquidRoundedRectangle(borderRadius: radius),
      settings: _settings(brightness),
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
