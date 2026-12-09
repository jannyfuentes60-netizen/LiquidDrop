import 'dart:async';
import 'dart:math' as math;
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/physics.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/models/media.dart';
import '../../core/providers/providers.dart';
import '../../core/theme/mornye_motion.dart';
import '../../core/theme/mornye_tokens.dart';
import '../../widgets/mornye_chrome.dart';
import '../../widgets/mornye_sheet.dart';
import 'artwork_mesh.dart';
import 'synced_lyrics_view.dart';
import 'thin_slider.dart';
import 'up_next_sheet.dart';

/// Reproductor completo — FUSIÓN fase 3.1 (tabla
/// `flutter-fase3-fusion-tabla.md`).
///
/// Esqueleto Mornye, carne BitChord:
/// * Fondo **mesh** de la paleta de la portada (BitChord), velo 0.06→0.30.
/// * Páginas **0 = portada, 1 = letra**; Up Next es **hoja**, no página 2.
///   Sin puntos indicadores.
/// * Título **a la izquierda** (20 w600 marquee, artista 18 alfa 0.55)
///   con estrella + ⋯ en **discos de vidrio de 34 dp**.
/// * ThinSlider sin perilla (seek 7/12 dp, volumen 6/10 dp), tiempos
///   transcurrido / **"-mm:ss"** con la pastilla de formato entre ellos.
/// * Transporte grande: anterior/siguiente 53 dp aplastados 0.85, play
///   74 dp en hueco 92 dp con morph + háptico; shuffle/repeat van a la
///   **cápsula** de la fila inferior.
/// * Fila inferior 48 dp: [letra] [salida] [cápsula shuffle+repeat]
///   [cola]; "Playing on" solo con nombre real o etiqueta de fuente —
///   **nunca "Playing on Phone"** (el host no expone la ruta de audio:
///   el botón avisa con snackbar, fase 5).
/// * Portada radio 8, escala 0.73 al pausar / 0.94 al scrub (spring
///   0.6/250); al abrir la letra colapsa al header compacto de 72 dp.
/// * Cierre por arrastre: umbral **200 dp** o velocidad **>1000**, con
///   landing 500 ms / 0.22 + dip de la pastilla.
/// * Se conserva de fase 3: pastilla del mini-reproductor, barra en dos
///   estados, Hero `'now-playing-artwork'`, landing + dip, ruta `/player`
///   (500 ms / 300 ms, curva slow spring), Tempo y Sleep timer reales,
///   motor de letra (Timer en el límite, clip por palabra) y avisos
///   honestos con snackbar.
enum PlayerPanel { cover, lyrics }

class PlayerScreen extends ConsumerStatefulWidget {
  const PlayerScreen({super.key});

  @override
  ConsumerState<PlayerScreen> createState() => _PlayerScreenState();
}

