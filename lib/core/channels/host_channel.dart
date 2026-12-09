import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

import '../models/media.dart';

/// Puente con el host nativo Android (Kotlin).
///
/// Espejo del patrón de Mornye: su `CastOutput` habla con la plataforma por
/// `MethodChannel 'com.zarz.mornye/cast'` + `EventChannel`
/// (`v1.12.0-mornye-investigacion.md` §10.5). Aquí el canal es
/// `djfaraon.pocoyitube.music/host` (+ `.../playerState`,
/// `.../downloads`, `.../audioRoute` para los streams).
///
/// Los métodos y eventos son 1:1 con las funciones reales del Kotlin
/// (ver el mapa en `flutter-migracion-plan.md` §4). En fase 1 el host
/// nativo aún NO implementa estos canales: cada llamada que falle con
/// [MissingPluginException] devuelve `null` / vacío y la UI lo muestra
/// como "motor no conectado", sin crashear. La fase 2 conecta el host
/// real (motor yt-dlp, InnerTubeX, ExoPlayer, Room, Cast) sin tocar Dart.
///
/// El canal NUNCA se usa para el audio en sí: el audio lo reproduce
/// ExoPlayer en nativo; Dart solo pide y muestra.
class HostChannel {
  HostChannel({MethodChannel? methodChannel})
      : _methods = methodChannel ?? const MethodChannel(hostChannelName);

  static const String hostChannelName = 'djfaraon.pocoyitube.music/host';
  static const String playerStateChannelName =
      'djfaraon.pocoyitube.music/playerState';
  static const String downloadsChannelName =
      'djfaraon.pocoyitube.music/downloads';
  static const String audioRouteChannelName =
      'djfaraon.pocoyitube.music/audioRoute';

  final MethodChannel _methods;

  /// ¿Está el host nativo conectado? (false hasta la fase 2).
  bool get isConnected => _connected;
  bool _connected = false;

  Future<T?> _call<T>(String method, [Map<String, dynamic>? args]) async {
    try {
      final result = await _methods.invokeMethod<T>(method, args);
      _connected = true;
      return result;
    } on MissingPluginException {
      _connected = false;
      return null;
    } on PlatformException catch (e) {
      debugPrint('HostChannel.$method falló: $e');
      return null;
    }
  }

  // ---- Motor / streaming (YoutubeDlRepository en Kotlin) ----

  Future<EngineState> ensureEngineReady() async {
    final raw = await _call<String>('ensureEngineReady');
    return switch (raw) {
      'Ready' => EngineState.ready,
      'Initializing' => EngineState.initializing,
      'UpdatingYtDlp' => EngineState.updating,
      'Error' => EngineState.error,
      _ => EngineState.idle,
    };
  }

  Future<String?> resolveStreamUrl(MediaItem media,
      {bool isVideo = false}) async {
    final result = await _call<Map<Object?, Object?>>(
      'resolveStreamUrl',
      <String, dynamic>{...media.toJson(), 'isVideo': isVideo},
    );
    if (result == null) return null;
    return result['url'] as String?;
  }

  Future<List<HomeSection>> getHomeSections() async {
    final result = await _call<List<Object?>>('getHomeSections');
    if (result == null) return <HomeSection>[];
    return result
        .map((e) => HomeSection.fromJson(
              Map<String, dynamic>.from(e as Map<Object?, Object?>),
            ))
        .toList();
  }

  Future<List<MediaItem>> searchYtmusic(String query) async {
    final result = await _call<Map<Object?, Object?>>(
      'searchYtmusic',
      <String, dynamic>{'query': query, 'limit': 12},
    );
    if (result == null) return <MediaItem>[];
    final songs = result['songs'] as List<dynamic>? ?? <dynamic>[];
    return songs
        .map((e) => MediaItem.fromJson(
              Map<String, dynamic>.from(e as Map<Object?, Object?>),
            ))
        .toList();
  }

