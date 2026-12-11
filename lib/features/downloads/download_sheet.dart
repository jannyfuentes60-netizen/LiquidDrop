import 'dart:async';

import 'package:flutter/cupertino.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/models/media.dart';
import '../../core/providers/providers.dart';
import '../../widgets/cover_image.dart';
import '../../widgets/mornye_sheet.dart';
import 'mornye_client.dart';
import 'mornye_download.dart';
import 'mornye_settings.dart';

/// Hoja de descarga estilo Mornye (`DownloadServicePicker`,
/// `download_service_picker.dart` en el clon de Mornye).
///
/// Diseño copiado del video de Mornye original (fotograma de
/// "Descargar Desde"):
/// - Cabecera con portada 56 radio 8, "N pista(s)" en negrita y el
///   título debajo.
/// - Secciones con filas (icono 22, título w600, subtítulo tenue,
///   chevron) separadas por divisores con indent 52.
/// - Entra con el spring de hoja de Mornye (slow 500 ms, sale en
///   250 ms) vía [showMornyeSheet].
///
/// Secciones (fase 4.0):
/// - **Plataforma**: YouTube Music o Deezer. Deezer es SOLO fuente
///   de búsqueda sin cuenta: la API pública no trae el audio completo
///   (eso ocupa cuenta/ARL y el audio viene cifrado), así que el audio
///   se baja de YouTube vía yt-dlp (match título+artista). La hoja lo
///   etiqueta claro: "Deezer (búsqueda) → YouTube (audio)".
/// - **Formato**: audio MP3 / M4A-AAC / Opus / FLAC; video MP4.
/// - **Calidad**: kbps para lossy (320/256/192/128); FLAC con tamaño
///   en MB + 16/24/32-bit; video con altura (mejor/1080/720/480/360).
///
/// Al picar una fila de calidad empieza la descarga: audio a
/// `Music/PocoyiTUBE Music`, video a `Movies/PocoyiTUBE Music`
/// (mismo que la versión Kotlin). Los tamaños con "~" son estimados
/// a partir de la duración: lossy = duración × bitrate; FLAC con la
/// fórmula real de Kotlin (`estimateFlacSizeBytes`: 44.1 kHz, ~60% de
/// compresión) parametrizada por la profundidad de bits.
Future<void> showDownloadSheet(
  BuildContext context,
  WidgetRef ref, {
  required MediaItem track,
  List<MediaItem>? albumTracks,
  String? albumTitle,
  String initialPlatform = 'YouTube',
}) {
  final tracks = albumTracks != null && albumTracks.isNotEmpty
      ? albumTracks
      : <MediaItem>[track];
  return showMornyeSheet<void>(
    context,
    glassEnabled: ref.read(glassActuallyEnabledProvider),
    child: _DownloadSheet(
      tracks: tracks,
      title: albumTitle ?? track.title,
      initialPlatform: initialPlatform,
    ),
  );
}

enum _Platform { youtube, deezer, mornye }

/// Estado del servidor Mornye en la hoja.
enum _MornyeStatus { idle, waking, ready, error, notConfigured }

enum _Mode { audio, video }

class _DownloadSheet extends ConsumerStatefulWidget {
  const _DownloadSheet({
    required this.tracks,
    required this.title,
    required this.initialPlatform,
  });

  final List<MediaItem> tracks;
  final String title;
  final String initialPlatform;

  @override
  ConsumerState<_DownloadSheet> createState() => _DownloadSheetState();
}

class _DownloadSheetState extends ConsumerState<_DownloadSheet> {
  late _Platform _platform = widget.initialPlatform == 'Deezer'
      ? _Platform.deezer
      : _Platform.youtube;
  _Mode _mode = _Mode.audio;
  String _audioFormat = 'MP3';
  String _audioBitrate = '320';
  int _flacBitDepth = 16;
  int? _videoHeight;
  bool _starting = false;
  bool _resolving = false;
  String? _error;

