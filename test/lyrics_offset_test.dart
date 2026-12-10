import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'package:pocoyitube_music/core/providers/providers.dart';
import 'package:pocoyitube_music/features/player/synced_lyrics_view.dart';

// 3.8: offset de sincronía de la letra (⋯ → Sincronía).
// + adelanta la letra (el resaltado llega antes), − la atrasa.
// La letra va ATRASADA respecto a la voz, así que el usuario sube
// el + para corregirla; el valor se persiste y se limita a ±2 s.
void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  test('3.8: el offset se limita a ±2 s', () async {
    SharedPreferences.setMockInitialValues(<String, Object>{});
    final container = ProviderContainer();
    addTearDown(container.dispose);

    final notifier = container.read(lyricsOffsetMsProvider.notifier);
    notifier.set(5000);
    expect(container.read(lyricsOffsetMsProvider), 2000);
    notifier.set(-5000);
    expect(container.read(lyricsOffsetMsProvider), -2000);
    notifier.set(300);
    expect(container.read(lyricsOffsetMsProvider), 300);
    notifier.reset();
    expect(container.read(lyricsOffsetMsProvider), 0);
  });

  test('3.8: el offset se persiste y se carga al arrancar', () async {
    SharedPreferences.setMockInitialValues(<String, Object>{});
    final container = ProviderContainer();
    addTearDown(container.dispose);

    container.read(lyricsOffsetMsProvider.notifier).set(400);
    // La guarda es async: esperar a que SharedPreferences lo tenga.
    await Future<void>.delayed(const Duration(milliseconds: 100));
    final prefs = await SharedPreferences.getInstance();
    expect(prefs.getInt('lyrics_offset_ms'), 400);

    // Un contenedor nuevo (arranque de la app) lo carga: hay que
    // leer el provider para que build() arranque _load(), esperar a
    // que termine y volver a leer.
    final fresh = ProviderContainer();
    addTearDown(fresh.dispose);
    expect(fresh.read(lyricsOffsetMsProvider), 0);
    await Future<void>.delayed(const Duration(milliseconds: 100));
    expect(fresh.read(lyricsOffsetMsProvider), 400);
  });

  test('3.8: el formato del offset es "+0.3 s" / "0.0 s" / "-0.3 s"', () {
    expect(formatLyricsOffset(300), '+0.3 s');
    expect(formatLyricsOffset(0), '0.0 s');
    expect(formatLyricsOffset(-300), '-0.3 s');
    expect(formatLyricsOffset(2000), '+2.0 s');
    expect(formatLyricsOffset(-2000), '-2.0 s');
  });
}
