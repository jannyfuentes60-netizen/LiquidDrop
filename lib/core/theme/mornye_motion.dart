import 'package:flutter/animation.dart';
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

  /// Descripciones de spring para el vidrio vendoreado (Mornye
  /// `MornyeMotion.fastSpring` / `carrySpring` / `glassPressSpring` en
  /// `app_motion.dart`): la píldora de selección y el press de vidrio
  /// las usan directamente en `SpringSimulation`.
  ///
  /// La conversión duración+rebote → rigidez/amortiguación es la del
  /// scaffold (`MornyeSpring.description`), no
  /// `SpringDescription.withDurationAndBounce` de Mornye.
  static SpringDescription get fastSpring => MornyeSprings.fast.description;
  static SpringDescription get standardSpring =>
      MornyeSprings.standard.description;
  static SpringDescription get slowSpring => MornyeSprings.slow.description;
  static SpringDescription get snappySpring => MornyeSprings.snappy.description;
  static SpringDescription get carrySpring => MornyeSprings.carry.description;
  static SpringDescription get landingSpring =>
      MornyeSprings.landing.description;
  static SpringDescription get glassPressSpring =>
      MornyeSprings.glassPress.description;
  static SpringDescription get glassMorphSpring =>
      MornyeSprings.glassMorph.description;

  /// Motion de panel del reproductor Mornye
  /// (`mornyePlayerPanelMotion` en `mornye_player_background.dart`):
  /// standard spring 350 ms / 0. Mueve el cambio de página del
  /// reproductor (portada ↔ letra ↔ cola), el morph del header y el
  /// fondo. La duración es el tiempo de asentamiento del spring.
  static ({Duration duration, Curve curve}) get panelMotion {
    final curve = SpringCurve.of(MornyeSprings.standard.description);
    return (duration: curve.duration, curve: curve);
  }
}

/// Una [Curve] que sigue un spring liberado desde el reposo en 0 hacia 1.
///
/// [duration] es el tiempo de asentamiento del spring, así que las
/// animaciones implícitas que usan esta curva terminan exactamente cuando
/// termina el movimiento físico. Copia mínima de `SpringCurve` de Mornye
/// (`theme/app_motion.dart`); sin `MotionPace` (aquí no hay ajuste de
/// velocidad de animación en Ajustes).
class SpringCurve extends Curve {
  SpringCurve.of(SpringDescription spring)
    : _simulation = SpringSimulation(spring, 0, 1, 0),
      duration = _settleTime(SpringSimulation(spring, 0, 1, 0));

  final SpringSimulation _simulation;
  final Duration duration;

  static Duration _settleTime(SpringSimulation simulation) {
    const step = 1 / 1000;
    var settledSince = 0.0;
    for (var t = 0.0; t < 2; t += step) {
      final settled =
          (simulation.x(t) - 1).abs() < 0.002 && simulation.dx(t).abs() < 0.02;
      if (!settled) {
        settledSince = t + step;
      } else if (t - settledSince >= 0.05) {
        break;
      }
    }
    return Duration(microseconds: (settledSince * 1e6).round());
  }

  @override
  double transformInternal(double t) =>
      _simulation.x(t * duration.inMicroseconds / 1e6);
}
