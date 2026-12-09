import 'package:flutter/cupertino.dart';
import 'package:flutter/material.dart';

import '../../core/theme/mornye_tokens.dart';

/// Sliders del reproductor Mornye.
///
/// Seek (`player_playback_controls.dart:160-191`): Slider de Material
/// con track 4 dp, perilla redonda 10 dp, overlay 24 dp, activo
/// onSurface, inactivo onSurface 0.18. Volumen
/// (`player_volume_control.dart:215-278`): pista sin perilla, alto
/// 44 dp, track 6 dp, activo blanco 0.70, inactivo blanco 0.12,
/// bocinas 16 dp alfa 0.54 a los lados.
///
/// El seek confirma al soltar (`onChangeEnd`); el volumen cambia en
/// vivo (es el volumen de la app, no del sistema).
class MornyeSeekSlider extends StatelessWidget {
  const MornyeSeekSlider({
    super.key,
    required this.value,
    required this.onChanged,
    this.onChangeStart,
    this.onChangeEnd,
  });

  /// Fracción 0..1.
  final double value;

  /// Se llama en vivo mientras se arrastra o se toca.
  final ValueChanged<double> onChanged;

  /// Se llama al empezar el gesto.
  final ValueChanged<double>? onChangeStart;

  /// Se llama al soltar (confirmar el valor).
  final ValueChanged<double>? onChangeEnd;

  @override
  Widget build(BuildContext context) {
    final colorScheme = Theme.of(context).colorScheme;
    return SliderTheme(
      data: SliderTheme.of(context).copyWith(
        trackHeight: MornyePlayer.seekTrackHeight,
        activeTrackColor: colorScheme.onSurface,
        inactiveTrackColor: colorScheme.onSurface.withValues(alpha: 0.18),
        thumbColor: colorScheme.onSurface,
        thumbShape: const RoundSliderThumbShape(
          enabledThumbRadius: MornyePlayer.seekThumbRadius,
        ),
        overlayShape: const RoundSliderOverlayShape(
          overlayRadius: MornyePlayer.seekOverlayRadius,
        ),
      ),
      child: Slider(
        value: value.clamp(0.0, 1.0),
        onChanged: onChanged,
        onChangeStart: onChangeStart,
        onChangeEnd: onChangeEnd,
      ),
    );
  }
}

/// Volumen del reproductor Mornye (pista sin perilla, 44 dp de alto).
class MornyeVolumeSlider extends StatelessWidget {
  const MornyeVolumeSlider({
    super.key,
    required this.value,
    required this.onChanged,
  });

  /// Fracción 0..1.
  final double value;

  final ValueChanged<double> onChanged;

  @override
  Widget build(BuildContext context) {
    return SizedBox(
      height: MornyePlayer.volumeHeight,
      child: Row(
        children: <Widget>[
          Icon(
            CupertinoIcons.speaker_fill,
            size: 16,
            color: Colors.white.withValues(alpha: 0.54),
          ),
          const SizedBox(width: 10),
          Expanded(
            child: SliderTheme(
              data: SliderTheme.of(context).copyWith(
                trackHeight: MornyePlayer.volumeTrackHeight,
                activeTrackColor: Colors.white.withValues(alpha: 0.70),
                inactiveTrackColor: Colors.white.withValues(alpha: 0.12),
                thumbShape: SliderComponentShape.noThumb,
                overlayShape: SliderComponentShape.noOverlay,
              ),
              child: Slider(value: value.clamp(0.0, 1.0), onChanged: onChanged),
            ),
          ),
          const SizedBox(width: 10),
          Icon(
            CupertinoIcons.speaker_3_fill,
            size: 16,
            color: Colors.white.withValues(alpha: 0.54),
          ),
        ],
      ),
    );
  }
}