  // ---- Mornye (4.5): FLAC real desde el servidor propio ----
  // La lista de plataformas se construye desde `GET /api/v1/extensions`
  // (solo installed:true); si esa llamada falla pero el servidor sí
  // responde, se usa la lista estática del catálogo.
  _MornyeStatus _mornyeStatus = _MornyeStatus.idle;
  String _mornyeStatusLine = '';
  List<MornyeProvider> _mornyeProviders = const <MornyeProvider>[];
  bool _mornyeRunning = false;
  String _mornyePhase = '';
  int _mornyeReceived = 0;
  int _mornyeTotal = -1;
  int _mornyeTrackIndex = 0;
  MornyeDownloadRunner? _mornyeRunner;

  bool get _isDeezerTrack =>
      widget.tracks.isNotEmpty && widget.tracks.first.id.startsWith('deezer:');

  int get _totalDurationMs =>
      widget.tracks.fold<int>(0, (sum, t) => sum + (t.durationMs ?? 0));

  String get _countLabel =>
      widget.tracks.length == 1 ? '1 pista' : '${widget.tracks.length} pistas';

  /// Tamaño estimado de un FLAC (fórmula real de Kotlin,
  /// `estimateFlacSizeBytes(durationSeconds, bitDepth)` en
  /// MediaModels.kt: PCM 44.1 kHz estéreo comprimido a ~60%).
  String _flacSizeLabel(int bitDepth) {
    if (_totalDurationMs <= 0) return '';
    final bytes = (_totalDurationMs / 1000) * 44100 * 2 * (bitDepth / 8) * 0.6;
    return '~${_formatBytes(bytes)}';
  }

  /// Tamaño estimado de un audio con pérdida: duración × bitrate.
  String _lossySizeLabel(int kbps) {
    if (_totalDurationMs <= 0) return '';
    final bytes = (_totalDurationMs / 1000) * kbps * 1000 / 8;
    return '~${_formatBytes(bytes)}';
  }

  static String _formatBytes(double bytes) {
    if (bytes <= 0) return '';
    final mb = bytes / 1024 / 1024;
    if (mb >= 1) return '${mb.toStringAsFixed(1)} MB';
    final kb = bytes / 1024;
    return '${kb.toStringAsFixed(0)} KB';
  }

  /// Resuelve el objetivo real de la descarga. Con Deezer, el audio
  /// viene de YouTube: se busca `"<título> <artista>"` en YouTube
  /// Music y se baja el primer resultado. Sin match, error honesto.
  Future<MediaItem?> _resolveTarget(MediaItem track) async {
    if (!track.id.startsWith('deezer:')) return track;
    final host = ref.read(hostChannelProvider);
    final query = '${track.title} ${track.channel}'.trim();
    final results = await host.searchYtmusic(query);
    return results.isEmpty ? null : results.first;
  }

  // ---- Mornye (4.5) ----

  /// Carga la lista de plataformas del servidor (con reintentos si
  /// está dormido). Se llama al elegir la plataforma Mornye, no al
  /// abrir la hoja: la descarga por YouTube no debe esperar al
  /// servidor.
  Future<void> _loadMornyeProviders() async {
    final settings = ref.read(mornyeSettingsProvider);
    if (!settings.isConfigured) {
      if (!mounted) return;
      setState(() {
        _mornyeStatus = _MornyeStatus.notConfigured;
        _mornyeStatusLine =
            'Sin configurar: los valores del servidor no están en esta '
            'build; ve a Ajustes → Servidor Mornye y pega el token web '
            'y la contraseña Subsonic.';
      });
      return;
    }
    setState(() {
      _mornyeStatus = _MornyeStatus.waking;
      _mornyeStatusLine = 'Despertando servidor…';
    });
    final client = MornyeClient(settings);
    // El Space duerme a las 48 h sin actividad: el primer intento
    // puede tardar (arranque + Mornye + extensiones). Tres intentos
    // con backoff; si el token no sirve, no se reintenta.
    const delays = <Duration>[
      Duration.zero,
      Duration(seconds: 5),
      Duration(seconds: 15),
    ];
    MornyeException? lastError;
    for (var attempt = 0; attempt < delays.length; attempt++) {
      if (!mounted) return;
      if (attempt > 0) {
        setState(() {
          _mornyeStatusLine =
              'Despertando servidor… (intento ${attempt + 1}/3)';
        });
        await Future<void>.delayed(delays[attempt]);
        if (!mounted) return;
      }
      try {
        await client.info();
        final providers = await client.extensions();
        if (!mounted) return;
        setState(() {
          _mornyeProviders = providers;
          _mornyeStatus = _MornyeStatus.ready;
          _mornyeStatusLine =
              'Conectado · ${providers.where((p) => p.installed).length} '
              'plataformas';
        });
        return;
      } on MornyeException catch (e) {
        lastError = e;
        if (e.isAuth) break; // Token malo: reintentar no ayuda.
        if (!e.isUnreachable) break; // Error del servidor, no de red.
      } catch (e) {
        lastError = MornyeException('No se pudo hablar con el servidor.');
        break;
      }
    }
    // El servidor respondió pero `extensions()` falló: lista estática
    // (la hoja sigue usable; el piloto dirá qué plataformas trae).
    if (!mounted) return;
    if (lastError == null) {
      setState(() {
        _mornyeProviders = MornyeClient.staticProviders();
        _mornyeStatus = _MornyeStatus.ready;
        _mornyeStatusLine = 'Conectado · lista local de plataformas';
      });
      return;
    }
    setState(() {
      _mornyeStatus = _MornyeStatus.error;
      _mornyeStatusLine = lastError!.message;
    });
  }

