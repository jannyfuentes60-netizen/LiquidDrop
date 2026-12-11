import 'dart:async';

import 'package:flutter/cupertino.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/models/media.dart';
import '../../core/l10n/app_strings.dart';
import '../../core/providers/providers.dart';
import '../../widgets/mornye_menu.dart';
import '../downloads/download_sheet.dart';

/// Página de álbum estilo Mornye (la pantalla de álbum descargado
/// del video de Mornye original: `DownloadedAlbumScreen` +
/// `AlbumPlayActions` en `album_detail_header.dart` del clon).
///
/// Fotogramas del video (sheet_0 / sheet_2):
/// - Portada grande centrada, título, artista, meta
///   ("1 descargado · 7 min · OPUS 320kbps" / "Latino · 2026 ·
///   Lossless").
/// - Fila de acciones: shuffle (círculo 48) + pastilla "Reproducir"
///   de 160 pt + añadir (círculo 48), gap 14, centrada. La pastilla
///   es ROJA en el video (el acento que el usuario tiene puesto en
///   Mornye): aquí se usa el rojo iOS (`0xFFFF3B30` claro /
///   `0xFFFF453A` oscuro, los mismos de las acciones destructivas de
///   `mornye_menu.dart`), no el primary blanco/negro de la app.
/// - Lista de pistas numeradas con duración y menú (•••).
/// - Pie "N canción(es), M minutos".
/// - Sección "Información" (Nombre de pista, Artista, Álbum...).
/// - "Suggested songs" / "Based on the songs above" con refresco.
///
/// DATOS REALES, nada inventado:
/// - El álbum llega por ruta (`/album`, `state.extra`) como
///   [AlbumPageArgs]: el ítem del álbum + sus pistas cuando se
///   conocen (p. ej. la rola que suena). Sin pistas y sin browseId,
///   el álbum ES la rola (un single, como los dos del video:
///   "1 song, 7 minutes" / "1 song, 3 minutes").
/// - "N descargado(s)": pistas cuyo id coincide con una descarga
///   COMPLETED de Room (el id de descarga ES el videoId en Kotlin).
/// - Calidad ("OPUS 320kbps"): solo si la rola suena ahora y el
///   reproductor trae `formatInfo`; si no, no se muestra.
/// - Suggested: `fetchAutoplay` real del host (las recomendaciones
///   de YT Music), nunca inventadas.
/// - Fecha de lanzamiento y género: NO se muestran. El host no los
///   expone (MediaItem no trae ni fecha ni género) y no se inventan.
///   Llegan cuando el host exponga el segundo browse del álbum.
///
/// PENDIENTE (fuera de este frente): el host todavía no expone las
/// pistas de un álbum por browseId, así que un álbum abierto desde
/// Inicio/Buscar sin pistas muestra el encabezado y avisa
/// honestamente en vez de fingir una lista. El "+" de Mornye añade
/// a una lista: aquí no hay listas (fase 4), así que abre la hoja
/// de descarga del álbum.
class AlbumPageArgs {
  const AlbumPageArgs({required this.album, this.tracks = const <MediaItem>[]});

  /// El álbum (o el single): título, artista en `channel`, portada
  /// en `thumbnailUrl`. Un ítem con `browseId` es una colección de
  /// YT Music; sin él, es una rola (un single).
  final MediaItem album;

  /// Pistas conocidas del álbum (vacío si no se conocen).
  final List<MediaItem> tracks;
}

/// Ruta sin argumentos (no debería pasar: quien abre la página pasa
/// [AlbumPageArgs] en `state.extra`).
class AlbumPageNoArgs extends StatelessWidget {
  const AlbumPageNoArgs({super.key});

  @override
  Widget build(BuildContext context) {
    // Sin `AppBar` de Material (el cuadro del top que Mornye no
    // tiene, fase 3.6): el mismo encabezado de botones circulares de
    // vidrio de `AlbumPage` (atrás a la izquierda).
    return Scaffold(
      body: Column(
        children: <Widget>[
          Padding(
            padding: EdgeInsets.fromLTRB(
              20,
              MediaQuery.paddingOf(context).top + 8,
              20,
              0,
            ),
            child: Row(
              children: <Widget>[
                _CircleButton(
                  icon: CupertinoIcons.chevron_left,
                  tooltip: context.s.back,
                  onPressed: () => context.pop(),
                ),
              ],
            ),
          ),
          Expanded(child: Center(child: Text(context.s.noAlbum))),
        ],
      ),
    );
  }
}

