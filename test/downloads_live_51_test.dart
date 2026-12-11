import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pocoyitube_music/core/channels/host_channel.dart';
import 'package:pocoyitube_music/core/models/media.dart';
import 'package:pocoyitube_music/core/providers/providers.dart';
import 'package:pocoyitube_music/core/theme/mornye_tokens.dart';
import 'package:pocoyitube_music/features/downloads/downloads_screen.dart';

/// Host falso: foto de Room mutable + stream en vivo controlable,
/// igual que el camino real (Room -> EventChannel -> provider).
class _FakeHost extends HostChannel {
  List<DownloadEntity> room = const <DownloadEntity>[];
  final StreamController<List<DownloadEntity>> live =
      StreamController<List<DownloadEntity>>.broadcast();

  @override
  Future<List<DownloadEntity>> getDownloads() async => room;

  @override
  Stream<List<DownloadEntity>> get downloadsStream => live.stream;
}

DownloadEntity _item(
  String id,
  String title,
  String status, [
  int progress = 0,
]) => DownloadEntity(
  id: id,
  title: title,
  channel: 'Artista',
  status: status,
  progress: progress,
  filePath: '/music/$title.mp3',
);

void main() {
  testWidgets('5.1 Biblioteca en vivo: completar y borrar se ven en el sitio, '
      'sin remontar la pantalla ni reiniciar', (tester) async {
    tester.view.physicalSize = const Size(1080, 2400);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);

    final host = _FakeHost()
      ..room = <DownloadEntity>[
        _item('a', 'Rola Vieja', 'COMPLETED'),
        _item('b', 'Chicas Superpoderosas', 'DOWNLOADING', 10),
      ];
    addTearDown(host.live.close);

    await tester.pumpWidget(
      ProviderScope(
        overrides: [hostChannelProvider.overrideWithValue(host)],
        child: MaterialApp(
          locale: const Locale('es'),
          supportedLocales: const <Locale>[Locale('es'), Locale('en')],
          localizationsDelegates: const <LocalizationsDelegate<dynamic>>[
            GlobalMaterialLocalizations.delegate,
            GlobalCupertinoLocalizations.delegate,
            GlobalWidgetsLocalizations.delegate,
          ],
          theme: PocoyiTheme.dark,
          // 5.5: Biblioteca (raíz) y Descargas (página aparte en la
          // misma rama) montadas a la vez: ambas deben actualizarse
          // en vivo con la misma emisión.
          home: const Scaffold(
            body: Column(
              children: <Widget>[
                Expanded(child: DownloadsScreen()),
                Expanded(child: DownloadsPage()),
              ],
            ),
          ),
        ),
      ),
    );
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 50));

    // Estado inicial sembrado desde Room.
    expect(find.text('Rola Vieja'), findsWidgets);
    expect(find.text('Descargando (1)'), findsOneWidget);

    // Progreso en vivo: el % se mueve en el sitio (el usuario
    // reportó que ni el porcentaje se actualizaba: misma causa,
    // la suscripción de la fila estaba muerta).
    expect(find.textContaining('10%'), findsWidgets);
    host.room = <DownloadEntity>[
      _item('a', 'Rola Vieja', 'COMPLETED'),
      _item('b', 'Chicas Superpoderosas', 'DOWNLOADING', 55),
    ];
    host.live.add(host.room);
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 50));
    expect(find.textContaining('55%'), findsWidgets);
    expect(find.textContaining('10%'), findsNothing);

    // La descarga termina en nativo: Room emite la lista con la
    // rola COMPLETED (mismo título registrado, no videoplayback).
    // Sin remontar la pantalla, Biblioteca debe mostrarla como
    // completada y dejar de contar activas. Con el bug 5.0
    // (ref.listen en initState, cerrado por Riverpod en el primer
    // build) esto nunca llegaba y solo se veía al reiniciar.
    host.room = <DownloadEntity>[
      _item('b', 'Chicas Superpoderosas', 'COMPLETED'),
      _item('a', 'Rola Vieja', 'COMPLETED'),
    ];
    host.live.add(host.room);
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 50));

    expect(find.text('Descargando (1)'), findsNothing);
    expect(find.text('Chicas Superpoderosas'), findsWidgets);
    expect(find.text('Agregados recientemente'), findsOneWidget);

    // Borrar: Room emite sin la fila y desaparece en el sitio.
    host.room = <DownloadEntity>[_item('a', 'Rola Vieja', 'COMPLETED')];
    host.live.add(host.room);
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 50));

    expect(find.text('Chicas Superpoderosas'), findsNothing);
    expect(find.text('Rola Vieja'), findsWidgets);
  });
}
