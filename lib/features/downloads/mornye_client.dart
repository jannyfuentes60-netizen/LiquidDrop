import 'dart:convert';
import 'dart:io';
import 'dart:math';

import 'package:crypto/crypto.dart';
import 'package:dio/dio.dart';

import 'mornye_settings.dart';

/// Cliente del servidor Mornye autoalojado (SoundX, HF Spaces).
///
/// Dos credenciales distintas, ninguna hardcodeada (el repo es público):
/// - `MORNYE_WEB_TOKEN` → protege `/api/v1` (se manda como `?token=`).
/// - `MORNYE_SUBSONIC_PASSWORD` (+ usuario, default `mornye`) → protege
///   `/rest` con auth Subsonic (`u`, `t`=md5(contraseña+salt), `s`=salt,
///   `v=1.16.1`, `c=PocoyiTUBE`, `f=json`). Nunca se manda la contraseña
///   en claro (`p=`).
///
/// Flujo (informe `mornye-flac-extensiones-informe.md` §2):
/// Paso 0 salud (`info` + `extensions`), Paso 1 buscar (`search` /
/// `resolve`), Paso 2 pedir el FLAC (`downloads` + `services`),
/// Paso 3 polling del job (sin %), Paso 4 bajar el archivo por
/// Subsonic (`startScan` → `getScanStatus` → `search3` → `download`),
/// Paso 5 registro en Room (lo hace el host, no este cliente).
///
/// Los errores se devuelven como [MornyeException] con el motivo real
/// del servidor, nunca genéricos: si Tidal falla, el usuario ve por
/// qué (y puede reintentar con otra plataforma o con YouTube local).
class MornyeException implements Exception {
  MornyeException(
    this.message, {
    this.isAuth = false,
    this.isUnreachable = false,
  });

  /// Motivo real, en español, listo para mostrar.
  final String message;

  /// true si el servidor respondió 401 (token o contraseña malos).
  final bool isAuth;

  /// true si no hubo respuesta (servidor dormido / sin red).
  final bool isUnreachable;

  @override
  String toString() => message;
}

/// Un track de la búsqueda de Mornye (`TrackOut` de /api/v1).
class MornyeTrack {
  const MornyeTrack({
    required this.id,
    required this.title,
    required this.artists,
    this.album,
    this.albumArtist,
    this.isrc,
    this.durationMs,
    this.coverUrl,
    this.externalUrl,
  });

  factory MornyeTrack.fromJson(Map<String, dynamic> json) {
    final rawArtists = json['artists'];
    final artists = switch (rawArtists) {
      List<dynamic> list => list.map((e) => e.toString()).toList(),
      String single when single.isNotEmpty => <String>[single],
      _ => const <String>[],
    };
    return MornyeTrack(
      id: json['id']?.toString() ?? '',
      title: json['title'] as String? ?? '',
      artists: artists,
      album: json['album'] as String?,
      albumArtist: json['album_artist'] as String?,
      isrc: json['isrc'] as String?,
      durationMs: (json['duration_ms'] as num?)?.toInt(),
      coverUrl: json['cover_url'] as String?,
      externalUrl: json['external_url'] as String?,
    );
  }

  final String id;
  final String title;
  final List<String> artists;
  final String? album;
  final String? albumArtist;
  final String? isrc;
  final int? durationMs;
  final String? coverUrl;
  final String? externalUrl;

  String get artistLabel => artists.join(', ');
}

/// Una plataforma de descarga (extensión) del servidor.
class MornyeProvider {
  const MornyeProvider({
    required this.id,
    required this.displayName,
    required this.qualityLabel,
    required this.installed,
    this.lastError,
    this.version,
  });

  /// Id normalizado (`tidal-web`, sin `ext:`).
  final String id;

  /// Nombre visible (Tidal, Qobuz…).
  final String displayName;

