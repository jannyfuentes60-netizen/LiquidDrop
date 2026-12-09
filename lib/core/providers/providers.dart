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

final glassModeProvider =
    NotifierProvider<GlassModeNotifier, GlassMode>(GlassModeNotifier.new);

/// Modo de vidrio: un Notifier simple (Riverpod 3 ya no tiene
/// StateProvider; en Mornye es un StateNotifier equivalente).
class GlassModeNotifier extends Notifier<GlassMode> {
  @override
  GlassMode build() => GlassMode.full;

  void set(GlassMode mode) => state = mode;
}

/// Estado del reproductor.
///
/// Fase 1: estado local vacío. Fase 3: se suscribe al EventChannel
/// `playerState` del host (el ticker nativo ya emite ~cada 250 ms).
class PlayerStateNotifier extends Notifier<PlayerState> {
  @override
  PlayerState build() => const PlayerState();

  void setState(PlayerState next) => state = next;

  void togglePlay() {
    state = state.copyWith(isPlaying: !state.isPlaying);
  }
}

final playerStateProvider =
    NotifierProvider<PlayerStateNotifier, PlayerState>(
  PlayerStateNotifier.new,
);

/// Secciones del inicio (YT Music real, vía host).
///
/// Vacío hasta que la fase 2 conecte el host. Sin conexión no inventa
/// secciones: el inicio muestra su estado vacío, como hace Mornye.
final homeSectionsProvider = FutureProvider<List<HomeSection>>((ref) async {
  final host = ref.watch(hostChannelProvider);
  return host.getHomeSections();
});

/// Descargas (Room en nativo, vía EventChannel en fase 4).
final downloadsProvider = StreamProvider<List<DownloadEntity>>((ref) {
  final host = ref.watch(hostChannelProvider);
  return host.downloadsStream;
});
