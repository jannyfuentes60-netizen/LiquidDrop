import 'dart:async';
import 'dart:ui' as ui;

import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/models/media.dart';
import '../../core/providers/providers.dart';
import '../../widgets/mornye_chrome.dart';
import '../../widgets/mornye_sheet.dart';

/// Letra sincronizada — FUSIÓN fase 3.1 (tabla
/// `flutter-fase3-fusion-tabla.md` §2.9).
///
/// * La línea activa se decide con el reloj de reproducción y cambia
///   con un **Timer en el límite de cada línea** (no por frame): el
///   timer dispara en el inicio de la siguiente línea (ajustado por la
///   velocidad de reproducción). Si la siguiente línea empieza mientras
///   la anterior se sigue cantando, la vista se queda en la anterior
///   hasta su fin ("lead line hold").
/// * **Una sola línea activa**: la que contiene la posición en
///   `[start, end)`; en huecos, ninguna (-1).
/// * Falloff v1.10.5 (fix del bug de 3 líneas prendidas): activa **1.0**,
///   distancia 1 → **0.32**, 2 → **0.25**, 3 → **0.20**, 4 → **0.17**,
///   resto **0.14**; manual reciente (5 s) → todo 0.55. Blur por
///   distancia **0 / 2.4 / 3.6 / 4.8 dp**. Crossfade **200 ms** con
///   easing `CubicBezier(0.41, 0, 0.12, 0.99)`; escala inactiva **0.96**
///   anclada al borde.
/// * Tipografía BitChord: sincronizada **34 sp ExtraBold, lineHeight
///   1.21**; plana 30/38 sp.
/// * **Barrido por palabra con clip** (no máscara de gradiente): dos
///   TextPainters, uno atenuado y uno resaltado recortado a las
///   palabras cuyo tiempo ya pasó. Las palabras cantadas **se levantan**
///   (lift 2 px) y llevan **glow** solo si duran **>900 ms** (sigma
///   6.8 dp, alfa 0.55, solo vidrio FULL) y se apaga 500 ms tras la
///   sostenida. Base tenue de la activa **0.40**.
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

  void _updateActive(List<LyricLine> lines) {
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

  /// Falloff v1.10.5 por distancia a la activa.
  double _falloffAlpha(int index, int active) {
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
  double _falloffBlur(int index, int active) {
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
        final active = (player.isLoadingStream || player.isBuffering) &&
                player.positionMs <= 0
            ? -1
            : _activeIndex;
        final viewportHeight = MediaQuery.sizeOf(context).height;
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
                  24,
                  30,
                  24,
                  viewportHeight * 0.8,
                ),
                itemCount: lines.length,
                itemBuilder: (context, index) {
                  final line = lines[index];
                  final isActive = index == active;
                  final alpha = _falloffAlpha(index, active);
                  final blur = _falloffBlur(index, active);
                  final row = Padding(
                    key: _rowKeys[index],
                    padding: const EdgeInsets.symmetric(vertical: 10),
                    child: _LyricLineRow(
                      line: line,
                      isActive: isActive,
                      alpha: alpha,
                      clock: _clock,
                      glassFull: glassFull,
                    ),
                  );
                  final withBlur = blur > 0
                      ? ImageFiltered(
                          imageFilter: ui.ImageFilter.blur(
                            sigmaX: blur,
                            sigmaY: blur,
                          ),
                          child: row,
                        )
                      : row;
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

/// Una línea de letra: 34 sp ExtraBold si es la activa (lineHeight
/// 1.21), 30 sp si no; con barrido por palabra (clip + lift + glow) si
/// tiene tiempos por palabra y está activa. La opacidad la pone el
/// padre (falloff); aquí solo va el estilo.
class _LyricLineRow extends StatelessWidget {
  const _LyricLineRow({
    required this.line,
    required this.isActive,
    required this.alpha,
    required this.clock,
    required this.glassFull,
  });

  final LyricLine line;
  final bool isActive;
  final double alpha;
  final ValueListenable<int> clock;
  final bool glassFull;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final dimStyle = theme.textTheme.titleMedium?.copyWith(
      fontSize: 30,
      color: theme.colorScheme.onSurface.withValues(alpha: 0.40),
      fontWeight: FontWeight.w400,
      height: 38 / 30,
    );
    if (!isActive || line.words.isEmpty) {
      return Text(
        line.text,
        style: isActive
            ? theme.textTheme.titleMedium?.copyWith(
                fontSize: 34,
                color: theme.colorScheme.onSurface,
                fontWeight: FontWeight.w800,
                height: 41 / 34,
              )
            : dimStyle,
      );
    }
    return ValueListenableBuilder<int>(
      valueListenable: clock,
      builder: (context, positionMs, _) {
        return CustomPaint(
          foregroundPainter: _WordSweepPainter(
            line: line,
            positionMs: positionMs,
            dimStyle: dimStyle!,
            brightStyle: theme.textTheme.titleMedium!.copyWith(
              fontSize: 34,
              color: theme.colorScheme.onSurface,
              fontWeight: FontWeight.w800,
              height: 41 / 34,
              shadows: _glowFor(line, positionMs)
                  ? <Shadow>[
                      Shadow(
                        color: theme.colorScheme.onSurface.withValues(
                          alpha: 0.55,
                        ),
                        blurRadius: 6.8,
                      ),
                    ]
                  : null,
            ),
          ),
          child: Text(line.words.map((w) => w.text).join(' '),
              style: dimStyle),
        );
      },
    );
  }

  /// Glow solo en palabras >900 ms (BitChord), solo con vidrio FULL, y
  /// se apaga 500 ms después de la palabra sostenida (Mornye).
  bool _glowFor(LyricLine line, int positionMs) {
    if (!glassFull) return false;
    for (final word in line.words) {
      if (word.endMs - word.startMs <= 900) continue;
      if (positionMs >= word.startMs && positionMs <= word.endMs + 500) {
        return true;
      }
    }
    return false;
  }
}

/// Pinta las palabras ya cantadas con el estilo brillante, recortadas
/// a su rectángulo (clip por palabra, no máscara de gradiente). La
/// palabra en curso se recorta a la fracción cantada. Las palabras
/// cantadas se levantan 2 px (lift) y llevan glow (sombra del estilo).
class _WordSweepPainter extends CustomPainter {
  _WordSweepPainter({
    required this.line,
    required this.positionMs,
    required this.dimStyle,
    required this.brightStyle,
  });

  final LyricLine line;
  final int positionMs;
  final TextStyle dimStyle;
  final TextStyle brightStyle;

  @override
  void paint(Canvas canvas, Size size) {
    final text = line.words.map((w) => w.text).join(' ');
    final layout = TextPainter(
      text: TextSpan(text: text, style: dimStyle),
      textDirection: TextDirection.ltr,
      maxLines: 10,
    )..layout(maxWidth: size.width);
    // Offsets de cada palabra en el texto unido por espacios.
    int offset = 0;
    final wordPainters = <TextPainter>[];
    final wordRects = <Rect>[];
    for (final word in line.words) {
      final start = offset;
      final end = offset + word.text.length;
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
      offset = end + 1;
    }
    for (int i = 0; i < line.words.length; i++) {
      final word = line.words[i];
      final rect = wordRects[i];
      if (rect == Rect.zero) continue;
      if (positionMs < word.startMs) continue;
      final painter = wordPainters[i];
      // Lift de 2 px en palabras cantadas.
      final topLeft = rect.topLeft + const Offset(0, -2);
      if (positionMs >= word.endMs) {
        painter.paint(canvas, topLeft);
      } else {
        // Palabra en curso: recorte a la fracción cantada.
        final frac = ((positionMs - word.startMs) /
                (word.endMs - word.startMs))
            .clamp(0.0, 1.0);
        canvas.save();
        canvas.clipRect(
          Rect.fromLTWH(
            rect.left,
            rect.top - 2,
            rect.width * frac,
            rect.height + 2,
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
