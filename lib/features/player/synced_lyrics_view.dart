import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/models/media.dart';
import '../../core/providers/providers.dart';
import '../../core/theme/mornye_motion.dart';
import '../../core/theme/mornye_tokens.dart';
import '../../widgets/mornye_chrome.dart';
import '../../widgets/mornye_sheet.dart';

/// Letra sincronizada — PORT FIEL de Mornye fase 3.3
/// (`player_lyrics.dart`, `player_lyrics_word_sweep.dart`,
/// `player_lyrics_line_style.dart`, `synced_lyrics_scroll.dart`).
///
/// Tipografía Mornye: **34 sp Bold (w700), lineHeight 1.4**
/// (`_mornyeLyricFontSize`, `lyricsLineHeight`), padding vertical
/// **10 dp** por fila (`lyricsLinePaddingV`), lista con inset
/// horizontal **36 dp** (28 + 8) y arriba `focusInset` = 6% de la
/// altura clamped 16–48. Línea vacía: hueco de 24 dp. Activa **1.0**,
/// inactiva **0.48** con escala **0.96** (`_LyricFocusScale` +
/// `AnimatedOpacity`); sin tiempos (letra plana) todas a 1.0 — en
/// Mornye el 0.48 solo tiene sentido cuando hay una línea activa.
///
/// Mecanismo de letra (Mornye, `player_lyrics.dart:504-730`):
/// * **Timer en el límite** (`_scheduleNextLine`): dispara en el
///   inicio/fin de la siguiente línea (ajustado por la velocidad),
///   no por frame. Al disparar **vuelve a leer la posición viva**
///   (`_clock`) y **se rearma siempre**, aunque la línea no haya
///   cambiado: un timer perdido no congela la letra.
/// * **Re-arme en cada reporte del host** (`ref.listen` de
///   `playerStateProvider`, ~250 ms): aunque un timer se pierda,
///   el siguiente reporte del motor lo repone. Esa es la garantía
///   contra el bug de la 3.2 ("la letra se queda colgada"): antes el
///   timer solo se rearmaba cuando la línea cambiaba o en saltos
///   >1500 ms, así que si disparaba en pausa —o en una línea larga—
///   moría y nadie lo volvía a armar.
/// * **Índice estable** (`steadySyncedLyricsIndex`): un reporte de
///   posición tardío no retrocede la línea un momento; solo un seek
///   hacia atrás de ≥750 ms mueve a la línea anterior.
/// * **Lead line hold** (`_focusFor`): si la siguiente línea empieza
///   mientras la anterior se sigue cantando, el foco se queda en la
///   anterior hasta su fin, para que ambas se vean completas.
/// * **Una sola línea activa**: la que contiene la posición en
///   `[start, end)`; en huecos, ninguna (-1). Mientras carga o
///   buffer, la activa es -1; no empieza hasta que suena o la
///   posición > 0.
/// * **Un solo timer**: `_lineBoundaryTimer` vive en el estado, se
///   crea solo en `_scheduleNextLine`, se cancela al rearmar y en
///   `dispose`; nunca se crea en `build`. El reloj de 50 ms solo
///   alimenta el barrido por palabra (un `ValueNotifier`), no la
///   línea activa.
/// * **Barrido por palabra con clip** (no máscara de gradiente): dos
///   TextPainters, uno atenuado y uno resaltado recortado a las
///   palabras cuyo tiempo ya pasó. Envolventes de Mornye
///   (`syncedLyricSegmentLift` / `syncedLyricSegmentGlow`): lift base
///   **fontSize × 0.05** (1.7 px a 34 sp) con subida suave (empieza
///   180 ms antes, completa a los 540 ms) y empuje extra en palabras
///   largas que se asienta al final; glow solo en palabras largas
///   (fuerza **(duración − 900) / 1100**, sigma **fontSize × 0.2**,
///   alfa **0.55**), sube a los 250 ms y se apaga 500 ms tras la
///   palabra. Fin de palabra si falta: inicio de la siguiente
///   palabra, fin de la línea, o inicio + 650 ms.
/// * Auto-scroll al foco; antelación: si la siguiente empieza en
///   ≤400 ms, el scroll ya apunta a ella; **salto directo sin animar
///   si el destino está lejos** (>3 ítems); pausa manual **4 s**
///   (Mornye `_userScrollIdleTimer`).
/// * **Tap en línea → seek** a su tiempo; long-press → háptico +
///   copiar esa línea.
/// * El crédito "Lyrics by …" NO va aquí: va encima del scrubber en
///   el reproductor (Mornye lo pone ahí).
/// * Botón ⋯ flotante de opciones de letra (círculo de vidrio 44 dp):
///   se auto-oculta a los **5 s** y queda un **punto mínimo** (28 dp);
///   menú solo con acciones reales: **Copiar letra / Compartir letra**.
class SyncedLyricsView extends ConsumerStatefulWidget {
  const SyncedLyricsView({
    super.key,
    required this.videoId,
    required this.title,
    required this.artist,
    required this.durationMs,
  });

