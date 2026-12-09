import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:pocoyitube_music/app.dart';

void main() {
  testWidgets('La app arranca y muestra Inicio', (tester) async {
    await tester.pumpWidget(
      const ProviderScope(child: PocoyiTubeApp()),
    );
    await tester.pumpAndSettle();
    expect(find.text('Inicio'), findsOneWidget);
  });
}
