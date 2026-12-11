import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pocoyitube_music/core/channels/host_channel.dart';
import 'package:pocoyitube_music/core/models/media.dart';
import 'package:pocoyitube_music/core/providers/providers.dart';
import 'package:pocoyitube_music/core/theme/mornye_tokens.dart';
import 'package:pocoyitube_music/features/home/home_screen.dart';

/// Host falso de Inicio: respuestas programables por llamada, igual
/// que el camino real (browse nativo -> proveedor -> pantalla).
class _FakeHost extends HostChannel {
  List<List<HomeSection>> responses = <List<HomeSection>>[];
  int calls = 0;

  @override
  Future<EngineState> ensureEngineReady() async => EngineState.ready;

  @override
  Future<List<HomeSection>> getHomeSections() async {
    calls++;
    if (responses.isEmpty) return <HomeSection>[];
    return responses.length == 1 ? responses.first : responses.removeAt(0);
  }

  @override
  Future<List<({String id, bool visible})>> getHomeLayout() async =>
      const <({String id, bool visible})>[
        (id: 'topPicks', visible: true),
        (id: 'recentlyPlayed', visible: true),
        (id: 'quickPlay', visible: true),
        (id: 'recentlyAdded', visible: true),
        (id: 'recommended', visible: true),
      ];

  @override
  Future<void> prebufferVisible(List<MediaItem> items) async {}

  @override
  Future<List<DownloadEntity>> getDownloads() async => const <DownloadEntity>[];

  @override
  Stream<List<DownloadEntity>> get downloadsStream =>
      const Stream<List<DownloadEntity>>.empty();

  @override
  Stream<PlayerState> get playerStateStream =>
      const Stream<PlayerState>.empty();
}

List<HomeSection> _sections() => const <HomeSection>[
  HomeSection(
    title: 'Escucha de nuevo',
    source: 'FEmusic_home',
    kind: 'ytmShelf',
    items: <MediaItem>[
      MediaItem(
        id: 'rola-uno',
        title: 'Chicas Superpoderosas',
        channel: 'Yeri Mua y Emi Blue',
      ),
      MediaItem(
        id: 'rola-dos',
        title: 'Payaso de Rodeo',
        channel: 'Caballo Dorado',
      ),
    ],
  ),
];

Future<void> _pumpHome(WidgetTester tester, _FakeHost host) async {
  tester.view.physicalSize = const Size(1080, 2400);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.reset);
  await tester.pumpWidget(
    ProviderScope(
      overrides: [
        hostChannelProvider.overrideWithValue(host),
        glassModeProvider.overrideWith(() => GlassModeNotifier(GlassMode.off)),
      ],
      child: MaterialApp(
        locale: const Locale('es'),
        supportedLocales: const <Locale>[Locale('es'), Locale('en')],
        localizationsDelegates: const <LocalizationsDelegate<dynamic>>[
          GlobalMaterialLocalizations.delegate,
          GlobalCupertinoLocalizations.delegate,
          GlobalWidgetsLocalizations.delegate,
        ],
        theme: PocoyiTheme.dark,
        home: const Scaffold(body: HomeScreen()),
      ),
    ),
  );
  await tester.pump();
  await tester.pump(const Duration(milliseconds: 50));
}

void main() {
  testWidgets(
    '5.3 Inicio con secciones reales las muestra, no el placeholder',
    (tester) async {
      final host = _FakeHost()..responses = <List<HomeSection>>[_sections()];
      await _pumpHome(tester, host);

      expect(find.text('Escucha de nuevo'), findsOneWidget);
      expect(find.text('Chicas Superpoderosas'), findsWidgets);
      expect(find.text('Aún no hay nada aquí'), findsNothing);
      expect(find.textContaining('fase 2'), findsNothing);
    },
  );

  testWidgets(
    '5.3 Inicio vacío a la primera carga reintenta y muestra secciones',
    (tester) async {
      final host = _FakeHost()
        ..responses = <List<HomeSection>>[<HomeSection>[], _sections()];
      await _pumpHome(tester, host);

      // Aún en el reintento acotado (1.5 s): ni placeholder ni vacío.
      expect(find.text('Aún no hay nada aquí'), findsNothing);

      await tester.pump(const Duration(seconds: 2));
      await tester.pump(const Duration(milliseconds: 50));

      expect(host.calls, greaterThanOrEqualTo(2));
      expect(find.text('Escucha de nuevo'), findsOneWidget);
      expect(find.text('Aún no hay nada aquí'), findsNothing);
    },
  );

  testWidgets('5.3 Inicio vacío genuino: texto final y Reintentar recarga', (
    tester,
  ) async {
    final host = _FakeHost()..responses = <List<HomeSection>>[<HomeSection>[]];
    await _pumpHome(tester, host);
    // Primer vacío + reintento del proveedor, también vacío.
    await tester.pump(const Duration(seconds: 2));
    await tester.pump(const Duration(milliseconds: 50));

    expect(find.text('Aún no hay nada aquí'), findsOneWidget);
    expect(
      find.textContaining('No pudimos cargar tus secciones'),
      findsOneWidget,
    );
    expect(find.textContaining('fase 2'), findsNothing);
    expect(find.textContaining('motor nativo'), findsNothing);

    // La red vuelve: Reintentar pide de nuevo sin reiniciar.
    host.responses = <List<HomeSection>>[_sections()];
    await tester.tap(find.text('Reintentar'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 50));

    expect(find.text('Escucha de nuevo'), findsOneWidget);
    expect(find.text('Aún no hay nada aquí'), findsNothing);
  });
}