  final String videoId;
  final String title;
  final String artist;
  final int durationMs;

  @override
  ConsumerState<SyncedLyricsView> createState() => _SyncedLyricsViewState();
}

class _SyncedLyricsViewState extends ConsumerState<SyncedLyricsView> {
  final ScrollController _scrollController = ScrollController();

  /// Reloj del barrido por palabra (50 ms): un ValueNotifier, no un
  /// setState por frame. La línea activa NO depende de este reloj.
  final ValueNotifier<int> _clock = ValueNotifier<int>(0);
  Timer? _clockTimer;

  /// El ÚNICO timer de límite de línea (Mornye `_lineBoundaryTimer`).
  Timer? _lineBoundaryTimer;
  Timer? _resumeScrollTimer;
  Timer? _optionsTimer;

  List<GlobalKey> _rowKeys = <GlobalKey>[];
  List<LyricLine> _lines = const <LyricLine>[];
  LyricsResult? _lastResult;
  int _activeIndex = -1;
  int _focusIndex = -1;
  int _lastScrolledIndex = -1;
  bool _hasStarted = false;
  bool _userScrolling = false;
  bool _optionsVisible = true;

  int _anchorMs = 0;
  DateTime _anchorTime = DateTime.now();
  bool _anchorPlaying = false;
  double _anchorSpeed = 1.0;

  @override
  void initState() {
    super.initState();
    _clockTimer = Timer.periodic(const Duration(milliseconds: 50), (_) {
      if (!_anchorPlaying) return;
      final elapsed = DateTime.now().difference(_anchorTime).inMilliseconds;
      final next = _anchorMs + (elapsed * _anchorSpeed).round();
      if (next != _clock.value) _clock.value = next;
    });
    _armOptionsTimer();
  }