  /// Calidad real que ofrece ("FLAC · Hi-Res 24-bit", "AAC 160 · con
  /// pérdida"…). Nunca se vende FLAC donde no lo hay.
  final String qualityLabel;
  final bool installed;
  final String? lastError;
  final String? version;

  bool get isDown => !installed;
}

/// Catálogo estático de plataformas (informe §3, en orden de utilidad).
///
/// La lista real se construye desde `GET /api/v1/extensions` (solo
/// `installed: true`); este mapa solo pone el nombre visible y la
/// calidad real de cada id, y es el fallback si esa llamada falla.
class MornyeCatalog {
  const MornyeCatalog._();

  static const List<({String id, String name, String quality})> platforms =
      <({String id, String name, String quality})>[
        (id: 'tidal-web', name: 'Tidal', quality: 'FLAC · Hi-Res 24-bit'),
        (id: 'qobuz-web', name: 'Qobuz', quality: 'FLAC · Hi-Res 24-bit'),
        (id: 'deezer', name: 'Deezer', quality: 'FLAC · Hi-Res 24-bit'),
        (id: 'amazon', name: 'Amazon Music', quality: 'FLAC · Hi-Res 24-bit'),
        (id: 'apple-music', name: 'Apple Music', quality: 'ALAC (Beta)'),
        (id: 'beatport', name: 'Beatport', quality: 'FLAC · solo electrónica'),
        (
          id: 'soundcloud',
          name: 'SoundCloud',
          quality: 'AAC 160 · con pérdida',
        ),
        (id: 'jiosaavn', name: 'JioSaavn', quality: 'AAC 320 · con pérdida'),
      ];

  static ({String name, String quality})? lookup(String rawId) {
    final id = normalizeId(rawId);
    for (final entry in platforms) {
      if (entry.id == id) return (name: entry.name, quality: entry.quality);
    }
    return null;
  }

  /// `ext:tidal-web` → `tidal-web`; `Tidal` → `tidal-web` si coincide
  /// el nombre; si no, el id en minúsculas tal cual.
  static String normalizeId(String rawId) {
    final cleaned = rawId.trim().toLowerCase().replaceFirst('ext:', '');
    for (final entry in platforms) {
      if (entry.id == cleaned) return entry.id;
      if (entry.name.toLowerCase() == cleaned) return entry.id;
    }
    return cleaned;
  }
}

/// Un job de descarga del servidor (`JobOut` de /api/v1).
class MornyeJob {
  const MornyeJob({required this.id, required this.status, this.error});

  factory MornyeJob.fromJson(Map<String, dynamic> json) => MornyeJob(
    id: json['id']?.toString() ?? '',
    status: json['status'] as String? ?? '',
    error: json['error'] as String?,
  );

  final String id;

  /// queued | running | paused | retrying | done | failed | cancelled.
  final String status;
  final String? error;

  bool get isDone => status == 'done';
  bool get isFailed => status == 'failed' || status == 'cancelled';
}

/// Una entrada del historial (`GET /api/v1/history`).
class MornyeHistoryItem {
  const MornyeHistoryItem({
    this.title,
    this.artist,
    this.album,
    this.isrc,
    this.provider,
    this.format,
    this.bytes,
  });

  factory MornyeHistoryItem.fromJson(Map<String, dynamic> json) =>
      MornyeHistoryItem(
        title: json['title'] as String?,
        artist: json['artist'] as String?,
        album: json['album'] as String?,
        isrc: json['isrc'] as String?,
        provider: json['provider'] as String?,
        format: json['format'] as String?,
        bytes: (json['bytes'] as num?)?.toInt(),
      );

  final String? title;
  final String? artist;
  final String? album;
  final String? isrc;
  final String? provider;
  final String? format;
  final int? bytes;
}

/// Una canción del Subsonic (`search3.view`).
class SubsonicSong {
  const SubsonicSong({
    required this.id,
    required this.title,
    required this.artist,
    this.album,
    this.isrcs = const <String>[],
    this.size,
    this.suffix,
    this.duration,
    this.path,
  });