  Future<List<({String id, bool visible})>> getHomeLayout() async {
    final result = await _call<List<Object?>>('getHomeLayout');
    if (result == null) return <({String id, bool visible})>[];
    return result.map((e) {
      final map = Map<String, dynamic>.from(e as Map<Object?, Object?>);
      return (
        id: map['id'] as String? ?? '',
        visible: map['visible'] as bool? ?? true,
      );
    }).toList();
  }

  Future<void> setHomeLayout(List<String> ids) => _call<void>(
        'setHomeLayout',
        <String, dynamic>{'ids': ids},
      );

  Future<List<MediaItem>> fetchAutoplay(String videoId) async {
    final result = await _call<List<Object?>>(
      'fetchAutoplay',
      <String, dynamic>{'videoId': videoId, 'limit': 15},
    );
    if (result == null) return <MediaItem>[];
    return result
        .map((e) => MediaItem.fromJson(
              Map<String, dynamic>.from(e as Map<Object?, Object?>),
            ))
        .toList();
  }

  // ---- Reproductor (PlayerManager + PlaybackService en Kotlin) ----

  Future<void> playStream(MediaItem media, {bool isVideo = false}) async {
    await _call<void>(
      'playStream',
      <String, dynamic>{...media.toJson(), 'isVideo': isVideo},
    );
  }

  Future<void> togglePlay() => _call<void>('togglePlay');
  Future<void> seekTo(int ms) =>
      _call<void>('seekTo', <String, dynamic>{'ms': ms});
  Future<void> next() => _call<void>('next');
  Future<void> previous() => _call<void>('previous');
  Future<void> cycleRepeatMode() => _call<void>('cycleRepeatMode');
  Future<void> toggleShuffle() => _call<void>('toggleShuffle');
  Future<void> setPlaybackSpeed(double speed) => _call<void>(
        'setPlaybackSpeed',
        <String, dynamic>{'speed': speed},
      );
  Future<void> stopPlayback() => _call<void>('stopPlayback');

  /// Stream del estado del reproductor (lo emite el ticker nativo, ~250 ms).
  Stream<PlayerState> get playerStateStream =>
      const EventChannel(playerStateChannelName)
          .receiveBroadcastStream()
          .map((event) => PlayerState.fromJson(
                Map<String, dynamic>.from(event as Map<Object?, Object?>),
              ));

  // ---- Descargas (DownloadManager en Kotlin) ----

  Future<String?> startDownload(MediaItem media,
      {String mode = 'AUDIO',
      String audioFormat = 'MP3',
      String audioBitrate = '320'}) async {
    final result = await _call<String>(
      'startDownload',
      <String, dynamic>{
        ...media.toJson(),
        'mode': mode,
        'audioFormat': audioFormat,
        'audioBitrate': audioBitrate,
      },
    );
    return result;
  }

  Future<void> cancelDownload(String downloadId) => _call<void>(
        'cancelDownload',
        <String, dynamic>{'downloadId': downloadId},
      );

  Stream<List<DownloadEntity>> get downloadsStream =>
      const EventChannel(downloadsChannelName)
          .receiveBroadcastStream()
          .map((event) {
        final list = event as List<dynamic>? ?? <dynamic>[];
        return list
            .map((e) => DownloadEntity.fromJson(
                  Map<String, dynamic>.from(e as Map<Object?, Object?>),
                ))
            .toList();
      });

  // ---- Audio local y salida de audio (fase 5) ----

  Future<Map<String, dynamic>?> getLocalAudioInfo(String uri) async {
    final result = await _call<Map<Object?, Object?>>(
      'getLocalAudioInfo',
      <String, dynamic>{'uri': uri},
    );
    if (result == null) return null;
    return Map<String, dynamic>.from(result);
  }

  Future<void> showSystemOutputSwitcher() =>
      _call<void>('showSystemOutputSwitcher');
}
