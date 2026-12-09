import 'dart:async';

import 'package:flutter/cupertino.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/models/media.dart';
import '../../core/providers/providers.dart';
import '../../core/theme/mornye_motion.dart';
import '../../core/theme/mornye_tokens.dart';
import '../../widgets/mornye_sheet.dart';
import 'artwork_mesh.dart';
import 'synced_lyrics_view.dart';
import 'thin_slider.dart';
import 'up_next_sheet.dart';

/// Reproductor completo — PORT FIEL de Mornye, fase 3.3.
///
/// La fusión BitChord+Mornye de la 3.1 se fue: esto es el reproductor
/// de Mornye (`now_playing_screen.dart`, `mornye_player_layout.dart`,
/// `player_playback_controls.dart`, `player_lyrics.dart`,
/// `mornye_player_actions_sheet.dart`, `mornye_player_queue.dart`,
/// `now_playing_route.dart`, `app_motion.dart`), con sus valores
/// exactos, sobre NUESTRO motor (canales del host).
///
/// * Fondo: degradado Mornye de dos tonos apagados del color fuente
///   de la portada, el mismo en las tres páginas.
/// * Arriba: tirador centrado 36×5 blanco 0.40 (el minimizar de
///   Mornye es ese tirador, no un chevron).
/// * Páginas **0 = portada, 1 = letra, 2 = Up Next** (Mornye). La
///   portada hace morph al header compacto de 72 dp con el panel
///   motion (standard 350/0): título 20→18, artista 18→16, estrella
///   24→28 dp. Sin puntos indicadores.
/// * Portada radio **12**, escala **0.73 al pausar** (panel motion);
///   0.94 es solo el crecimiento de una portada nueva en crossfade.
///   Hero `'now-playing-artwork'` compartido con la pastilla.
/// * Título **20 w600 lineHeight 1.2** con marquee, artista **18
///   alfa 0.72**, tira de la línea que suena debajo (tap → letra),
///   estrella + ⋯ (48 dp, icono 24; compacto 28) a la derecha.
/// * Seek: Slider track **4 dp**, perilla **10 dp**, overlay **24 dp**,
///   activo onSurface, inactivo 0.18; tiempos bodySmall
///   onSurfaceVariant levantados **-12 dp**, pastilla de formato
///   entre ellos.
/// * Transporte: spaceEvenly, padding 32: shuffle/repeat como botones
///   de modo (icono **20 dp**, seleccionado → fondo blanco 0.18),
///   saltos **40 dp** (`backward_fill`/`forward_fill`), play **60 dp**
///   sonando / **54 dp** en pausa con objetivo táctil de **68 dp** y
///   háptico fuerte.
/// * Volumen: alto **44 dp**, pista 6 dp, activo blanco 0.70,
///   inactivo 0.12, bocinas 16 dp alfa 0.54.
/// * Fila inferior 72% del ancho, spaceBetween: [letra] [salida]
///   [A continuación]; seleccionado → fondo blanco 0.16.
/// * Fila "Playing on" 36 dp solo si alto ≥ 720 dp: nombre real o
///   etiqueta de fuente — **nunca "Playing on Phone"** (el host no
///   expone la ruta de audio: el botón avisa con snackbar, fase 5).
/// * Cierre por arrastre (Mornye): se cierra si se baja más del
///   **30%** de la altura o la velocidad supera **1 altura/s**, con
///   landing 500 ms / 0.22 + dip de la pastilla.
/// * Auto-ocultado de controles a los **5 s** en letra/cola.
/// * Menú ⋯ como hoja Mornye (`showMornyeSheet`, vidrio real, entrada
///   slow 500 ms / salida fast 250 ms), filas `MornyeMenuRow` 44 dp
///   con háptico ligero, en el orden de Mornye y solo con acciones
///   reales. Nada de `PopupMenuButton` ni `AlertDialog`.
/// * Se conserva: ruta `/player` (500 ms / 300 ms), Tempo y Sleep
///   timer reales, pastilla de formato solo para audio local, y los
///   avisos honestos con snackbar.
enum PlayerPanel { cover, lyrics, queue }

class PlayerScreen extends ConsumerStatefulWidget {
  const PlayerScreen({super.key});

  @override
  ConsumerState<PlayerScreen> createState() => _PlayerScreenState();
}