  factory SubsonicSong.fromJson(Map<String, dynamic> json) {
    final rawIsrc = json['isrc'];
    final isrcs = switch (rawIsrc) {
      List<dynamic> list => list.map((e) => e.toString()).toList(),
      String single when single.isNotEmpty => <String>[single],
      _ => const <String>[],
    };
    return SubsonicSong(
      id: json['id']?.toString() ?? '',
      title: json['title'] as String? ?? '',
      artist: json['artist'] as String? ?? '',
      album: json['album'] as String?,
      isrcs: isrcs,
      size: (json['size'] as num?)?.toInt(),
      suffix: json['suffix'] as String?,
      duration: (json['duration'] as num?)?.toInt(),
      path: json['path'] as String?,
    );
  }

  final String id;
  final String title;
  final String artist;
  final String? album;
  final List<String> isrcs;
  final int? size;
  final String? suffix;
  final int? duration;
  final String? path;
}

class MornyeClient {
  MornyeClient(this.settings, {Dio? dio})
    : _dio =
          dio ??
          Dio(
            BaseOptions(
              connectTimeout: const Duration(seconds: 15),
              receiveTimeout: const Duration(seconds: 30),
            ),
          );

  final MornyeSettings settings;

  final Dio _dio;

  String get _base => settings.baseUrl.replaceAll(RegExp(r'/+$'), '');

  Map<String, dynamic> get _tokenQuery => <String, dynamic>{
    'token': settings.webToken,
  };

  // ---- Paso 0: salud ----

  /// `GET /api/v1/info`. 200 = servidor vivo. 401 = vivo pero el token
  /// no sirve (se distingue del "dormido": sin respuesta).
  Future<Map<String, dynamic>> info() async {
    try {
      final response = await _dio.get<Map<String, dynamic>>(
        '$_base/api/v1/info',
        queryParameters: _tokenQuery,
      );
      return response.data ?? <String, dynamic>{};
    } on DioException catch (e) {
      throw _wrapApiError(e);
    }
  }

  /// `GET /api/v1/extensions`. La app construye la lista de
  /// plataformas desde aquí (solo `installed: true`).
  Future<List<MornyeProvider>> extensions() async {
    try {
      final response = await _dio.get<Map<String, dynamic>>(
        '$_base/api/v1/extensions',
        queryParameters: _tokenQuery,
      );
      final raw = response.data?['providers'] as List<dynamic>? ?? <dynamic>[];
      final found = <MornyeProvider>[];
      for (final entry in raw) {
        final map = entry as Map<String, dynamic>;
        final rawId = (map['provider'] as String? ?? '').trim();
        if (rawId.isEmpty) continue;
        final id = MornyeCatalog.normalizeId(rawId);
        final known = MornyeCatalog.lookup(id);
        found.add(
          MornyeProvider(
            id: id,
            displayName: known?.name ?? rawId,
            qualityLabel: known?.quality ?? 'Audio',
            installed: map['installed'] as bool? ?? true,
            lastError: (map['last_error'] as String?)?.trim().isEmpty == true
                ? null
                : map['last_error'] as String?,
            version: map['version']?.toString(),
          ),
        );
      }
      // Orden canónico del catálogo; lo que el servidor traiga y no
      // esté en el catálogo va al final (no se pierde nada).
      found.sort((a, b) {
        final ai = MornyeCatalog.platforms.indexWhere((p) => p.id == a.id);
        final bi = MornyeCatalog.platforms.indexWhere((p) => p.id == b.id);
        final aRank = ai < 0 ? 100 : ai;
        final bRank = bi < 0 ? 100 : bi;
        return aRank.compareTo(bRank);
      });
      return found;
    } on DioException catch (e) {
      throw _wrapApiError(e);
    }
  }

