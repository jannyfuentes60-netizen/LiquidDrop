import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pocoyitube_music/widgets/section_fade_veil.dart';

/// Regresión 5.2: la 5.1 hacía `_fade.forward(from: 1)` y el velo de
/// desvanecido quedaba opaco para siempre (contenido negro en Inicio,
/// Biblioteca y Buscar; solo se veía la barra inferior).
Finder _veil() => find.descendant(
      of: find.byType(SectionFadeVeil),
      matching: find.byType(FadeTransition),
    );

Widget _shell(int index) {
  return MaterialApp(
    home: Scaffold(
      body: Stack(
        children: <Widget>[
          const Center(child: Text('contenido visible')),
          Positioned.fill(
            child: SectionFadeVeil(index: index, color: Colors.black),
          ),
        ],
      ),
    ),
  );
}

void main() {
  testWidgets(
    '5.2 velo: no tapa al arrancar ni tras cambiar de sección',
    (tester) async {
      // Arranque: sin velo en el árbol, contenido visible.
      await tester.pumpWidget(_shell(0));
      await tester.pump();
      expect(find.text('contenido visible'), findsOneWidget);
      expect(_veil(), findsNothing);

      // Cambio de sección: el velo entra (desvanecido) ...
      await tester.pumpWidget(_shell(1));
      await tester.pump();
      expect(_veil(), findsOneWidget);

      // ... y al terminar los 220 ms desaparece del árbol: el
      // contenido queda visible, nunca tapado por un velo opaco.
      await tester.pump(const Duration(milliseconds: 250));
      await tester.pump();
      expect(_veil(), findsNothing);
      expect(find.text('contenido visible'), findsOneWidget);

      // Segundo cambio (volver a Inicio, como en las capturas):
      // tampoco se queda negro.
      await tester.pumpWidget(_shell(0));
      await tester.pump(const Duration(milliseconds: 250));
      await tester.pump();
      expect(_veil(), findsNothing);
      expect(find.text('contenido visible'), findsOneWidget);
    },
  );
}