class _PlayerScreenState extends ConsumerState<PlayerScreen>
    with SingleTickerProviderStateMixin {
  late final PageController _pageController;
  late final AnimationController _dragAnim;
  late final AnimationController _playIconAnim;

  /// Progreso de página 0..2 (el dedo lo mueve por frames; los
  /// estados redondeados van por `_page`).
  final ValueNotifier<double> _pageProgress = ValueNotifier<double>(0);
  double _page = 0;
  bool _artistsExpanded = false;
  bool _seeking = false;
  double _seekValue = 0;
  bool _showVolume = true;
  Timer? _sleepTimer;
  int? _sleepMinutes;

  /// Controles visibles (auto-ocultado a los 5 s en letra/cola, Mornye).
  bool _controlsVisible = true;
  Timer? _idleTimer;

  Color? _sourceColor;
  String? _sourceColorUrl;

  @override
  void initState() {
    super.initState();
    _pageController = PageController();
    _dragAnim = AnimationController.unbounded(vsync: this);
    _playIconAnim = AnimationController(
      vsync: this,
      duration: const Duration(milliseconds: 300),
    );
    final initial = ref.read(playerStateProvider);
    _playIconAnim.value = initial.isPlaying && !initial.isSeeking ? 1 : 0;
    _pageController.addListener(() {
      final page = _pageController.page;
      if (page == null) return;
      _pageProgress.value = page;
      final rounded = page.roundToDouble();
      if (rounded != _page) {
        setState(() => _page = rounded);
        _resetIdleTimer();
      }
    });
  }

  @override
  void dispose() {
    _pageController.dispose();
    _dragAnim.dispose();
    _playIconAnim.dispose();
    _pageProgress.dispose();
    _sleepTimer?.cancel();
    _idleTimer?.cancel();
    super.dispose();
  }

  void _minimize() {
    ref.read(landingDipProvider.notifier).trigger();
    Navigator.of(context).pop();
  }

  void _goToPage(PlayerPanel panel) {
    final motion = MornyeMotion.panelMotion;
    _pageController.animateToPage(
      panel.index,
      duration: motion.duration,
      curve: motion.curve,
    );
  }

  String _formatDuration(int ms) {
    final totalSeconds = ms ~/ 1000;
    final minutes = totalSeconds ~/ 60;
    final seconds = totalSeconds % 60;
    return '$minutes:${seconds.toString().padLeft(2, '0')}';
  }

  /// Auto-ocultado de controles a los 5 s (Mornye
  /// `PlayerControlsIdleHide`): fade con panel motion; al tocar
  /// vuelve y el temporizador reinicia. No se oculta en la portada
  /// ni mientras se arrastra el scrubber.
  void _resetIdleTimer() {
    _idleTimer?.cancel();
    if (!_controlsVisible) setState(() => _controlsVisible = true);
    if (_page < 0.5 || _seeking) return;
    _idleTimer = Timer(MornyePlayer.idleHideDelay, () {
      if (!mounted) return;
      setState(() => _controlsVisible = false);
    });
  }

  void _updateSourceColor(String? thumbnailUrl) {
    if (thumbnailUrl == _sourceColorUrl) return;
    _sourceColorUrl = thumbnailUrl;
    if (thumbnailUrl == null || thumbnailUrl.isEmpty) {
      if (_sourceColor != null) setState(() => _sourceColor = null);
      return;
    }
    CoverPalette.averageColor(thumbnailUrl).then((color) {
      if (!mounted || _sourceColorUrl != thumbnailUrl) return;
      setState(() => _sourceColor = color);
    });
  }

  void _setSleepTimer(int? minutes) {
    _sleepTimer?.cancel();
    setState(() => _sleepMinutes = minutes);
    if (minutes == null) return;
    _sleepTimer = Timer(Duration(minutes: minutes), () {
      ref.read(hostChannelProvider).stopPlayback();
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Temporizador: reproducción detenida')),
      );
      setState(() => _sleepMinutes = null);
    });
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text('Temporizador activado: $minutes min')),
    );
  }

  @override
  Widget build(BuildContext context) {
    final player = ref.watch(playerStateProvider);
    final screenSize = MediaQuery.sizeOf(context);
    final isLandscape = screenSize.width > screenSize.height;

    // Icono play-pausa: reacciona a cada estado que llega del host.
    ref.listen(playerStateProvider, (previous, next) {
      if (next.isPlaying && !next.isSeeking) {
        _playIconAnim.forward();
      } else {
        _playIconAnim.reverse();
      }
    });
    _updateSourceColor(player.thumbnailUrl);

    final lyricsAsync = ref.watch(
      lyricsProvider((
        videoId: player.videoId,
        title: player.title ?? '',
        artist: player.channel ?? '',
        durationMs: player.durationMs,
      )),
    );
    final lyrics = lyricsAsync.value;

    return Theme(
      data: PocoyiTheme.dark,
      child: Listener(
        // Cualquier toque reinicia el temporizador de auto-ocultado.
        onPointerDown: (_) => _resetIdleTimer(),
        child: AnimatedBuilder(
          animation: _dragAnim,
          builder: (context, child) {
            return Transform.translate(
              offset: Offset(0, _dragAnim.value),
              child: Opacity(
                opacity: (1 - _dragAnim.value / 600).clamp(0.0, 1.0),
                child: child,
              ),
            );
          },
          child: Scaffold(
            backgroundColor: Colors.transparent,
            body: Stack(
              children: <Widget>[
                Positioned.fill(
                  child: MornyePlayerBackground(sourceColor: _sourceColor),
                ),
                SafeArea(
                  child: Column(
                    children: <Widget>[
                      _buildHandleRow(),
                      Expanded(
                        child: isLandscape
                            ? _buildLandscapeBody(player: player)
                            : _buildPortraitStage(
                                player: player,
                                lyrics: lyrics,
                              ),
                      ),
                      _buildBottomCluster(player: player),
                    ],
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }

  /// Tirador centrado 36×5 blanco 0.40 (Mornye: el título del AppBar
  /// es este tirador). El arrastre vertical aquí cierra con landing.
  Widget _buildHandleRow() {
    return GestureDetector(
      behavior: HitTestBehavior.opaque,
      onVerticalDragUpdate: (details) {
        _dragAnim.value = (_dragAnim.value + details.delta.dy).clamp(
          0.0,
          600.0,
        );
      },
      onVerticalDragEnd: (details) => _endDrag(details.primaryVelocity ?? 0),
      child: SizedBox(
        height: 56,
        child: Center(
          child: IconButton(
            tooltip: 'Minimizar',
            onPressed: _minimize,
            icon: Container(
              width: 36,
              height: 5,
              decoration: BoxDecoration(
                color: Colors.white.withValues(alpha: 0.40),
                borderRadius: BorderRadius.circular(3),
              ),
            ),
          ),
        ),
      ),
    );
  }

  void _endDrag(double velocity) {
    // Mornye (`now_playing_route.dart:602`): se cierra si la velocidad
    // hacia abajo supera 1 altura de pantalla por segundo, o si se
    // soltó habiendo bajado más del 30% (value < 0.7).
    final height = MediaQuery.sizeOf(context).height;
    final progress = _dragAnim.value / height;
    final velocityHeights = velocity / height;
    if (progress > MornyePlayer.dismissProgress ||
        velocityHeights > MornyePlayer.dismissVelocity) {
      _minimize();
    } else {
      _dragAnim.animateWith(
        MornyeMotion.spring(
          spring: MornyeSprings.landing,
          from: _dragAnim.value,
          to: 0,
          velocity: velocity,
        ),
      );
    }
  }

  /// Escenario portrait: la portada hace morph al header compacto
  /// con el progreso de página (panel motion), y el panel de letra o
  /// cola entra con fade + slide 0.035 (Mornye `mornye_player_layout`
  /// + `AnimatedSwitcher` del panel).
  Widget _buildPortraitStage({
    required PlayerState player,
    required LyricsResult? lyrics,
  }) {
    return LayoutBuilder(
      builder: (context, constraints) {
        final width = constraints.maxWidth;
        final height = constraints.maxHeight;
        final coverMax = MediaQuery.sizeOf(context).shortestSide >= 600
            ? MornyePlayer.coverMaxLarge
            : MornyePlayer.coverMaxPhone;
        final coverSize = (width - 48).clamp(
          0.0,
          (height - 8).clamp(0.0, coverMax),
        );
        final fullRect = Rect.fromLTWH(
          (width - coverSize) / 2,
          ((height - 116 - coverSize) / 2).clamp(8.0, height),
          coverSize,
          coverSize,
        );
        const compactRect = Rect.fromLTWH(
          MornyePlayer.contentInset,
          8,
          MornyePlayer.compactCover,
          MornyePlayer.compactCover,
        );
        return ValueListenableBuilder<double>(
          valueListenable: _pageProgress,
          builder: (context, progress, _) {
            // p = 0 en portada, 1 en letra/cola.
            final p = progress.clamp(0.0, 1.0);
            final coverRect = Rect.lerp(fullRect, compactRect, p)!;
            return Stack(
              clipBehavior: Clip.none,
              children: <Widget>[
                // Panel de letra / cola (debajo del header compacto).
                // Las dos páginas viven montadas y hacen crossfade con
                // el progreso: cambiar de letra a cola no desmonta la
                // letra (su timer y su scroll sobreviven).
                Positioned(
                  left: 0,
                  right: 0,
                  top: 8 + MornyePlayer.compactCover + 16,
                  bottom: 0,
                  child: IgnorePointer(
                    ignoring: p < 0.5,
                    child: Opacity(
                      opacity: p,
                      child: Transform.translate(
                        offset: Offset(0, 24 * (1 - p)),
                        child: Stack(
                          children: <Widget>[
                            Opacity(
                              opacity: 1 - (p - 1).clamp(0.0, 1.0),
                              child: IgnorePointer(
                                ignoring: p >= 1.5,
                                child: SyncedLyricsView(
                                  videoId: player.videoId,
                                  title: player.title ?? '',
                                  artist: player.channel ?? '',
                                  durationMs: player.durationMs,
                                ),
                              ),
                            ),
                            Opacity(
                              opacity: (p - 1).clamp(0.0, 1.0),
                              child: IgnorePointer(
                                ignoring: p < 1.5,
                                child: UpNextPage(
                                  player: player,
                                  onPlayAt: (index) => ref
                                      .read(hostChannelProvider)
                                      .playAt(index),
                                ),
                              ),
                            ),
                          ],
                        ),
                      ),
                    ),
                  ),
                ),
                // Portada con morph + escala 0.73 al pausar.
                Positioned.fromRect(
                  rect: coverRect,
                  child: GestureDetector(
                    onVerticalDragUpdate: (details) {
                      _dragAnim.value = (_dragAnim.value + details.delta.dy)
                          .clamp(0.0, 600.0);
                    },
                    onVerticalDragEnd: (details) =>
                        _endDrag(details.primaryVelocity ?? 0),
                    child: Hero(
                      tag: 'now-playing-artwork',
                      child: TweenAnimationBuilder<double>(
                        tween: Tween(
                          end: player.isPlaying
                              ? 1.0
                              : MornyePlayer.coverPausedScale,
                        ),
                        duration: MornyeMotion.panelMotion.duration,
                        curve: MornyeMotion.panelMotion.curve,
                        builder: (context, scale, child) {
                          return Transform.scale(scale: scale, child: child);
                        },
                        child: DecoratedBox(
                          decoration: BoxDecoration(
                            borderRadius: BorderRadius.circular(
                              MornyePlayer.coverRadius,
                            ),
                            boxShadow: const <BoxShadow>[
                              BoxShadow(
                                color: Colors.black38,
                                blurRadius: 24,
                                offset: Offset(0, 8),
                              ),
                            ],
                          ),
                          child: ClipRRect(
                            borderRadius: BorderRadius.circular(
                              MornyePlayer.coverRadius,
                            ),
                            child: Container(
                              color: PocoyiColors.darkSurfaceVariant,
                              child: player.thumbnailUrl != null
                                  ? Image.network(
                                      player.thumbnailUrl!,
                                      fit: BoxFit.cover,
                                    )
                                  : const Icon(Icons.music_note, size: 96),
                            ),
                          ),
                        ),
                      ),
                    ),
                  ),
                ),
                // Header (título + estrella + ⋯): abajo de la portada
                // en p=0 (left 28), junto al header compacto en p=1
                // (left 28 + 72 + 12 = 120); la tira de letra se
                // desvanece al abrir el panel.
                Positioned(
                  left:
                      28 +
                      (MornyePlayer.contentInset +
                              MornyePlayer.compactCover +
                              12 -
                              28) *
                          p,
                  right: 28,
                  top: fullRect.bottom + 20 + (20 - (fullRect.bottom + 20)) * p,
                  child: _buildHeader(
                    player: player,
                    lyrics: lyrics,
                    progress: p,
                  ),
                ),
              ],
            );
          },
        );
      },
    );
  }

  /// Apaisado: dos columnas (portada + header 0.45 / letra o cola
  /// 0.55). La pestaña vive en el estado, no en la orientación: al
  /// rotar se conserva.
  Widget _buildLandscapeBody({required PlayerState player}) {
    final screenSize = MediaQuery.sizeOf(context);
    final coverSize = (screenSize.height * 0.52).clamp(0.0, 300.0);
    return Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Expanded(
          flex: 45,
          child: SingleChildScrollView(
            physics: const NeverScrollableScrollPhysics(),
            child: Column(
              children: <Widget>[
                const SizedBox(height: 4),
                Hero(
                  tag: 'now-playing-artwork',
                  child: TweenAnimationBuilder<double>(
                    tween: Tween(
                      end: player.isPlaying
                          ? 1.0
                          : MornyePlayer.coverPausedScale,
                    ),
                    duration: MornyeMotion.panelMotion.duration,
                    curve: MornyeMotion.panelMotion.curve,
                    builder: (context, scale, child) {
                      return Transform.scale(scale: scale, child: child);
                    },
                    child: SizedBox(
                      width: coverSize,
                      height: coverSize,
                      child: ClipRRect(
                        borderRadius: BorderRadius.circular(
                          MornyePlayer.coverRadius,
                        ),
                        child: Container(
                          color: PocoyiColors.darkSurfaceVariant,
                          child: player.thumbnailUrl != null
                              ? Image.network(
                                  player.thumbnailUrl!,
                                  fit: BoxFit.cover,
                                )
                              : const Icon(Icons.music_note, size: 96),
                        ),
                      ),
                    ),
                  ),
                ),
                const SizedBox(height: 12),
                _buildHeader(player: player, lyrics: null, progress: 0),
              ],
            ),
          ),
        ),
        Expanded(
          flex: 55,
          // Las dos páginas viven montadas y hacen crossfade: cambiar
          // no desmonta la letra (su timer y su scroll sobreviven).
          child: Stack(
            children: <Widget>[
              Opacity(
                opacity: _page >= 0.5 && _page < 1.5 ? 1.0 : 0.0,
                child: IgnorePointer(
                  ignoring: _page < 0.5 || _page >= 1.5,
                  child: SyncedLyricsView(
                    videoId: player.videoId,
                    title: player.title ?? '',
                    artist: player.channel ?? '',
                    durationMs: player.durationMs,
                  ),
                ),
              ),
              Opacity(
                opacity: _page >= 1.5 ? 1.0 : 0.0,
                child: IgnorePointer(
                  ignoring: _page < 1.5,
                  child: UpNextPage(
                    player: player,
                    onPlayAt: (index) =>
                        ref.read(hostChannelProvider).playAt(index),
                  ),
                ),
              ),
            ],
          ),
        ),
      ],
    );
  }

  /// Header de la rola (Mornye `_trackHeaderBuilder`): título 20 w600
  /// lineHeight 1.2 con marquee, artista 18 alfa 0.72, tira de la
  /// línea que suena debajo, estrella + ⋯ (48 dp, icono 24; compacto
  /// 28) a la derecha. En compacto los tamaños bajan a 18/16.
  Widget _buildHeader({
    required PlayerState player,
    required LyricsResult? lyrics,
    required double progress,
  }) {
    final p = progress.clamp(0.0, 1.0);
    final titleSize =
        MornyePlayer.titleFontSize + (18 - MornyePlayer.titleFontSize) * p;
    final artistSize =
        MornyePlayer.artistFontSize + (16 - MornyePlayer.artistFontSize) * p;
    final iconSize = 24 + (MornyePlayer.compactIconSize - 24) * p;
    final messenger = ScaffoldMessenger.of(context);
    final channel = player.channel ?? '';
    final artists = channel
        .split(RegExp(r'\s*,\s*|\s+&\s+|\s+ft\.?\s+|\s+feat\.?\s+'))
        .where((a) => a.isNotEmpty)
        .toList();
    final multiArtist = artists.length > 1;
    final artistText = _artistsExpanded || !multiArtist
        ? channel
        : '${artists.first} …';
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      mainAxisSize: MainAxisSize.min,
      children: <Widget>[
        Row(
          crossAxisAlignment: CrossAxisAlignment.center,
          children: <Widget>[
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                mainAxisSize: MainAxisSize.min,
                children: <Widget>[
                  GestureDetector(
                    onTap: () => messenger.showSnackBar(
                      const SnackBar(content: Text('Aún no disponible')),
                    ),
                    child: _MarqueeText(
                      player.title ?? 'Sin pista',
                      style: Theme.of(context).textTheme.titleLarge?.copyWith(
                        fontSize: titleSize,
                        height: MornyePlayer.headerLineHeight,
                        fontWeight: FontWeight.w600,
                        color: Colors.white,
                      ),
                    ),
                  ),
                  const SizedBox(height: 2),
                  GestureDetector(
                    onTap: multiArtist
                        ? () => setState(
                            () => _artistsExpanded = !_artistsExpanded,
                          )
                        : null,
                    child: Text(
                      artistText,
                      maxLines: _artistsExpanded ? null : 1,
                      overflow: _artistsExpanded
                          ? TextOverflow.visible
                          : TextOverflow.ellipsis,
                      style: Theme.of(context).textTheme.bodyMedium?.copyWith(
                        fontSize: artistSize,
                        height: MornyePlayer.headerLineHeight,
                        color: Colors.white.withValues(
                          alpha: MornyePlayer.artistAlpha,
                        ),
                      ),
                    ),
                  ),
                  if (multiArtist)
                    GestureDetector(
                      onTap: () =>
                          setState(() => _artistsExpanded = !_artistsExpanded),
                      child: Padding(
                        padding: const EdgeInsets.only(top: 2),
                        child: Text(
                          _artistsExpanded ? 'Ver menos' : 'Ver más',
                          style: Theme.of(context).textTheme.bodySmall
                              ?.copyWith(
                                color: Theme.of(context).colorScheme.primary,
                              ),
                        ),
                      ),
                    ),
                ],
              ),
            ),
            const SizedBox(width: 8),
            // Estrella de favorito (Mornye `PlayerFavoriteSlot`).
            SizedBox.square(
              dimension: MornyePlayer.headerButtonSize,
              child: IconButton(
                iconSize: iconSize,
                color: Colors.white,
                tooltip: player.isLiked ? 'Quitar de favoritos' : 'Favorito',
                icon: Icon(
                  player.isLiked
                      ? CupertinoIcons.star_fill
                      : CupertinoIcons.star,
                ),
                onPressed: () {
                  HapticFeedback.lightImpact();
                  ref.read(hostChannelProvider).toggleLike();
                },
              ),
            ),
            // ⋯ más acciones (Mornye `MornyeMenuReturn` + menú).
            SizedBox.square(
              dimension: MornyePlayer.headerButtonSize,
              child: IconButton(
                iconSize: iconSize,
                color: Colors.white,
                tooltip: 'Más opciones',
                icon: const Icon(CupertinoIcons.ellipsis),
                onPressed: () => _showActionsSheet(context, player),
              ),
            ),
          ],
        ),
        // Tira de la línea que suena (Mornye `PlayerLyricPreview`):
        // se desvanece al abrir letra/cola.
        if (lyrics != null)
          Opacity(
            opacity: (1.0 - p * 2.5).clamp(0.0, 1.0),
            child: _LyricsStrip(
              lyrics: lyrics,
              positionMs: player.positionMs,
              onTap: () => _goToPage(PlayerPanel.lyrics),
            ),
          ),
      ],
    );
  }

  /// Cluster inferior (Mornye `PlayerPlaybackControls` + fila
  /// inferior de `now_playing_screen.dart`): seek + tiempos con
  /// pastilla, transporte, volumen, fila inferior y "Playing on".
  /// Se auto-oculta a los 5 s en letra/cola.
  Widget _buildBottomCluster({required PlayerState player}) {
    final host = ref.read(hostChannelProvider);
    final screenHeight = MediaQuery.sizeOf(context).height;
    final sliderValue = _seeking
        ? _seekValue
        : (player.durationMs > 0
              ? (player.positionMs / player.durationMs).clamp(0.0, 1.0)
              : 0.0);
    final remainingMs = (player.durationMs - player.positionMs).clamp(
      0,
      1 << 31,
    );
    final onLyricsPage = _page >= 0.5;
    final qualityLabel = player.formatInfo?.qualityLabel ?? '';
    final showTempoBadge = player.playbackSpeed != 1.0;
    final volumeGap = 8 + (screenHeight - 440).clamp(0.0, 24.0);
    final transportShift = ((volumeGap - 16) / 2).clamp(0.0, 8.0);

    return AnimatedOpacity(
      opacity: _controlsVisible || !onLyricsPage ? 1 : 0,
      duration: MornyeMotion.panelMotion.duration,
      child: AnimatedSlide(
        offset: _controlsVisible || !onLyricsPage
            ? Offset.zero
            : const Offset(0, 0.2),
        duration: MornyeMotion.panelMotion.duration,
        curve: MornyeMotion.panelMotion.curve,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            // Seek + tiempos con pastilla de formato.
            Padding(
              padding: const EdgeInsets.symmetric(
                horizontal: MornyePlayer.timelinePadding,
              ),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: <Widget>[
                  MornyeSeekSlider(
                    value: sliderValue,
                    onChangeStart: (_) {
                      if (!_seeking) setState(() => _seeking = true);
                    },
                    onChanged: (value) => setState(() => _seekValue = value),
                    onChangeEnd: (value) {
                      setState(() => _seeking = false);
                      host.seekTo((value * player.durationMs).toInt());
                    },
                  ),
                  // Tiempos levantados -12 dp bajo la pista, con la
                  // pastilla de formato en el centro.
                  Transform.translate(
                    offset: const Offset(0, -MornyePlayer.timelineLineLift),
                    child: Padding(
                      padding: const EdgeInsets.symmetric(horizontal: 8),
                      child: Row(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: <Widget>[
                          Text(
                            _formatDuration(
                              _seeking
                                  ? (_seekValue * player.durationMs).toInt()
                                  : player.positionMs,
                            ),
                            style: Theme.of(context).textTheme.bodySmall
                                ?.copyWith(
                                  color: Theme.of(context)
                                      .colorScheme
                                      .onSurfaceVariant,
                                ),
                          ),
                          Expanded(
                            child: Center(
                              child: player.isSeeking
                                  ? const SizedBox(
                                      width: 14,
                                      height: 14,
                                      child: CircularProgressIndicator(
                                        strokeWidth: 2,
                                        color: Colors.white,
                                      ),
                                    )
                                  : Row(
                                      mainAxisSize: MainAxisSize.min,
                                      children: <Widget>[
                                        if (qualityLabel.isNotEmpty)
                                          _QualityBadge(label: qualityLabel),
                                        if (showTempoBadge) ...<Widget>[
                                          if (qualityLabel.isNotEmpty)
                                            const SizedBox(width: 6),
                                          _TempoBadge(
                                            speed: player.playbackSpeed,
                                          ),
                                        ],
                                      ],
                                    ),
                            ),
                          ),
                          Text(
                            '-${_formatDuration(remainingMs)}',
                            style: Theme.of(context).textTheme.bodySmall
                                ?.copyWith(
                                  color: Theme.of(context)
                                      .colorScheme
                                      .onSurfaceVariant,
                                ),
                          ),
                        ],
                      ),
                    ),
                  ),
                ],
              ),
            ),
            // Transporte: spaceEvenly, padding 32; shuffle/repeat en
            // los extremos (Mornye los lleva en la cola del transporte
            // en teléfono), saltos 40, play 60/54 con objetivo 68.
            Padding(
              padding: const EdgeInsets.symmetric(
                horizontal: MornyePlayer.transportPaddingH,
              ),
              child: Row(
                mainAxisAlignment: MainAxisAlignment.spaceEvenly,
                crossAxisAlignment: CrossAxisAlignment.center,
                children: <Widget>[
                  _ModeButton(
                    icon: Icons.shuffle,
                    selected: player.shuffle,
                    tooltip: player.shuffle
                        ? 'Aleatorio activado'
                        : 'Aleatorio desactivado',
                    onPressed: () {
                      HapticFeedback.lightImpact();
                      host.toggleShuffle();
                    },
                  ),
                  _TransportButton(
                    icon: CupertinoIcons.backward_fill,
                    iconSize: MornyePlayer.skipIconSize,
                    tooltip: 'Anterior',
                    onPressed: () {
                      HapticFeedback.lightImpact();
                      host.previous();
                    },
                  ),
                  SizedBox(
                    width: MornyePlayer.playTouchTarget,
                    height: MornyePlayer.playTouchTarget,
                    child: Center(
                      child: player.isLoadingStream
                          ? const SizedBox(
                              width: 38,
                              height: 38,
                              child: CircularProgressIndicator(
                                strokeWidth: 3,
                                color: Colors.white,
                              ),
                            )
                          : IconButton(
                              iconSize: player.isPlaying
                                  ? MornyePlayer.playIconPlaying
                                  : MornyePlayer.playIconPaused,
                              padding: EdgeInsets.all(
                                (MornyePlayer.playTouchTarget -
                                        (player.isPlaying
                                            ? MornyePlayer.playIconPlaying
                                            : MornyePlayer.playIconPaused)) /
                                    2,
                              ),
                              constraints: const BoxConstraints(
                                minWidth: MornyePlayer.playTouchTarget,
                                minHeight: MornyePlayer.playTouchTarget,
                              ),
                              icon: AnimatedIcon(
                                icon: AnimatedIcons.play_pause,
                                progress: _playIconAnim,
                                color: Colors.white,
                              ),
                              onPressed: () {
                                HapticFeedback.heavyImpact();
                                host.togglePlay();
                              },
                              tooltip: player.isPlaying
                                  ? 'Pausar'
                                  : 'Reproducir',
                            ),
                    ),
                  ),
                  _TransportButton(
                    icon: CupertinoIcons.forward_fill,
                    iconSize: MornyePlayer.skipIconSize,
                    tooltip: 'Siguiente',
                    onPressed: () {
                      HapticFeedback.lightImpact();
                      host.next();
                    },
                  ),
                  _ModeButton(
                    icon: player.repeatMode == 2
                        ? CupertinoIcons.repeat_1
                        : Icons.repeat,
                    selected: player.repeatMode != 0,
                    tooltip: switch (player.repeatMode) {
                      1 => 'Repetir todo',
                      2 => 'Repetir una',
                      _ => 'Sin repetir',
                    },
                    onPressed: () {
                      HapticFeedback.lightImpact();
                      host.cycleRepeatMode();
                    },
                  ),
                ],
              ),
            ),
            // Volumen del reproductor (Mornye).
            if (_showVolume) ...<Widget>[
              SizedBox(
                height:
                    volumeGap - transportShift + MornyePlayer.controlsHeadroom,
              ),
              Padding(
                padding: const EdgeInsets.symmetric(
                  horizontal: MornyePlayer.timelinePadding,
                ),
                child: MornyeVolumeSlider(
                  value: player.volume.clamp(0.0, 1.0),
                  onChanged: (value) => host.setVolume(value),
                ),
              ),
              const SizedBox(height: 4),
            ] else
              const SizedBox(height: 8),
            // Fila inferior 72% del ancho: [letra] [salida] [cola].
            FractionallySizedBox(
              widthFactor: MornyePlayer.bottomRowWidthFactor,
              child: Row(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: <Widget>[
                  IconButton(
                    tooltip: _page >= 0.5 && _page < 1.5
                        ? 'Volver al reproductor'
                        : 'Letra',
                    color: Colors.white,
                    style: IconButton.styleFrom(
                      backgroundColor: _page >= 0.5 && _page < 1.5
                          ? Colors.white.withValues(alpha: 0.16)
                          : Colors.transparent,
                    ),
                    icon: const Icon(CupertinoIcons.quote_bubble),
                    onPressed: () => _goToPage(
                      _page >= 0.5 && _page < 1.5
                          ? PlayerPanel.cover
                          : PlayerPanel.lyrics,
                    ),
                  ),
                  IconButton(
                    tooltip: 'Salida de audio',
                    color: Colors.white,
                    icon: const Icon(Icons.speaker_outlined),
                    onPressed: () {
                      ScaffoldMessenger.of(context).showSnackBar(
                        const SnackBar(
                          content: Text(
                            'La salida de audio llega en fase 5: '
                            'el host aún no expone la ruta de audio',
                          ),
                        ),
                      );
                    },
                  ),
                  IconButton(
                    tooltip: 'A continuación',
                    color: Colors.white,
                    style: IconButton.styleFrom(
                      backgroundColor: _page >= 1.5
                          ? Colors.white.withValues(alpha: 0.16)
                          : Colors.transparent,
                    ),
                    icon: const Icon(CupertinoIcons.list_bullet),
                    onPressed: () => _goToPage(
                      _page >= 1.5 ? PlayerPanel.cover : PlayerPanel.queue,
                    ),
                  ),
                ],
              ),
            ),
            // Fila "Playing on" reservada (36 dp, solo si alto ≥ 720
            // dp): nombre real o etiqueta de fuente; nunca
            // "Playing on Phone".
            if (screenHeight >= MornyePlayer.playingOnMinHeight)
              SizedBox(
                height: MornyePlayer.playingOnRowHeight,
                child: Row(
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: <Widget>[
                    Icon(
                      Icons.music_note,
                      size: 13,
                      color: Colors.white.withValues(alpha: 0.55),
                    ),
                    const SizedBox(width: 5),
                    Text(
                      _sourceLabel(player),
                      style: Theme.of(context).textTheme.labelMedium
                          ?.copyWith(fontWeight: FontWeight.w600),
                    ),
                  ],
                ),
              ),
          ],
        ),
      ),
    );
  }

  /// Etiqueta de fuente (Mornye `PlaybackSourceLabel` como `idle`):
  /// "YouTube Music" en streams, "Archivo local" en locales.
  String _sourceLabel(PlayerState player) {
    if (player.videoId.isEmpty || player.videoId.startsWith('local:')) {
      return 'Archivo local';
    }
    return 'YouTube Music';
  }

  /// Menú ⋯ como hoja Mornye (`showMornyeSheet`, vidrio real,
  /// surfaceEntrance: entra slow 500 ms / sale fast 250 ms), filas
  /// `MornyeMenuRow` 44 dp con háptico ligero, en el orden de Mornye
  /// (`MornyePlayerActionsSheet`) y solo con acciones reales: lo no
  /// construido avisa con snackbar honesto, nunca finge la función.
  void _showActionsSheet(BuildContext context, PlayerState player) {
    final host = ref.read(hostChannelProvider);
    showMornyeSheet<void>(
      context,
      glassEnabled: ref.read(glassActuallyEnabledProvider),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          const MornyeSheetHandle(),
          const SizedBox(height: 8),
          MornyeMenuRow(
            icon: player.isLiked
                ? CupertinoIcons.star_fill
                : CupertinoIcons.star,
            label: player.isLiked ? 'Quitar de favoritos' : 'Favorito',
            selected: player.isLiked,
            onTap: () {
              Navigator.of(context).pop();
              host.toggleLike();
            },
          ),
          MornyeMenuRow(
            icon: CupertinoIcons.share_solid,
            label: 'Compartir',
            onTap: () {
              Navigator.of(context).pop();
              final link = player.videoId.isNotEmpty
                  ? 'https://music.youtube.com/watch?v=${player.videoId}'
                  : '${player.title ?? ''} - ${player.channel ?? ''}';
              Clipboard.setData(ClipboardData(text: link));
              ScaffoldMessenger.of(
                context,
              ).showSnackBar(const SnackBar(content: Text('Enlace copiado')));
            },
          ),
          const _MenuDivider(),
          MornyeMenuRow(
            icon: CupertinoIcons.text_badge_plus,
            label: 'Añadir a lista',
            onTap: () {
              Navigator.of(context).pop();
              ScaffoldMessenger.of(context).showSnackBar(
                const SnackBar(content: Text('Las listas llegan en fase 6')),
              );
            },
          ),
          const _MenuDivider(),
          MornyeMenuRow(
            icon: CupertinoIcons.square_stack,
            label: 'Ir al álbum',
            onTap: () {
              Navigator.of(context).pop();
              ScaffoldMessenger.of(context).showSnackBar(
                const SnackBar(content: Text('Aún no disponible')),
              );
            },
          ),
          MornyeMenuRow(
            icon: CupertinoIcons.mic,
            label: 'Ir a artista',
            onTap: () {
              Navigator.of(context).pop();
              ScaffoldMessenger.of(context).showSnackBar(
                const SnackBar(content: Text('Aún no disponible')),
              );
            },
          ),
          MornyeMenuRow(
            icon: CupertinoIcons.info,
            label: 'Detalles',
            onTap: () {
              Navigator.of(context).pop();
              _showDetails(context, player);
            },
          ),
          MornyeMenuRow(
            icon: CupertinoIcons.quote_bubble,
            label: 'Share lyrics',
            onTap: () {
              Navigator.of(context).pop();
              _shareLyrics(context, player);
            },
          ),
          const _MenuDivider(),
          MornyeMenuRow(
            icon: CupertinoIcons.slider_horizontal_3,
            label: 'Equalizer',
            onTap: () {
              Navigator.of(context).pop();
              ScaffoldMessenger.of(context).showSnackBar(
                const SnackBar(content: Text('El ecualizador llega en fase 6')),
              );
            },
          ),
          MornyeMenuRow(
            icon: CupertinoIcons.gauge,
            label: 'Tempo',
            subtitle: '${player.playbackSpeed}×',
            onTap: () {
              Navigator.of(context).pop();
              _showTempoMenu(context, player);
            },
          ),
          MornyeMenuRow(
            icon: _showVolume
                ? CupertinoIcons.speaker_slash
                : CupertinoIcons.speaker_2,
            label: _showVolume ? 'Ocultar volumen' : 'Mostrar volumen',
            onTap: () {
              Navigator.of(context).pop();
              setState(() => _showVolume = !_showVolume);
            },
          ),
          MornyeMenuRow(
            icon: CupertinoIcons.moon_zzz,
            label: 'Sleep timer',
            subtitle: _sleepMinutes == null ? null : '$_sleepMinutes min',
            onTap: () {
              Navigator.of(context).pop();
              _showSleepMenu(context);
            },
          ),
        ],
      ),
    );
  }

  void _shareLyrics(BuildContext context, PlayerState player) {
    final messenger = ScaffoldMessenger.of(context);
    final lyrics = ref
        .read(
          lyricsProvider((
            videoId: player.videoId,
            title: player.title ?? '',
            artist: player.channel ?? '',
            durationMs: player.durationMs,
          )),
        )
        .value;
    if (lyrics == null || lyrics.lines.isEmpty) {
      messenger.showSnackBar(const SnackBar(content: Text('Sin letra')));
      return;
    }
    final text = lyrics.lines.map((l) => l.text).join('\n');
    Clipboard.setData(ClipboardData(text: text));
    messenger.showSnackBar(const SnackBar(content: Text('Letra copiada')));
  }

  Future<void> _showTempoMenu(BuildContext context, PlayerState player) async {
    final host = ref.read(hostChannelProvider);
    const speeds = <double>[0.5, 0.75, 1.0, 1.25, 1.5, 2.0];
    await showMornyeSheet<void>(
      context,
      glassEnabled: ref.read(glassActuallyEnabledProvider),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          const MornyeSheetHandle(),
          const SizedBox(height: 8),
          for (final speed in speeds)
            MornyeMenuRow(
              icon: CupertinoIcons.gauge,
              label: '$speed×',
              selected: player.playbackSpeed == speed,
              onTap: () {
                Navigator.of(context).pop();
                host.setPlaybackSpeed(speed);
              },
            ),
        ],
      ),
    );
  }

  Future<void> _showSleepMenu(BuildContext context) async {
    const options = <int?>[null, 15, 30, 60];
    await showMornyeSheet<void>(
      context,
      glassEnabled: ref.read(glassActuallyEnabledProvider),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          const MornyeSheetHandle(),
          const SizedBox(height: 8),
          for (final minutes in options)
            MornyeMenuRow(
              icon: CupertinoIcons.moon_zzz,
              label: minutes == null ? 'Apagado' : '$minutes minutos',
              selected: _sleepMinutes == minutes,
              onTap: () {
                Navigator.of(context).pop();
                _setSleepTimer(minutes);
              },
            ),
        ],
      ),
    );
  }

  void _showDetails(BuildContext context, PlayerState player) {
    showMornyeSheet<void>(
      context,
      glassEnabled: ref.read(glassActuallyEnabledProvider),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          const MornyeSheetHandle(),
          const SizedBox(height: 8),
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 4),
            child: Text(
              'Detalles',
              style: Theme.of(context).textTheme.titleLarge
                  ?.copyWith(fontWeight: FontWeight.w600),
            ),
          ),
          _DetailRow('Título', player.title ?? '—'),
          _DetailRow('Artista', player.channel ?? '—'),
          _DetailRow('Duración', _formatDuration(player.durationMs)),
          _DetailRow('Formato', player.formatInfo?.qualityLabel ?? 'Stream'),
          const SizedBox(height: 8),
        ],
      ),
    );
  }
}