  /// Lista estática del catálogo (fallback si `extensions()` falla
  /// pero el servidor sí responde: la hoja sigue usable).
  static List<MornyeProvider> staticProviders() => MornyeCatalog.platforms
      .map(
        (p) => MornyeProvider(
          id: p.id,
          displayName: p.name,
          qualityLabel: p.quality,
          installed: true,
        ),
      )
      .toList();

  // ---- Paso 1: buscar ----

  /// `GET /api/v1/search?q=&limit=20`. Búsqueda de metadata (Spotify):
  /// no busca directo en Tidal, pero el `external_url` del track es
  /// lo que se manda a descargar en el Paso 2.
  Future<List<MornyeTrack>> search(String query, {int limit = 20}) async {
    final trimmed = query.trim();
    if (trimmed.isEmpty) return <MornyeTrack>[];
    try {
      final response = await _dio.get<Map<String, dynamic>>(
        '$_base/api/v1/search',
        queryParameters: <String, dynamic>{
          'q': trimmed,
          'limit': limit,
          ..._tokenQuery,
        },
      );
      final raw = response.data?['tracks'] as List<dynamic>? ?? <dynamic>[];
      return raw
          .map((e) => MornyeTrack.fromJson(e as Map<String, dynamic>))
          .toList();
    } on DioException catch (e) {
      throw _wrapApiError(e);
    }
  }

  /// `POST /api/v1/resolve` para un link pegado (Spotify, Tidal,
  /// Apple, SoundCloud, YouTube, Deezer…). No descarga nada.
  Future<List<MornyeTrack>> resolve(String url) async {
    try {
      final response = await _dio.post<Map<String, dynamic>>(
        '$_base/api/v1/resolve',
        queryParameters: _tokenQuery,
        data: <String, dynamic>{'url': url, 'include_featuring': true},
      );
      final raw = response.data?['tracks'] as List<dynamic>? ?? <dynamic>[];
      return raw
          .map((e) => MornyeTrack.fromJson(e as Map<String, dynamic>))
          .toList();
    } on DioException catch (e) {
      throw _wrapApiError(e);
    }
  }

  // ---- Paso 2: pedir el FLAC ----

  /// `POST /api/v1/downloads` → 202 con el job. `services` es la
  /// lista `ext:<id>` en orden de intento: así se elige la plataforma.
  Future<MornyeJob> createDownload({
    required String url,
    required List<String> services,
    String quality = 'HI_RES_LOSSLESS',
  }) async {
    try {
      final response = await _dio.post<Map<String, dynamic>>(
        '$_base/api/v1/downloads',
        queryParameters: _tokenQuery,
        data: <String, dynamic>{
          'url': url,
          'quality': quality,
          'services': services,
        },
      );
      return MornyeJob.fromJson(response.data ?? <String, dynamic>{});
    } on DioException catch (e) {
      throw _wrapApiError(e);
    }
  }

  // ---- Paso 3: polling del job ----

  /// `GET /api/v1/downloads/{id}`. Sin %: solo estado + error.
  Future<MornyeJob> getJob(String jobId) async {
    try {
      final response = await _dio.get<Map<String, dynamic>>(
        '$_base/api/v1/downloads/$jobId',
        queryParameters: _tokenQuery,
      );
      return MornyeJob.fromJson(response.data ?? <String, dynamic>{});
    } on DioException catch (e) {
      throw _wrapApiError(e);
    }
  }

  /// `GET /api/v1/history`. Confirma proveedor, formato y tamaño
  /// (`bytes`) del archivo ya bajado en el servidor.
  Future<List<MornyeHistoryItem>> history() async {
    try {
      final response = await _dio.get<Map<String, dynamic>>(
        '$_base/api/v1/history',
        queryParameters: _tokenQuery,
      );
      final raw = response.data?['downloads'] as List<dynamic>? ?? <dynamic>[];
      return raw
          .map((e) => MornyeHistoryItem.fromJson(e as Map<String, dynamic>))
          .toList();
    } on DioException catch (e) {
      throw _wrapApiError(e);
    }
  }