  @override
  void didUpdateWidget(SyncedLyricsView oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.videoId != widget.videoId ||
        oldWidget.title != widget.title ||
        oldWidget.artist != widget.artist) {
      _resetForSong();
    }
  }

  @override
  void dispose() {
    _clockTimer?.cancel();
    _lineBoundaryTimer?.cancel();
    _resumeScrollTimer?.cancel();
    _optionsTimer?.cancel();
    _scrollController.dispose();
    _clock.dispose();
    super.dispose();
  }

  void _resetForSong() {
    _lineBoundaryTimer?.cancel();
    _lines = const <LyricLine>[];
    _lastResult = null;
    _rowKeys = <GlobalKey>[];
    _activeIndex = -1;
    _focusIndex = -1;
    _lastScrolledIndex = -1;
    _hasStarted = false;
    _userScrolling = false;
  }

  void _armOptionsTimer() {
    _optionsTimer?.cancel();
    _optionsTimer = Timer(const Duration(seconds: 5), () {
      if (!mounted) return;
      setState(() => _optionsVisible = false);
    });
  }

  void _anchor(int positionMs, bool playing, double speed) {
    _anchorMs = positionMs;
    _anchorTime = DateTime.now();
    _anchorPlaying = playing;
    // La velocidad nunca es 0 en el host (0.5–2.0), pero sin esta
    // guarda una división por cero tumbaría el timer de líneas.
    _anchorSpeed = speed <= 0 ? 1.0 : speed;
    _clock.value = positionMs;
  }

  /// ¿La letra trae tiempos? (alguna línea con startMs > 0). Sin
  /// tiempos no hay línea activa ni barrido.
  bool _hasTiming(List<LyricLine> lines) =>
      lines.any((line) => line.startMs > 0);

  int _activeIndexFor(List<LyricLine> lines, int positionMs) {
    if (lines.isEmpty) return -1;
    // Una sola activa: la línea cuyo [start, end) contiene la posición.
    // En huecos, ninguna (-1): no se hereda la última.
    for (int i = 0; i < lines.length; i++) {
      final line = lines[i];
      final end = line.endMs;
      if (positionMs >= line.startMs && (end == null || positionMs < end)) {
        return i;
      }
    }
    return -1;
  }

  /// Índice estable (Mornye `steadySyncedLyricsIndex`): un reporte
  /// tardío no retrocede la línea un momento. Solo un seek atrás de
  /// ≥750 ms mueve a la línea anterior.
  int _steadyActiveIndex(int active, int positionMs) {
    final shown = _activeIndex;
    if (!_anchorPlaying || shown < 0 || shown >= _lines.length) {
      return active;
    }
    final shownStart = _lines[shown].startMs;
    if (active < shown && shownStart - positionMs < 750) return shown;
    return active;
  }

  /// Foco con lead line hold (Mornye `_focusFor`): si la línea
  /// anterior se sigue cantando cuando empieza la siguiente, el foco
  /// se queda en la anterior hasta su fin.
  int _focusFor(int active, int positionMs) {
    if (active < 0) return -1;
    if (active == 0) return 0;
    final previous = _lines[active - 1];
    final end = previous.endMs;
    if (previous.text.trim().isEmpty) return active;
    if (end != null && end > positionMs) return active - 1;
    return active;
  }

  void _setActiveLine(int active, int positionMs) {
    if (!mounted) return;
    final steady = _steadyActiveIndex(active, positionMs);
    final focus = _focusFor(steady, positionMs);
    if (steady == _activeIndex && focus == _focusIndex) return;
    final focusChanged = focus != _focusIndex;
    setState(() {
      _activeIndex = steady;
      _focusIndex = focus;
    });
    if (focusChanged) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) _maybeAutoScroll();
      });
    }
  }

  /// Timer en el límite (Mornye `_scheduleNextLine`).
  ///
  /// Se rearma SIEMPRE: el callback vuelve a leer la posición viva y
  /// se llama a sí mismo, y el listener del host lo rearma en cada
  /// reporte (~250 ms). Un timer perdido se recupera solo.
  void _scheduleNextLine(int positionMs) {
    _lineBoundaryTimer?.cancel();
    final lines = _lines;
    if (lines.isEmpty || !_anchorPlaying) return;
    // Activa: la línea cuyo [start, end) contiene la posición; en
    // huecos, ninguna (-1).
    _setActiveLine(_activeIndexFor(lines, positionMs), positionMs);
    // Próximo límite: el próximo inicio de línea, o el fin de una
    // línea que termine antes.
    int? boundary;
    for (final line in lines) {
      if (line.startMs > positionMs) {
        boundary = boundary == null
            ? line.startMs
            : math.min(boundary, line.startMs);
      }
      final end = line.endMs;
      if (end != null && end > positionMs) {
        boundary = boundary == null ? end : math.min(boundary, end);
      }
    }
    if (boundary == null) return;
    final delayMs = ((boundary - positionMs) / _anchorSpeed).round().clamp(
      0,
      1 << 31,
    );
    _lineBoundaryTimer = Timer(Duration(milliseconds: delayMs), () {
      if (!mounted) return;
      // El callback atrasado se pone al día con el reloj, no trata
      // su límite programado como la posición actual.
      _scheduleNextLine(_clock.value);
    });
  }

  void _adoptLines(LyricsResult result) {
    _lastResult = result;
    _lines = result.lines;
    _rowKeys = List<GlobalKey>.generate(_lines.length, (_) => GlobalKey());
    _activeIndex = -1;
    _focusIndex = -1;
    _lastScrolledIndex = -1;
    _hasStarted = false;
    _lineBoundaryTimer?.cancel();
    _scheduleNextLine(_clock.value);
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      _maybeAutoScroll(immediate: true);
    });
  }

  void _maybeAutoScroll({bool immediate = false}) {
    if (_userScrolling || _focusIndex < 0) return;
    var target = _focusIndex;
    // Antelación: si la siguiente empieza en ≤400 ms, el scroll ya
    // apunta a ella.
    if (target + 1 < _lines.length &&
        _lines[target + 1].startMs - _clock.value <= 400) {
      target = target + 1;
    }
    _scrollToIndex(target, immediate: immediate);
  }

  void _scrollToIndex(int target, {bool immediate = false}) {
    if (target < 0 || target >= _rowKeys.length) return;
    final key = _rowKeys[target];
    WidgetsBinding.instance.addPostFrameCallback((_) {
      final context = key.currentContext;
      if (context == null || !mounted) return;
      // Salto directo sin animar si el destino está lejos (>3 ítems,
      // letra que llega tarde).
      final far =
          _lastScrolledIndex >= 0 && (target - _lastScrolledIndex).abs() > 3;
      _lastScrolledIndex = target;
      Scrollable.ensureVisible(
        context,
        duration: far || immediate
            ? Duration.zero
            : MornyeMotion.panelMotion.duration,
        curve: MornyeMotion.panelMotion.curve,
        alignment: 0.4,
      );
    });
  }

  @override
  Widget build(BuildContext context) {
    // Ancla del reloj + re-arme del timer en CADA reporte del host
    // (~250 ms): la garantía contra la letra colgada. Un salto grande
    // (seek/cambio de rola) reprograma además la línea activa.
    ref.listen(playerStateProvider, (previous, next) {
      final wasPlaying = _anchorPlaying;
      _anchor(next.positionMs, next.isPlaying, next.playbackSpeed);
      if (!_hasTiming(_lines)) return;
      _hasStarted = _hasStarted || next.isPlaying || next.positionMs > 0;
      if (next.isPlaying && !next.isLoadingStream && !next.isBuffering) {
        _scheduleNextLine(next.positionMs);
      } else {
        // En pausa o cargando no hay timer (Mornye); al reanudar, el
        // siguiente reporte lo rearma. La línea queda donde estaba.
        _lineBoundaryTimer?.cancel();
        if (wasPlaying != next.isPlaying) {
          _setActiveLine(
            _activeIndexFor(_lines, next.positionMs),
            next.positionMs,
          );
        }
      }
    });
    final lyricsAsync = ref.watch(
      lyricsProvider((
        videoId: widget.videoId,
        title: widget.title,
        artist: widget.artist,
        durationMs: widget.durationMs,
      )),
    );
    return lyricsAsync.when(
      loading: () => const Center(child: CircularProgressIndicator()),
      error: (error, _) => _NoLyrics(
        onRetry: () => ref.refresh(
          lyricsProvider((
            videoId: widget.videoId,
            title: widget.title,
            artist: widget.artist,
            durationMs: widget.durationMs,
          )),
        ),
      ),
      data: (result) {
        if (result == null || result.lines.isEmpty) {
          return _NoLyrics(
            searchedIn: result?.source,
            onRetry: () => ref.refresh(
              lyricsProvider((
                videoId: widget.videoId,
                title: widget.title,
                artist: widget.artist,
                durationMs: widget.durationMs,
              )),
            ),
          );
        }
        // Primera adopción al cargar la letra (una sola vez por
        // resultado; fuera del camino de cada build).
        if (!identical(result, _lastResult)) {
          WidgetsBinding.instance.addPostFrameCallback((_) {
            if (!mounted) return;
            _adoptLines(result);
          });
        }
        final lines = result.lines;
        final player = ref.watch(playerStateProvider);
        final glassFull = ref.watch(glassModeProvider) == GlassMode.full;
        final hasTiming = _hasTiming(lines);
        // Mientras carga/buffering, la activa es -1 (ninguna); tampoco
        // empieza hasta que suena o la posición > 0.
        final active =
            !hasTiming ||
                (player.isLoadingStream || player.isBuffering) ||
                (!_hasStarted && player.positionMs <= 0)
            ? -1
            : _activeIndex;
        final viewportHeight = MediaQuery.sizeOf(context).height;
        // Mornye `_focusInset`: 6% de la altura, entre 16 y 48 dp.
        final focusInset = (viewportHeight * 0.06).clamp(16.0, 48.0);
        // Abajo: lo bastante para que la última línea llegue al mismo
        // foco que las demás (Mornye).
        final bottomPadding =
            (viewportHeight -
                    (MornyePlayer.lyricFontSize * MornyePlayer.lyricLineHeight +
                        MornyePlayer.lyricPaddingV * 2) -
                    focusInset)
                .clamp(focusInset, double.infinity);
        return Stack(
          children: <Widget>[
            NotificationListener<ScrollNotification>(
              onNotification: (notification) {
                if (notification is ScrollStartNotification) {
                  _userScrolling = true;
                  _resumeScrollTimer?.cancel();
                } else if (notification is ScrollEndNotification) {
                  _resumeScrollTimer?.cancel();
                  // Vuelta al auto-scroll a los 4 s (Mornye).
                  _resumeScrollTimer = Timer(const Duration(seconds: 4), () {
                    if (!mounted) return;
                    _userScrolling = false;
                    _maybeAutoScroll();
                  });
                }
                return false;
              },
              child: ListView.builder(
                controller: _scrollController,
                padding: EdgeInsets.fromLTRB(
                  MornyePlayer.lyricListInset,
                  focusInset,
                  MornyePlayer.lyricListInset,
                  bottomPadding,
                ),
                itemCount: lines.length,
                itemBuilder: (context, index) {
                  final line = lines[index];
                  final isActive = index == active;
                  // Línea vacía: hueco de 24 dp (Mornye), mismo
                  // padding vertical que las demás filas.
                  final row = line.text.trim().isEmpty
                      ? const SizedBox(height: 24)
                      : _LyricLineRow(
                          line: line,
                          isActive: isActive,
                          hasTiming: hasTiming,
                          clock: _clock,
                          glassFull: glassFull,
                        );
                  final paddedRow = Padding(
                    key: _rowKeys.length > index ? _rowKeys[index] : null,
                    padding: const EdgeInsets.symmetric(
                      vertical: MornyePlayer.lyricPaddingV,
                    ),
                    child: row,
                  );
                  // Opacidad Mornye: activa 1, inactiva 0.48, escala
                  // 0.96; sin tiempos todas a 1.0. Tap en línea → seek;
                  // long-press → copiar esa línea.
                  final opacity = !hasTiming
                      ? 1.0
                      : isActive
                      ? 1.0
                      : MornyePlayer.lyricInactiveAlpha;
                  return GestureDetector(
                    behavior: HitTestBehavior.opaque,
                    onTap: () =>
                        ref.read(hostChannelProvider).seekTo(line.startMs),
                    onLongPress: () async {
                      HapticFeedback.mediumImpact();
                      await Clipboard.setData(ClipboardData(text: line.text));
                      if (!context.mounted) return;
                      ScaffoldMessenger.of(context).showSnackBar(
                        const SnackBar(content: Text('Línea copiada')),
                      );
                    },
                    child: AnimatedOpacity(
                      opacity: opacity,
                      duration: MornyeMotion.panelMotion.duration,
                      curve: Curves.easeOutCubic,
                      child: AnimatedScale(
                        scale: !hasTiming || isActive
                            ? 1.0
                            : MornyePlayer.lyricInactiveScale,
                        alignment: Alignment.centerLeft,
                        duration: MornyeMotion.panelMotion.duration,
                        curve: Curves.easeOutCubic,
                        child: paddedRow,
                      ),
                    ),
                  );
                },
              ),
            ),
            // Botón ⋯ de opciones de letra: círculo de vidrio 44 dp,
            // auto-oculta a los 5 s y queda un punto mínimo de 28 dp.
            Positioned(
              right: 16,
              bottom: 16,
              child: _optionsVisible
                  ? GestureDetector(
                      onTap: () {
                        HapticFeedback.lightImpact();
                        _armOptionsTimer();
                        _showLyricsOptions(context);
                      },
                      child: MornyeGlass.navigation(
                        radius: 22,
                        blurEnabled: ref.watch(glassActuallyEnabledProvider),
                        child: const SizedBox(
                          width: 44,
                          height: 44,
                          child: Center(
                            child: Icon(Icons.more_horiz, size: 22),
                          ),
                        ),
                      ),
                    )
                  : GestureDetector(
                      onTap: () {
                        HapticFeedback.lightImpact();
                        setState(() => _optionsVisible = true);
                        _armOptionsTimer();
                      },
                      child: Container(
                        width: 28,
                        height: 28,
                        decoration: BoxDecoration(
                          shape: BoxShape.circle,
                          color: Colors.white.withValues(alpha: 0.25),
                        ),
                      ),
                    ),
            ),
          ],
        );
      },
    );
  }

  void _showLyricsOptions(BuildContext context) {
    final messenger = ScaffoldMessenger.of(context);
    final result = _lastResult;
    showMornyeSheet<void>(
      context,
      glassEnabled: ref.read(glassActuallyEnabledProvider),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          const MornyeSheetHandle(),
          const SizedBox(height: 8),
          MornyeMenuRow(
            icon: Icons.copy,
            label: 'Copiar letra',
            onTap: () async {
              Navigator.of(context).pop();
              if (result == null || result.lines.isEmpty) {
                messenger.showSnackBar(
                  const SnackBar(content: Text('Sin letra para copiar')),
                );
                return;
              }
              final text = result.lines.map((l) => l.text).join('\n');
              await Clipboard.setData(ClipboardData(text: text));
              messenger.showSnackBar(
                const SnackBar(content: Text('Letra copiada')),
              );
            },
          ),
          MornyeMenuRow(
            icon: Icons.share,
            label: 'Compartir letra',
            onTap: () async {
              Navigator.of(context).pop();
              if (result == null || result.lines.isEmpty) {
                messenger.showSnackBar(
                  const SnackBar(content: Text('Sin letra para compartir')),
                );
                return;
              }
              final text = result.lines.map((l) => l.text).join('\n');
              await Clipboard.setData(ClipboardData(text: text));
              messenger.showSnackBar(
                const SnackBar(content: Text('Letra copiada')),
              );
            },
          ),
        ],
      ),
    );
  }
}

