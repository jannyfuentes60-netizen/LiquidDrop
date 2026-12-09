import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../channels/host_channel.dart';
import '../models/media.dart';

/// Providers de la app (Riverpod, el mismo patrón que Mornye).
///
/// En fase 1 el host nativo no está conectado: los providers devuelven
/// estado vacío y la UI lo indica. La fase 2 conecta el host real sin
/// cambiar la forma de los providers (solo su implementación).

/// Canal al host nativo (uno por app).
final hostChannelProvider = Provider<HostChannel>((ref) => HostChannel());

/// Modo de vidrio (Ajustes → FULL / FROST / OFF, como en Kotlin).
enum GlassMode { full, frost, off }

final glassModeProvider = NotifierProvider<GlassModeNotifier, GlassMode>(
  GlassModeNotifier.new,
);

/// Modo de vidrio: un Notifier simple (Riverpod 3 ya no tiene
/// StateProvider; en Mornye es un StateNotifier equivalente).
class GlassModeNotifier extends Notifier<GlassMode> {
  @override
  GlassMode build() => GlassMode.full;

  void set(GlassMode mode) => state = mode;
}

/// Vidrio armado: false en el primer frame (vidrio apagado/flat) y true
/// tras él. Lección de la v1.12.0 Kotlin: el vidrio del primer frame
/// tumbaba el A07, así que el vidrio solo se prende tras el primer frame.
class GlassArmedNotifier extends Notifier<bool> {
  @override
  bool build() => false;

  void set(bool value) => state = value;
}

final glassArmedProvider = NotifierProvider<GlassArmedNotifier, bool>(
  GlassArmedNotifier.new,
);

/// Vidrio realmente activo: modo distinto de OFF y ya armado tras el
/// primer frame.
final glassActuallyEnabledProvider = Provider<bool>((ref) {
  final mode = ref.watch(glassModeProvider);
  final armed = ref.watch(glassArmedProvider);
  return mode != GlassMode.off && armed;
});

/// Estado del reproductor.
///
/// Fase 3: se suscribe al EventChannel `playerState` del host (el ticker
/// nativo emite ~cada 250 ms, solo si algo cambió). Sin conexión, estado
/// vacío y la pastilla no se muestra.
class PlayerStateNotifier extends Notifier<PlayerState> {
  StreamSubscription<PlayerState>? _subscription;

  @override
  PlayerState build() {
    final host = ref.watch(hostChannelProvider);
    _subscription?.cancel();
    _subscription = host.playerStateStream.listen(
      (next) => state = next,
      // Sin host (o canal caído): quedarse en el estado vacío, sin
      // crashear. El EventChannel emite el error al suscribirse.
      onError: (_) {},
    );
    ref.onDispose(() => _subscription?.cancel());
    return const PlayerState();
  }

  void setState(PlayerState next) => state = next;
}

final playerStateProvider = NotifierProvider<PlayerStateNotifier, PlayerState>(
  PlayerStateNotifier.new,
);

/// Letra de una rola (por videoId; título/artista/duración para los
/// proveedores que buscan por texto). Null si no hay letra.
typedef LyricsRequest = ({
  String videoId,
  String title,
  String artist,
  int durationMs,
});

final lyricsProvider = FutureProvider.family<LyricsResult?, LyricsRequest>((
  ref,
  request,
) async {
  final host = ref.watch(hostChannelProvider);
  return host.fetchLyrics(
    request.videoId,
    request.title,
    request.artist,
    request.durationMs,
  );
});

/// Barra inferior colapsada (MornyeChromeController).
///
/// El shell la observa y pliega la barra con glassMorph; el scroll de
/// cada pestaña la maneja con `MornyeChrome.handleScroll`.
class ChromeCollapsedNotifier extends Notifier<bool> {
  @override
  bool build() => false;

  void set(bool value) {
    if (state != value) state = value;
  }
}

final chromeCollapsedProvider = NotifierProvider<ChromeCollapsedNotifier, bool>(
  ChromeCollapsedNotifier.new,
);

/// Impulso de aterrizaje de la portada (dip de la pastilla).
///
/// El reproductor completo incrementa el contador al minimizarse; la
/// pastilla lo observa y baja con el spring de aterrizaje (landing
/// 500 ms / 0.22) lo que el cierre haya pasado — el "rebote" de la
/// portada al pegarse a la pastilla (Mornye `landingDip`).
class LandingDipNotifier extends Notifier<int> {
  @override
  int build() => 0;

  void trigger() => state++;
}

final landingDipProvider = NotifierProvider<LandingDipNotifier, int>(
  LandingDipNotifier.new,
);

/// Secciones del inicio (YT Music real, vía host).
///
/// Vacío hasta que la fase 2 conecte el host. Sin conexión no inventa
/// secciones: el inicio muestra su estado vacío, como hace Mornye.
final homeSectionsProvider = FutureProvider<List<HomeSection>>((ref) async {
  final host = ref.watch(hostChannelProvider);
  // Calienta el motor sin bloquear la carga de las secciones.
  unawaited(host.ensureEngineReady());
  return host.getHomeSections();
});

/// Descargas (Room en nativo, vía EventChannel en fase 4).
final downloadsProvider = StreamProvider<List<DownloadEntity>>((ref) {
  final host = ref.watch(hostChannelProvider);
  return host.downloadsStream;
});

/// Orden/visibilidad de las secciones del inicio (Edit Home).
///
/// Sin host conectado viene vacío y el inicio usa el orden de fábrica
/// (Top Picks, Recently Played, Quick play, Añadidos recientemente,
/// Recommended for you).
final homeLayoutProvider = FutureProvider<List<({String id, bool visible})>>((
  ref,
) async {
  final host = ref.watch(hostChannelProvider);
  return host.getHomeLayout();
});