  // ---- Paso 4: Subsonic /rest ----

  Map<String, dynamic> _subsonicAuth() {
    final salt = _randomSalt();
    final token = md5
        .convert(utf8.encode(settings.subsonicPassword + salt))
        .toString();
    return <String, dynamic>{
      'u': settings.subsonicUser,
      't': token,
      's': salt,
      'v': '1.16.1',
      'c': 'PocoyiTUBE',
      'f': 'json',
    };
  }

  static String _randomSalt() {
    const chars = 'abcdefghijklmnopqrstuvwxyz0123456789';
    final random = Random.secure();
    return List<String>.generate(
      8,
      (_) => chars[random.nextInt(chars.length)],
    ).join();
  }

  /// Lee el cuerpo Subsonic (`{"subsonic-response": {...}}`).
  /// HTTP 200 con `status: "failed"` es un error real (ej. code 70 =
  /// "Song not found", 40 = auth): se lee el cuerpo, no solo el HTTP.
  Map<String, dynamic> _subsonicBody(Response<Map<String, dynamic>> response) {
    final body =
        response.data?['subsonic-response'] as Map<String, dynamic>? ??
        <String, dynamic>{};
    if (body['status'] == 'failed') {
      final error = body['error'] as Map<String, dynamic>?;
      final code = error?['code'];
      final message = (error?['message'] as String?)?.trim();
      throw MornyeException(
        message != null && message.isNotEmpty
            ? 'Subsonic: $message'
            : 'El servidor Mornye rechazó la petición (código $code).',
        isAuth: code == 40,
      );
    }
    return body;
  }

  Future<void> startScan() async {
    try {
      final response = await _dio.get<Map<String, dynamic>>(
        '$_base/rest/startScan.view',
        queryParameters: _subsonicAuth(),
      );
      _subsonicBody(response);
    } on DioException catch (e) {
      throw _wrapSubsonicError(e);
    }
  }

  /// `getScanStatus.view` → true mientras escanea.
  Future<bool> isScanning() async {
    try {
      final response = await _dio.get<Map<String, dynamic>>(
        '$_base/rest/getScanStatus.view',
        queryParameters: _subsonicAuth(),
      );
      final body = _subsonicBody(response);
      final scan = body['scanStatus'] as Map<String, dynamic>?;
      return scan?['scanning'] as bool? ?? false;
    } on DioException catch (e) {
      throw _wrapSubsonicError(e);
    }
  }

  /// `search3.view?query=&songCount=20`. Emparejar por ISRC cuando
  /// exista; si no, por título+artista+duración.
  Future<List<SubsonicSong>> search3(String query, {int songCount = 20}) async {
    try {
      final response = await _dio.get<Map<String, dynamic>>(
        '$_base/rest/search3.view',
        queryParameters: <String, dynamic>{
          'query': query,
          'songCount': songCount,
          ..._subsonicAuth(),
        },
      );
      final body = _subsonicBody(response);
      final result = body['searchResult3'] as Map<String, dynamic>?;
      final raw = result?['song'] as List<dynamic>? ?? <dynamic>[];
      return raw
          .map((e) => SubsonicSong.fromJson(e as Map<String, dynamic>))
          .toList();
    } on DioException catch (e) {
      throw _wrapSubsonicError(e);
    }
  }