class AlbumPage extends ConsumerStatefulWidget {
  const AlbumPage({super.key, required this.args});

  final AlbumPageArgs args;

  @override
  ConsumerState<AlbumPage> createState() => _AlbumPageState();
}

class _AlbumPageState extends ConsumerState<AlbumPage> {
  Future<List<MediaItem>>? _suggestedFuture;
  int _suggestedNonce = 0;

  @override
  void initState() {
    super.initState();
    if (_hasTracks) _suggestedFuture = _loadSuggested(_tracks.first);
  }

  @override
  void didUpdateWidget(covariant AlbumPage oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.args != widget.args) {
      _suggestedNonce++;
      _suggestedFuture = _hasTracks ? _loadSuggested(_tracks.first) : null;
    }
  }

  /// Pistas reales: las que trae el argumento; si no hay ninguna y
  /// el álbum es una rola (sin browseId), el álbum es su única pista
  /// (un single, como los del video).
  List<MediaItem> get _tracks => widget.args.tracks.isNotEmpty
      ? widget.args.tracks
      : widget.args.album.browseId == null
      ? <MediaItem>[widget.args.album]
      : const <MediaItem>[];

  bool get _hasTracks => _tracks.isNotEmpty;

  String get _artist {
    final channels = _tracks.map((t) => t.channel).toSet();
    if (channels.length > 1) return context.s.variousArtists;
    if (channels.isNotEmpty) return channels.first;
    return widget.args.album.channel;
  }

  int get _totalDurationMs =>
      _tracks.fold<int>(0, (sum, t) => sum + (t.durationMs ?? 0));

  String get _totalMinutesLabel {
    if (_totalDurationMs <= 0) return '';
    final minutes = (_totalDurationMs / 60000).round();
    return '$minutes min';
  }

  /// La rola que suena ahora, si es de este álbum (por videoId, o
  /// por título si no hay id). Sirve para el icono pausa de la
  /// pastilla y para la calidad de la meta.
  bool _isCurrentTrack(
    ({bool isPlaying, String videoId, String? title}) player,
    MediaItem track,
  ) {
    if (player.videoId.isNotEmpty && track.id.isNotEmpty) {
      return player.videoId == track.id;
    }
    return player.title != null && player.title == track.title;
  }

  Future<List<MediaItem>> _loadSuggested(MediaItem first) {
    // Sin videoId (colección sin pistas, rola local) no hay
    // autoplay que pedir: el host necesita el id de YouTube.
    if (first.id.isEmpty || first.isLocal) {
      return Future<List<MediaItem>>.value(const <MediaItem>[]);
    }
    return ref.read(hostChannelProvider).fetchAutoplay(first.id);
  }

  void _reloadSuggested() {
    if (!_hasTracks) return;
    setState(() {
      _suggestedNonce++;
      _suggestedFuture = _loadSuggested(_tracks.first);
    });
  }

  void _playAll({bool shuffle = false}) {
    if (!_hasTracks) return;
    final queue = List<MediaItem>.of(_tracks);
    if (shuffle) queue.shuffle();
    ref
        .read(hostChannelProvider)
        .playStream(queue.first, isVideo: queue.first.isVideo, queue: queue);
  }

  void _playTrack(MediaItem track) {
    ref
        .read(hostChannelProvider)
        .playStream(track, isVideo: track.isVideo, queue: _tracks);
  }

  void _openDownloadSheet() {
    if (!_hasTracks) return;
    unawaited(
      showDownloadSheet(
        context,
        ref,
        track: _tracks.first,
        albumTracks: _tracks,
        albumTitle: widget.args.album.title,
      ),
    );
  }

  Future<void> _showTrackMenu(
    BuildContext context,
    MediaItem track,
    Offset anchor,
  ) async {
    await showMornyeContextMenu<void>(
      context,
      anchor: anchor,
      groups: <List<MornyeMenuAction>>[
        <MornyeMenuAction>[
          MornyeMenuAction(
            icon: CupertinoIcons.play_fill,
            label: context.s.play,
            onPressed: () => _playTrack(track),
          ),
          MornyeMenuAction(
            icon: CupertinoIcons.arrow_down_circle,
            label: context.s.download,
            onPressed: () {
              unawaited(showDownloadSheet(context, ref, track: track));
            },
          ),
        ],
      ],
    );
  }

  Future<void> _showHeaderMenu(BuildContext context, Offset anchor) async {
    await showMornyeContextMenu<void>(
      context,
      anchor: anchor,
      groups: <List<MornyeMenuAction>>[
        <MornyeMenuAction>[
          MornyeMenuAction(
            icon: CupertinoIcons.arrow_down_circle,
            label: context.s.downloadAlbum,
            onPressed: _openDownloadSheet,
          ),
        ],
      ],
    );
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final album = widget.args.album;
    final tracks = _tracks;
    // Solo lo que la página necesita del reproductor (sonando, qué
    // rola, formato): el ticker emite ~cada 250 ms, pero `select`
    // solo reconstruye cuando cambia uno de estos campos, no con
    // cada avance de posición.
    final player = ref.watch(
      playerStateProvider.select(
        (p) => (isPlaying: p.isPlaying, videoId: p.videoId, title: p.title),
      ),
    );
    // Formato aparte, como escalares: `formatInfo` es un objeto nuevo
    // en cada emisión del host y rompería el `select` de arriba.
    final formatName = ref.watch(
      playerStateProvider.select((p) => p.formatInfo?.format ?? ''),
    );
    final formatBitrate = ref.watch(
      playerStateProvider.select((p) => p.formatInfo?.bitrateKbps ?? 0),
    );
    // Solo el conteo de descargadas del álbum: un tick de progreso
    // no cambia este entero, así que no reconstruye la página.
    final downloadedCount = ref.watch(
      downloadsProvider.select(
        (async) =>
            async.value
                ?.where(
                  (d) =>
                      d.status == 'COMPLETED' &&
                      tracks.any((t) => t.id.isNotEmpty && t.id == d.id),
                )
                .length ??
            0,
      ),
    );
    // Calidad de la meta: solo si suena una rola de este álbum y el
    // reproductor trae formato real. Si no, no se inventa.
    String? qualityLabel;
    if (tracks.isNotEmpty) {
      final current = tracks.where((t) => _isCurrentTrack(player, t));
      if (current.isNotEmpty) {
        final parts = <String>[];
        if (formatName.isNotEmpty) parts.add(formatName.toUpperCase());
        if (formatBitrate > 0) parts.add('${formatBitrate}kbps');
        if (parts.isNotEmpty) qualityLabel = parts.join(' ');
      }
    }
    final metaParts = <String>[
      if (downloadedCount > 0) context.s.downloadedAlbumCount(downloadedCount),
      if (_totalMinutesLabel.isNotEmpty) _totalMinutesLabel,
      ?qualityLabel,
    ];
    final albumHasCurrent =
        tracks.isNotEmpty && tracks.any((t) => _isCurrentTrack(player, t));
    final isPlayingAlbum = player.isPlaying && albumHasCurrent;
    final dark = theme.brightness == Brightness.dark;
    // Rojo de Mornye (el acento del video): iOS systemRed.
    final playRed = dark ? const Color(0xFFFF453A) : const Color(0xFFFF3B30);

    return Scaffold(
      body: CustomScrollView(
        slivers: <Widget>[
          SliverToBoxAdapter(
            child: Padding(
              padding: EdgeInsets.fromLTRB(
                20,
                MediaQuery.paddingOf(context).top + 8,
                20,
                0,
              ),
              child: Column(
                children: <Widget>[
                  Row(
                    children: <Widget>[
                      _CircleButton(
                        icon: CupertinoIcons.chevron_left,
                        tooltip: context.s.back,
                        onPressed: () => context.pop(),
                      ),
                      const Spacer(),
                      _CircleButton(
                        icon: CupertinoIcons.ellipsis,
                        tooltip: context.s.moreOptions,
                        onPressed: () {
                          final box = context.findRenderObject();
                          final anchor = box is RenderBox
                              ? box.localToGlobal(
                                  Offset(
                                    box.size.width - 24,
                                    MediaQuery.paddingOf(context).top + 20,
                                  ),
                                )
                              : Offset(
                                  MediaQuery.sizeOf(context).width - 32,
                                  100,
                                );
                          unawaited(_showHeaderMenu(context, anchor));
                        },
                      ),
                    ],
                  ),
                  const SizedBox(height: 24),
                  RepaintBoundary(
                    child: ClipRRect(
                      borderRadius: BorderRadius.circular(16),
                      child: Container(
                        width: _coverSize(context),
                        height: _coverSize(context),
                        color: theme.colorScheme.surfaceContainerHigh,
                        child: album.thumbnailUrl != null
                            ? Image.network(
                                album.thumbnailUrl!,
                                fit: BoxFit.cover,
                                cacheWidth:
                                    (_coverSize(context) *
                                            MediaQuery.devicePixelRatioOf(
                                              context,
                                            ))
                                        .ceil(),
                                cacheHeight:
                                    (_coverSize(context) *
                                            MediaQuery.devicePixelRatioOf(
                                              context,
                                            ))
                                        .ceil(),
                                errorBuilder: (_, _, _) => Icon(
                                  Icons.album,
                                  size: 80,
                                  color: theme.colorScheme.onSurfaceVariant,
                                ),
                              )
                            : Icon(
                                Icons.album,
                                size: 80,
                                color: theme.colorScheme.onSurfaceVariant,
                              ),
                      ),
                    ),
                  ),
                  const SizedBox(height: 20),
                  Text(
                    album.title,
                    textAlign: TextAlign.center,
                    maxLines: 2,
                    overflow: TextOverflow.ellipsis,
                    style: theme.textTheme.titleLarge?.copyWith(
                      fontSize: 22,
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                  const SizedBox(height: 4),
                  Text(
                    _artist,
                    textAlign: TextAlign.center,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: theme.textTheme.bodyLarge?.copyWith(
                      fontSize: 17,
                      color: theme.colorScheme.onSurfaceVariant,
                    ),
                  ),
                  if (metaParts.isNotEmpty) ...<Widget>[
                    const SizedBox(height: 4),
                    Text(
                      metaParts.join(' · '),
                      textAlign: TextAlign.center,
                      style: theme.textTheme.bodyMedium?.copyWith(
                        fontSize: 14,
                        color: theme.colorScheme.onSurfaceVariant,
                      ),
                    ),
                  ],
                  const SizedBox(height: 20),
                  // Acciones (Mornye `AlbumPlayActions`, teléfono):
                  // círculo 48 + pastilla 160 + círculo 48, gap 14.
                  Row(
                    mainAxisAlignment: MainAxisAlignment.center,
                    children: <Widget>[
                      _CircleButton(
                        icon: CupertinoIcons.shuffle,
                        tooltip: context.s.shuffle,
                        size: 48,
                        enabled: _hasTracks,
                        onPressed: () => _playAll(shuffle: true),
                      ),
                      const SizedBox(width: 14),
                      SizedBox(
                        width: 160,
                        height: 48,
                        child: FilledButton(
                          onPressed: _hasTracks
                              ? () {
                                  // Si suena (o está en pausa) una rola
                                  // de este álbum, la pastilla pausa /
                                  // reanuda; si no, suena el álbum.
                                  if (albumHasCurrent) {
                                    unawaited(
                                      ref
                                          .read(hostChannelProvider)
                                          .togglePlay(),
                                    );
                                  } else {
                                    _playAll();
                                  }
                                }
                              : null,
                          style: FilledButton.styleFrom(
                            backgroundColor: playRed,
                            foregroundColor: Colors.white,
                            disabledBackgroundColor: playRed.withValues(
                              alpha: 0.4,
                            ),
                            shape: const StadiumBorder(),
                            padding: EdgeInsets.zero,
                          ),
                          child: Row(
                            mainAxisAlignment: MainAxisAlignment.center,
                            children: <Widget>[
                              Icon(
                                isPlayingAlbum
                                    ? CupertinoIcons.pause_fill
                                    : CupertinoIcons.play_fill,
                                size: 20,
                              ),
                              const SizedBox(width: 8),
                              Text(
                                context.s.play,
                                style: TextStyle(
                                  fontSize: 17,
                                  fontWeight: FontWeight.w600,
                                ),
                              ),
                            ],
                          ),
                        ),
                      ),
                      const SizedBox(width: 14),
                      _CircleButton(
                        icon: CupertinoIcons.add,
                        tooltip: context.s.downloadAlbum,
                        size: 48,
                        enabled: _hasTracks,
                        onPressed: _openDownloadSheet,
                      ),
                    ],
                  ),
                  const SizedBox(height: 24),
                ],
              ),
            ),
          ),
          if (!_hasTracks)
            SliverToBoxAdapter(
              child: Padding(
                padding: const EdgeInsets.fromLTRB(20, 8, 20, 24),
                child: Text(
                  context.s.albumTracksUnavailable,
                  textAlign: TextAlign.center,
                  style: theme.textTheme.bodyMedium?.copyWith(
                    color: theme.colorScheme.onSurfaceVariant,
                  ),
                ),
              ),
            )
          else
            SliverList(
              delegate: SliverChildBuilderDelegate((context, index) {
                final track = tracks[index];
                final isCurrent = _isCurrentTrack(player, track);
                return _AlbumTrackRow(
                  key: ValueKey('album-track-${track.id}-${track.title}'),
                  number: index + 1,
                  track: track,
                  isCurrent: isCurrent,
                  onTap: () => _playTrack(track),
                  onMenu: (anchor) =>
                      unawaited(_showTrackMenu(context, track, anchor)),
                );
              }, childCount: tracks.length),
            ),
          if (_hasTracks)
            SliverToBoxAdapter(
              child: Padding(
                padding: const EdgeInsets.fromLTRB(20, 16, 20, 0),
                child: Text(
                  _footerLabel(),
                  style: theme.textTheme.bodyMedium?.copyWith(
                    color: theme.colorScheme.onSurfaceVariant,
                  ),
                ),
              ),
            ),
          if (_hasTracks) ...<Widget>[
            SliverToBoxAdapter(
              child: Padding(
                padding: const EdgeInsets.fromLTRB(20, 28, 20, 12),
                child: Text(
                  context.s.information,
                  style: theme.textTheme.titleMedium?.copyWith(
                    fontWeight: FontWeight.w600,
                  ),
                ),
              ),
            ),
            SliverToBoxAdapter(
              child: _InfoSection(
                album: album,
                artist: _artist,
                firstTrack: tracks.first,
                qualityLabel: qualityLabel,
              ),
            ),
            SliverToBoxAdapter(
              child: Padding(
                padding: const EdgeInsets.fromLTRB(20, 28, 20, 0),
                child: Row(
                  children: <Widget>[
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: <Widget>[
                          Text(
                            context.s.suggestedSongs,
                            style: theme.textTheme.titleMedium?.copyWith(
                              fontWeight: FontWeight.w600,
                            ),
                          ),
                          Text(
                            context.s.suggestedSongsHint,
                            style: theme.textTheme.bodySmall?.copyWith(
                              color: theme.colorScheme.onSurfaceVariant,
                            ),
                          ),
                        ],
                      ),
                    ),
                    IconButton(
                      icon: const Icon(CupertinoIcons.refresh, size: 20),
                      tooltip: context.s.refreshSuggestions,
                      onPressed: _reloadSuggested,
                    ),
                  ],
                ),
              ),
            ),
            SliverToBoxAdapter(
              child: FutureBuilder<List<MediaItem>>(
                key: ValueKey('suggested-$_suggestedNonce'),
                future: _suggestedFuture,
                builder: (context, snapshot) {
                  if (snapshot.connectionState == ConnectionState.waiting) {
                    return const Padding(
                      padding: EdgeInsets.symmetric(vertical: 24),
                      child: Center(child: CircularProgressIndicator()),
                    );
                  }
                  final items = snapshot.data ?? const <MediaItem>[];
                  if (items.isEmpty) return const SizedBox.shrink();
                  return Column(
                    children: <Widget>[
                      for (final item in items)
                        _SuggestedRow(
                          key: ValueKey('suggested-${item.id}'),
                          item: item,
                          onTap: () {
                            ref
                                .read(hostChannelProvider)
                                .playStream(
                                  item,
                                  isVideo: item.isVideo,
                                  queue: items,
                                );
                          },
                        ),
                    ],
                  );
                },
              ),
            ),
          ],
          // Respiro sobre la barra inferior.
          const SliverToBoxAdapter(child: SizedBox(height: 120)),
        ],
      ),
    );
  }

  static double _coverSize(BuildContext context) {
    final width = MediaQuery.sizeOf(context).width;
    final size = width - 72;
    return size.clamp(0.0, 340.0);
  }

  String _footerLabel() {
    final count = _tracks.length;
    final songs = context.s.songCount(count);
    final minutes = _totalDurationMs > 0
        ? ', ${context.s.minutes((_totalDurationMs / 60000).round())}'
        : '';
    return '$songs$minutes';
  }
}

