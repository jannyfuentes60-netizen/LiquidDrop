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

  /// La rola se puede descargar cuando es de streaming: no es una
  /// lista/colección (`browseId`) ni un archivo ya local. Esas son las
  /// que llevan el botón de descarga VISIBLE (4.1).
  bool get isDownloadable => browseId == null && !isLocal;
}

/// Un id de video de YouTube (11 caracteres, letras/dígitos/`-`/`_`).
/// Sirve para saber si una rola que suena es de streaming (descargable)
/// o un archivo local (cuyo videoId no es un id de YouTube), y para el
/// fallback de portada de `CoverImage`.
bool looksLikeYoutubeVideoId(String id) =>
    _youtubeVideoIdPattern.hasMatch(id);

final _youtubeVideoIdPattern = RegExp(r'^[A-Za-z0-9_-]{11}$');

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

/// Una rola en la cola del reproductor (espejo de `PlayerTrack` en Kotlin).
class PlayerTrack {
  const PlayerTrack({
    required this.title,
    required this.channel,
    this.thumbnailUrl,
    this.videoId = '',
    this.isVideo = false,
  });

  factory PlayerTrack.fromJson(Map<String, dynamic> json) => PlayerTrack(
        title: json['title'] as String? ?? '',
        channel: json['channel'] as String? ?? '',
        thumbnailUrl: json['thumbnailUrl'] as String?,
        videoId: json['videoId'] as String? ?? '',
        isVideo: json['isVideo'] as bool? ?? false,
      );

  Map<String, dynamic> toJson() => <String, dynamic>{
        'title': title,
        'channel': channel,
        'thumbnailUrl': thumbnailUrl,
        'videoId': videoId,
        'isVideo': isVideo,
      };

  final String title;
  final String channel;
  final String? thumbnailUrl;
  final String videoId;
  final bool isVideo;
}

/// Metadata de formato de un archivo (para la pastilla de formato).
///
/// El texto sale de `qualityLabel`, la fórmula de Mornye
/// (`player_metadata_controller.dart:703`): FORMATO en mayúsculas +
/// `"N-bit"` si bitDepth > 0 + `"44.1 kHz"` (sampleRate/1000, 0 o 1
/// decimal) + `"160 kbps"` SOLO si bitDepth == 0 y bitrate > 0, unidos
/// con `"  ·  "`. En streams no hay metadata de formato (el resolve
/// solo devuelve la URL): `formatInfo` es null y la pastilla se oculta,
/// igual que en Mornye cuando el texto es null o vacío.
class AudioFormatInfo {
  const AudioFormatInfo({
    this.format,
    this.sampleRateHz,
    this.bitDepth,
    this.bitrateKbps,
  });

  factory AudioFormatInfo.fromJson(Map<String, dynamic> json) =>
      AudioFormatInfo(
        format: json['format'] as String?,
        sampleRateHz: (json['sampleRateHz'] as num?)?.toInt(),
        bitDepth: (json['bitDepth'] as num?)?.toInt(),
        bitrateKbps: (json['bitrateKbps'] as num?)?.toInt(),
      );

  String get qualityLabel {
    final parts = <String>[];
    if (format != null && format!.isNotEmpty) {
      parts.add(format!.toUpperCase());
    }
    if ((bitDepth ?? 0) > 0) parts.add('$bitDepth-bit');
    if ((sampleRateHz ?? 0) > 0) parts.add(_khz(sampleRateHz!));
    if ((bitDepth ?? 0) == 0 && (bitrateKbps ?? 0) > 0) {
      parts.add('$bitrateKbps kbps');
    }
    return parts.join('  ·  ');
  }

  // kHz con 0 decimales si es entero (48 kHz), 1 si no (44.1 kHz).
  static String _khz(int hz) {
    final value = hz / 1000;
    return value == value.truncateToDouble()
        ? '${value.toInt()} kHz'
        : '${value.toStringAsFixed(1)} kHz';
  }

  final String? format;
  final int? sampleRateHz;
  final int? bitDepth;
  final int? bitrateKbps;
}

/// Estado del reproductor (espejo de `PlayerState` en Kotlin).
class PlayerState {
  const PlayerState({
    this.title,
    this.channel,
    this.thumbnailUrl,
    this.videoId = '',
    this.isVideo = false,
    this.durationMs = 0,
    this.positionMs = 0,
    this.isPlaying = false,
    this.isBuffering = false,
    this.isLoadingStream = false,
    this.isSeeking = false,
    this.repeatMode = 0,
    this.shuffle = false,
    this.playbackSpeed = 1.0,
    this.volume = 1.0,
    this.isLiked = false,
    this.currentIndex = -1,
    this.queue = const <PlayerTrack>[],
    this.formatInfo,
  });

