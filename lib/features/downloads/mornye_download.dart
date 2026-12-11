import 'dart:async';
import 'dart:io';

import 'package:dio/dio.dart';

import '../../core/channels/host_channel.dart';
import '../../core/models/media.dart';
import 'mornye_client.dart';
import 'mornye_settings.dart';

/// Orquesta una descarga Mornye completa (informe §2, Pasos 1–5):
///
/// 1. Resolver el track (link con `resolve`, o búsqueda por
///    título+artista con match real, no el primer resultado a ciegas).
/// 2. Crear la fila en Room (host `startMornyeDownload`, QUEUED).
/// 3. Pedir el FLAC al servidor (`POST /api/v1/downloads`).
/// 4. Polling del job cada 4 s (sin %: estado + tiempo transcurrido).
/// 5. Confirmar en el historial (proveedor, formato, bytes).
/// 6. Subsonic: `startScan` → esperar escaneo → `search3` por ISRC.
/// 7. Bajar el archivo por streaming al caché y publicarlo en
///    MediaStore + Room COMPLETED (host `finishMornyeDownload`).
///
/// El audio/playback NO se toca: esto solo agrega la fuente Mornye.
///
/// Si algo falla, la fila queda FAILED con el motivo REAL y se lanza
/// [MornyeException] con ese motivo: la hoja lo muestra y ofrece
/// reintentar con otra plataforma o bajar por YouTube local.
/// Cancelar marca la fila CANCELLED (no FAILED).
class MornyeDownloadRunner {
  MornyeDownloadRunner({
    required this.client,
    required this.settings,
    required this.host,
  });

  final MornyeClient client;
  final MornyeSettings settings;
  final HostChannel host;

  CancelToken? _cancelToken;
  bool _cancelled = false;

  void cancel() {
    _cancelled = true;
    _cancelToken?.cancel('Cancelado por el usuario');
  }

  bool get isCancelled => _cancelled;