/// Separador entre grupos del menú (Mornye `MornyeContextMenu`).
class _MenuDivider extends StatelessWidget {
  const _MenuDivider();

  @override
  Widget build(BuildContext context) {
    return Divider(
      height: 1,
      thickness: 1,
      color: Colors.white.withValues(alpha: 0.12),
      indent: 16,
      endIndent: 16,
    );
  }
}

/// Botón de modo del transporte (Mornye `PlayerPlaybackModeButton`):
/// icono 20 dp, seleccionado → fondo blanco 0.18.
class _ModeButton extends StatelessWidget {
  const _ModeButton({
    required this.icon,
    required this.selected,
    required this.tooltip,
    required this.onPressed,
  });

  final IconData icon;
  final bool selected;
  final String tooltip;
  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) {
    return Semantics(
      toggled: selected,
      child: IconButton(
        iconSize: MornyePlayer.modeIconSize,
        color: Colors.white,
        tooltip: tooltip,
        style: IconButton.styleFrom(
          backgroundColor: selected
              ? Colors.white.withValues(alpha: 0.18)
              : Colors.transparent,
        ),
        icon: Icon(icon),
        onPressed: onPressed,
      ),
    );
  }
}

/// Salto anterior/siguiente (Mornye `MornyePlaybackButton`).
class _TransportButton extends StatelessWidget {
  const _TransportButton({
    required this.icon,
    required this.iconSize,
    required this.tooltip,
    required this.onPressed,
  });