  factory PlayerState.fromJson(Map<String, dynamic> json) {
    final rawQueue = json['queue'] as List<dynamic>? ?? <dynamic>[];
    final rawFormat = json['formatInfo'] as Map<String, dynamic>?;
    return PlayerState(
      title: json['title'] as String?,
      channel: json['channel'] as String?,
      thumbnailUrl: json['thumbnailUrl'] as String?,
      videoId: json['videoId'] as String? ?? '',
      isVideo: json['isVideo'] as bool? ?? false,
      durationMs: (json['durationMs'] as num?)?.toInt() ?? 0,
      positionMs: (json['positionMs'] as num?)?.toInt() ?? 0,
      isPlaying: json['isPlaying'] as bool? ?? false,
      isBuffering: json['isBuffering'] as bool? ?? false,
      isLoadingStream: json['isLoadingStream'] as bool? ?? false,
      isSeeking: json['isSeeking'] as bool? ?? false,
      repeatMode: (json['repeatMode'] as num?)?.toInt() ?? 0,
      shuffle: json['shuffle'] as bool? ?? false,
      playbackSpeed: (json['playbackSpeed'] as num?)?.toDouble() ?? 1.0,
      volume: (json['volume'] as num?)?.toDouble() ?? 1.0,
      isLiked: json['isLiked'] as bool? ?? false,
      currentIndex: (json['currentIndex'] as num?)?.toInt() ?? -1,
      queue: rawQueue
          .map((e) => PlayerTrack.fromJson(e as Map<String, dynamic>))
          .toList(),
      formatInfo:
          rawFormat != null ? AudioFormatInfo.fromJson(rawFormat) : null,
    );
  }

  PlayerState copyWith({
    String? title,
    String? channel,
    String? thumbnailUrl,
    String? videoId,
    bool? isVideo,
    int? durationMs,
    int? positionMs,
    bool? isPlaying,
    bool? isBuffering,
    bool? isLoadingStream,
    bool? isSeeking,
    int? repeatMode,
    bool? shuffle,
    double? playbackSpeed,
    double? volume,
    bool? isLiked,
    int? currentIndex,
    List<PlayerTrack>? queue,
    AudioFormatInfo? formatInfo,
  }) =>
      PlayerState(
        title: title ?? this.title,
        channel: channel ?? this.channel,
        thumbnailUrl: thumbnailUrl ?? this.thumbnailUrl,
        videoId: videoId ?? this.videoId,
        isVideo: isVideo ?? this.isVideo,
        durationMs: durationMs ?? this.durationMs,
        positionMs: positionMs ?? this.positionMs,
        isPlaying: isPlaying ?? this.isPlaying,
        isBuffering: isBuffering ?? this.isBuffering,
        isLoadingStream: isLoadingStream ?? this.isLoadingStream,
        isSeeking: isSeeking ?? this.isSeeking,
        repeatMode: repeatMode ?? this.repeatMode,
        shuffle: shuffle ?? this.shuffle,
        playbackSpeed: playbackSpeed ?? this.playbackSpeed,
        volume: volume ?? this.volume,
        isLiked: isLiked ?? this.isLiked,
        currentIndex: currentIndex ?? this.currentIndex,
        queue: queue ?? this.queue,
        formatInfo: formatInfo ?? this.formatInfo,
      );

  /// No hay pista cargada: la pastilla no se muestra.
  bool get hasTrack => title != null && title!.isNotEmpty;

  /// Rola actual de la cola (la que suena o sonará).
  PlayerTrack? get currentTrack =>
      currentIndex >= 0 && currentIndex < queue.length
          ? queue[currentIndex]
          : null;

  final String? title;
  final String? channel;
  final String? thumbnailUrl;
  final String videoId;
  final bool isVideo;
  final int durationMs;
  final int positionMs;
  final bool isPlaying;
  final bool isBuffering;
  final bool isLoadingStream;
  final bool isSeeking;
  final int repeatMode;
  final bool shuffle;
  final double playbackSpeed;
  final double volume;
  final bool isLiked;
  final int currentIndex;
  final List<PlayerTrack> queue;
  final AudioFormatInfo? formatInfo;
}

/// Una palabra de la letra con sus tiempos (espejo de `LyricWord`).
class LyricWord {
  const LyricWord({
    required this.text,
    required this.startMs,
    required this.endMs,
    this.syllables = const <LyricWord>[],
  });

  factory LyricWord.fromJson(Map<String, dynamic> json) {
    final rawSyllables = json['syllables'] as List<dynamic>? ?? <dynamic>[];
    return LyricWord(
      text: json['text'] as String? ?? '',
      startMs: (json['startMs'] as num?)?.toInt() ?? 0,
      endMs: (json['endMs'] as num?)?.toInt() ?? 0,
      syllables: rawSyllables
          .map((e) => LyricWord.fromJson(e as Map<String, dynamic>))
          .toList(),
    );
  }