class _NoLyrics extends StatelessWidget {
  const _NoLyrics({this.searchedIn, required this.onRetry});

  final String? searchedIn;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Center(
      child: Padding(
        padding: const EdgeInsets.all(32),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            Icon(
              Icons.lyrics_outlined,
              size: 48,
              color: theme.colorScheme.secondary,
            ),
            const SizedBox(height: 12),
            const Text('Sin letra para esta rola'),
            if (searchedIn != null && searchedIn!.isNotEmpty) ...<Widget>[
              const SizedBox(height: 4),
              Text(
                'Buscado en: $searchedIn',
                style: theme.textTheme.bodySmall?.copyWith(
                  color: theme.colorScheme.secondary,
                ),
              ),
            ],
            const SizedBox(height: 12),
            TextButton(
              onPressed: onRetry,
              child: const Text('Buscar de nuevo'),
            ),
          ],
        ),
      ),
    );
  }
}

/// Una línea de letra: **34 sp Bold, lineHeight 1.4** (Mornye
/// `_primaryLyricStyle`). La activa se distingue por alfa y barrido,
/// no por tamaño. La opacidad la pone el padre; aquí solo va el
/// estilo: activa plena, inactiva sin tiempos por palabra a 0.45
/// (palabra aún no cantada), base tenue de la activa con barrido a
/// 0.40 (Mornye pending).
class _LyricLineRow extends StatelessWidget {
  const _LyricLineRow({
    required this.line,
    required this.isActive,
    required this.hasTiming,
    required this.clock,
    required this.glassFull,
  });