  final IconData icon;
  final double iconSize;
  final String tooltip;
  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) {
    return IconButton(
      iconSize: iconSize,
      color: Colors.white,
      tooltip: tooltip,
      icon: Icon(icon),
      onPressed: onPressed,
    );
  }
}

/// Tira de la línea que suena (Mornye `PlayerLyricPreview`): hueco
/// 40 dp, `titleMedium` 16 sp w600; picarla abre la letra.
class _LyricsStrip extends StatelessWidget {
  const _LyricsStrip({
    required this.lyrics,
    required this.positionMs,
    required this.onTap,
  });

  final LyricsResult? lyrics;
  final int positionMs;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    String? currentLine;
    final lines = lyrics?.lines;
    if (lines != null) {
      for (final line in lines) {
        if (line.startMs <= positionMs) {
          currentLine = line.text;
        } else {
          break;
        }
      }
    }
    return GestureDetector(
      behavior: HitTestBehavior.opaque,
      onTap: onTap,
      child: SizedBox(
        height: 40,
        child: Align(
          alignment: Alignment.centerLeft,
          child: AnimatedSwitcher(
            duration: const Duration(milliseconds: 340),
            transitionBuilder: (child, animation) {
              final slide = Tween<Offset>(
                begin: const Offset(0, 0.33),
                end: Offset.zero,
              ).animate(animation);
              return SlideTransition(
                position: slide,
                child: FadeTransition(opacity: animation, child: child),
              );
            },
            child: Text(
              currentLine ?? '',
              key: ValueKey<String?>(currentLine),
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: Theme.of(context).textTheme.titleMedium?.copyWith(
                fontSize: 16,
                fontWeight: FontWeight.w600,
                height: 20 / 16,
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// Título con marquee (Mornye `OverflowMarquee`): si el texto no cabe,
/// se desplaza solo; si cabe, queda fijo. Si la medición falla, elipsis.
class _MarqueeText extends StatefulWidget {
  const _MarqueeText(this.text, {required this.style});

  final String text;
  final TextStyle? style;

  @override
  State<_MarqueeText> createState() => _MarqueeTextState();
}

class _MarqueeTextState extends State<_MarqueeText> {
  final ScrollController _controller = ScrollController();
  bool _overflows = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) => _measure());
  }

  @override
  void didUpdateWidget(_MarqueeText oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.text != widget.text) {
      _overflows = false;
      WidgetsBinding.instance.addPostFrameCallback((_) => _measure());
    }
  }

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  void _measure() {
    final box = context.findRenderObject() as RenderBox?;
    if (box == null || !box.hasSize || !mounted) return;
    final painter = TextPainter(
      text: TextSpan(text: widget.text, style: widget.style),
      textDirection: TextDirection.ltr,
      maxLines: 1,
    )..layout();
    final overflows = painter.width > box.size.width;
    if (overflows != _overflows) setState(() => _overflows = overflows);
    if (overflows) _loop();
  }

  Future<void> _loop() async {
    await Future<void>.delayed(const Duration(seconds: 1));
    while (mounted && _overflows && _controller.hasClients) {
      final max = _controller.position.maxScrollExtent;
      if (max <= 0) return;
      await _controller.animateTo(
        max,
        duration: Duration(milliseconds: (max * 30).round().clamp(1000, 8000)),
        curve: Curves.linear,
      );
      await Future<void>.delayed(const Duration(seconds: 1));
      if (!mounted || !_controller.hasClients) return;
      await _controller.animateTo(
        0,
        duration: Duration(milliseconds: (max * 30).round().clamp(1000, 8000)),
        curve: Curves.linear,
      );
      await Future<void>.delayed(const Duration(seconds: 1));
    }
  }

  @override
  Widget build(BuildContext context) {
    final text = Text(
      widget.text,
      maxLines: 1,
      overflow: _overflows ? TextOverflow.visible : TextOverflow.ellipsis,
      style: widget.style,
    );
    if (!_overflows) return text;
    return SingleChildScrollView(
      controller: _controller,
      scrollDirection: Axis.horizontal,
      physics: const NeverScrollableScrollPhysics(),
      child: text,
    );
  }
}

/// Pastilla de formato (Mornye `_QualityBadge`:
/// `player_playback_controls.dart:909`).
///
/// Radio 6, padding horizontal 8 / vertical 3, fondo onSurface alpha
/// 0.10, icono `graphic_eq` 13, texto labelSmall 12 pt w500,
/// onSurfaceVariant, una línea con elipsis. Oculta si el texto es null
/// o vacío (aquí ya se filtra en el padre).
class _QualityBadge extends StatelessWidget {
  const _QualityBadge({required this.label});

  final String label;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
      decoration: BoxDecoration(
        color: theme.colorScheme.onSurface.withValues(alpha: 0.10),
        borderRadius: BorderRadius.circular(6),
      ),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          Icon(
            Icons.graphic_eq,
            size: 13,
            color: theme.colorScheme.onSurfaceVariant,
          ),
          const SizedBox(width: 5),
          Flexible(
            child: Text(
              label,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: theme.textTheme.labelSmall?.copyWith(
                fontSize: 12,
                fontWeight: FontWeight.w500,
                color: theme.colorScheme.onSurfaceVariant,
                letterSpacing: 0.2,
              ),
            ),
          ),
        ],
      ),
    );
  }
}

/// Badge de tempo (Mornye `PlaybackTempoBadge`): visible solo cuando el
/// tempo ≠ 1×.
class _TempoBadge extends StatelessWidget {
  const _TempoBadge({required this.speed});

  final double speed;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
      decoration: BoxDecoration(
        color: theme.colorScheme.onSurface.withValues(alpha: 0.10),
        borderRadius: BorderRadius.circular(6),
      ),
      child: Text(
        '$speed×',
        style: theme.textTheme.labelSmall?.copyWith(
          fontSize: 12,
          fontWeight: FontWeight.w500,
          color: theme.colorScheme.onSurfaceVariant,
          letterSpacing: 0.2,
        ),
      ),
    );
  }
}

class _DetailRow extends StatelessWidget {
  const _DetailRow(this.label, this.value);

  final String label;
  final String value;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 4),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          SizedBox(
            width: 90,
            child: Text(
              label,
              style: Theme.of(context).textTheme.bodyMedium
                  ?.copyWith(color: Theme.of(context).colorScheme.secondary),
            ),
          ),
          Expanded(child: Text(value)),
        ],
      ),
    );
  }
}
