import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/models/media.dart';
import '../../core/providers/providers.dart';

/// Letra sincronizada (Mornye `player_lyrics.dart` + `player_lyrics_word_sweep.dart`).
///
/// * La línea activa se decide con el reloj de reproducción y cambia
///   con un **Timer en el límite de cada línea** (no por frame): el
///   timer dispara en el inicio de la siguiente línea (ajustado por la
///   velocidad de reproducción). Si la siguiente línea empieza mientras
///   la anterior se sigue cantando, la vista se queda en la anterior
///   hasta su fin ("lead line hold").
/// * **Barrido por palabra con clip** (no máscara de gradiente): dos
///   TextPainters, uno atenuado y uno resaltado recortado a las
///   palabras cuyo tiempo ya pasó. Las palabras cantadas **se levantan**
///   (lift) y llevan **glow** detrás de las sostenidas.
/// * Mientras carga/buffering, la línea activa es -1 (ninguna).
/// * Auto-scroll a la línea activa; el usuario puede desplazar
///   manualmente (se pausa el auto-scroll mientras y 2.5 s después).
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
  List<GlobalKey> _rowKeys = <GlobalKey>[];
  int _activeIndex = -1;
  bool _userScrolling = false;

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
  }

  @override
  void dispose() {
    _clockTimer?.cancel();
    _nextLineTimer?.cancel();
    _resumeScrollTimer?.cancel();
    _scrollController.dispose();
    _clock.dispose();
    super.dispose();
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
    // Línea cuyo [start, end) contiene la posición; si hay hueco, la
    // última con start <= posición.
    for (int i = 0; i < lines.length; i++) {
      final line = lines[i];
      final end = line.endMs;
      if (positionMs >= line.startMs &&
          (end == null || positionMs < end)) {
        return i;
      }
    }
    int last = -1;
    for (int i = 0; i < lines.length; i++) {
      if (lines[i].startMs <= positionMs) last = i;
    }
    return last;
  }

  void _updateActive(List<LyricLine> lines) {
    final next = _activeIndexFor(lines, _clock.value);
    if (next == _activeIndex) return;
    setState(() => _activeIndex = next);
    _scheduleNextLine(lines);
    _maybeAutoScroll();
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

  void _maybeAutoScroll() {
    if (_userScrolling) return;
    if (_activeIndex < 0 || _activeIndex >= _rowKeys.length) return;
    final key = _rowKeys[_activeIndex];
    WidgetsBinding.instance.addPostFrameCallback((_) {
      final context = key.currentContext;
      if (context == null || !mounted) return;
      Scrollable.ensureVisible(
        context,
        duration: const Duration(milliseconds: 550),
        curve: Curves.easeOut,
        alignment: 0.4,
      );
    });
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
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
        final active = (player.isLoadingStream || player.isBuffering) &&
                player.positionMs <= 0
            ? -1
            : _activeIndex;
        return Column(
          children: <Widget>[
            if (result.source.isNotEmpty)
              Padding(
                padding: const EdgeInsets.only(bottom: 12),
                child: Text(
                  'Lyrics by ${result.source}',
                  style: theme.textTheme.bodySmall?.copyWith(
                    color: theme.colorScheme.secondary,
                  ),
                ),
              ),
            Expanded(
              child: NotificationListener<ScrollNotification>(
                onNotification: (notification) {
                  if (notification is ScrollStartNotification) {
                    _userScrolling = true;
                    _resumeScrollTimer?.cancel();
                  } else if (notification is ScrollEndNotification) {
                    _resumeScrollTimer?.cancel();
                    _resumeScrollTimer =
                        Timer(const Duration(milliseconds: 2500), () {
                      if (!mounted) return;
                      _userScrolling = false;
                      _maybeAutoScroll();
                    });
                  }
                  return false;
                },
                child: ListView.builder(
                  controller: _scrollController,
                  padding: const EdgeInsets.symmetric(
                    horizontal: 24,
                    vertical: 16,
                  ),
                  itemCount: lines.length,
                  itemBuilder: (context, index) {
                    final line = lines[index];
                    final isActive = index == active;
                    return Padding(
                      key: _rowKeys[index],
                      padding: const EdgeInsets.symmetric(vertical: 6),
                      child: _LyricLineRow(
                        line: line,
                        isActive: isActive,
                        clock: _clock,
                      ),
                    );
                  },
                ),
              ),
            ),
          ],
        );
      },
    );
  }
}

class _NoLyrics extends StatelessWidget {
  const _NoLyrics({required this.onRetry});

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

/// Una línea de letra: atenuada si no es la activa; con barrido por
/// palabra (clip + lift + glow) si tiene tiempos por palabra y está activa.
class _LyricLineRow extends StatelessWidget {
  const _LyricLineRow({
    required this.line,
    required this.isActive,
    required this.clock,
  });

  final LyricLine line;
  final bool isActive;
  final ValueListenable<int> clock;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final dimStyle = theme.textTheme.titleMedium?.copyWith(
      color: theme.colorScheme.onSurface.withValues(alpha: 0.45),
      fontWeight: FontWeight.w400,
      height: 1.4,
    );
    if (!isActive || line.words.isEmpty) {
      return Text(
        line.text,
        style: isActive
            ? theme.textTheme.titleMedium?.copyWith(
                color: theme.colorScheme.onSurface,
                fontWeight: FontWeight.w600,
                height: 1.4,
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
              color: theme.colorScheme.onSurface,
              fontWeight: FontWeight.w600,
              height: 1.4,
              shadows: <Shadow>[
                Shadow(
                  color: theme.colorScheme.onSurface.withValues(alpha: 0.35),
                  blurRadius: 12,
                ),
              ],
            ),
          ),
          child: Text(line.words.map((w) => w.text).join(' '),
              style: dimStyle),
        );
      },
    );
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
