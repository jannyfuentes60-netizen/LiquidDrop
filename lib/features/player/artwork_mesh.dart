import 'dart:async';
import 'dart:collection';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';

/// Fondo del reproductor Mornye (`mornye_player_background.dart`).
///
/// El mesh de BitChord se fue: Mornye pinta el mismo degradado de dos
/// tonos apagados del color fuente de la portada en las tres páginas,
/// para que los controles conserven su superficie al abrir la letra o
/// la cola. Sin portada (o mientras carga): gris `#808080`.
///
/// `mornyePlayerGradient(sourceColor, fullBleed: false)`: el fondo
/// corre de arriba a la izquierda a abajo a la derecha; los tonos son
/// el color fuente con saturación limitada a 0.34 y luminosidad
/// (0.28 + L·0.24)·depth arriba y (0.14 + L·0.20)·depth abajo, con
/// depth = lerp(0.1, 1, (L/0.35).clamp(0, 1)) — una portada negra
/// termina casi en negro, no en gris.
LinearGradient mornyePlayerGradient(
  Color? sourceColor, {
  bool fullBleed = false,
}) {
  final dominant = HSLColor.fromColor(sourceColor ?? const Color(0xff808080));
  final depth = ui.lerpDouble(
    0.1,
    1,
    (dominant.lightness / 0.35).clamp(0.0, 1.0),
  )!;
  final muted = dominant.withSaturation(dominant.saturation.clamp(0.0, 0.34));
  return LinearGradient(
    begin: fullBleed ? Alignment.topCenter : Alignment.topLeft,
    end: fullBleed ? Alignment.bottomCenter : Alignment.bottomRight,
    colors: [
      muted.withLightness((0.28 + dominant.lightness * 0.24) * depth).toColor(),
      muted.withLightness((0.14 + dominant.lightness * 0.20) * depth).toColor(),
    ],
  );
}

/// Color medio de la portada (caché de 8 rolas), para el degradado.
///
/// Se carga la portada a 24×24 y se promedian sus píxeles: barato y
/// suficiente para un color fuente. Sin portada (o si falla): null y
/// el degradado usa su gris por defecto.
class CoverPalette {
  static final LinkedHashMap<String, Color> _cache =
      LinkedHashMap<String, Color>();
  static final Map<String, Future<Color?>> _inFlight =
      <String, Future<Color?>>{};

  static Future<Color?> averageColor(String? thumbnailUrl) {
    if (thumbnailUrl == null || thumbnailUrl.isEmpty) {
      return Future<Color?>.value();
    }
    final cached = _cache[thumbnailUrl];
    if (cached != null) return Future<Color?>.value(cached);
    return _inFlight.putIfAbsent(thumbnailUrl, () async {
      try {
        final color = await _average(thumbnailUrl);
        if (color != null) {
          if (_cache.length >= 8) _cache.remove(_cache.keys.first);
          _cache[thumbnailUrl] = color;
        }
        return color;
      } finally {
        _inFlight.remove(thumbnailUrl);
      }
    });
  }

  static Future<Color?> _average(String url) async {
    final completer = Completer<ui.Image?>();
    final stream = ResizeImage(
      NetworkImage(url),
      width: 24,
      height: 24,
    ).resolve(const ImageConfiguration());
    late final ImageStreamListener listener;
    listener = ImageStreamListener(
      (info, _) {
        stream.removeListener(listener);
        completer.complete(info.image);
      },
      onError: (_, _) {
        stream.removeListener(listener);
        completer.complete();
      },
    );
    stream.addListener(listener);
    final image = await completer.future;
    if (image == null) return null;
    final bytes = await image.toByteData(format: ui.ImageByteFormat.rawRgba);
    image.dispose();
    if (bytes == null) return null;
    final data = bytes.buffer.asUint8List();
    var r = 0.0;
    var g = 0.0;
    var b = 0.0;
    var n = 0;
    for (var i = 0; i + 3 < data.length; i += 4) {
      r += data[i];
      g += data[i + 1];
      b += data[i + 2];
      n++;
    }
    if (n == 0) return null;
    return Color.fromRGBO(
      (r / n).round().clamp(0, 255),
      (g / n).round().clamp(0, 255),
      (b / n).round().clamp(0, 255),
      1,
    );
  }
}

/// Fondo a sangre completa del reproductor: degradado Mornye del color
/// fuente de la portada. Estático por rola: el ticker de posición no
/// lo toca.
class MornyePlayerBackground extends StatelessWidget {
  const MornyePlayerBackground({
    super.key,
    required this.sourceColor,
    this.fullBleed = false,
  });

  final Color? sourceColor;
  final bool fullBleed;

  @override
  Widget build(BuildContext context) {
    return Container(
      decoration: BoxDecoration(
        gradient: mornyePlayerGradient(sourceColor, fullBleed: fullBleed),
      ),
    );
  }
}