/// Botón circular tonal (Mornye `HeaderCircleButton`): fondo
/// `surfaceContainerHigh`, icono 20 (22 en 48).
class _CircleButton extends StatelessWidget {
  const _CircleButton({
    required this.icon,
    required this.tooltip,
    required this.onPressed,
    this.size = 40,
    this.enabled = true,
  });

  final IconData icon;
  final String tooltip;
  final VoidCallback onPressed;
  final double size;
  final bool enabled;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return SizedBox(
      width: size,
      height: size,
      child: Material(
        color: theme.colorScheme.surfaceContainerHigh,
        shape: const CircleBorder(),
        clipBehavior: Clip.antiAlias,
        child: InkWell(
          onTap: enabled
              ? () {
                  HapticFeedback.selectionClick();
                  onPressed();
                }
              : null,
          child: Center(
            child: Icon(
              icon,
              size: size >= 48 ? 22 : 20,
              color: enabled
                  ? theme.colorScheme.onSurface
                  : theme.colorScheme.onSurfaceVariant.withValues(alpha: 0.5),
            ),
          ),
        ),
      ),
    );
  }
}

/// Una pista del álbum: número 32, título 16, artista 14 tenue,
/// duración a la derecha y menú (•••). La rola que suena lleva el
/// número en rojo.
class _AlbumTrackRow extends StatelessWidget {
  const _AlbumTrackRow({
    super.key,
    required this.number,
    required this.track,
    required this.isCurrent,
    required this.onTap,
    required this.onMenu,
  });