  /// Corre la descarga de [track] con la plataforma [provider].
  /// [onServerPhase] se llama con el texto de la fase del servidor
  /// (indeterminada); [onFileProgress] con bytes recibidos/totales de
  /// la bajada al teléfono. Devuelve el id de la fila en Room.
  Future<String> run({
    required MediaItem track,
    required MornyeProvider provider,
    required void Function(String line) onServerPhase,
    required void Function(int received, int total) onFileProgress,
  }) async {
    _cancelled = false;
    _cancelToken = CancelToken();
    String? downloadId;
    try {
      // Paso 1: resolver el track en Mornye.
      onServerPhase('Buscando la rola en Mornye…');
      final mornyeTrack = await _resolveTrack(track);
      if (mornyeTrack.externalUrl == null || mornyeTrack.externalUrl!.isEmpty) {
        throw MornyeException(
          'Mornye encontró la rola pero sin enlace para descargarla.',
        );
      }

      // Fila en Room desde ya: aparece en Biblioteca/Descargas
      // ("Descargando…") en vivo, igual que las de yt-dlp (4.4).
      downloadId = await host.startMornyeDownload(
        title: mornyeTrack.title,
        channel: mornyeTrack.artistLabel.isEmpty
            ? track.channel
            : mornyeTrack.artistLabel,
        thumbnailUrl: mornyeTrack.coverUrl ?? track.thumbnailUrl,
        formatExt: _formatExtFor(provider),
        qualityLabel: provider.qualityLabel,
        providerName: provider.displayName,
      );
      if (downloadId == null) {
        throw MornyeException('El host no pudo crear la descarga.');
      }
      unawaited(
        host.logLine(
          'mornye: descarga $downloadId (${mornyeTrack.title}) por ${provider.displayName}',
        ),
      );

      // Paso 2: pedir el FLAC.
      onServerPhase('Pidiendo el FLAC a ${provider.displayName}…');
      final job = await client.createDownload(
        url: mornyeTrack.externalUrl!,
        services: <String>['ext:${provider.id}'],
      );
      if (job.id.isEmpty) {
        throw MornyeException('El servidor no devolvió el trabajo.');
      }

      // Paso 3: polling del job (sin % en el schema).
      final started = DateTime.now();
      MornyeJob current = job;
      while (!current.isDone) {
        _throwIfCancelled();
        await Future<void>.delayed(const Duration(seconds: 4));
        _throwIfCancelled();
        current = await client.getJob(job.id);
        if (current.isFailed) {
          throw MornyeException(
            current.error != null && current.error!.trim().isNotEmpty
                ? '${provider.displayName}: ${current.error!.trim()}'
                : '${provider.displayName} no pudo descargar la rola.',
          );
        }
        final elapsed = DateTime.now().difference(started).inSeconds;
        onServerPhase(
          'Descargando en el servidor… (${provider.displayName}) · ${elapsed}s',
        );
        if (elapsed > 15 * 60) {
          throw MornyeException(
            'El servidor tardó más de 15 minutos en ${provider.displayName}.',
          );
        }
      }

      // Paso 3b: confirmación en el historial (proveedor, formato,
      // bytes). Best-effort: si falla, se sigue con la búsqueda
      // Subsonic (el job ya dijo done).
      int? expectedBytes;
      try {
        final items = await client.history();
        final match = _matchHistory(items, mornyeTrack);
        expectedBytes = match?.bytes;
      } catch (_) {
        // Se sigue: el historial es confirmación, no requisito.
      }

      // Paso 4: Subsonic — escanear, buscar por ISRC, bajar.
      onServerPhase('Buscando el archivo en el servidor…');
      await client.startScan();
      await _waitForScan();
      final songs = await client.search3(
        '${mornyeTrack.title} ${mornyeTrack.artistLabel}'.trim(),
      );
      final song = _matchSong(songs, mornyeTrack);
      if (song == null) {
        throw MornyeException(
          'El servidor terminó la descarga pero el archivo no apareció '
          'en su biblioteca. Inténtalo de nuevo en un momento.',
        );
      }
      final suffix = (song.suffix ?? _formatExtFor(provider))
          .toLowerCase()
          .replaceAll(RegExp(r'[^a-z0-9]'), '');
      final ext = suffix.isEmpty ? 'flac' : suffix;
      final fileName = _fileNameFor(song, mornyeTrack, ext);
      final relativePath = _relativePathFor(song, mornyeTrack);
      final tempPath = '${Directory.systemTemp.path}/mornye_${job.id}.$ext';
      final tempFile = File(tempPath);
      if (await tempFile.exists()) await tempFile.delete();
      await host.updateMornyeDownloadProgress(
        downloadId,
        progress: 0,
        line: 'Bajando el archivo al teléfono…',
      );
      var lastProgressSent = 0;
      await client.downloadFile(
        songId: song.id,
        savePath: tempPath,
        onProgress: (received, total) {
          final pct = total > 0 ? (received * 100 ~/ total) : 0;
          onFileProgress(received, total);
          // No saturar Room: avisar cada 2% o al terminar.
          if (pct - lastProgressSent >= 2 || pct >= 100) {
            lastProgressSent = pct;
            unawaited(
              host.updateMornyeDownloadProgress(
                downloadId!,
                progress: pct,
                line: 'Bajando el archivo al teléfono…',
              ),
            );
          }
        },
      );
      final size = await tempFile.length();
      if (expectedBytes != null && expectedBytes > 0 && size > 0) {
        // El tamaño debe parecerse al del historial (±20%): si el
        // archivo es mucho más chico, algo se cortó.
        final ratio = size / expectedBytes;
        if (ratio < 0.8) {
          await tempFile.delete().catchError((_) => tempFile);
          throw MornyeException(
            'El archivo llegó incompleto (${_formatBytes(size)} de '
            '${_formatBytes(expectedBytes)}). Inténtalo de nuevo.',
          );
        }
      }

      // Paso 5: publicar en MediaStore + Room COMPLETED.
      onServerPhase('Guardando en Music/PocoyiTUBE Music…');
      final published = await host.finishMornyeDownload(
        downloadId,
        cachePath: tempPath,
        fileName: fileName,
        relativePath: relativePath,
        sizeBytes: size,
      );
      if (published == null) {
        throw MornyeException(
          host.lastMornyeError ?? 'No se pudo guardar el archivo.',
        );
      }
      await tempFile.delete().catchError((_) => tempFile);
      unawaited(
        host.logLine(
          'mornye: descarga completada $downloadId (${mornyeTrack.title}) -> $fileName',
        ),
      );
      return downloadId;
    } on MornyeException catch (e) {
      await _fail(downloadId, e.message);
      rethrow;
    } on DioException catch (e) {
      if (e.type == DioExceptionType.cancel) {
        await _fail(downloadId, 'Cancelado por el usuario', cancelled: true);
        throw MornyeException('Descarga cancelada.');
      }
      await _fail(downloadId, 'Se cortó la conexión con el servidor.');
      throw MornyeException('Se cortó la conexión con el servidor.');
    } catch (e) {
      await _fail(downloadId, e.toString());
      if (e is MornyeException) rethrow;
      throw MornyeException('No se pudo descargar: $e');
    }
  }

