import 'package:flutter/physics.dart';

import 'mornye_tokens.dart';

/// Ayudas para animar con los springs de Mornye.
///
/// Los springs viven en [MornyeSprings] como duración + rebote estilo
/// SwiftUI; aquí se convierten en [SpringSimulation] para
/// `AnimationController.animateWith` (con `snapToEnd: true`, como hace
/// Mornye en la barra y en la píldora de selección).
///
/// Las hojas usan duraciones exactas, no springs: entran con slow
/// (500 ms) y salen con fast (250 ms) — `surfaceEntrance` de Mornye
/// (`app_motion.dart:414`). La curva es easeOut (un spring
/// críticamente amortiguado se ve igual); Flutter no deja inyectar
/// una SpringSimulation en el controlador que maneja el navegador.
abstract final class MornyeMotion {
  static SpringSimulation spring({
    required MornyeSpring spring,
    required double from,
    required double to,
    double velocity = 0,
  }) =>
      SpringSimulation(spring.description, from, to, velocity, snapToEnd: true);

  /// Entrada de hojas y menús (surfaceEntrance, Mornye).
  static const Duration sheetEnter = Duration(milliseconds: 500);

  /// Salida de hojas y menús (surfaceEntrance, Mornye).
  static const Duration sheetExit = Duration(milliseconds: 250);

  /// Cierre del reproductor sin arrastre (reverseTransitionDuration).
  static const Duration playerClose = Duration(milliseconds: 300);
}
