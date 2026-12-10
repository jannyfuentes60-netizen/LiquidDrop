import 'package:dio/dio.dart';

import '../../core/models/media.dart';

/// Cliente de la API pública de Deezer (api.deezer.com), SIN cuenta.
///
/// Búsqueda y metadata NO ocupan cuenta (ni ARL ni token): el endpoint
/// `GET /search` es público y devuelve id/título/artista/álbum/duración
/// + el preview de 30 s. La API pública NO trae las URLs del audio
/// COMPLETO: esas salen de `POST media.deezer.com/v1/get_url`, que exige
/// sesión de usuario (ARL) y el audio viene cifrado (Blowfish-CBC por
/// trozos). Así que Deezer aquí es SOLO fuente de búsqueda: el audio se
/// baja de YouTube vía yt-dlp (match título+artista), y la hoja de
/// descarga lo etiqueta claro ("Deezer (búsqueda) → YouTube (audio)").
/// Sin pedir cuenta ni ARL al usuario.
///
/// Límite de la API pública: 50 peticiones / 5 s por IP.
class DeezerClient {
  DeezerClient({Dio? dio})
      : _dio = dio ??
            Dio(BaseOptions(
              baseUrl: 'https://api.deezer.com',
              connectTimeout: const Duration(seconds: 10),
              receiveTimeout: const Duration(seconds: 15),
            ));

  final Dio _dio;

  /// Busca rolas por texto. Devuelve [MediaItem] con id `deezer:<id>`
  /// (NO descargable directo), título, artista, portada del álbum,
  /// duración y el enlace a Deezer.
  Future<List<MediaItem>> search(String query, {int limit = 25}) async {
    final trimmed = query.trim();
    if (trimmed.isEmpty) return <MediaItem>[];
    try {
      final response = await _dio.get<Map<String, dynamic>>(
        '/search',
        queryParameters: <String, dynamic>{'q': trimmed, 'limit': limit},
      );
      final data = response.data?['data'] as List<dynamic>? ?? <dynamic>[];
      return data.map((e) {
        final track = e as Map<String, dynamic>;
        final artist = track['artist'] as Map<String, dynamic>?;
        final album = track['album'] as Map<String, dynamic>?;
        final duration = (track['duration'] as num?)?.toInt() ?? 0;
        return MediaItem(
          id: 'deezer:${track['id']}',
          title: track['title'] as String? ?? '',
          channel: artist?['name'] as String? ?? '',
          thumbnailUrl: album?['cover_medium'] as String?,
          webpageUrl: track['link'] as String?,
          durationMs: duration * 1000,
        );
      }).toList();
    } on DioException catch (e) {
      throw Exception(_friendlyError(e));
    }
  }

  static String _friendlyError(DioException e) {
    return switch (e.type) {
      DioExceptionType.connectionTimeout ||
      DioExceptionType.sendTimeout ||
      DioExceptionType.receiveTimeout =>
        'Deezer tardó demasiado en responder. Revisa tu conexión e inténtalo de nuevo.',
      DioExceptionType.connectionError =>
        'No se pudo conectar con Deezer. Revisa tu conexión.',
      DioExceptionType.badResponse =>
        'Deezer respondió con un error (HTTP ${e.response?.statusCode ?? '?'}).',
      _ => 'No se pudo buscar en Deezer.',
    };
  }
}