  final LyricLine line;
  final bool isActive;
  final bool hasTiming;
  final ValueListenable<int> clock;
  final bool glassFull;

  TextStyle _baseStyle(BuildContext context, {required double alpha}) {
    final theme = Theme.of(context);
    return (theme.textTheme.titleMedium ?? const TextStyle()).copyWith(
      fontSize: MornyePlayer.lyricFontSize,
      color: theme.colorScheme.onSurface.withValues(alpha: alpha),
      fontWeight: FontWeight.w700,
      height: MornyePlayer.lyricLineHeight,
    );
  }

  @override
  Widget build(BuildContext context) {
    if (!isActive || line.words.isEmpty) {
      return Text(
        line.text,
        style: _baseStyle(context, alpha: isActive ? 1.0 : 0.45),
      );
    }
    return ValueListenableBuilder<int>(
      valueListenable: clock,
      builder: (context, positionMs, _) {
        return CustomPaint(
          foregroundPainter: _WordSweepPainter(
            line: line,
            positionMs: positionMs,
            dimStyle: _baseStyle(context, alpha: 0.40),
            brightStyle: _baseStyle(context, alpha: 1.0),
            glassFull: glassFull,
          ),
          child: Text(line.text, style: _baseStyle(context, alpha: 0.40)),
        );
      },
    );
  }
}