  /// `download.view?id=` → archivo real por streaming al [savePath].
  /// `onProgress(received, total)`: total -1 si el servidor no lo da.
  /// Si el servidor devuelve un error JSON (auth, no encontrado) en
  /// vez del archivo, se detecta por el Content-Type y se lanza el
  /// motivo real en vez de guardar un JSON como si fuera FLAC.
  Future<void> downloadFile({
    required String songId,
    required String savePath,
    required void Function(int received, int total) onProgress,
  }) async {
    try {
      final response = await _dio.download(
        '$_base/rest/download.view',
        savePath,
        queryParameters: <String, dynamic>{'id': songId, ..._subsonicAuth()},
        options: Options(
          receiveTimeout: const Duration(minutes: 10),
          // El archivo puede ser grande (FLAC Hi-Res): no hay límite
          // de receiveTimeout corto aquí; el progreso lo ve el usuario.
        ),
        onReceiveProgress: onProgress,
      );
      final contentType =
          response.headers.value('content-type')?.toLowerCase() ?? '';
      if (contentType.contains('json')) {
        final text = await File(savePath).readAsString().catchError((_) => '');
        String message = 'El servidor no devolvió el archivo.';
        try {
          final parsed = jsonDecode(text) as Map<String, dynamic>;
          final body = parsed['subsonic-response'] as Map<String, dynamic>?;
          final error = body?['error'] as Map<String, dynamic>?;
          final detail = (error?['message'] as String?)?.trim();
          if (detail != null && detail.isNotEmpty) {
            message = 'Subsonic: $detail';
          }
        } catch (_) {
          // No era JSON parseable: se deja el mensaje genérico.
        }
        await File(savePath).delete().catchError((_) => File(savePath));
        throw MornyeException(message);
      }
    } on DioException catch (e) {
      throw _wrapSubsonicError(e);
    }
  }

  // ---- Errores ----

  MornyeException _wrapApiError(DioException e) {
    final status = e.response?.statusCode;
    if (status == 401 || status == 403) {
      return MornyeException(
        'El token del servidor Mornye no sirve. Revísalo en Ajustes → Servidor Mornye.',
        isAuth: true,
      );
    }
    if (status != null) {
      final detail = _bodyMessage(e.response?.data);
      return MornyeException(
        detail != null
            ? 'Mornye respondió con error (HTTP $status): $detail'
            : 'Mornye respondió con error (HTTP $status).',
      );
    }
    return switch (e.type) {
      DioExceptionType.connectionTimeout ||
      DioExceptionType.sendTimeout ||
      DioExceptionType.receiveTimeout => MornyeException(
        'El servidor Mornye tardó demasiado en responder (puede estar despertando). Inténtalo de nuevo.',
        isUnreachable: true,
      ),
      DioExceptionType.connectionError => MornyeException(
        'No se pudo conectar con el servidor Mornye. Revisa tu conexión.',
        isUnreachable: true,
      ),
      _ => MornyeException(
        'No se pudo hablar con el servidor Mornye.',
        isUnreachable: true,
      ),
    };
  }

  MornyeException _wrapSubsonicError(DioException e) {
    final status = e.response?.statusCode;
    if (status == 401 || status == 403) {
      return MornyeException(
        'La contraseña Subsonic no sirve. Revísala en Ajustes → Servidor Mornye.',
        isAuth: true,
      );
    }
    if (status != null) {
      return MornyeException('Subsonic respondió con error (HTTP $status).');
    }
    return switch (e.type) {
      DioExceptionType.connectionTimeout ||
      DioExceptionType.sendTimeout ||
      DioExceptionType.receiveTimeout => MornyeException(
        'El servidor Mornye tardó demasiado en responder.',
        isUnreachable: true,
      ),
      DioExceptionType.connectionError => MornyeException(
        'No se pudo conectar con el servidor Mornye. Revisa tu conexión.',
        isUnreachable: true,
      ),
      _ => MornyeException(
        'No se pudo hablar con el servidor Mornye.',
        isUnreachable: true,
      ),
    };
  }

  static String? _bodyMessage(dynamic data) {
    if (data is Map<String, dynamic>) {
      for (final key in const ['detail', 'message', 'error']) {
        final value = data[key];
        if (value is String && value.trim().isNotEmpty) return value.trim();
        if (value is Map<String, dynamic>) {
          final nested = value['message'];
          if (nested is String && nested.trim().isNotEmpty) {
            return nested.trim();
          }
        }
      }
    }
    if (data is String && data.trim().isNotEmpty && data.length < 300) {
      return data.trim();
    }
    return null;
  }
}