  /// Corre la descarga Mornye de las pistas con la plataforma elegida
  /// (secuencial; al primer fallo se para y se muestra el motivo
  /// real, igual que el loop yt-dlp).
  Future<void> _startMornye(MornyeProvider provider) async {
    if (_mornyeRunning) return;
    final settings = ref.read(mornyeSettingsProvider);
    final host = ref.read(hostChannelProvider);
    final runner = MornyeDownloadRunner(
      client: MornyeClient(settings),
      settings: settings,
      host: host,
    );
    setState(() {
      _mornyeRunner = runner;
      _mornyeRunning = true;
      _mornyePhase = 'Buscando la rola en Mornye…';
      _mornyeReceived = 0;
      _mornyeTotal = -1;
      _mornyeTrackIndex = 0;
      _error = null;
    });
    String? failure;
    var completed = 0;
    for (var i = 0; i < widget.tracks.length; i++) {
      if (!mounted) return;
      setState(() => _mornyeTrackIndex = i);
      try {
        await runner.run(
          track: widget.tracks[i],
          provider: provider,
          onServerPhase: (line) {
            if (mounted) setState(() => _mornyePhase = line);
          },
          onFileProgress: (received, total) {
            if (mounted) {
              setState(() {
                _mornyeReceived = received;
                _mornyeTotal = total;
                _mornyePhase = 'Bajando el archivo al teléfono…';
              });
            }
          },
        );
        completed++;
      } on MornyeException catch (e) {
        failure = e.message;
        break;
      }
    }
    if (!mounted) return;
    setState(() => _mornyeRunning = false);
    if (completed > 0) {
      // La fila ya apareció en Biblioteca/Descargas en vivo (Room +
      // canal 4.4); el bump es por si el canal no emitió todavía.
      ref.read(downloadsRefreshProvider.notifier).bump();
    }
    final messenger = ScaffoldMessenger.of(context);
    if (failure == null && completed > 0) {
      Navigator.of(context).pop();
      messenger.showSnackBar(
        SnackBar(
          content: Text(
            completed == 1
                ? 'Descarga completada (${provider.qualityLabel} · ${provider.displayName})'
                : 'Descargas completadas ($completed pistas · ${provider.displayName})',
          ),
        ),
      );
      return;
    }
    setState(() => _error = failure ?? 'No se pudo descargar por Mornye.');
  }

  void _cancelMornye() {
    _mornyeRunner?.cancel();
    setState(() => _mornyePhase = 'Cancelando…');
  }