/// Envolventes de Mornye (`syncedLyricSegmentLift` /
/// `syncedLyricSegmentGlow` en `lib/utils/synced_lyrics_scroll.dart`):
/// subida suave de la palabra (empieza 180 ms antes, completa a los
/// 540 ms) con empuje extra en palabras largas que se asienta al
/// final; glow solo en palabras largas, con subida a los 250 ms y
/// apagado 500 ms tras la palabra.
double _smoothstep(double value) {
  final t = value.clamp(0.0, 1.0);
  return t * t * (3 - 2 * t);
}

/// Factor de lift (0–~2.3) de una palabra según su duración y cuánto
/// lleva sonando. `elapsedMs` puede ser negativo (palabra futura).
double _wordLiftFactor(int elapsedMs, int durationMs) {
  if (durationMs <= 0) return 0;
  final normalLift = _smoothstep((elapsedMs + 180) / 720);
  final heldStrength = ((durationMs - 1000) / 1500).clamp(0.0, 1.0);
  if (heldStrength == 0) return normalLift;
  final rise = _smoothstep(
    (elapsedMs - 400) / math.min(1200, (durationMs - 400) * 0.6),
  );
  final settle = _smoothstep((durationMs - elapsedMs) / 600);
  return normalLift + 1.3 * heldStrength * rise * settle;
}

