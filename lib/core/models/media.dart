/// Modelos de datos (espejos de los modelos Kotlin de `model/MediaModels.kt`).
///
/// Se serializan a mano a/desde JSON porque es lo que cruza el
/// MethodChannel con el host nativo. Los nombres de campo en JSON son los
/// mismos que en Kotlin para que el host no tenga que traducir nada.
library;

/// Un ítem de contenido: canción, video, lista o artista.
class MediaItem {
  const MediaItem({
    required this.id,
    required this.title,
    required this.channel,
    this.thumbnailUrl,
    this.webpageUrl,
    this.browseId,
    this.durationMs,
    this.isVideo = false,
    this.isLocal = false,
  });

  factory MediaItem.fromJson(Map<String, dynamic> json) => MediaItem(
        id: json['id'] as String? ?? '',
        title: json['title'] as String? ?? '',
        channel: json['channel'] as String? ?? '',
        thumbnailUrl: json['thumbnailUrl'] as String?,
        webpageUrl: json['webpageUrl'] as String?,
        browseId: json['browseId'] as String?,
        durationMs: (json['durationMs'] as num?)?.toInt(),
        isVideo: json['isVideo'] as bool? ?? false,
        isLocal: json['isLocal'] as bool? ?? false,
      );

  Map<String, dynamic> toJson() => <String, dynamic>{
        'id': id,
        'title': title,
        'channel': channel,
        'thumbnailUrl': thumbnailUrl,
        'webpageUrl': webpageUrl,
        'browseId': browseId,
        'durationMs': durationMs,
        'isVideo': isVideo,
        'isLocal': isLocal,
      };

  final String id;
  final String title;
  final String channel;
  final String? thumbnailUrl;
  final String? webpageUrl;
  final String? browseId;
  final int? durationMs;
  final bool isVideo;
  final bool isLocal;
}

/// Una sección del inicio (fila de YT Music: FEmusic_home / FEmusic_charts).
class HomeSection {
  const HomeSection({
    required this.title,
    required this.items,
    required this.source,
    this.isList = false,
    this.kind = 'ytmShelf',
  });

  factory HomeSection.fromJson(Map<String, dynamic> json) {
    final rawItems = json['items'] as List<dynamic>? ?? <dynamic>[];
    return HomeSection(
      title: json['title'] as String? ?? '',
      items: rawItems
          // OJO: los mapas anidados cruzan el MethodChannel como
          // `Map<Object?, Object?>`; el cast directo `as Map<String,
          // dynamic>` truena y eso vaciaba el inicio. `.from` sí los
          // convierte.
          .map((e) => MediaItem.fromJson(Map<String, dynamic>.from(e as Map)))
          .toList(),
      source: json['source'] as String? ?? '',
      isList: json['isList'] as bool? ?? false,
      kind: json['kind'] as String? ?? 'ytmShelf',
    );
  }

  final String title;
  final List<MediaItem> items;
  final String source;
  final bool isList;

  /// Tipo de render: 'topPicks', 'recentlyPlayed', 'quickPlay',
  /// 'recentlyAdded', 'recommended', 'ytmShelf' o 'ytmList'.
  final String kind;
}

/// Estado del motor yt-dlp (espejo de `EngineInitState` en Kotlin).
enum EngineState { idle, initializing, updating, ready, error }

/// Estado del reproductor (espejo de `PlayerState` en Kotlin).
class PlayerState {
  const PlayerState({
    this.title,
    this.channel,
    this.thumbnailUrl,
    this.durationMs = 0,
    this.positionMs = 0,
    this.isPlaying = false,
    this.isBuffering = false,
    this.isLoadingStream = false,
    this.repeatMode = 0,
    this.shuffle = false,
    this.playbackSpeed = 1.0,
    this.volume = 1.0,
    this.isLiked = false,
  });

  factory PlayerState.fromJson(Map<String, dynamic> json) => PlayerState(
        title: json['title'] as String?,
        channel: json['channel'] as String?,
        thumbnailUrl: json['thumbnailUrl'] as String?,
        durationMs: (json['durationMs'] as num?)?.toInt() ?? 0,
        positionMs: (json['positionMs'] as num?)?.toInt() ?? 0,
        isPlaying: json['isPlaying'] as bool? ?? false,
        isBuffering: json['isBuffering'] as bool? ?? false,
        isLoadingStream: json['isLoadingStream'] as bool? ?? false,
        repeatMode: (json['repeatMode'] as num?)?.toInt() ?? 0,
        shuffle: json['shuffle'] as bool? ?? false,
        playbackSpeed: (json['playbackSpeed'] as num?)?.toDouble() ?? 1.0,
        volume: (json['volume'] as num?)?.toDouble() ?? 1.0,
        isLiked: json['isLiked'] as bool? ?? false,
      );

  PlayerState copyWith({int? positionMs, bool? isPlaying}) => PlayerState(
        title: title,
        channel: channel,
        thumbnailUrl: thumbnailUrl,
        durationMs: durationMs,
        positionMs: positionMs ?? this.positionMs,
        isPlaying: isPlaying ?? this.isPlaying,
        isBuffering: isBuffering,
        isLoadingStream: isLoadingStream,
        repeatMode: repeatMode,
        shuffle: shuffle,
        playbackSpeed: playbackSpeed,
        volume: volume,
        isLiked: isLiked,
      );

  /// No hay pista cargada: la pastilla no se muestra.
  bool get hasTrack => title != null && title!.isNotEmpty;

  final String? title;
  final String? channel;
  final String? thumbnailUrl;
  final int durationMs;
  final int positionMs;
  final bool isPlaying;
  final bool isBuffering;
  final bool isLoadingStream;
  final int repeatMode;
  final bool shuffle;
  final double playbackSpeed;
  final double volume;
  final bool isLiked;
}

/// Una descarga (espejo de `DownloadEntity` de Room en Kotlin).
class DownloadEntity {
  const DownloadEntity({
    required this.id,
    required this.title,
    required this.channel,
    this.thumbnailUrl,
    required this.status,
    this.progress = 0,
    this.filePath,
    this.errorMessage,
  });

  factory DownloadEntity.fromJson(Map<String, dynamic> json) =>
      DownloadEntity(
        id: json['id'] as String? ?? '',
        title: json['title'] as String? ?? '',
        channel: json['channel'] as String? ?? '',
        thumbnailUrl: json['thumbnailUrl'] as String?,
        status: json['status'] as String? ?? 'QUEUED',
        progress: (json['progress'] as num?)?.toInt() ?? 0,
        filePath: json['filePath'] as String?,
        errorMessage: json['errorMessage'] as String?,
      );

  final String id;
  final String title;
  final String channel;
  final String? thumbnailUrl;
  final String status;
  final int progress;
  final String? filePath;
  final String? errorMessage;
}