class _PlayerScreenState extends ConsumerState<PlayerScreen>
    with SingleTickerProviderStateMixin {
  late final PageController _pageController;
  late final AnimationController _dragAnim;
  late final AnimationController _coverScaleAnim;
  late final AnimationController _playIconAnim;
  final GlobalKey _coverKey = GlobalKey();
  final GlobalKey _menuAnchorKey = GlobalKey();
  double _page = 0;
  bool _artistsExpanded = false;
  bool _seeking = false;
  double _seekValue = 0;
  Timer? _sleepTimer;
  int? _sleepMinutes;

  /// Controles visibles (auto-ocultado a los 7 s en letra, BitChord).
  bool _controlsVisible = true;
  Timer? _idleTimer;

  ui.Image? _meshImage;
  String? _meshUrl;
  double _seamY = 0;

  @override
  void initState() {
    super.initState();
    _pageController = PageController();
    _dragAnim = AnimationController.unbounded(vsync: this);
    _coverScaleAnim = AnimationController.unbounded(vsync: this)..value = 1;
    _playIconAnim = AnimationController(
      vsync: this,
      duration: const Duration(milliseconds: 300),
    );
    final initial = ref.read(playerStateProvider);
    _playIconAnim.value = initial.isPlaying && !initial.isSeeking ? 1 : 0;
    _pageController.addListener(() {
      final page = _pageController.page;
      if (page != null && page != _page) {
        setState(() => _page = page);
        _resetIdleTimer();
      }
    });
  }

  @override
  void dispose() {
    _pageController.dispose();
    _dragAnim.dispose();
    _coverScaleAnim.dispose();
    _playIconAnim.dispose();
    _sleepTimer?.cancel();
    _idleTimer?.cancel();
    super.dispose();
  }

  void _minimize() {
    ref.read(landingDipProvider.notifier).trigger();
    Navigator.of(context).pop();
  }

  void _goToPage(PlayerPanel panel) {
    _pageController.animateToPage(
      panel.index,
      duration: const Duration(milliseconds: 350),
      curve: Curves.easeOut,
    );
  }

  String _formatDuration(int ms) {
    final totalSeconds = ms ~/ 1000;
    final minutes = totalSeconds ~/ 60;
    final seconds = totalSeconds % 60;
    return '$minutes:${seconds.toString().padLeft(2, '0')}';
  }

  /// Escala de la portada (BitChord): 0.73 al pausar, 0.94 al scrub,
  /// spring dampingRatio 0.6 / stiffness 250.
  void _syncCoverScale(bool isPlaying) {
    final target = !isPlaying
        ? 0.73
        : _seeking
        ? 0.94
        : 1.0;
    if ((_coverScaleAnim.value - target).abs() < 0.001) return;
    _coverScaleAnim.animateWith(
      SpringSimulation(
        const SpringDescription(
          mass: 1,
          stiffness: 250,
          damping: 2 * 0.6 * 15.811388300841896,
        ),
        _coverScaleAnim.value,
        target,
        0,
        snapToEnd: true,
      ),
    );
  }

  /// Auto-ocultado de controles a los 7 s (BitChord, letra/cola):
  /// slide + fade 420 ms; al tocar vuelve y el temporizador reinicia.
  /// No se oculta mientras se arrastra el scrubber.
  void _resetIdleTimer() {
    _idleTimer?.cancel();
    if (!_controlsVisible) setState(() => _controlsVisible = true);
    if (_page < 0.5 || _seeking) return;
    _idleTimer = Timer(const Duration(seconds: 7), () {
      if (!mounted) return;
      setState(() => _controlsVisible = false);
    });
  }

  void _updateMesh(String? thumbnailUrl) {
    if (thumbnailUrl == _meshUrl) return;
    _meshUrl = thumbnailUrl;
    if (thumbnailUrl == null || thumbnailUrl.isEmpty) {
      if (_meshImage != null) setState(() => _meshImage = null);
      return;
    }
    ArtworkMeshCache.meshFor(thumbnailUrl).then((image) {
      if (!mounted || _meshUrl != thumbnailUrl) return;
      setState(() => _meshImage = image);
    });
  }

  void _updateSeam() {
    final box = _coverKey.currentContext?.findRenderObject() as RenderBox?;
    if (box == null || !box.hasSize) return;
    final bottom = box.localToGlobal(Offset(0, box.size.height)).dy;
    if ((bottom - _seamY).abs() > 1) {
      setState(() => _seamY = bottom);
    }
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
    final glassEnabled = ref.watch(glassActuallyEnabledProvider);
    final screenSize = MediaQuery.sizeOf(context);
    final isLandscape = screenSize.width > screenSize.height;
    final maxCover = isLandscape
        ? (screenSize.height * 0.52).clamp(0.0, 300.0)
        : (screenSize.width - 48).clamp(0.0, 360.0);
    // La portada colapsa al header compacto de 72 dp al abrir la letra
    // (morph del header, Mornye 500 ms; aquí va con el desplazamiento
    // de la página, que es lo que mueve el dedo).
    final coverSize = maxCover - (maxCover - 72) * _page.clamp(0.0, 1.0);

    // Icono play-pausa / escala de portada: reaccionan a cada estado
    // que llega del host.
    ref.listen(playerStateProvider, (previous, next) {
      _syncCoverScale(next.isPlaying);
      if (next.isPlaying && !next.isSeeking) {
        _playIconAnim.forward();
      } else {
        _playIconAnim.reverse();
      }
    });
    _updateMesh(player.thumbnailUrl);
    WidgetsBinding.instance.addPostFrameCallback((_) => _updateSeam());

    final lyricsAsync = ref.watch(
      lyricsProvider(
        (
          videoId: player.videoId,
          title: player.title ?? '',
          artist: player.channel ?? '',
          durationMs: player.durationMs,
        ),
      ),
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
                  child: ArtworkMeshBackdrop(
                    mesh: _meshImage,
                    seamY: _seamY,
                  ),
                ),
                SafeArea(
                  child: Column(
                    children: <Widget>[
                      _buildHandleRow(),
                      // Header compacto (letra abierta): miniatura 72 dp
                      // + títulos 18/16 sp; picarlo vuelve a la portada.
                      if (_page >= 0.5)
                        _StaggeredEntrance(
                          delay: Duration.zero,
                          child: _CompactHeader(
                            player: player,
                            onTap: () => _goToPage(PlayerPanel.cover),
                          ),
                        ),
                      Expanded(
                        child: isLandscape
                            ? _buildLandscapeBody(
                                player: player,
                                coverSize: coverSize,
                                glassEnabled: glassEnabled,
                              )
                            : PageView(
                                controller: _pageController,
                                children: <Widget>[
                                  _buildCoverPage(
                                    player: player,
                                    coverSize: coverSize,
                                    glassEnabled: glassEnabled,
                                  ),
                                  _StaggeredEntrance(
                                    delay: const Duration(milliseconds: 50),
                                    child: SyncedLyricsView(
                                      videoId: player.videoId,
                                      title: player.title ?? '',
                                      artist: player.channel ?? '',
                                      durationMs: player.durationMs,
                                    ),
                                  ),
                                ],
                              ),
                      ),
                      _buildBottomCluster(
                        player: player,
                        lyrics: lyrics,
                        glassEnabled: glassEnabled,
                      ),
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

  /// Tirador 38×5 dp blanco 0.70 (BitChord) + botón minimizar a la
  /// izquierda (fase 3). El arrastre vertical aquí cierra con landing.
  Widget _buildHandleRow() {
    return GestureDetector(
      behavior: HitTestBehavior.opaque,
      onVerticalDragUpdate: (details) {
        _dragAnim.value =
            (_dragAnim.value + details.delta.dy).clamp(0.0, 600.0);
      },
      onVerticalDragEnd: (details) => _endDrag(details.primaryVelocity ?? 0),
      child: Padding(
        padding: const EdgeInsets.only(top: 8, bottom: 4),
        child: Row(
          children: <Widget>[
            IconButton(
              icon: const Icon(Icons.keyboard_arrow_down),
              onPressed: _minimize,
              tooltip: 'Minimizar',
            ),
            const Expanded(
              child: Center(
                child: _PlayerHandle(),
              ),
            ),
            const SizedBox(width: 48),
          ],
        ),
      ),
    );
  }

  void _endDrag(double velocity) {
    // Umbral BitChord: 200 dp o velocidad > 1000.
    if (_dragAnim.value > 200 || velocity > 1000) {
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

  /// Página 0 (portrait): portada + título a la izquierda con discos.
  Widget _buildCoverPage({
    required PlayerState player,
    required double coverSize,
    required bool glassEnabled,
  }) {
    return SingleChildScrollView(
      physics: const NeverScrollableScrollPhysics(),
      child: Column(
        children: <Widget>[
          const SizedBox(height: 4),
          GestureDetector(
            onVerticalDragUpdate: (details) {
              _dragAnim.value =
                  (_dragAnim.value + details.delta.dy).clamp(0.0, 600.0);
            },
            onVerticalDragEnd: (details) =>
                _endDrag(details.primaryVelocity ?? 0),
            child: Hero(
              tag: 'now-playing-artwork',
              child: AnimatedBuilder(
                animation: _coverScaleAnim,
                builder: (context, child) {
                  return Transform.scale(
                    scale: _coverScaleAnim.value,
                    child: child,
                  );
                },
                child: SizedBox(
                  key: _coverKey,
                  width: coverSize,
                  height: coverSize,
                  child: ClipRRect(
                    borderRadius: BorderRadius.circular(8),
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
          const SizedBox(height: 16),
          _buildTitleRow(player: player, glassEnabled: glassEnabled),
          const SizedBox(height: 8),
        ],
      ),
    );
  }

  /// Apaisado: dos columnas (portada + créditos 0.45 / controles 0.55).
  /// La pestaña vive en el estado, no en la orientación: al rotar se
  /// conserva (el `PageView` de portrait y este conmutador leen `_page`).
  Widget _buildLandscapeBody({
    required PlayerState player,
    required double coverSize,
    required bool glassEnabled,
  }) {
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
                  child: AnimatedBuilder(
                    animation: _coverScaleAnim,
                    builder: (context, child) {
                      return Transform.scale(
                        scale: _coverScaleAnim.value,
                        child: child,
                      );
                    },
                    child: SizedBox(
                      key: _coverKey,
                      width: coverSize,
                      height: coverSize,
                      child: ClipRRect(
                        borderRadius: BorderRadius.circular(8),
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
                _buildTitleRow(player: player, glassEnabled: glassEnabled),
              ],
            ),
          ),
        ),
        Expanded(
          flex: 55,
          child: AnimatedSwitcher(
            duration: const Duration(milliseconds: 300),
            child: _page >= 0.5
                ? SyncedLyricsView(
                    key: const ValueKey<String>('lyrics-landscape'),
                    videoId: player.videoId,
                    title: player.title ?? '',
                    artist: player.channel ?? '',
                    durationMs: player.durationMs,
                  )
                : const SizedBox.shrink(
                    key: ValueKey<String>('cover-landscape'),
                  ),
          ),
        ),
      ],
    );
  }

  /// Título a la izquierda + estrella y ⋯ en discos de vidrio de 34 dp.
  Widget _buildTitleRow({
    required PlayerState player,
    required bool glassEnabled,
  }) {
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
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 24),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                GestureDetector(
                  onTap: () => messenger.showSnackBar(
                    const SnackBar(content: Text('Aún no disponible')),
                  ),
                  child: _MarqueeText(
                    player.title ?? 'Sin pista',
                    style: Theme.of(context).textTheme.titleLarge?.copyWith(
                      fontSize: 20,
                      fontWeight: FontWeight.w600,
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
                      fontSize: 18,
                      color: Colors.white.withValues(alpha: 0.55),
                    ),
                  ),
                ),
                if (multiArtist)
                  GestureDetector(
                    onTap: () => setState(
                      () => _artistsExpanded = !_artistsExpanded,
                    ),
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
          _GlassDiscButton(
            icon: player.isLiked ? Icons.star : Icons.star_border,
            filled: player.isLiked,
            tooltip: 'Favorito',
            glassEnabled: glassEnabled,
            onTap: () => ref.read(hostChannelProvider).toggleLike(),
          ),
          const SizedBox(width: 8),
          _GlassDiscButton(
            key: _menuAnchorKey,
            icon: Icons.more_horiz,
            tooltip: 'Más opciones',
            glassEnabled: glassEnabled,
            pressScale: 0.78,
            onTap: () => _showActionsPopover(context, player),
          ),
        ],
      ),
    );
  }

  /// Cluster inferior (BitChord `PlayerBottomCluster`): tira de letra /
  /// crédito, seek + tiempos con pastilla, transporte, volumen, fila
  /// inferior y "Playing on". Vive debajo del `PageView`, siempre visible.
  Widget _buildBottomCluster({
    required PlayerState player,
    required LyricsResult? lyrics,
    required bool glassEnabled,
  }) {
    final host = ref.read(hostChannelProvider);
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

    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 24),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          // Tira de la línea que suena (solo fuera del panel de letra).
          if (!onLyricsPage)
            _LyricsStrip(
              lyrics: lyrics,
              positionMs: player.positionMs,
              onTap: () => _goToPage(PlayerPanel.lyrics),
            ),
          // Crédito de la letra (BitChord): encima del scrubber, solo
          // con la letra abierta.
          if (onLyricsPage && lyrics != null && lyrics.source.isNotEmpty)
            Transform.translate(
              offset: const Offset(0, 6),
              child: Padding(
                padding: const EdgeInsets.symmetric(vertical: 4),
                child: Text(
                  'Lyrics by ${lyrics.source}',
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  textAlign: TextAlign.center,
                  style: Theme.of(context).textTheme.titleMedium?.copyWith(
                    color: Colors.white.withValues(alpha: 0.55),
                    decoration: TextDecoration.underline,
                  ),
                ),
              ),
            ),
          ThinSlider(
            value: sliderValue,
            onChanged: (value) {
              if (!_seeking) setState(() => _seeking = true);
              setState(() => _seekValue = value);
              _syncCoverScale(player.isPlaying);
            },
            onChangeEnd: (value) {
              setState(() => _seeking = false);
              host.seekTo((value * player.durationMs).toInt());
              _syncCoverScale(player.isPlaying);
            },
          ),
          // Tiempos: transcurrido | pastilla de formato | "-mm:ss".
          // Subidos -9 dp bajo la barra; spinner 14 dp en el centro
          // mientras busca posición.
          Transform.translate(
            offset: const Offset(0, -9),
            child: Row(
              children: <Widget>[
                Text(
                  _formatDuration(
                    _seeking
                        ? (_seekValue * player.durationMs).toInt()
                        : player.positionMs,
                  ),
                  style: Theme.of(context).textTheme.labelMedium?.copyWith(
                    color: Colors.white.withValues(alpha: 0.55),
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
                                _TempoBadge(speed: player.playbackSpeed),
                              ],
                            ],
                          ),
                  ),
                ),
                Text(
                  '-${_formatDuration(remainingMs)}',
                  style: Theme.of(context).textTheme.labelMedium?.copyWith(
                    color: Colors.white.withValues(alpha: 0.55),
                  ),
                ),
              ],
            ),
          ),
          // Transporte + volumen + fila inferior: se auto-ocultan a los
          // 7 s en letra (slide + fade 420 ms).
          AnimatedOpacity(
            opacity: _controlsVisible || !onLyricsPage ? 1 : 0,
            duration: const Duration(milliseconds: 420),
            child: AnimatedSlide(
              offset: _controlsVisible || !onLyricsPage
                  ? Offset.zero
                  : const Offset(0, 0.2),
              duration: const Duration(milliseconds: 420),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: <Widget>[
                  // Transporte: SpaceAround, saltos 53 dp aplastados
                  // 0.85, play 74 dp en hueco 92 dp con morph + háptico.
                  Row(
                    mainAxisAlignment: MainAxisAlignment.spaceAround,
                    crossAxisAlignment: CrossAxisAlignment.center,
                    children: <Widget>[
                      _SkipButton(
                        icon: Icons.skip_previous,
                        enabled: player.currentIndex > 0,
                        onTap: () => host.previous(),
                      ),
                      SizedBox(
                        width: 92,
                        height: 92,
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
                                  iconSize: 74,
                                  padding: EdgeInsets.zero,
                                  constraints: const BoxConstraints(
                                    minWidth: 92,
                                    minHeight: 92,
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
                      _SkipButton(
                        icon: Icons.skip_next,
                        enabled:
                            player.currentIndex >= 0 &&
                            player.currentIndex < player.queue.length - 1,
                        onTap: () => host.next(),
                      ),
                    ],
                  ),
                  const SizedBox(height: 4),
                  // Volumen del reproductor (BitChord, no del sistema).
                  Row(
                    children: <Widget>[
                      Icon(
                        Icons.volume_down,
                        size: 20,
                        color: Colors.white.withValues(alpha: 0.50),
                      ),
                      const SizedBox(width: 10),
                      Expanded(
                        child: ThinSlider(
                          value: player.volume.clamp(0.0, 1.0),
                          restHeight: 6,
                          pressedHeight: 10,
                          onChanged: (value) => host.setVolume(value),
                        ),
                      ),
                      const SizedBox(width: 10),
                      Icon(
                        Icons.volume_up,
                        size: 20,
                        color: Colors.white.withValues(alpha: 0.50),
                      ),
                    ],
                  ),
                  const SizedBox(height: 8),
                  // Fila inferior 48 dp: [letra] [salida] [cápsula] [cola].
                  SizedBox(
                    height: 48,
                    child: Row(
                      mainAxisAlignment: MainAxisAlignment.spaceBetween,
                      children: <Widget>[
                        SizedBox(
                          width: 44,
                          height: 44,
                          child: IconButton(
                            icon: const Icon(Icons.format_quote, size: 26),
                            color: onLyricsPage ? Colors.white : null,
                            style: onLyricsPage
                                ? IconButton.styleFrom(
                                    backgroundColor: Colors.white.withValues(
                                      alpha: 0.16,
                                    ),
                                  )
                                : null,
                            tooltip: 'Letra',
                            onPressed: () => _goToPage(
                              onLyricsPage
                                  ? PlayerPanel.cover
                                  : PlayerPanel.lyrics,
                            ),
                          ),
                        ),
                        SizedBox(
                          width: 48,
                          height: 48,
                          child: IconButton(
                            icon: const Icon(
                              Icons.speaker_outlined,
                              size: 26,
                            ),
                            tooltip: 'Salida de audio',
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
                        ),
                        // Cápsula shuffle + repeat (segmentos 64 dp,
                        // divisor 1 dp, fondo blanco 0.12, radio 50;
                        // repeat-one muestra "1" 19 sp Bold).
                        Container(
                          decoration: BoxDecoration(
                            color: Colors.white.withValues(alpha: 0.12),
                            borderRadius: BorderRadius.circular(50),
                          ),
                          child: Row(
                            mainAxisSize: MainAxisSize.min,
                            children: <Widget>[
                              SizedBox(
                                width: 64,
                                height: 44,
                                child: IconButton(
                                  icon: Icon(
                                    player.shuffle
                                        ? Icons.shuffle_on
                                        : Icons.shuffle,
                                    size: 24,
                                  ),
                                  color: player.shuffle
                                      ? Theme.of(context).colorScheme.primary
                                      : null,
                                  tooltip: 'Aleatorio',
                                  onPressed: () => host.toggleShuffle(),
                                ),
                              ),
                              Container(
                                width: 1,
                                height: 24,
                                color: Colors.white.withValues(alpha: 0.20),
                              ),
                              SizedBox(
                                width: 64,
                                height: 44,
                                child: Stack(
                                  alignment: Alignment.center,
                                  children: <Widget>[
                                    IconButton(
                                      icon: Icon(
                                        switch (player.repeatMode) {
                                          1 => Icons.repeat_on,
                                          2 => Icons.repeat_one_on,
                                          _ => Icons.repeat,
                                        },
                                        size: 24,
                                      ),
                                      color: player.repeatMode != 0
                                          ? Theme.of(
                                              context,
                                            ).colorScheme.primary
                                          : null,
                                      tooltip: 'Repetir',
                                      onPressed: () =>
                                          host.cycleRepeatMode(),
                                    ),
                                    if (player.repeatMode == 2)
                                      const Positioned(
                                        right: 12,
                                        top: 8,
                                        child: Text(
                                          '1',
                                          style: TextStyle(
                                            fontSize: 19,
                                            fontWeight: FontWeight.bold,
                                            color: Colors.white,
                                          ),
                                        ),
                                      ),
                                  ],
                                ),
                              ),
                            ],
                          ),
                        ),
                        SizedBox(
                          width: 44,
                          height: 44,
                          child: IconButton(
                            icon: const Icon(Icons.list, size: 26),
                            tooltip: 'A continuación',
                            onPressed: () => showUpNextSheet(
                              context,
                              player: player,
                              onPlayAt: (index) => host.playAt(index),
                              onMinimizePlayer: _minimize,
                              glassEnabled: glassEnabled,
                            ),
                          ),
                        ),
                      ],
                    ),
                  ),
                  // Fila "Playing on" reservada (36 dp, solo si alto
                  // ≥ 720 dp): nombre real o etiqueta de fuente; nunca
                  // "Playing on Phone".
                  if (MediaQuery.sizeOf(context).height >= 720)
                    SizedBox(
                      height: 36,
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
          ),
        ],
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

  /// Menú ⋯ como popover anclado al botón (BitChord, v1.11.0): 256 dp
  /// de ancho, radio 30 dp, filas 44 dp, icono 21 dp en columna 28 dp,
  /// gap 10 dp, etiqueta 17 sp, scrim negro 0.12, altura dinámica
  /// (filas × 44 + 16). Apertura glassMorph 480 ms / 0.22 con escala
  /// 0.3 desde la esquina inferior derecha + fade 170 ms; cierre
  /// 240 ms; filas entran escalonadas 35 ms/fila (máx 6).
  ///
  /// Contenido en orden Mornye, filtrado por acciones reales (criterio
  /// BitChord): Descargar y "Abrir en reproductor externo" ni siquiera
  /// aparecen (el host no los expone); lo no construido avisa con
  /// snackbar honesto, nunca finge la función.
  void _showActionsPopover(BuildContext context, PlayerState player) {
    final anchorBox =
        _menuAnchorKey.currentContext?.findRenderObject() as RenderBox?;
    if (anchorBox == null) return;
    final anchorTopLeft = anchorBox.localToGlobal(Offset.zero);
    final screen = MediaQuery.sizeOf(context);
    late final OverlayEntry entry;
    entry = OverlayEntry(
      builder: (overlayContext) => _ActionsPopover(
        anchorTopLeft: anchorTopLeft,
        anchorSize: anchorBox.size,
        screenSize: screen,
        player: player,
        onDismissed: () => entry.remove(),
        onAction: (action) {
          // La acción corre cuando el popover ya se cerró.
          WidgetsBinding.instance.addPostFrameCallback((_) {
            if (!mounted) return;
            _runMenuAction(context, player, action);
          });
        },
      ),
    );
    Overlay.of(context).insert(entry);
  }

  void _runMenuAction(
    BuildContext context,
    PlayerState player,
    _PopoverAction action,
  ) {
    final host = ref.read(hostChannelProvider);
    final messenger = ScaffoldMessenger.of(context);
    void snack(String message) {
      messenger.showSnackBar(SnackBar(content: Text(message)));
    }

    switch (action) {
      case _PopoverAction.favorite:
        host.toggleLike();
      case _PopoverAction.share:
        final link = player.videoId.isNotEmpty
            ? 'https://music.youtube.com/watch?v=${player.videoId}'
            : '${player.title ?? ''} - ${player.channel ?? ''}';
        Clipboard.setData(ClipboardData(text: link));
        snack('Enlace copiado');
      case _PopoverAction.addToList:
        snack('Las listas llegan en fase 6');
      case _PopoverAction.goAlbum:
      case _PopoverAction.goArtist:
        snack('Aún no disponible');
      case _PopoverAction.details:
        _showDetails(context, player);
      case _PopoverAction.shareLyrics:
        final lyrics = ref.read(
          lyricsProvider(
            (
              videoId: player.videoId,
              title: player.title ?? '',
              artist: player.channel ?? '',
              durationMs: player.durationMs,
            ),
          ),
        ).value;
        if (lyrics == null || lyrics.lines.isEmpty) {
          snack('Sin letra para compartir');
          return;
        }
        final text = lyrics.lines.map((l) => l.text).join('\n');
        Clipboard.setData(ClipboardData(text: text));
        snack('Letra copiada');
      case _PopoverAction.equalizer:
        snack('El ecualizador llega en fase 6');
      case _PopoverAction.tempo:
        _showTempoMenu(context, player);
      case _PopoverAction.sleep:
        _showSleepMenu(context);
    }
  }

  Future<void> _showTempoMenu(
    BuildContext context,
    PlayerState player,
  ) async {
    final host = ref.read(hostChannelProvider);
    const speeds = <double>[0.5, 0.75, 1.0, 1.25, 1.5, 2.0];
    await showMornyeSheet<void>(
      context,
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          const MornyeSheetHandle(),
          const SizedBox(height: 8),
          for (final speed in speeds)
            _MenuItem(
              icon: Icons.speed,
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
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          const MornyeSheetHandle(),
          const SizedBox(height: 8),
          for (final minutes in options)
            _MenuItem(
              icon: Icons.bedtime_outlined,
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
    showDialog<void>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Detalles'),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            _DetailRow('Título', player.title ?? '—'),
            _DetailRow('Artista', player.channel ?? '—'),
            _DetailRow('Duración', _formatDuration(player.durationMs)),
            _DetailRow(
              'Formato',
              player.formatInfo?.qualityLabel ?? 'Stream',
            ),
          ],
        ),
        actions: <Widget>[
          TextButton(
            onPressed: () => Navigator.of(context).pop(),
            child: const Text('Cerrar'),
          ),
        ],
      ),
    );
  }
}

enum _PopoverAction {
  favorite,
  share,
  addToList,
  goAlbum,
  goArtist,
  details,
  shareLyrics,
  equalizer,
  tempo,
  sleep,
}

/// Popover anclado del menú ⋯ (BitChord).
class _ActionsPopover extends StatefulWidget {
  const _ActionsPopover({
    required this.anchorTopLeft,
    required this.anchorSize,
    required this.screenSize,
    required this.player,
    required this.onDismissed,
    required this.onAction,
  });

  final Offset anchorTopLeft;
  final Size anchorSize;
  final Size screenSize;
  final PlayerState player;
  final VoidCallback onDismissed;
  final ValueChanged<_PopoverAction> onAction;

  @override
  State<_ActionsPopover> createState() => _ActionsPopoverState();
}

class _ActionsPopoverState extends State<_ActionsPopover>
    with SingleTickerProviderStateMixin {
  late final AnimationController _controller;
  bool _closing = false;

  static const double _width = 256;

  List<({IconData icon, String label, String? subtitle, bool selected, _PopoverAction action})>
  get _entries {
    final player = widget.player;
    return <({IconData icon, String label, String? subtitle, bool selected, _PopoverAction action})>[
      (
        icon: player.isLiked ? Icons.star : Icons.star_border,
        label: 'Favorito',
        subtitle: null,
        selected: player.isLiked,
        action: _PopoverAction.favorite,
      ),
      (
        icon: Icons.share,
        label: 'Compartir',
        subtitle: null,
        selected: false,
        action: _PopoverAction.share,
      ),
      (
        icon: Icons.playlist_add,
        label: 'Añadir a lista',
        subtitle: null,
        selected: false,
        action: _PopoverAction.addToList,
      ),
      (
        icon: Icons.album_outlined,
        label: 'Ir al álbum',
        subtitle: null,
        selected: false,
        action: _PopoverAction.goAlbum,
      ),
      (
        icon: Icons.mic_none,
        label: 'Ir a artista',
        subtitle: null,
        selected: false,
        action: _PopoverAction.goArtist,
      ),
      (
        icon: Icons.info_outline,
        label: 'Detalles',
        subtitle: null,
        selected: false,
        action: _PopoverAction.details,
      ),
      (
        icon: Icons.format_quote,
        label: 'Share lyrics',
        subtitle: null,
        selected: false,
        action: _PopoverAction.shareLyrics,
      ),
      (
        icon: Icons.tune,
        label: 'Equalizer',
        subtitle: null,
        selected: false,
        action: _PopoverAction.equalizer,
      ),
      (
        icon: Icons.speed,
        label: 'Tempo',
        subtitle: '${player.playbackSpeed}×',
        selected: false,
        action: _PopoverAction.tempo,
      ),
      (
        icon: Icons.bedtime_outlined,
        label: 'Sleep timer',
        subtitle: null,
        selected: false,
        action: _PopoverAction.sleep,
      ),
    ];
  }

  @override
  void initState() {
    super.initState();
    _controller = AnimationController(
      vsync: this,
      duration: const Duration(milliseconds: 480),
    )..forward();
  }

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  Future<void> _close([_PopoverAction? action]) async {
    if (_closing) return;
    _closing = true;
    await _controller.animateBack(
      0,
      duration: const Duration(milliseconds: 240),
    );
    widget.onDismissed();
    if (action != null) widget.onAction(action);
  }

  @override
  Widget build(BuildContext context) {
    final entries = _entries;
    final height = entries.length * 44.0 + 16;
    final anchorRight = widget.anchorTopLeft.dx + widget.anchorSize.width;
    final anchorBottom = widget.anchorTopLeft.dy + widget.anchorSize.height;
    var left = (anchorRight - _width).clamp(
      12.0,
      widget.screenSize.width - _width - 12,
    );
    var top = anchorBottom + 8;
    if (top + height > widget.screenSize.height - 12) {
      top = widget.anchorTopLeft.dy - 8 - height;
    }
    return Stack(
      children: <Widget>[
        GestureDetector(
          behavior: HitTestBehavior.opaque,
          onTap: () => _close(),
          child: Container(color: Colors.black.withValues(alpha: 0.12)),
        ),
        Positioned(
          left: left,
          top: top.clamp(12.0, widget.screenSize.height - height - 12),
          width: _width,
          child: AnimatedBuilder(
            animation: _controller,
            builder: (context, child) {
              final t = _controller.value;
              // Fade 170 ms dentro de la apertura de 480 ms.
              final opacity = (t / (170 / 480)).clamp(0.0, 1.0);
              return Opacity(
                opacity: opacity,
                child: Transform.scale(
                  alignment: Alignment.bottomRight,
                  scale: 0.3 + 0.7 * t,
                  child: child,
                ),
              );
            },
            child: MornyeGlass.navigation(
              radius: 30,
              blurEnabled: true,
              child: Material(
                color: Colors.transparent,
                child: Padding(
                  padding: const EdgeInsets.symmetric(vertical: 8),
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    children: <Widget>[
                      for (var i = 0; i < entries.length; i++)
                        _PopoverRowEnter(
                          delay: Duration(
                            milliseconds: 35 * math.min(i, 5),
                          ),
                          child: _PopoverRow(
                            icon: entries[i].icon,
                            label: entries[i].label,
                            subtitle: entries[i].subtitle,
                            selected: entries[i].selected,
                            onTap: () => _close(entries[i].action),
                          ),
                        ),
                    ],
                  ),
                ),
              ),
            ),
          ),
        ),
      ],
    );
  }
}

/// Entrada escalonada de una fila del popover (35 ms/fila, máx 6).
class _PopoverRowEnter extends StatefulWidget {
  const _PopoverRowEnter({required this.delay, required this.child});

  final Duration delay;
  final Widget child;

  @override
  State<_PopoverRowEnter> createState() => _PopoverRowEnterState();
}

class _PopoverRowEnterState extends State<_PopoverRowEnter> {
  bool _shown = false;

  @override
  void initState() {
    super.initState();
    Future<void>.delayed(widget.delay).then((_) {
      if (mounted) setState(() => _shown = true);
    });
  }

  @override
  Widget build(BuildContext context) {
    return AnimatedOpacity(
      opacity: _shown ? 1 : 0,
      duration: const Duration(milliseconds: 200),
      child: AnimatedSlide(
        offset: _shown ? Offset.zero : const Offset(0, 0.15),
        duration: const Duration(milliseconds: 200),
        child: widget.child,
      ),
    );
  }
}

class _PopoverRow extends StatelessWidget {
  const _PopoverRow({
    required this.icon,
    required this.label,
    this.subtitle,
    this.selected = false,
    required this.onTap,
  });

  final IconData icon;
  final String label;
  final String? subtitle;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final color = selected ? theme.colorScheme.primary : Colors.white;
    return Material(
      color: Colors.transparent,
      child: InkWell(
        borderRadius: BorderRadius.circular(14),
        splashColor: Colors.white.withValues(alpha: 0.10),
        onTap: onTap,
        child: SizedBox(
          height: 44,
          child: Row(
            children: <Widget>[
              SizedBox(
                width: 28,
                child: Center(
                  child: Icon(icon, size: 21, color: color),
                ),
              ),
              const SizedBox(width: 10),
              Expanded(
                child: Text(
                  label,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: TextStyle(
                    fontSize: 17,
                    height: 21 / 17,
                    letterSpacing: -0.3,
                    color: color,
                    fontWeight: selected ? FontWeight.w600 : FontWeight.w400,
                  ),
                ),
              ),
              if (subtitle != null)
                Text(
                  subtitle!,
                  style: theme.textTheme.bodySmall?.copyWith(
                    color: Colors.white.withValues(alpha: 0.55),
                  ),
                ),
              const SizedBox(width: 12),
            ],
          ),
        ),
      ),
    );
  }
}

/// Tirador del reproductor (BitChord): barra 38×5 dp, radio 3 dp,
/// sombra 2 dp, blanco 0.70.
class _PlayerHandle extends StatelessWidget {
  const _PlayerHandle();

  @override
  Widget build(BuildContext context) {
    return Container(
      width: 38,
      height: 5,
      decoration: BoxDecoration(
        color: Colors.white.withValues(alpha: 0.70),
        borderRadius: BorderRadius.circular(3),
        boxShadow: const <BoxShadow>[
          BoxShadow(
            color: Colors.black26,
            blurRadius: 2,
            offset: Offset(0, 1),
          ),
        ],
      ),
    );
  }
}

/// Header compacto (Mornye + BitChord): miniatura 72 dp + título 18 sp /
/// artista 16 sp, anclado a la izquierda; picarlo vuelve a la portada.
class _CompactHeader extends StatelessWidget {
  const _CompactHeader({required this.player, required this.onTap});

  final PlayerState player;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return GestureDetector(
      behavior: HitTestBehavior.opaque,
      onTap: onTap,
      child: Padding(
        padding: const EdgeInsets.fromLTRB(24, 4, 24, 8),
        child: Row(
          children: <Widget>[
            ClipRRect(
              borderRadius: BorderRadius.circular(8),
              child: Container(
                width: 72,
                height: 72,
                color: PocoyiColors.darkSurfaceVariant,
                child: player.thumbnailUrl != null
                    ? Image.network(player.thumbnailUrl!, fit: BoxFit.cover)
                    : const Icon(Icons.music_note, size: 32),
              ),
            ),
            const SizedBox(width: 12),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                mainAxisSize: MainAxisSize.min,
                children: <Widget>[
                  Text(
                    player.title ?? 'Sin pista',
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: Theme.of(context).textTheme.titleMedium?.copyWith(
                      fontSize: 18,
                      fontWeight: FontWeight.w600,
                    ),
                  ),
                  const SizedBox(height: 2),
                  Text(
                    player.channel ?? '',
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: Theme.of(context).textTheme.bodyMedium?.copyWith(
                      fontSize: 16,
                      color: Colors.white.withValues(alpha: 0.55),
                    ),
                  ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}

/// Disco de vidrio de 34 dp (BitChord): icono 19 dp, relleno blanco
/// 0.18 / 0.34 activo. Press 0.96 (el ⋯ se hunde a 0.78).
class _GlassDiscButton extends StatefulWidget {
  const _GlassDiscButton({
    super.key,
    required this.icon,
    this.filled = false,
    this.tooltip,
    required this.glassEnabled,
    this.pressScale = 0.96,
    required this.onTap,
  });

  final IconData icon;
  final bool filled;
  final String? tooltip;
  final bool glassEnabled;
  final double pressScale;
  final VoidCallback onTap;

  @override
  State<_GlassDiscButton> createState() => _GlassDiscButtonState();
}

class _GlassDiscButtonState extends State<_GlassDiscButton> {
  bool _pressed = false;

  @override
  Widget build(BuildContext context) {
    final content = Container(
      width: 34,
      height: 34,
      decoration: BoxDecoration(
        shape: BoxShape.circle,
        color: Colors.white.withValues(alpha: widget.filled ? 0.34 : 0.18),
      ),
      child: Icon(widget.icon, size: 19, color: Colors.white),
    );
    final glass = widget.glassEnabled
        ? MornyeGlass.navigation(
            radius: 17,
            blurEnabled: true,
            child: content,
          )
        : ClipOval(child: content);
    return Tooltip(
      message: widget.tooltip ?? '',
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTapDown: (_) => setState(() => _pressed = true),
        onTapUp: (_) {
          setState(() => _pressed = false);
          widget.onTap();
        },
        onTapCancel: () => setState(() => _pressed = false),
        child: AnimatedScale(
          scale: _pressed ? widget.pressScale : 1,
          duration: const Duration(milliseconds: 150),
          child: glass,
        ),
      ),
    );
  }
}

/// Título con marquee (Mornye/Kotlin): si el texto no cabe, se desplaza
/// solo; si cabe, queda fijo. Si la medición falla, elipsis.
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

/// Entrada escalonada (BitChord `StaggeredEntrance`): escala 0.94→1,
/// offsetY 24 dp, muelle dampingRatio 0.75 / stiffness 400.
class _StaggeredEntrance extends StatefulWidget {
  const _StaggeredEntrance({required this.delay, required this.child});

  final Duration delay;
  final Widget child;

  @override
  State<_StaggeredEntrance> createState() => _StaggeredEntranceState();
}

class _StaggeredEntranceState extends State<_StaggeredEntrance>
    with SingleTickerProviderStateMixin {
  late final AnimationController _controller;

  @override
  void initState() {
    super.initState();
    _controller = AnimationController.unbounded(vsync: this)..value = 0;
    Future<void>.delayed(widget.delay).then((_) {
      if (!mounted) return;
      _controller.animateWith(
        SpringSimulation(
          const SpringDescription(
            mass: 1,
            stiffness: 400,
            damping: 2 * 0.75 * 20,
          ),
          0,
          1,
          0,
          snapToEnd: true,
        ),
      );
    });
  }

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return AnimatedBuilder(
      animation: _controller,
      builder: (context, child) {
        final t = _controller.value.clamp(0.0, 1.0);
        return Opacity(
          opacity: t,
          child: Transform.translate(
            offset: Offset(0, 24 * (1 - t)),
            child: Transform.scale(
              scale: 0.94 + 0.06 * t,
              child: child,
            ),
          ),
        );
      },
      child: widget.child,
    );
  }
}

/// Tira de la línea que suena (BitChord `LyricsStrip`): hueco 40 dp,
/// `titleMedium` 16 sp W600, cambio de línea con `AnimatedContent`
/// 340 ms (slide + fade), chevron 14 dp blanco 0.50; picarla abre la letra.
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
        child: Row(
          children: <Widget>[
            Expanded(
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
            const SizedBox(width: 6),
            Icon(
              Icons.chevron_right,
              size: 14,
              color: Colors.white.withValues(alpha: 0.50),
            ),
          ],
        ),
      ),
    );
  }
}

/// Salto anterior/siguiente (BitChord): 53 dp aplastado `scaleY 0.85`,
/// atenuado a 0.4 si no hay a dónde ir.
class _SkipButton extends StatelessWidget {
  const _SkipButton({
    required this.icon,
    required this.enabled,
    required this.onTap,
  });

  final IconData icon;
  final bool enabled;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return SizedBox(
      width: 53,
      height: 53,
      child: Transform.scale(
        scaleY: 0.85,
        child: IconButton(
          iconSize: 53,
          padding: EdgeInsets.zero,
          icon: Icon(
            icon,
            color: Colors.white.withValues(alpha: enabled ? 1 : 0.4),
          ),
          onPressed: enabled ? onTap : null,
        ),
      ),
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
/// tempo ≠ 1×. Se confirma en reconstrucción; aquí va junto a la pastilla.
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
      padding: const EdgeInsets.symmetric(vertical: 4),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          SizedBox(
            width: 90,
            child: Text(
              label,
              style: Theme.of(context).textTheme.bodyMedium?.copyWith(
                    color: Theme.of(context).colorScheme.secondary,
                  ),
            ),
          ),
          Expanded(child: Text(value)),
        ],
      ),
    );
  }
}

class _MenuItem extends StatelessWidget {
  const _MenuItem({
    required this.icon,
    required this.label,
    this.selected = false,
    required this.onTap,
  });

  final IconData icon;
  final String label;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return ListTile(
      leading: Icon(
        icon,
        color: selected ? theme.colorScheme.primary : null,
      ),
      title: Text(
        label,
        style: selected
            ? TextStyle(
                color: theme.colorScheme.primary,
                fontWeight: FontWeight.w600,
              )
            : null,
      ),
      onTap: onTap,
    );
  }
}