/// Fuerza del glow (0–1) de una palabra según su duración y cuánto
/// lleva sonando. Palabras de ≤900 ms nunca brillan.
double _wordGlowStrength(int elapsedMs, int durationMs) {
  final strength = ((durationMs - 900) / 1100).clamp(0.0, 1.0);
  if (strength == 0) return 0;
  final rise = _smoothstep((elapsedMs - 250) / math.min(900, durationMs * 0.5));
  final fade = _smoothstep((durationMs + 500 - elapsedMs) / 500);
  return strength * rise * fade;
}

/// Pinta las palabras ya cantadas con el estilo brillante, recortadas
/// a su rectángulo (clip por palabra, no máscara de gradiente). La
/// palabra en curso se recorta a la fracción cantada. Cada palabra
/// se levanta según su envolvente de lift (base fontSize × 0.05) y
/// las largas llevan glow (sigma fontSize × 0.2, alfa 0.55, solo
/// vidrio FULL) según su envolvente. Los rangos de palabra se buscan
/// en `line.text` en orden; si una palabra no se encuentra, no se
/// levanta ni se barre (nunca se inventa). Fin de palabra si falta
/// (Mornye `_segmentEnd`): inicio de la siguiente palabra, fin de la
/// línea, o inicio + 650 ms.
class _WordSweepPainter extends CustomPainter {
  _WordSweepPainter({
    required this.line,
    required this.positionMs,
    required this.dimStyle,
    required this.brightStyle,
    required this.glassFull,
  });

  final LyricLine line;
  final int positionMs;
  final TextStyle dimStyle;
  final TextStyle brightStyle;
  final bool glassFull;

  /// Fin efectivo de la palabra i (ms).
  int _wordEndMs(int i) {
    final word = line.words[i];
    if (word.endMs > word.startMs) return word.endMs;
    if (i + 1 < line.words.length) {
      final next = line.words[i + 1].startMs;
      if (next > word.startMs) return next;
    }
    final lineEnd = line.endMs;
    if (lineEnd != null && lineEnd > word.startMs) return lineEnd;
    return word.startMs + 650;
  }