  Future<void> _fail(
    String? downloadId,
    String reason, {
    bool cancelled = false,
  }) async {
    if (downloadId == null) return;
    unawaited(host.logLine('mornye: descarga FALLO $downloadId: $reason'));
    await host.failMornyeDownload(
      downloadId,
      error: reason,
      cancelled: cancelled,
    );
  }

  void _throwIfCancelled() {
    if (_cancelled) throw MornyeException('Descarga cancelada.');
  }

  Future<void> _waitForScan() async {
    // El escaneo es rápido si la biblioteca ya existe; si es la
    // primera vez puede tardar. Máx. 60 s.
    for (var i = 0; i < 30; i++) {
      _throwIfCancelled();
      final scanning = await client.isScanning();
      if (!scanning) return;
      await Future<void>.delayed(const Duration(seconds: 2));
    }
  }

  /// Resuelve el track de la hoja en un [MornyeTrack] con
  /// `external_url`. Si el track trae un link de Spotify/Tidal/
  /// Deezer/Apple/SoundCloud, se usa `resolve`; si no, búsqueda por
  /// título+artista con match real.
  Future<MornyeTrack> _resolveTrack(MediaItem track) async {
    final link = track.webpageUrl ?? '';
    if (_isSupportedLink(link)) {
      final resolved = await client.resolve(link);
      if (resolved.isNotEmpty) {
        return _bestMatch(resolved, track) ?? resolved.first;
      }
      throw MornyeException('Ese enlace no se pudo resolver en Mornye.');
    }
    final query = '${track.title} ${track.channel}'.trim();
    final results = await client.search(query);
    final best = _bestMatch(results, track);
    if (best == null) {
      throw MornyeException(
        'No se encontró "${track.title}" en Mornye. Prueba con otra '
        'plataforma o bájala por YouTube.',
      );
    }
    return best;
  }

  static bool _isSupportedLink(String url) {
    final lower = url.toLowerCase();
    return lower.contains('open.spotify.com') ||
        lower.contains('tidal.com') ||
        lower.contains('music.apple.com') ||
        lower.contains('deezer.com') ||
        lower.contains('soundcloud.com');
  }

  /// Mejor candidato por título+artista+duración. Puntaje mínimo 50:
  /// si nada se parece lo suficiente, es mejor decir que no se
  /// encontró que bajar la rola equivocada.
  MornyeTrack? _bestMatch(List<MornyeTrack> results, MediaItem track) {
    MornyeTrack? best;
    var bestScore = 0;
    for (final candidate in results) {
      final score = _matchScore(candidate, track);
      if (score > bestScore) {
        bestScore = score;
        best = candidate;
      }
    }
    return bestScore >= 50 ? best : null;
  }

  int _matchScore(MornyeTrack candidate, MediaItem track) {
    var score = 0;
    final wantedTitle = _normalize(track.title);
    final gotTitle = _normalize(candidate.title);
    if (wantedTitle.isNotEmpty && gotTitle.isNotEmpty) {
      if (gotTitle == wantedTitle) {
        score += 100;
      } else if (gotTitle.contains(wantedTitle) ||
          wantedTitle.contains(gotTitle)) {
        score += 60;
      } else {
        final wantedWords = wantedTitle
            .split(' ')
            .where((w) => w.length > 2)
            .toSet();
        final gotWords = gotTitle.split(' ').where((w) => w.length > 2).toSet();
        if (wantedWords.isNotEmpty) {
          final overlap = wantedWords.intersection(gotWords).length;
          score += (overlap * 60 ~/ wantedWords.length);
        }
      }
    }
    final wantedArtist = _normalize(track.channel);
    final gotArtist = _normalize(candidate.artistLabel);
    if (wantedArtist.isNotEmpty && gotArtist.isNotEmpty) {
      if (gotArtist.contains(wantedArtist) ||
          wantedArtist.contains(gotArtist)) {
        score += 40;
      }
    }
    final wantedMs = track.durationMs;
    final gotMs = candidate.durationMs;
    if (wantedMs != null && gotMs != null && wantedMs > 0 && gotMs > 0) {
      final diff = (wantedMs - gotMs).abs();
      if (diff <= 3000) {
        score += 20;
      } else if (diff <= 10000) {
        score += 10;
      }
    }
    return score;
  }

