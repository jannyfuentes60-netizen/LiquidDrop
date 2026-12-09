import 'dart:async';
import 'dart:math' as math;
import 'dart:ui' as ui;

import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/models/media.dart';
import '../../core/providers/providers.dart';
import '../../widgets/mornye_chrome.dart';
import '../../widgets/mornye_sheet.dart';

/// Letra sincronizada — FUSIÓN fase 3.2 (diseño Mornye + BitChord
/// sobre nuestro motor; no se toca el fetch ni el reproductor).
///
/// Tipografía (fusión):
/// * Sincronizada: **34 sp, ExtraBold (w800), lineHeight 1.3,
///   letterSpacing −0.4** — tamaño BitChord, alto de línea Mornye
///   (`lyricsLineHeight` 1.3). Activa e inactiva con el **mismo
///   tamaño** (BitChord v1.10.4): la activa se distingue por alfa,
///   blur y barrido, no por tamaño. Antes la inactiva bajaba a 30 sp
///   w400 y se veía flaca — esa era la queja ("bien fea").
/// * Plana (sin tiempos): **30 sp, ExtraBold, lineHeight 38/30,
///   letterSpacing −0.25** (BitChord).
/// * Base tenue de la activa **0.40** (Mornye pending / BitChord);
///   línea sin tiempos por palabra no cantada **0.45**
///   (BitChord `UNSUNG_ALPHA`).
/// * Espaciado: fila **16 dp vertical** por lado (Mornye
///   `lyricsLinePaddingV`); lista con inset horizontal **36 dp**
///   (Mornye 28 + 8), arriba `focusInset` = 6% de la altura
///   clamped 16–48 (Mornye), abajo 0.8× viewport (BitChord).
/// * Línea vacía: hueco de 24 dp (Mornye).
/// * Falloff v1.10.5 (se respeta, no se toca): activa **1.0**,
///   distancia 1 → **0.32**, 2 → **0.25**, 3 → **0.20**, 4 → **0.17**,
///   resto **0.14**; manual reciente (5 s) → todo 0.55. Blur por
///   distancia **0 / 2.4 / 3.6 / 4.8 dp**. Sin tiempos (letra plana):
///   todas a **0.75** sin blur (BitChord). Crossfade **200 ms** con
///   easing `CubicBezier(0.41, 0, 0.12, 0.99)`; escala inactiva **0.96**
///   anclada al borde.
/// * La línea activa se decide con el reloj de reproducción y cambia
///   con un **Timer en el límite de cada línea** (no por frame): el
///   timer dispara en el inicio de la siguiente línea (ajustado por la
///   velocidad de reproducción). Si la siguiente línea empieza mientras
///   la anterior se sigue cantando, la vista se queda en la anterior
///   hasta su fin ("lead line hold").
/// * **Una sola línea activa**: la que contiene la posición en
///   `[start, end)`; en huecos, ninguna (-1).
/// * **Barrido por palabra con clip** (no máscara de gradiente): dos
///   TextPainters, uno atenuado y uno resaltado recortado a las
///   palabras cuyo tiempo ya pasó. Envolventes de Mornye
///   (`syncedLyricSegmentLift` / `syncedLyricSegmentGlow`): lift base
///   **fontSize × 0.05** (1.7 px a 34 sp, máx 2.0) con subida suave
///   (empieza 180 ms antes, completa a los 540 ms) y empuje extra en
///   palabras largas que se asienta al final; glow solo en palabras
///   largas (fuerza **(duración − 900) / 1100**, sigma **fontSize × 0.2
///   = 6.8 dp**, alfa **0.55**), sube a los 250 ms y se apaga 500 ms
///   tras la palabra. Fin de palabra si falta: inicio de la siguiente
///   palabra, fin de la línea, o inicio + 650 ms (Mornye `_segmentEnd`).
/// * Mientras carga/buffering, la línea activa es -1 (ninguna).
/// * Auto-scroll a la línea activa **2 líneas arriba**; antelación: si
///   la siguiente empieza en ≤400 ms, el scroll ya apunta a ella;
///   **salto directo sin animar si el destino está lejos** (>3 ítems);
///   pausa manual **5 s**.
/// * **Tap en línea → seek** a su tiempo.
/// * El crédito "Lyrics by …" NO va aquí: va encima del scrubber en el
///   reproductor (`player_screen.dart`, BitChord).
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
  // Diseño de letra (fusión Mornye + BitChord, valores copiados de
  // sus repos; el motor —fetch, reloj, timer— es nuestro).
  static const double _syncedFontSize = 34; // BitChord
  static const double _syncedLineHeight = 1.3; // Mornye lyricsLineHeight
  static const double _syncedLetterSpacing = -0.4; // BitChord
  static const double _flatFontSize = 30; // BitChord
  static const double _flatLineHeight = 38 / 30; // BitChord
  static const double _flatLetterSpacing = -0.25; // BitChord
  static const double _pendingAlpha = 0.40; // Mornye pending / BitChord
  static const double _unsungAlpha = 0.45; // BitChord UNSUNG_ALPHA
  static const double _flatAlpha = 0.75; // BitChord, letra sin tiempos
  static const double _rowPaddingV = 16; // Mornye lyricsLinePaddingV
  static const double _listInsetH = 36; // Mornye 28 + 8
  static const double _gapHeight = 24; // Mornye, línea vacía
  // Barrido por palabra (Mornye): lift = fontSize × 0.05 (máx 2.0),
  // glow sigma = fontSize × 0.2, alfa 0.55.
  static const double _liftBase = _syncedFontSize * 0.05;
  static const double _glowSigma = _syncedFontSize * 0.2;
  static const double _glowAlpha = 0.55;

  final ScrollController _scrollController = ScrollController();
  final ValueNotifier<int> _clock = ValueNotifier<int>(0);
  Timer? _clockTimer;
  Timer? _nextLineTimer;
  Timer? _resumeScrollTimer;
  Timer? _optionsTimer;
  List<GlobalKey> _rowKeys = <GlobalKey>[];
  int _activeIndex = -1;
  int _lastScrolledIndex = -1;
  bool _userScrolling = false;
  DateTime? _lastManualScroll;
  bool _optionsVisible = true;
  LyricsResult? _lastResult;

  int _anchorMs = 0;
  DateTime _anchorTime = DateTime.now();
  bool _anchorPlaying = false;
  double _anchorSpeed = 1.0;

  @override
  void initState() {
    super.initState();
    _clockTimer = Timer.periodic(const Duration(milliseconds: 50), (_) {
      if (!_anchorPlaying) return;
      final elapsed =
          DateTime.now().difference(_anchorTime).inMilliseconds;
      final next =
          _anchorMs + (elapsed * _anchorSpeed).round();
      if (next != _clock.value) _clock.value = next;
    });
    _armOptionsTimer();
  }

  @override
  void dispose() {
    _clockTimer?.cancel();
    _nextLineTimer?.cancel();
    _resumeScrollTimer?.cancel();
    _optionsTimer?.cancel();
    _scrollController.dispose();
    _clock.dispose();
    super.dispose();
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

  int _activeIndexFor(List<LyricLine> lines, int positionMs) {
    if (lines.isEmpty) return -1;
    // Una sola activa: la línea cuyo [start, end) contiene la posición.
    // En huecos, ninguna (-1): no se hereda la última.
    for (int i = 0; i < lines.length; i++) {
      final line = lines[i];
      final end = line.endMs;
      if (positionMs >= line.startMs &&
          (end == null || positionMs < end)) {
        return i;
      }
    }
    return -1;
  }

  /// ¿La letra trae tiempos? (BitChord `hasTiming`: alguna línea con
  /// startMs > 0). Sin tiempos no hay línea activa ni barrido: todas
  /// las líneas van en tenue uniforme.
  bool _hasTiming(List<LyricLine> lines) =>
      lines.any((line) => line.startMs > 0);

  void _updateActive(List<LyricLine> lines) {
    if (!_hasTiming(lines)) {
      if (_activeIndex != -1) setState(() => _activeIndex = -1);
      _nextLineTimer?.cancel();
      return;
    }
    final next = _activeIndexFor(lines, _clock.value);
    if (next == _activeIndex) return;
    setState(() => _activeIndex = next);
    _scheduleNextLine(lines);
    _maybeAutoScroll(lines);
  }

  void _scheduleNextLine(List<LyricLine> lines) {
    _nextLineTimer?.cancel();
    if (lines.isEmpty) return;
    final now = _clock.value;
    int? boundary;
    for (final line in lines) {
      if (line.startMs > now) {
        boundary = boundary == null
            ? line.startMs
            : (line.startMs < boundary ? line.startMs : boundary);
      }
      final end = line.endMs;
      if (end != null && end > now) {
        boundary = boundary == null
            ? end
            : (end < boundary ? end : boundary);
      }
    }
    if (boundary == null) return;
    final delayMs =
        ((boundary - now) / _anchorSpeed).round().clamp(0, 1 << 31);
    _nextLineTimer = Timer(Duration(milliseconds: delayMs), () {
      if (!mounted) return;
      _updateActive(lines);
    });
  }

  void _maybeAutoScroll(List<LyricLine> lines) {
    if (_userScrolling || _activeIndex < 0) return;
    var target = _activeIndex;
    // Antelación: si la siguiente empieza en ≤400 ms, el scroll ya
    // apunta a ella.
    if (target + 1 < lines.length &&
        lines[target + 1].startMs - _clock.value <= 400) {
      target = target + 1;
    }
    _scrollToIndex(target);
  }

  void _scrollToIndex(int target) {
    if (target < 0 || target >= _rowKeys.length) return;
    final key = _rowKeys[target];
    WidgetsBinding.instance.addPostFrameCallback((_) {
      final context = key.currentContext;
      if (context == null || !mounted) return;
      // Salto directo sin animar si el destino está lejos (>3 ítems,
      // letra que llega tarde).
      final far = _lastScrolledIndex >= 0 &&
          (target - _lastScrolledIndex).abs() > 3;
      _lastScrolledIndex = target;
      Scrollable.ensureVisible(
        context,
        duration: far
            ? Duration.zero
            : const Duration(milliseconds: 550),
        curve: Curves.easeOut,
        alignment: 0.4,
      );
    });
  }

  /// Falloff v1.10.5 por distancia a la activa. Sin tiempos (letra
  /// plana): todas a 0.75 (BitChord).
  double _falloffAlpha(int index, int active, bool hasTiming) {
    if (!hasTiming) return _flatAlpha;
    if (active < 0) return 0.14;
    // Manual reciente (5 s): todo a 0.55.
    final lastManual = _lastManualScroll;
    if (lastManual != null &&
        DateTime.now().difference(lastManual).inSeconds < 5) {
      return 0.55;
    }
    final distance = (index - active).abs();
    return switch (distance) {
      0 => 1.0,
      1 => 0.32,
      2 => 0.25,
      3 => 0.20,
      4 => 0.17,
      _ => 0.14,
    };
  }

  /// Blur por distancia a la activa: 0 / 2.4 / 3.6 / 4.8 dp.
  /// Sin tiempos: sin blur (BitChord).
  double _falloffBlur(int index, int active, bool hasTiming) {
    if (!hasTiming) return 0;
    if (active < 0) return 4.8;
    final distance = (index - active).abs();
    return switch (distance) {
      0 => 0,
      1 => 2.4,
      2 => 3.6,
      _ => 4.8,
    };
  }

  @override
  Widget build(BuildContext context) {
    // Ancla del reloj: cada estado que llega del host (posición real).
    // Un salto grande (seek/cambio de rola) reprograma el timer.
    ref.listen(playerStateProvider, (previous, next) {
      final expected = _clock.value;
      _anchor(next.positionMs, next.isPlaying, next.playbackSpeed);
      if ((next.positionMs - expected).abs() > 1500) {
        final lyrics = ref.read(
          lyricsProvider(
            (
              videoId: widget.videoId,
              title: widget.title,
              artist: widget.artist,
              durationMs: widget.durationMs,
            ),
          ),
        );
        lyrics.whenData((result) {
          if (result != null) {
            _updateActive(result.lines);
            _scheduleNextLine(result.lines);
          }
        });
      }
    });
    final lyricsAsync = ref.watch(
      lyricsProvider(
        (
          videoId: widget.videoId,
          title: widget.title,
          artist: widget.artist,
          durationMs: widget.durationMs,
        ),
      ),
    );
    return lyricsAsync.when(
      loading: () => const Center(child: CircularProgressIndicator()),
      error: (error, _) => _NoLyrics(
        onRetry: () => ref.refresh(
          lyricsProvider(
            (
              videoId: widget.videoId,
              title: widget.title,
              artist: widget.artist,
              durationMs: widget.durationMs,
            ),
          ),
        ),
      ),
      data: (result) {
        if (result == null || result.lines.isEmpty) {
          return _NoLyrics(
            searchedIn: result?.source,
            onRetry: () => ref.refresh(
              lyricsProvider(
                (
                  videoId: widget.videoId,
                  title: widget.title,
                  artist: widget.artist,
                  durationMs: widget.durationMs,
                ),
              ),
            ),
          );
        }
        _lastResult = result;
        final lines = result.lines;
        if (_rowKeys.length != lines.length) {
          _rowKeys = List<GlobalKey>.generate(
            lines.length,
            (_) => GlobalKey(),
          );
        }
        // Primera activación al cargar la letra.
        if (_activeIndex == -1) {
          WidgetsBinding.instance.addPostFrameCallback((_) {
            if (!mounted) return;
            _updateActive(lines);
            _scheduleNextLine(lines);
          });
        }
        final player = ref.watch(playerStateProvider);
        final glassFull =
            ref.watch(glassModeProvider) == GlassMode.full;
        final hasTiming = _hasTiming(lines);
        final active = !hasTiming ||
                (player.isLoadingStream || player.isBuffering) &&
                    player.positionMs <= 0
            ? -1
            : _activeIndex;
        final viewportHeight = MediaQuery.sizeOf(context).height;
        // Mornye `_focusInset`: 6% de la altura, entre 16 y 48 dp.
        final focusInset =
            (viewportHeight * 0.06).clamp(16.0, 48.0);
        return Stack(
          children: <Widget>[
            NotificationListener<ScrollNotification>(
              onNotification: (notification) {
                if (notification is ScrollStartNotification) {
                  _userScrolling = true;
                  _lastManualScroll = DateTime.now();
                  _resumeScrollTimer?.cancel();
                } else if (notification is ScrollEndNotification) {
                  _resumeScrollTimer?.cancel();
                  _resumeScrollTimer =
                      Timer(const Duration(milliseconds: 5000), () {
                    if (!mounted) return;
                    _userScrolling = false;
                    _maybeAutoScroll(lines);
                  });
                }
                return false;
              },
              child: ListView.builder(
                controller: _scrollController,
                padding: EdgeInsets.fromLTRB(
                  _listInsetH,
                  focusInset,
                  _listInsetH,
                  viewportHeight * 0.8,
                ),
                itemCount: lines.length,
                itemBuilder: (context, index) {
                  final line = lines[index];
                  final isActive = index == active;
                  final alpha = _falloffAlpha(index, active, hasTiming);
                  final blur = _falloffBlur(index, active, hasTiming);
                  // Línea vacía: hueco de 24 dp (Mornye), mismo
                  // padding vertical que las demás filas.
                  final row = line.text.trim().isEmpty
                      ? const SizedBox(height: _gapHeight)
                      : _LyricLineRow(
                          line: line,
                          isActive: isActive,
                          hasTiming: hasTiming,
                          clock: _clock,
                          glassFull: glassFull,
                        );
                  final paddedRow = Padding(
                    key: _rowKeys[index],
                    padding: const EdgeInsets.symmetric(
                      vertical: _rowPaddingV,
                    ),
                    child: row,
                  );
                  final withBlur = blur > 0
                      ? ImageFiltered(
                          imageFilter: ui.ImageFilter.blur(
                            sigmaX: blur,
                            sigmaY: blur,
                          ),
                          child: paddedRow,
                        )
                      : paddedRow;
                  // Crossfade 200 ms + escala inactiva 0.96 anclada al
                  // borde; tap en línea → seek a su tiempo.
                  return GestureDetector(
                    behavior: HitTestBehavior.opaque,
                    onTap: () => ref
                        .read(hostChannelProvider)
                        .seekTo(line.startMs),
                    child: AnimatedOpacity(
                      opacity: alpha,
                      duration: const Duration(milliseconds: 200),
                      curve: const Cubic(0.41, 0, 0.12, 0.99),
                      child: AnimatedScale(
                        scale: isActive ? 1.0 : 0.96,
                        alignment: Alignment.centerLeft,
                        duration: const Duration(milliseconds: 200),
                        curve: const Cubic(0.41, 0, 0.12, 0.99),
                        child: withBlur,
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
                        _armOptionsTimer();
                        _showLyricsOptions(context);
                      },
                      child: MornyeGlass.navigation(
                        radius: 22,
                        blurEnabled: ref.watch(
                          glassActuallyEnabledProvider,
                        ),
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
          _MenuItem(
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
          _MenuItem(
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

class _MenuItem extends StatelessWidget {
  const _MenuItem({
    required this.icon,
    required this.label,
    required this.onTap,
  });

  final IconData icon;
  final String label;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return ListTile(
      leading: Icon(icon),
      title: Text(label),
      onTap: onTap,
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

/// Una línea de letra: **34 sp ExtraBold, lineHeight 1.3,
/// letterSpacing −0.4** si la letra trae tiempos (activa e inactiva
/// con el MISMO tamaño, BitChord v1.10.4); **30 sp ExtraBold,
/// lineHeight 38/30, letterSpacing −0.25** si es plana. La activa se
/// distingue por alfa, blur y barrido, no por tamaño. La opacidad la
/// pone el padre (falloff); aquí solo va el estilo: activa plena,
/// inactiva sin tiempos por palabra a 0.45 (BitChord `UNSUNG_ALPHA`),
/// base tenue de la activa con barrido a 0.40.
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
    final synced = hasTiming;
    return (theme.textTheme.titleMedium ?? const TextStyle()).copyWith(
      fontSize: synced
          ? _SyncedLyricsViewState._syncedFontSize
          : _SyncedLyricsViewState._flatFontSize,
      color: theme.colorScheme.onSurface.withValues(alpha: alpha),
      fontWeight: FontWeight.w800,
      height: synced
          ? _SyncedLyricsViewState._syncedLineHeight
          : _SyncedLyricsViewState._flatLineHeight,
      letterSpacing: synced
          ? _SyncedLyricsViewState._syncedLetterSpacing
          : _SyncedLyricsViewState._flatLetterSpacing,
    );
  }

  @override
  Widget build(BuildContext context) {
    if (!isActive || line.words.isEmpty) {
      return Text(
        line.text,
        style: _baseStyle(
          context,
          alpha: isActive
              ? 1.0
              : _SyncedLyricsViewState._unsungAlpha,
        ),
      );
    }
    return ValueListenableBuilder<int>(
      valueListenable: clock,
      builder: (context, positionMs, _) {
        return CustomPaint(
          foregroundPainter: _WordSweepPainter(
            line: line,
            positionMs: positionMs,
            dimStyle: _baseStyle(
              context,
              alpha: _SyncedLyricsViewState._pendingAlpha,
            ),
            brightStyle: _baseStyle(context, alpha: 1.0),
            glassFull: glassFull,
          ),
          child: Text(line.text, style: _baseStyle(
            context,
            alpha: _SyncedLyricsViewState._pendingAlpha,
          )),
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
  final rise = _smoothstep(
    (elapsedMs - 250) / math.min(900, durationMs * 0.5),
  );
  final fade = _smoothstep((durationMs + 500 - elapsedMs) / 500);
  return strength * rise * fade;
}

/// Pinta las palabras ya cantadas con el estilo brillante, recortadas
/// a su rectángulo (clip por palabra, no máscara de gradiente). La
/// palabra en curso se recorta a la fracción cantada. Cada palabra
/// se levanta según su envolvente de lift (base fontSize × 0.05) y
/// las largas llevan glow (sigma fontSize × 0.2, alfa 0.55, solo
/// vidrio FULL) según su envolvente. Los rangos de palabra se buscan
/// en `line.text` en orden (como BitChord `wordRanges`); si una
/// palabra no se encuentra, no se levanta ni se barre (nunca se
/// inventa). Fin de palabra si falta (Mornye `_segmentEnd`): inicio
/// de la siguiente palabra, fin de la línea, o inicio + 650 ms.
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
            : boxes.map((b) => b.toRect()).reduce(
                (a, b) => a.expandToInclude(b),
              ),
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
            (_SyncedLyricsViewState._liftBase * _wordLiftFactor(elapsedMs, durationMs));
        final glowStyle = brightStyle.copyWith(
          color: Colors.transparent,
          shadows: <Shadow>[
            Shadow(
              color: Colors.white.withValues(
                alpha: _SyncedLyricsViewState._glowAlpha * strength,
              ),
              blurRadius: _SyncedLyricsViewState._glowSigma,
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
        glowPainter.paint(
          canvas,
          rect.topLeft + Offset(0, -lift),
        );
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
      final rawLift = _SyncedLyricsViewState._liftBase *
          _wordLiftFactor(elapsedMs, durationMs);
      final lift =
          rawLift == 0 ? 0.0 : (rawLift * 4).round() * 0.25;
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
    return oldDelegate.positionMs != positionMs ||
        oldDelegate.line != line;
  }
}