  @override
  void paint(Canvas canvas, Size size) {
    final text = line.text;
    final layout = TextPainter(
      text: TextSpan(text: text, style: dimStyle),
      textDirection: TextDirection.ltr,
      maxLines: 10,
    )..layout(maxWidth: size.width);
    // Rangos de cada palabra dentro de line.text, en orden.
    var cursor = 0;
    final wordPainters = <TextPainter?>[];
    final wordRects = <Rect>[];
    final wordEnds = <int>[];
    for (int i = 0; i < line.words.length; i++) {
      final word = line.words[i];
      final start = text.indexOf(word.text, cursor);
      if (start < 0 || word.text.isEmpty) {
        wordPainters.add(null);
        wordRects.add(Rect.zero);
        wordEnds.add(_wordEndMs(i));
        continue;
      }
      final end = start + word.text.length;
      cursor = end;
      final boxes = layout.getBoxesForSelection(
        TextSelection(baseOffset: start, extentOffset: end),
      );
      final painter = TextPainter(
        text: TextSpan(text: word.text, style: brightStyle),
        textDirection: TextDirection.ltr,
      )..layout();
      wordPainters.add(painter);
      wordRects.add(
        boxes.isEmpty
            ? Rect.zero
            : boxes
                  .map((b) => b.toRect())
                  .reduce((a, b) => a.expandToInclude(b)),
      );
      wordEnds.add(_wordEndMs(i));
    }
    // 1) Glow: halo desenfocado detrás de las palabras largas que se
    // están cantando (o hasta 500 ms después), solo vidrio FULL.
    if (glassFull) {
      for (int i = 0; i < line.words.length; i++) {
        final painter = wordPainters[i];
        final rect = wordRects[i];
        if (painter == null || rect == Rect.zero) continue;
        final word = line.words[i];
        final endMs = wordEnds[i];
        final durationMs = endMs - word.startMs;
        final elapsedMs = positionMs - word.startMs;
        if (elapsedMs < 0) continue;
        final strength = _wordGlowStrength(elapsedMs, durationMs);
        if (strength <= 0.01) continue;
        final frac = durationMs <= 0
            ? 1.0
            : (elapsedMs / durationMs).clamp(0.0, 1.0);
        final lift =
            (MornyePlayer.lyricFontSize *
            0.05 *
            _wordLiftFactor(elapsedMs, durationMs));
        final glowStyle = brightStyle.copyWith(
          color: Colors.transparent,
          shadows: <Shadow>[
            Shadow(
              color: Colors.white.withValues(alpha: 0.55 * strength),
              blurRadius: MornyePlayer.lyricFontSize * 0.2,
            ),
          ],
        );
        final glowPainter = TextPainter(
          text: TextSpan(text: word.text, style: glowStyle),
          textDirection: TextDirection.ltr,
        )..layout();
        canvas.save();
        canvas.clipRect(
          Rect.fromLTWH(
            rect.left,
            rect.top - 4,
            rect.width * frac,
            rect.height + 8,
          ),
        );
        glowPainter.paint(canvas, rect.topLeft + Offset(0, -lift));
        canvas.restore();
      }
    }
    // 2) Barrido brillante: palabras cantadas con lift; la palabra en
    // curso recortada a la fracción cantada.
    for (int i = 0; i < line.words.length; i++) {
      final painter = wordPainters[i];
      final rect = wordRects[i];
      if (painter == null || rect == Rect.zero) continue;
      final word = line.words[i];
      final endMs = wordEnds[i];
      final durationMs = endMs - word.startMs;
      final elapsedMs = positionMs - word.startMs;
      if (elapsedMs < 0) continue;
      // Lift cuantizado a cuartos de píxel (Mornye): las palabras a
      // la misma altura comparten pasada de dibujo.
      final rawLift =
          MornyePlayer.lyricFontSize *
          0.05 *
          _wordLiftFactor(elapsedMs, durationMs);
      final lift = rawLift == 0 ? 0.0 : (rawLift * 4).round() * 0.25;
      final topLeft = rect.topLeft + Offset(0, -lift);
      if (elapsedMs >= durationMs) {
        painter.paint(canvas, topLeft);
      } else {
        // Palabra en curso: recorte a la fracción cantada.
        final frac = durationMs <= 0
            ? 1.0
            : (elapsedMs / durationMs).clamp(0.0, 1.0);
        canvas.save();
        canvas.clipRect(
          Rect.fromLTWH(
            rect.left,
            rect.top - 4,
            rect.width * frac,
            rect.height + 8,
          ),
        );
        painter.paint(canvas, topLeft);
        canvas.restore();
      }
    }
  }

  @override
  bool shouldRepaint(_WordSweepPainter oldDelegate) {
    return oldDelegate.positionMs != positionMs || oldDelegate.line != line;
  }
}