  MornyeHistoryItem? _matchHistory(
    List<MornyeHistoryItem> items,
    MornyeTrack track,
  ) {
    for (final item in items) {
      if (track.isrc != null &&
          track.isrc!.isNotEmpty &&
          item.isrc == track.isrc) {
        return item;
      }
    }
    for (final item in items) {
      if (_normalize(item.title ?? '') == _normalize(track.title) &&
          _normalize(item.artist ?? '')
              .contains(_normalize(track.artistLabel))) {
        return item;
      }
    }
    return null;
  }

  /// Empareja la canción Subsonic: primero por ISRC, luego por
  /// título+artista+duración.
  SubsonicSong? _matchSong(List<SubsonicSong> songs, MornyeTrack track) {
    if (track.isrc != null && track.isrc!.isNotEmpty) {
      for (final song in songs) {
        if (song.isrcs.contains(track.isrc)) return song;
      }
    }
    SubsonicSong? best;
    var bestScore = 0;
    for (final song in songs) {
      var score = 0;
      if (_normalize(song.title) == _normalize(track.title)) score += 100;
      if (_normalize(song.artist).contains(_normalize(track.artistLabel)) ||
          _normalize(track.artistLabel).contains(_normalize(song.artist))) {
        score += 40;
      }
      final gotSeconds = song.duration;
      final wantedMs = track.durationMs;
      if (gotSeconds != null && wantedMs != null && wantedMs > 0) {
        if ((gotSeconds * 1000 - wantedMs).abs() <= 10000) score += 20;
      }
      if (score > bestScore) {
        bestScore = score;
        best = song;
      }
    }
    return bestScore >= 60 ? best : null;
  }

  static String _formatExtFor(MornyeProvider provider) {
    switch (provider.id) {
      case 'apple-music':
        return 'M4A';
      case 'soundcloud':
      case 'jiosaavn':
        return 'AAC';
      default:
        return 'FLAC';
    }
  }

  static String _sanitizeSegment(String value) {
    final cleaned = value
        .replaceAll(RegExp(r'[\/\\:*?"<>|]'), ' ')
        .replaceAll(RegExp(r'\s+'), ' ')
        .trim();
    return cleaned.isEmpty ? 'Sin nombre' : cleaned;
  }

  String _fileNameFor(SubsonicSong song, MornyeTrack track, String ext) {
    final fromPath = song.path?.split('/').lastOrNull;
    if (fromPath != null && fromPath.trim().isNotEmpty) {
      return _sanitizeSegment(fromPath);
    }
    final title = _sanitizeSegment(track.title);
    final artist = _sanitizeSegment(track.artistLabel);
    return artist.isEmpty ? '$title.$ext' : '$artist - $title.$ext';
  }

  String _relativePathFor(SubsonicSong song, MornyeTrack track) {
    // El `path` del servidor ya es "Artista/Álbum/archivo.flac":
    // se respeta su carpeta dentro de Music/PocoyiTUBE Music.
    final parts = (song.path ?? '').split('/');
    if (parts.length >= 3) {
      final artist = _sanitizeSegment(parts[0]);
      final album = _sanitizeSegment(parts[1]);
      return 'Music/PocoyiTUBE Music/$artist/$album';
    }
    final artist = _sanitizeSegment(
      track.artistLabel.isEmpty ? 'Sin nombre' : track.artistLabel,
    );
    return 'Music/PocoyiTUBE Music/$artist';
  }

  static String _normalize(String value) {
    return value
        .toLowerCase()
        .replaceAll(RegExp(r'[^a-z0-9áéíóúñü ]'), ' ')
        .replaceAll(RegExp(r'\s+'), ' ')
        .trim();
  }

  static String _formatBytes(int bytes) {
    final mb = bytes / 1024 / 1024;
    if (mb >= 1) return '${mb.toStringAsFixed(1)} MB';
    return '${(bytes / 1024).toStringAsFixed(0)} KB';
  }
}
