import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pocoyitube_music/core/models/media.dart';
import 'package:pocoyitube_music/widgets/cover_hero.dart';

void main() {
  const item = MediaItem(
    id: 'album1',
    title: 'LOBA',
    channel: 'Emi Blue',
    browseId: 'MPREb_1',
    kind: 'album',
  );

  test('el tag incluye origen e identidad: duplicados no chocan', () {
    final a = coverHeroTag('home:0:shelf:2', item);
    final b = coverHeroTag('home:1:shelf:2', item);
    expect(a, isNot(b));
    expect(a, contains('album'));
    expect(a, contains('MPREb_1'));
  });

  Widget app({bool disableAnimations = false}) {
    final tag = coverHeroTag('library-recent:0', item);
    return MaterialApp(
      builder: (context, child) => MediaQuery(
        data: MediaQuery.of(context)
            .copyWith(disableAnimations: disableAnimations),
        child: child!,
      ),
      home: Builder(
        builder: (context) => Scaffold(
          body: Center(
            child: GestureDetector(
              onTap: () => Navigator.of(context).push(
                MaterialPageRoute<void>(
                  builder: (_) => Scaffold(
                    body: Center(
                      child: CoverHero(
                        tag: tag,
                        radius: 16,
                        otherRadius: 12,
                        imageUrl: null,
                        child: Container(
                          key: const ValueKey('detail-cover'),
                          width: 260,
                          height: 260,
                          color: Colors.pink,
                        ),
                      ),
                    ),
                  ),
                ),
              ),
              child: CoverHero(
                tag: tag,
                radius: 12,
                otherRadius: 16,
                imageUrl: null,
                child: Container(
                  key: const ValueKey('grid-cover'),
                  width: 120,
                  height: 120,
                  color: Colors.pink,
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }

  testWidgets('la portada vuela de la cuadrícula al detalle y regresa', (
    tester,
  ) async {
    await tester.pumpWidget(app());
    expect(find.byType(Hero), findsOneWidget);
    final originTag = tester.widget<Hero>(find.byType(Hero)).tag;

    await tester.tap(find.byKey(const ValueKey('grid-cover')));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 150));
    // En vuelo: el destino ya existe con el mismo tag.
    expect(find.byKey(const ValueKey('detail-cover')), findsOneWidget);
    final tags = tester
        .widgetList<Hero>(find.byType(Hero))
        .map((hero) => hero.tag)
        .toSet();
    expect(tags, contains(originTag));

    await tester.pumpAndSettle();
    expect(find.byKey(const ValueKey('detail-cover')), findsOneWidget);
    expect(
      tester.getSize(find.byKey(const ValueKey('detail-cover'))),
      const Size(260, 260),
    );

    // Regreso: animación inversa hasta la cuadrícula.
    final navigator = tester.state<NavigatorState>(find.byType(Navigator));
    navigator.pop();
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 150));
    await tester.pumpAndSettle();
    expect(find.byKey(const ValueKey('grid-cover')), findsOneWidget);
    expect(
      tester.getSize(find.byKey(const ValueKey('grid-cover'))),
      const Size(120, 120),
    );
  });

  testWidgets('con reducir animaciones no hay Hero', (tester) async {
    await tester.pumpWidget(app(disableAnimations: true));
    expect(find.byType(Hero), findsNothing);
    expect(find.byKey(const ValueKey('grid-cover')), findsOneWidget);
  });
}
