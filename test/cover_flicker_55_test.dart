import 'dart:convert';
import 'dart:io';

import 'package:cached_network_image/cached_network_image.dart';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pocoyitube_music/widgets/cover_image.dart';

/// Anti-parpadeo de portada (5.5): la imagen ya cargada no debe
/// desaparecer con cambios de estado/tamaño (morph del reproductor,
/// letra/sin letra, ticks de posición) ni al cambiar de rola.
void main() {
  test('la cubeta de decodificación es estable durante el morph', () {
    // Portada grande ~312 dp a densidad 2 = 624 px; al encoger a
    // header compacto pasa por muchos tamaños: el proveedor solo
    // puede cambiar en las cubetas, no en cada frame.
    final sizes = <int>[
      for (var px = 624; px >= 144; px -= 8) CoverImage.decodeBucket(px),
    ];
    final changes = <int>{...sizes}.length;
    expect(changes, lessThanOrEqualTo(4));
    expect(CoverImage.decodeBucket(620), CoverImage.decodeBucket(624));
    expect(CoverImage.decodeBucket(300), CoverImage.decodeBucket(312));
  });

  testWidgets('red: conserva frame anterior y crossfade corto', (tester) async {
    await tester.pumpWidget(
      const MaterialApp(
        home: Scaffold(
          body: CoverImage(
            url: 'https://example.invalid/cover.jpg',
            width: 312,
            height: 312,
          ),
        ),
      ),
    );
    final image = tester.widget<CachedNetworkImage>(
      find.byType(CachedNetworkImage),
    );
    // Sin esto, cada carga hacía fade-in de 500 ms desde el
    // placeholder: la portada se quitaba y se ponía.
    expect(image.useOldImageOnUrlChange, isTrue);
    expect(
      image.fadeInDuration,
      lessThanOrEqualTo(const Duration(milliseconds: 200)),
    );
    expect(image.placeholderFadeInDuration, Duration.zero);
  });

  testWidgets('archivo local: identidad y gaplessPlayback estables', (
    tester,
  ) async {
    final dir = Directory.systemTemp.createTempSync('cover_flicker');
    addTearDown(() => dir.delete(recursive: true));
    // PNG 1x1 válido.
    final png = base64Decode(
      'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8Xw8AAwMCAO+ip1sAAAAASUVORK5CYII=',
    );
    final fileA = File('${dir.path}/a.png')..writeAsBytesSync(png);
    final fileB = File('${dir.path}/b.png')..writeAsBytesSync(png);

    Widget cover(String path, double size, String label) => MaterialApp(
      home: Scaffold(
        body: Column(
          children: <Widget>[
            CoverImage(url: path, width: size, height: size),
            Text(label),
          ],
        ),
      ),
    );

    await tester.pumpWidget(cover(fileA.path, 312, 'Con letra'));
    await tester.pump();
    final elementBefore = tester.element(find.byType(Image));
    final imageBefore = tester.widget<Image>(find.byType(Image));
    expect(imageBefore.gaplessPlayback, isTrue);

    // Cambios de estado/letra y de tamaño (morph): el widget de
    // imagen conserva identidad, no se remonta con placeholder.
    await tester.pumpWidget(cover(fileA.path, 300, 'Sin letra para esta rola'));
    await tester.pump();
    expect(tester.element(find.byType(Image)), same(elementBefore));
    expect(find.byType(Image), findsOneWidget);

    await tester.pumpWidget(cover(fileA.path, 72, 'Sin letra para esta rola'));
    await tester.pump();
    expect(tester.element(find.byType(Image)), same(elementBefore));

    // Cambio de rola: mismo elemento, gapless (frame anterior hasta
    // que la nueva decodifica, sin hueco en blanco).
    await tester.pumpWidget(cover(fileB.path, 312, 'Otra rola'));
    await tester.pump();
    expect(tester.element(find.byType(Image)), same(elementBefore));
    expect(tester.widget<Image>(find.byType(Image)).gaplessPlayback, isTrue);
  });
}