  final String text;
  final int startMs;
  final int endMs;

  /// Sílabas con SU timing del proveedor (TTML de Apple). Vacío = el
  /// proveedor no da timing por sílaba: el barrido es por palabra.
  final List<LyricWord> syllables;
}

/// Una línea de la letra con sus tiempos y palabras (espejo de `LyricLine`).
class LyricLine {
  const LyricLine({
    required this.text,
    required this.startMs,
    this.endMs,
    this.words = const <LyricWord>[],
    // Fase 3.11: cantante por línea (TTML `ttm:agent`, p. ej.
    // "v1"/"v2" — un identificador, NO un nombre: el proveedor no
    // trae el nombre del cantante) y voces traseras (`ttm:role="x-bg"`
    // del TTML o el texto entre paréntesis de la línea). Null en
    // LRC/YTM, que no traen cantante por línea: ahí el lado se
    // decide por el solape (segunda voz simultánea al lado opuesto).
    this.singer,
    this.background,
  });

  factory LyricLine.fromJson(Map<String, dynamic> json) {
    final rawWords = json['words'] as List<dynamic>? ?? <dynamic>[];
    final singer = (json['singer'] as String?)?.trim();
    final background = (json['background'] as String?)?.trim();
    return LyricLine(
      text: json['text'] as String? ?? '',
      startMs: (json['startMs'] as num?)?.toInt() ?? 0,
      endMs: (json['endMs'] as num?)?.toInt(),
      words: rawWords
          .map((e) => LyricWord.fromJson(e as Map<String, dynamic>))
          .toList(),
      singer: singer != null && singer.isEmpty ? null : singer,
      background: background != null && background.isEmpty ? null : background,
    );
  }

  final String text;
  final int startMs;
  final int? endMs;
  final List<LyricWord> words;
  final String? singer;
  final String? background;
}

/// Resultado del fetch de letra (espejo de `LyricsResult`).
class LyricsResult {
  const LyricsResult({required this.lines, required this.source});

  factory LyricsResult.fromJson(Map<String, dynamic> json) {
    final rawLines = json['lines'] as List<dynamic>? ?? <dynamic>[];
    return LyricsResult(
      lines: rawLines
          .map((e) => LyricLine.fromJson(e as Map<String, dynamic>))
          .toList(),
      source: json['source'] as String? ?? '',
    );
  }

  final List<LyricLine> lines;
  final String source;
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
    this.fileUri,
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
        fileUri: json['fileUri'] as String?,
        filePath: json['filePath'] as String?,
        errorMessage: json['errorMessage'] as String?,
      );

  final String id;
  final String title;
  final String channel;
  final String? thumbnailUrl;
  final String status;
  final int progress;

  /// Content URI del archivo (la vía fiable para abrirlo; el
  /// reproductor la prefiere a la ruta).
  final String? fileUri;
  final String? filePath;
  final String? errorMessage;
}

/// Una ruta de salida de audio (MediaRouter real: teléfono,
/// Bluetooth, Cast). El nombre es el del sistema: nunca se inventa.
/// (Espejo de `AudioRoute` de Kotlin.)
class AudioRoute {
  const AudioRoute({
    required this.id,
    required this.name,
    required this.kind,
    this.isSelected = false,
    this.isCast = false,
  });

  factory AudioRoute.fromJson(Map<String, dynamic> json) => AudioRoute(
        id: json['id'] as String? ?? '',
        name: json['name'] as String? ?? '',
        kind: json['kind'] as String? ?? 'PHONE',
        isSelected: json['isSelected'] as bool? ?? false,
        isCast: json['isCast'] as bool? ?? false,
      );

  final String id;
  final String name;
  final String kind;
  final bool isSelected;
  final bool isCast;

  bool get isPhone => kind == 'PHONE';
  bool get isBluetooth => kind == 'BLUETOOTH';
}

/// Rutas de salida + la actual (espejo de `audioRoutesMap` en Kotlin).
class AudioRoutes {
  const AudioRoutes({required this.current, required this.routes});

  factory AudioRoutes.fromJson(Map<String, dynamic> json) {
    final rawRoutes = json['routes'] as List<dynamic>? ?? <dynamic>[];
    return AudioRoutes(
      current: AudioRoute.fromJson(
        (json['current'] as Map<String, dynamic>?) ?? <String, dynamic>{},
      ),
      routes: rawRoutes
          .map((e) => AudioRoute.fromJson(e as Map<String, dynamic>))
          .toList(),
    );
  }

  final AudioRoute current;
  final List<AudioRoute> routes;

  List<AudioRoute> get deviceRoutes =>
      routes.where((r) => !r.isCast).toList();
  List<AudioRoute> get castRoutes => routes.where((r) => r.isCast).toList();
}
