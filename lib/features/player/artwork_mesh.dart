import 'dart:async';
import 'dart:collection';
import 'dart:math' as math;
import 'dart:typed_data';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';

/// Fondo mesh con la paleta de la portada (BitChord / Kotlin
/// `PlayerMesh.kt`, v1.8).
///
/// La portada se promedia en una rejilla 6×6 — la fila 0 es el borde
/// inferior de la portada, para que el mesh empalme con ella —, las
/// filas de abajo se rotan con un desplazamiento cíclico, se remuestrea
/// a 32×32 con smoothstep y se le pasan 3 blur de caja radio 1. El
/// resultado se estira a pantalla completa con un velo vertical negro
/// encima (0.06 → 0.30). Sin portada (o mientras carga): `#121212`.
///
/// El mesh es una imagen estática por rola (caché de 8): no se re-graba
/// ni se re-difumina en cada frame, así que el ticker de posición no lo
/// toca.
class ArtworkMeshCache {
  static const int _grid = 6;
  static const int _tex = 32;
  static const int _blurPasses = 3;

  static final LinkedHashMap<String, ui.Image> _cache =
      LinkedHashMap<String, ui.Image>();
  static final Map<String, Future<ui.Image?>> _inFlight =
      <String, Future<ui.Image?>>{};

  /// Mesh de la portada (caché de 8 rolas), o null si no hay portada.
  static Future<ui.Image?> meshFor(String? thumbnailUrl) {
    if (thumbnailUrl == null || thumbnailUrl.isEmpty) {
      return Future<ui.Image?>.value();
    }
    final cached = _cache[thumbnailUrl];
    if (cached != null) return Future<ui.Image?>.value(cached);
    return _inFlight.putIfAbsent(thumbnailUrl, () async {
      try {
        final image = await _buildMesh(thumbnailUrl);
        if (image != null) {
          if (_cache.length >= 8) _cache.remove(_cache.keys.first);
          _cache[thumbnailUrl] = image;
        }
        return image;
      } finally {
        _inFlight.remove(thumbnailUrl);
      }
    });
  }

  static Future<ui.Image?> _buildMesh(String url) async {
    final source = await _loadImage(url);
    if (source == null) return null;
    final w = source.width;
    final h = source.height;
    final bytes = await source.toByteData(format: ui.ImageByteFormat.rawRgba);
    source.dispose();
    if (bytes == null) return null;
    final data = bytes.buffer.asUint8List();
    if (w <= 0 || h <= 0 || data.length < w * h * 4) return null;

    double channel(int x, int y, int c) =>
        data[(y * w + x) * 4 + c].toDouble();

    // 1) Rejilla 6×6 de colores medios. gy 0 = borde inferior de la
    // portada (para empalmar con ella en la costura).
    final grid = List<List<double>>.generate(
      _grid,
      (_) => List<double>.filled(_grid * 3, 0),
    );
    for (var gy = 0; gy < _grid; gy++) {
      for (var gx = 0; gx < _grid; gx++) {
        final x0 = gx * w ~/ _grid;
        final x1 = math.max(((gx + 1) * w ~/ _grid), x0 + 1);
        final y0 = (_grid - 1 - gy) * h ~/ _grid;
        final y1 = math.max((_grid - gy) * h ~/ _grid, y0 + 1);
        var r = 0.0;
        var g = 0.0;
        var b = 0.0;
        var n = 0;
        for (var y = y0; y < y1; y += 2) {
          for (var x = x0; x < x1; x += 2) {
            r += channel(x, y, 0);
            g += channel(x, y, 1);
            b += channel(x, y, 2);
            n++;
          }
        }
        if (n == 0) n = 1;
        grid[gy][gx * 3] = r / n;
        grid[gy][gx * 3 + 1] = g / n;
        grid[gy][gx * 3 + 2] = b / n;
      }
    }
    // 2) Rotación cíclica de las filas: cada fila se desplaza tantas
    // celdas como su índice, para que los colores fluyan en diagonal.
    final rotated = List<List<double>>.generate(
      _grid,
      (gy) => List<double>.generate(_grid * 3, (i) {
        final gx = i ~/ 3;
        final c = i % 3;
        return grid[gy][((gx + gy) % _grid) * 3 + c];
      }),
    );
    // 3) Remuestreo a 32×32 con interpolación bilineal y smoothstep.
    final tex = List<List<double>>.generate(
      _tex * _tex,
      (_) => List<double>.filled(3, 0),
    );
    for (var oy = 0; oy < _tex; oy++) {
      for (var ox = 0; ox < _tex; ox++) {
        final u = ox / (_tex - 1) * (_grid - 1);
        final v = oy / (_tex - 1) * (_grid - 1);
        final x0 = u.toInt().clamp(0, _grid - 2);
        final y0 = v.toInt().clamp(0, _grid - 2);
        final fx = _smoothstep(u - x0);
        final fy = _smoothstep(v - y0);
        for (var c = 0; c < 3; c++) {
          final top = _lerp(
            rotated[y0][x0 * 3 + c],
            rotated[y0][(x0 + 1) * 3 + c],
            fx,
          );
          final bottom = _lerp(
            rotated[y0 + 1][x0 * 3 + c],
            rotated[y0 + 1][(x0 + 1) * 3 + c],
            fx,
          );
          tex[oy * _tex + ox][c] = _lerp(top, bottom, fy);
        }
      }
    }
    // 4) 3 blur de caja radio 1 (separables, horizontal + vertical).
    for (var pass = 0; pass < _blurPasses; pass++) {
      _boxBlur(tex, horizontal: true);
      _boxBlur(tex, horizontal: false);
    }
    // 5) A imagen 32×32.
    final rgba = Uint8List(_tex * _tex * 4);
    for (var i = 0; i < _tex * _tex; i++) {
      rgba[i * 4] = tex[i][0].round().clamp(0, 255);
      rgba[i * 4 + 1] = tex[i][1].round().clamp(0, 255);
      rgba[i * 4 + 2] = tex[i][2].round().clamp(0, 255);
      rgba[i * 4 + 3] = 255;
    }
    final completer = Completer<ui.Image>();
    ui.decodeImageFromPixels(
      rgba,
      _tex,
      _tex,
      ui.PixelFormat.rgba8888,
      completer.complete,
    );
    return completer.future;
  }