  Future<void> _select() async {
    if (_starting || _resolving) return;
    setState(() {
      _starting = true;
      _error = null;
    });
    final host = ref.read(hostChannelProvider);
    String? startedId;
    String? failure;
    for (final track in widget.tracks) {
      MediaItem? target;
      if (_isDeezerTrack) {
        setState(() => _resolving = true);
        target = await _resolveTarget(track);
        if (!mounted) return;
        setState(() => _resolving = false);
        if (target == null) {
          failure = 'No se encontró esa rola en YouTube para descargarla.';
          break;
        }
      } else {
        target = track;
      }
      final id = await host.startDownload(
        target,
        mode: _mode == _Mode.video ? 'VIDEO' : 'AUDIO',
        audioFormat: _audioFormat,
        audioBitrate: _audioBitrate,
        videoFormat: 'MP4',
        videoHeight: _videoHeight,
        flacBitDepth: _flacBitDepth,
      );
      startedId ??= id;
    }
    if (startedId != null) {
      // 4.3: la descarga se encoló: forzar la re-lectura para que su
      // fila aparezca en Biblioteca/Descargas ("Descargando…" con
      // progreso) sin esperar a que el EventChannel emita.
      ref.read(downloadsRefreshProvider.notifier).bump();
    }
    if (!mounted) return;
    // El messenger se captura ANTES del pop: tras cerrar la hoja el
    // contexto se desmonta y el snackbar ya no lo encontraría.
    final messenger = ScaffoldMessenger.of(context);
    Navigator.of(context).pop();
    // 4.2: si no arrancó, se muestra el MOTIVO REAL (el host lo
    // devuelve en `lastStartDownloadError`) en vez del genérico, y
    // se escribe en el registro: antes el fallo era silencioso.
    final startError = startedId == null ? host.lastStartDownloadError : null;
    if (startError != null) {
      unawaited(host.logLine('descarga: no se pudo iniciar: $startError'));
    }
    messenger.showSnackBar(
      SnackBar(
        content: Text(
          failure ??
              (startedId != null
                  ? widget.tracks.length == 1
                        ? 'Descarga iniciada'
                        : 'Descarga iniciada (${widget.tracks.length} pistas)'
                  : startError ?? 'No se pudo iniciar la descarga.'),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final first = widget.tracks.first;
    final busy = _starting || _resolving || _mornyeRunning;
    return SafeArea(
      top: false,
      child: SingleChildScrollView(
        physics: const ClampingScrollPhysics(),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            const MornyeSheetHandle(),
            const SizedBox(height: 8),
            _TrackInfoHeader(
              countLabel: _countLabel,
              title: widget.title,
              artistName: first.channel,
              coverUrl: first.thumbnailUrl,
              videoId: first.id,
            ),
            Divider(
              height: 1,
              color: theme.colorScheme.outlineVariant.withValues(alpha: 0.5),
            ),
            _SectionTitle('Plataforma'),
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 20),
              child: Wrap(
                spacing: 8,
                runSpacing: 8,
                children: <Widget>[
                  _ServiceChip(
                    label: 'YouTube Music',
                    isSelected: _platform == _Platform.youtube,
                    onTap: busy
                        ? null
                        : () => setState(() => _platform = _Platform.youtube),
                  ),
                  _ServiceChip(
                    label: 'Deezer',
                    isSelected: _platform == _Platform.deezer,
                    onTap: busy
                        ? null
                        : () => setState(() => _platform = _Platform.deezer),
                  ),
                  _ServiceChip(
                    label: 'Mornye (FLAC)',
                    isSelected: _platform == _Platform.mornye,
                    onTap: busy
                        ? null
                        : () {
                            setState(() => _platform = _Platform.mornye);
                            unawaited(_loadMornyeProviders());
                          },
                  ),
                ],
              ),
            ),
            if (_platform == _Platform.deezer)
              Padding(
                padding: const EdgeInsets.fromLTRB(24, 8, 24, 0),
                child: Text(
                  'Deezer (búsqueda) → YouTube (audio): Deezer sin '
                  'cuenta solo busca; el audio completo no está en su '
                  'API pública, así que se baja de YouTube.',
                  style: theme.textTheme.bodySmall?.copyWith(
                    color: theme.colorScheme.onSurfaceVariant,
                  ),
                ),
              ),
            if (_platform == _Platform.mornye)
              Padding(
                padding: const EdgeInsets.fromLTRB(24, 8, 24, 0),
                child: Text(
                  'Mornye (FLAC real): el audio viene de tu servidor '
                  'Mornye en Hugging Face (Tidal, Qobuz…), sin cuentas '
                  'de pago. Si una plataforma falla, prueba con otra.',
                  style: theme.textTheme.bodySmall?.copyWith(
                    color: theme.colorScheme.onSurfaceVariant,
                  ),
                ),
              ),
            if (_platform != _Platform.mornye) ...<Widget>[
              _SectionTitle('Modo'),
              Padding(
                padding: const EdgeInsets.symmetric(horizontal: 20),
                child: Wrap(
                  spacing: 8,
                  runSpacing: 8,
                  children: <Widget>[
                    _ServiceChip(
                      label: 'Audio',
                      isSelected: _mode == _Mode.audio,
                      onTap: busy
                          ? null
                          : () => setState(() => _mode = _Mode.audio),
                    ),
                    _ServiceChip(
                      label: 'Video',
                      isSelected: _mode == _Mode.video,
                      onTap: busy
                          ? null
                          : () => setState(() => _mode = _Mode.video),
                    ),
                  ],
                ),
              ),
              _SectionTitle('Formato'),
              Padding(
                padding: const EdgeInsets.symmetric(horizontal: 20),
                child: Wrap(
                  spacing: 8,
                  runSpacing: 8,
                  children: <Widget>[
                    if (_mode == _Mode.audio) ...<Widget>[
                      _ServiceChip(
                        label: 'MP3',
                        isSelected: _audioFormat == 'MP3',
                        onTap: busy
                            ? null
                            : () => setState(() => _audioFormat = 'MP3'),
                      ),
                      _ServiceChip(
                        label: 'M4A-AAC',
                        isSelected: _audioFormat == 'M4A',
                        onTap: busy
                            ? null
                            : () => setState(() => _audioFormat = 'M4A'),
                      ),
                      _ServiceChip(
                        label: 'Opus',
                        isSelected: _audioFormat == 'OPUS',
                        onTap: busy
                            ? null
                            : () => setState(() => _audioFormat = 'OPUS'),
                      ),
                      _ServiceChip(
                        label: 'FLAC',
                        isSelected: _audioFormat == 'FLAC',
                        onTap: busy
                            ? null
                            : () => setState(() => _audioFormat = 'FLAC'),
                      ),
                    ] else
                      _ServiceChip(label: 'MP4', isSelected: true),
                  ],
                ),
              ),
              _SectionTitle('Calidad'),
              Padding(
                padding: const EdgeInsets.symmetric(horizontal: 20),
                child: RepaintBoundary(
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    children: <Widget>[
                      if (_mode == _Mode.audio && _audioFormat == 'FLAC')
                        ..._flacRows(theme, busy)
                      else if (_mode == _Mode.audio)
                        ..._lossyRows(theme, busy)
                      else
                        ..._videoRows(theme, busy),
                    ],
                  ),
                ),
              ),
            ],
            if (_platform == _Platform.mornye) ..._mornyeSection(theme),
            if (_resolving)
              const Padding(
                padding: EdgeInsets.fromLTRB(24, 12, 24, 0),
                child: Row(
                  children: <Widget>[
                    SizedBox(
                      width: 16,
                      height: 16,
                      child: CircularProgressIndicator(strokeWidth: 2),
                    ),
                    SizedBox(width: 12),
                    Expanded(child: Text('Buscando la rola en YouTube…')),
                  ],
                ),
              ),
            if (_error != null)
              Padding(
                padding: const EdgeInsets.fromLTRB(24, 12, 24, 0),
                child: Text(
                  _error!,
                  style: theme.textTheme.bodyMedium?.copyWith(
                    color: theme.colorScheme.error,
                  ),
                ),
              ),
            Padding(
              padding: const EdgeInsets.fromLTRB(24, 12, 24, 16),
              child: Text(
                'Los tamaños con ~ son estimados a partir de la duración. '
                'El audio va a Music/PocoyiTUBE Music y el video a '
                'Movies/PocoyiTUBE Music.',
                style: theme.textTheme.bodySmall?.copyWith(
                  color: theme.colorScheme.onSurfaceVariant,
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }

  List<Widget> _lossyRows(ThemeData theme, bool busy) {
    const bitrates = <int>[320, 256, 192, 128];
    final rows = <Widget>[];
    for (var i = 0; i < bitrates.length; i++) {
      final kbps = bitrates[i];
      final size = _lossySizeLabel(kbps);
      rows.add(
        _QualityOption(
          title: '$_audioFormat · $kbps kbps',
          subtitle: size.isEmpty
              ? 'Compatible con todo'
              : '$size estimado · compatible con todo',
          icon: Icons.audiotrack,
          enabled: !busy,
          onTap: () {
            setState(() => _audioBitrate = '$kbps');
            _select();
          },
        ),
      );
      if (i < bitrates.length - 1) rows.add(_RowDivider(theme));
    }
    return rows;
  }

  List<Widget> _flacRows(ThemeData theme, bool busy) {
    const depths = <int>[16, 24, 32];
    final rows = <Widget>[];
    for (var i = 0; i < depths.length; i++) {
      final bits = depths[i];
      final size = _flacSizeLabel(bits);
      rows.add(
        _QualityOption(
          title: 'FLAC · $bits-bit',
          subtitle: size.isEmpty
              ? 'Sin pérdida'
              : '$size estimado · sin pérdida',
          icon: Icons.music_note,
          enabled: !busy,
          onTap: () {
            setState(() => _flacBitDepth = bits);
            _select();
          },
        ),
      );
      if (i < depths.length - 1) rows.add(_RowDivider(theme));
    }
    return rows;
  }

  /// Sección Mornye (4.5): estado del servidor + plataformas con su
  /// calidad real + progreso de la descarga en curso. El error de la
  /// descarga fallida lo muestra el bloque genérico de `_error` de
  /// abajo; aquí solo va la pista de qué hacer (otra plataforma o
  /// YouTube).
  List<Widget> _mornyeSection(ThemeData theme) {
    final widgets = <Widget>[_SectionTitle('Servidor Mornye')];
    widgets.add(
      Padding(
        padding: const EdgeInsets.fromLTRB(24, 0, 24, 8),
        child: Text(
          _mornyeStatusLine,
          style: theme.textTheme.bodySmall?.copyWith(
            color: _mornyeStatus == _MornyeStatus.error
                ? theme.colorScheme.error
                : theme.colorScheme.onSurfaceVariant,
          ),
        ),
      ),
    );
    if (_mornyeRunning) {
      widgets.add(
        Padding(
          padding: const EdgeInsets.fromLTRB(24, 8, 24, 0),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Row(
                children: <Widget>[
                  const SizedBox(
                    width: 16,
                    height: 16,
                    child: CircularProgressIndicator(strokeWidth: 2),
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Text(
                      widget.tracks.length > 1
                          ? 'Pista ${_mornyeTrackIndex + 1}/${widget.tracks.length}: $_mornyePhase'
                          : _mornyePhase,
                    ),
                  ),
                ],
              ),
              if (_mornyeTotal > 0) ...<Widget>[
                const SizedBox(height: 12),
                LinearProgressIndicator(
                  value: (_mornyeReceived / _mornyeTotal).clamp(0.0, 1.0),
                ),
                const SizedBox(height: 4),
                Text(
                  '${_formatBytes(_mornyeReceived.toDouble())} de ${_formatBytes(_mornyeTotal.toDouble())}',
                  style: theme.textTheme.bodySmall?.copyWith(
                    color: theme.colorScheme.onSurfaceVariant,
                  ),
                ),
              ],
              const SizedBox(height: 12),
              TextButton(
                onPressed: _cancelMornye,
                child: const Text('Cancelar'),
              ),
            ],
          ),
        ),
      );
      return widgets;
    }
    switch (_mornyeStatus) {
      case _MornyeStatus.idle:
      case _MornyeStatus.waking:
        widgets.add(
          const Padding(
            padding: EdgeInsets.fromLTRB(24, 8, 24, 0),
            child: Row(
              children: <Widget>[
                SizedBox(
                  width: 16,
                  height: 16,
                  child: CircularProgressIndicator(strokeWidth: 2),
                ),
                SizedBox(width: 12),
                Expanded(child: Text('Conectando con el servidor…')),
              ],
            ),
          ),
        );
      case _MornyeStatus.notConfigured:
        widgets.add(
          Padding(
            padding: const EdgeInsets.fromLTRB(24, 8, 24, 0),
            child: Text(
              'Copia el token web y la contraseña Subsonic desde '
              'Hugging Face → SoundX → Settings → Variables and '
              'secrets, y guárdalos en Ajustes → Servidor Mornye.',
              style: theme.textTheme.bodySmall?.copyWith(
                color: theme.colorScheme.onSurfaceVariant,
              ),
            ),
          ),
        );
      case _MornyeStatus.error:
        widgets.add(
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 20),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: <Widget>[
                _QualityOption(
                  title: 'Reintentar conexión',
                  subtitle: 'Volver a despertar el servidor',
                  icon: Icons.refresh,
                  onTap: () => unawaited(_loadMornyeProviders()),
                ),
                _RowDivider(theme),
                _QualityOption(
                  title: 'Descargar por YouTube (local)',
                  subtitle: 'Sin servidor: yt-dlp en el teléfono',
                  icon: Icons.download,
                  onTap: () => setState(() => _platform = _Platform.youtube),
                ),
              ],
            ),
          ),
        );
      case _MornyeStatus.ready:
        widgets.add(
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 20),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: <Widget>[
                for (var i = 0; i < _mornyeProviders.length; i++) ...<Widget>[
                  _QualityOption(
                    title: _mornyeProviders[i].displayName,
                    subtitle: _mornyeProviders[i].isDown
                        ? '${_mornyeProviders[i].qualityLabel} · no disponible'
                        : _mornyeProviders[i].qualityLabel,
                    icon:
                        _mornyeProviders[i].qualityLabel.contains('FLAC') ||
                            _mornyeProviders[i].qualityLabel.contains('ALAC')
                        ? Icons.music_note
                        : Icons.audiotrack,
                    enabled: !_mornyeProviders[i].isDown,
                    onTap: () => unawaited(_startMornye(_mornyeProviders[i])),
                  ),
                  if (i < _mornyeProviders.length - 1) _RowDivider(theme),
                ],
              ],
            ),
          ),
        );
        if (_error != null) {
          widgets.add(
            Padding(
              padding: const EdgeInsets.fromLTRB(24, 12, 24, 0),
              child: Text(
                'Prueba con otra plataforma de la lista, o baja la rola '
                'por YouTube.',
                style: theme.textTheme.bodySmall?.copyWith(
                  color: theme.colorScheme.onSurfaceVariant,
                ),
              ),
            ),
          );
        }
    }
    return widgets;
  }

  List<Widget> _videoRows(ThemeData theme, bool busy) {
    const heights = <int?>[null, 1080, 720, 480, 360];
    final rows = <Widget>[];
    for (var i = 0; i < heights.length; i++) {
      final height = heights[i];
      rows.add(
        _QualityOption(
          title: height == null ? 'MP4 · Mejor calidad' : 'MP4 · ${height}p',
          subtitle: 'Video con audio',
          icon: Icons.videocam,
          enabled: !busy,
          onTap: () {
            setState(() => _videoHeight = height);
            _select();
          },
        ),
      );
      if (i < heights.length - 1) rows.add(_RowDivider(theme));
    }
    return rows;
  }
}