  final int number;
  final MediaItem track;
  final bool isCurrent;
  final VoidCallback onTap;
  final void Function(Offset anchor) onMenu;

  static String _durationLabel(int? durationMs) {
    if (durationMs == null || durationMs <= 0) return '';
    final totalSeconds = durationMs ~/ 1000;
    final minutes = totalSeconds ~/ 60;
    final seconds = totalSeconds % 60;
    return '$minutes:${seconds.toString().padLeft(2, '0')}';
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final dark = theme.brightness == Brightness.dark;
    final red = dark ? const Color(0xFFFF453A) : const Color(0xFFFF3B30);
    return Material(
      color: Colors.transparent,
      child: InkWell(
        onTap: () {
          HapticFeedback.selectionClick();
          onTap();
        },
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 8),
          child: Row(
            children: <Widget>[
              SizedBox(
                width: 32,
                child: Center(
                  child: Text(
                    '$number',
                    style: theme.textTheme.bodyMedium?.copyWith(
                      color: isCurrent
                          ? red
                          : theme.colorScheme.onSurfaceVariant,
                      fontWeight: FontWeight.w500,
                    ),
                  ),
                ),
              ),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Text(
                      track.title,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(fontSize: 16),
                    ),
                    Text(
                      track.channel,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: TextStyle(
                        fontSize: 14,
                        color: theme.colorScheme.onSurfaceVariant,
                      ),
                    ),
                  ],
                ),
              ),
              if (_durationLabel(track.durationMs).isNotEmpty)
                Text(
                  _durationLabel(track.durationMs),
                  style: TextStyle(
                    fontSize: 14,
                    color: theme.colorScheme.onSurfaceVariant,
                  ),
                ),
              IconButton(
                icon: const Icon(CupertinoIcons.ellipsis, size: 22),
                tooltip: context.s.options,
                onPressed: () {
                  final box = context.findRenderObject();
                  final anchor = box is RenderBox
                      ? box.localToGlobal(
                          Offset(box.size.width - 24, box.size.height / 2),
                        )
                      : Offset(MediaQuery.sizeOf(context).width - 32, 100);
                  onMenu(anchor);
                },
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// Sección "Información": filas etiqueta/valor con los datos reales
/// del álbum y su primera pista. Lo que no se conoce muestra "—"
/// (como `/file_audio` del bot), no se inventa.
class _InfoSection extends StatelessWidget {
  const _InfoSection({
    required this.album,
    required this.artist,
    required this.firstTrack,
    required this.qualityLabel,
  });

  final MediaItem album;
  final String artist;
  final MediaItem firstTrack;
  final String? qualityLabel;

  static String _durationLabel(int? durationMs) {
    if (durationMs == null || durationMs <= 0) return '—';
    final totalSeconds = durationMs ~/ 1000;
    final minutes = totalSeconds ~/ 60;
    final seconds = totalSeconds % 60;
    return '$minutes:${seconds.toString().padLeft(2, '0')}';
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final rows = <(String, String)>[
      (context.s.trackName, firstTrack.title),
      (context.s.artist, artist),
      (context.s.album, album.title),
      (context.s.duration, _durationLabel(firstTrack.durationMs)),
      (context.s.quality, qualityLabel ?? '—'),
    ];
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 20),
      child: Column(
        children: <Widget>[
          for (var i = 0; i < rows.length; i++) ...<Widget>[
            if (i > 0)
              Divider(
                height: 1,
                color: theme.colorScheme.outlineVariant.withValues(alpha: 0.5),
              ),
            Padding(
              padding: const EdgeInsets.symmetric(vertical: 12),
              child: Row(
                children: <Widget>[
                  Expanded(
                    child: Text(
                      rows[i].$1,
                      style: theme.textTheme.bodyMedium?.copyWith(
                        color: theme.colorScheme.onSurfaceVariant,
                      ),
                    ),
                  ),
                  Expanded(
                    child: Text(
                      rows[i].$2,
                      textAlign: TextAlign.right,
                      maxLines: 2,
                      overflow: TextOverflow.ellipsis,
                      style: theme.textTheme.bodyMedium,
                    ),
                  ),
                ],
              ),
            ),
          ],
        ],
      ),
    );
  }
}

/// Una sugerencia (autoplay real del host): portada 48 radio 8,
/// título 16, artista 14 tenue. Tap suena con la lista de
/// sugerencias como cola.
class _SuggestedRow extends StatelessWidget {
  const _SuggestedRow({super.key, required this.item, required this.onTap});

  final MediaItem item;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Material(
      color: Colors.transparent,
      child: InkWell(
        onTap: () {
          HapticFeedback.selectionClick();
          onTap();
        },
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 6),
          child: Row(
            children: <Widget>[
              RepaintBoundary(
                child: ClipRRect(
                  borderRadius: BorderRadius.circular(8),
                  child: Container(
                    width: 48,
                    height: 48,
                    color: theme.colorScheme.surfaceContainerHigh,
                    child: item.thumbnailUrl != null
                        ? Image.network(
                            item.thumbnailUrl!,
                            fit: BoxFit.cover,
                            errorBuilder: (_, _, _) => Icon(
                              Icons.music_note,
                              color: theme.colorScheme.onSurfaceVariant,
                            ),
                          )
                        : Icon(
                            Icons.music_note,
                            color: theme.colorScheme.onSurfaceVariant,
                          ),
                  ),
                ),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Text(
                      item.title,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(fontSize: 16),
                    ),
                    Text(
                      item.channel,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: TextStyle(
                        fontSize: 14,
                        color: theme.colorScheme.onSurfaceVariant,
                      ),
                    ),
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