  static Future<ui.Image?> _loadImage(String url) {
    final completer = Completer<ui.Image?>();
    final stream = ResizeImage(
      NetworkImage(url),
      width: 120,
      height: 120,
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
    return completer.future;
  }

  static double _smoothstep(double t) {
    final x = t.clamp(0.0, 1.0);
    return x * x * (3 - 2 * x);
  }

  static double _lerp(double a, double b, double t) => a + (b - a) * t;

  static void _boxBlur(List<List<double>> tex, {required bool horizontal}) {
    final n = _tex;
    final tmp = List<List<double>>.generate(
      n * n,
      (_) => List<double>.filled(3, 0),
    );
    for (var y = 0; y < n; y++) {
      for (var x = 0; x < n; x++) {
        for (var c = 0; c < 3; c++) {
          var sum = 0.0;
          var count = 0;
          for (var d = -1; d <= 1; d++) {
            final nx = horizontal ? (x + d).clamp(0, n - 1) : x;
            final ny = horizontal ? y : (y + d).clamp(0, n - 1);
            sum += tex[ny * n + nx][c];
            count++;
          }
          tmp[y * n + x][c] = sum / count;
        }
      }
    }
    for (var i = 0; i < tex.length; i++) {
      tex[i] = tmp[i];
    }
  }
}

/// Fondo mesh a sangre completa.
///
/// Encima de [seamY] (el borde inferior de la portada, en píxeles) se
/// sostiene la primera fila del mesh; debajo, el mesh completo. Luego
/// el velo negro vertical (0.06 → 0.30).
class ArtworkMeshBackdrop extends StatelessWidget {
  const ArtworkMeshBackdrop({
    super.key,
    required this.mesh,
    required this.seamY,
  });

  final ui.Image? mesh;
  final double seamY;

  @override
  Widget build(BuildContext context) {
    return Container(
      color: const Color(0xFF121212),
      child: mesh == null
          ? const SizedBox.expand()
          : CustomPaint(
              painter: _MeshPainter(mesh: mesh!, seamY: seamY),
              size: Size.infinite,
            ),
    );
  }
}

class _MeshPainter extends CustomPainter {
  _MeshPainter({required this.mesh, required this.seamY});

  final ui.Image mesh;
  final double seamY;

  @override
  void paint(Canvas canvas, Size size) {
    final w = size.width;
    final h = size.height;
    final seam = seamY.clamp(0.0, h);
    final paint = Paint()..filterQuality = FilterQuality.low;
    if (seam > 0) {
      canvas.drawImageRect(
        mesh,
        const Rect.fromLTWH(0, 0, 32, 1),
        Rect.fromLTWH(0, 0, w, seam),
        paint,
      );
    }
    canvas.drawImageRect(
      mesh,
      const Rect.fromLTWH(0, 0, 32, 32),
      Rect.fromLTWH(0, seam, w, (h - seam).clamp(1.0, h)),
      paint,
    );
    canvas.drawRect(
      Rect.fromLTWH(0, 0, w, h),
      Paint()
        ..shader = const LinearGradient(
          begin: Alignment.topCenter,
          end: Alignment.bottomCenter,
          colors: [
            Color.fromRGBO(0, 0, 0, 0.06),
            Color.fromRGBO(0, 0, 0, 0.30),
          ],
        ).createShader(Rect.fromLTWH(0, 0, w, h)),
    );
  }

  @override
  bool shouldRepaint(_MeshPainter oldDelegate) =>
      oldDelegate.mesh != mesh || oldDelegate.seamY != seamY;
}