class _RowDivider extends StatelessWidget {
  const _RowDivider(this.theme);

  final ThemeData theme;

  @override
  Widget build(BuildContext context) {
    return Divider(
      height: 0.5,
      indent: 52,
      endIndent: 16,
      color: theme.colorScheme.onSurface.withValues(alpha: 0.12),
    );
  }
}

class _SectionTitle extends StatelessWidget {
  const _SectionTitle(this.label);

  final String label;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.fromLTRB(24, 24, 24, 12),
      child: Text(
        label,
        style: Theme.of(context).textTheme.titleMedium
            ?.copyWith(fontWeight: FontWeight.bold),
      ),
    );
  }
}

/// Cabecera de la hoja: portada 56 radio 8 + "N pista(s)" en negrita
/// + título (Mornye `_TrackInfoHeader`, `download_service_picker.dart`).
class _TrackInfoHeader extends StatelessWidget {
  const _TrackInfoHeader({
    required this.countLabel,
    required this.title,
    required this.artistName,
    required this.coverUrl,
    this.videoId,
  });

  final String countLabel;
  final String title;
  final String artistName;
  final String? coverUrl;

  /// VideoId para el fallback de portada de YouTube (4.1).
  final String? videoId;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 12, 16, 12),
      child: Row(
        children: <Widget>[
          RepaintBoundary(
            // 4.1: portada con caché + fallback de YouTube.
            child: CoverImage(
              url: coverUrl,
              videoId: videoId,
              width: 56,
              height: 56,
              borderRadius: BorderRadius.circular(8),
            ),
          ),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Text(
                  countLabel,
                  style: theme.textTheme.titleMedium?.copyWith(
                    fontWeight: FontWeight.w600,
                  ),
                ),
                const SizedBox(height: 2),
                Text(
                  title,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: theme.textTheme.bodyMedium?.copyWith(
                    color: theme.colorScheme.onSurfaceVariant,
                  ),
                ),
                if (artistName.isNotEmpty)
                  Text(
                    artistName,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: theme.textTheme.bodyMedium?.copyWith(
                      color: theme.colorScheme.onSurfaceVariant,
                    ),
                  ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

/// Chip de proveedor estilo Mornye (`_ServiceChip`): radio 24,
/// padding 16/12, seleccionado con fondo primary 0.14 + checkmark.
class _ServiceChip extends StatelessWidget {
  const _ServiceChip({
    required this.label,
    required this.isSelected,
    this.onTap,
  });

  final String label;
  final bool isSelected;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final foreground = isSelected
        ? theme.colorScheme.primary
        : theme.colorScheme.onSurface;
    return Semantics(
      button: true,
      selected: isSelected,
      child: Material(
        color: Colors.transparent,
        child: InkWell(
          onTap: onTap == null
              ? null
              : () {
                  HapticFeedback.lightImpact();
                  onTap!();
                },
          borderRadius: BorderRadius.circular(24),
          child: Container(
            padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 12),
            decoration: BoxDecoration(
              color: isSelected
                  ? theme.colorScheme.primary.withValues(alpha: 0.14)
                  : theme.colorScheme.onSurface.withValues(alpha: 0.05),
              borderRadius: BorderRadius.circular(24),
            ),
            child: Row(
              mainAxisSize: MainAxisSize.min,
              children: <Widget>[
                if (isSelected) ...<Widget>[
                  Icon(CupertinoIcons.checkmark, color: foreground, size: 18),
                  const SizedBox(width: 8),
                ],
                Flexible(
                  child: Text(
                    label,
                    style: theme.textTheme.bodyMedium?.copyWith(
                      color: foreground,
                      fontWeight: FontWeight.w600,
                    ),
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// Una opción de calidad estilo Mornye (`_QualityOption`): icono 22
/// en columna de 24, gap 12, título w600, subtítulo tenue, chevron
/// 14 a la derecha.
class _QualityOption extends StatelessWidget {
  const _QualityOption({
    required this.title,
    required this.subtitle,
    required this.icon,
    required this.onTap,
    this.enabled = true,
  });

  final String title;
  final String subtitle;
  final IconData icon;
  final VoidCallback onTap;
  final bool enabled;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Material(
      color: Colors.transparent,
      child: InkWell(
        onTap: enabled
            ? () {
                HapticFeedback.lightImpact();
                onTap();
              }
            : null,
        child: Padding(
          padding: const EdgeInsets.all(16),
          child: Row(
            children: <Widget>[
              SizedBox(
                width: 24,
                child: Icon(icon, color: theme.colorScheme.primary, size: 22),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Text(
                      title,
                      style: theme.textTheme.bodyLarge?.copyWith(
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                    const SizedBox(height: 4),
                    Text(
                      subtitle,
                      style: theme.textTheme.bodySmall?.copyWith(
                        color: theme.colorScheme.onSurfaceVariant,
                      ),
                    ),
                  ],
                ),
              ),
              const SizedBox(width: 12),
              Icon(
                CupertinoIcons.chevron_right,
                size: 14,
                color: theme.colorScheme.onSurfaceVariant,
              ),
            ],
          ),
        ),
      ),
    );
  }
}
