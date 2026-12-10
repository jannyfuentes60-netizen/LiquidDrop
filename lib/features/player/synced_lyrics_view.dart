import 'dart:async';
import 'dart:math' as math;
import 'dart:ui' as ui;

import 'package:flutter/cupertino.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter/scheduler.dart';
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
/// Tipografía Mornye: **34 sp Bold (w700), lineHeight 1.3**
/// (tema Mornye `lyricsLineHeight: 1.3`; el token nuestro
/// `MornyePlayer.lyricLineHeight` dice 1.4 y está mal, pero no es de
/// este frente — aquí va la constante local `_lyricLineHeight`),
/// padding vertical **10 dp** por fila (`lyricsLinePaddingV`), lista
/// con inset horizontal **36 dp** (28 + 8) y arriba `focusInset` = 6%
/// de la altura clamped 16–48. Línea vacía: hueco de 24 dp. Activa
/// **1.0**, inactiva **0.48** con escala **0.96** (`_LyricFocusScale` +
/// `AnimatedOpacity`); sin tiempos (letra plana) todas a 1.0 — en
/// Mornye el 0.48 solo tiene sentido cuando hay una línea activa.
///
/// El 0.48 lo pone SOLO el padre (`AnimatedOpacity`): la línea
/// inactiva pinta a alfa 1.0 por dentro. La 3.3 ponía 0.45 dentro
/// además del 0.48 del padre (0.48 × 0.45 ≈ 0.22 efectivo) y la
/// letra quedaba casi ilegible; Mornye pone 0.48 plano
/// (`player_lyrics.dart:1499`).
///
/// Desenfoque por distancia (Mornye `LyricBlur`, solo con vidrio
/// FULL): la activa y la de foco (lead) no se desenfocan; las demás
/// sigma 2.4 (distancia 1) / 3.6 (distancia 2) / 4.8 (≥3 o sin línea
/// activa), fuerza 1.0, animado 420 ms easeInOutCubic al cambiar el
/// foco. Ese desenfoque —no la opacidad— es el "atenuado progresivo"
/// que se ve en el vídeo.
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
///   `dispose`; nunca se crea en `build`. El barrido por palabra lo
///   alimenta un `Ticker` a vsync (un `ValueNotifier`), no la línea
///   activa: el barrido corre a la frecuencia del display (hasta
///   120 Hz), no a 20 fps de un timer de 50 ms.
/// * **Offset de sincronía** (fase 3.8, `lyricsOffsetMsProvider`):
///   la letra va ATRASADA respecto a la voz (veredicto del usuario
///   2026-12-09): el resaltado llega después de lo que canta. La
///   causa principal es el offset constante del proveedor (YTM/lrc
///   temporizan contra el máster de estudio); el muestreo de posición
///   (~250 ms + latencia del canal) suma como mucho ~100 ms. El
///   usuario lo corrige a mano en ⋯ → Sincronía (−2 s a +2 s en
///   pasos de 0.1 s, persistido): + adelanta la letra, − la atrasa.
///   Se aplica solo en el RELOJ (`_anchor`/`_onSweepTick` y el
///   timer de líneas reciben la posición efectiva), nunca en los
///   tiempos del proveedor ni en el seek por tap.
/// * **Barrido por palabra con clip** (no máscara de gradiente): UNA
///   sola maquetación de la línea (el mismo `TextPainter` que el texto
///   base, con el estilo brillante) pintada por encima, recortada a las
///   cajas de las palabras cuyo tiempo ya pasó. Nada de pintores por
///   palabra: cada palabra pintada suelta con su propio `TextPainter`
///   se desalineaba del texto base cuando la palabra se partía entre
///   dos renglones visuales (el coro de "La Matraca": la palabra
///   compuesta "matraca-traca-traca," abarca 3 renglones y su rectángulo
///   unión empezaba en x=0 con el ancho de toda la fila, así que el
///   barrido pintaba "traca" encimada al inicio de la línea — bug de
///   la 3.6). Con una sola capa, el barrido no se puede desalinear por
///   construcción: los glifos brillantes son los mismos glifos del
///   texto base, en la misma posición. La palabra en curso se recorta
///   a la fracción cantada, avanzando caja por caja si se parte entre
///   renglones. Los rangos de palabra son por OFFSET de carácter
///   (line.text es words.join(' ') en las fuentes con tiempos por
///   palabra), nunca por búsqueda de texto: "traca" repetida 4 veces
///   no se casa con la ocurrencia equivocada. Envolventes de Mornye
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

/// Altura de línea de la letra (Mornye tema `lyricsLineHeight: 1.3`).
/// El token `MornyePlayer.lyricLineHeight` dice 1.4 y está mal, pero
/// no es de este frente: aquí va esta constante local.
const _lyricLineHeight = 1.3;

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

class _SyncedLyricsViewState extends ConsumerState<SyncedLyricsView>
    with SingleTickerProviderStateMixin {
  final ScrollController _scrollController = ScrollController();

  /// Reloj del barrido por palabra a vsync: un `Ticker` (hasta 120 Hz
  /// según el display; el A07 es 90 Hz) que escribe la posición en un
  /// ValueNotifier, no un setState por frame. La línea activa NO
  /// depende de este reloj. Antes era un Timer de 50 ms (20 fps) y el
  /// barrido se veía a tirones; el ticker corre al ritmo del display
  /// y solo repinta la línea activa (su `ValueListenableBuilder`).
  final ValueNotifier<int> _clock = ValueNotifier<int>(0);
  late final Ticker _sweepTicker;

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

  /// Offset de sincronía de la letra (ms, `lyricsOffsetMsProvider`):
  /// + adelanta la letra, − la atrasa. Se aplica solo en el RELOJ
  /// (ver `_anchor`/`_onSweepTick`), nunca en los tiempos del
  /// proveedor ni en el seek por tap (que usa el tiempo real de la
  /// línea). `_lastAppliedOffsetMs` detecta el cambio en `build`
  /// para re-anclar al momento sin esperar al siguiente reporte
  /// del host (~250 ms).
  int _lyricsOffsetMs = 0;
  int _lastAppliedOffsetMs = 0;

  @override
  void initState() {
    super.initState();
    _sweepTicker = createTicker(_onSweepTick);
    _armOptionsTimer();
  }

  /// Un tick de vsync: la posición viva desde el ancla (misma cuenta
  /// que el timer de 50 ms de antes, solo que a ritmo de display). Si
  /// no cambió el milisegundo, no se notifica a nadie.
  void _onSweepTick(Duration _) {
    if (!_anchorPlaying) return;
    final elapsed = DateTime.now().difference(_anchorTime).inMilliseconds;
    final next =
        _anchorMs + (elapsed * _anchorSpeed).round() + _lyricsOffsetMs;
    if (next != _clock.value) _clock.value = next;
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
    _sweepTicker.dispose();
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
    // Fase 3.8 (offset de sincronía): el reloj de la letra lleva la
    // posición + offset (+ adelanta la letra, − la atrasa). El ancla
    // guarda la posición REAL; el offset solo mueve el reloj que
    // leen el barrido y el timer de líneas. El seek por tap usa el
    // tiempo real de la línea (sin offset).
    _clock.value = positionMs + _lyricsOffsetMs;
    // El ticker del barrido solo corre mientras suena: en pausa no
    // hay nada que barrer y no se gasta CPU a 120 Hz en vano.
    if (playing) {
      if (!_sweepTicker.isActive) _sweepTicker.start();
    } else {
      if (_sweepTicker.isActive) _sweepTicker.stop();
    }
  }

  /// Re-ancla el reloj con el offset actual y reprograma la línea
  /// activa (al cambiar el offset o al adoptarlo por primera vez).
  /// Se llama desde post-frame: `_setActiveLine` hace setState y
  /// nunca debe correr dentro de `build`.
  void _reanchorWithOffset() {
    final rawNow = _anchorPlaying
        ? _anchorMs +
              (DateTime.now().difference(_anchorTime).inMilliseconds *
                      _anchorSpeed)
                  .round()
        : _anchorMs;
    _anchor(rawNow, _anchorPlaying, _anchorSpeed);
    if (_lines.isNotEmpty) {
      _setActiveLine(_activeIndexFor(_lines, _clock.value), _clock.value);
      _scheduleNextLine(_clock.value);
    }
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

  /// Sigma de desenfoque por distancia (Mornye `LyricBlur`): 0 en la
  /// activa y en la de foco (lead), 2.4 / 3.6 / 4.8 según la distancia
  /// al foco, 4.8 si no hay foco. Solo con vidrio FULL y letra con
  /// tiempos; fuerza 1.0 (la de Mornye por defecto).
  double _distanceBlurSigma(int index, bool isActive, bool glassFull) {
    if (!glassFull) return 0;
    if (isActive || index == _focusIndex) return 0;
    if (_focusIndex < 0) return 4.8;
    final distance = (index - _focusIndex).abs();
    if (distance == 1) return 2.4;
    if (distance == 2) return 3.6;
    return 4.8;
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
      // Fase 3.8: el timer de líneas y la línea activa usan la
      // posición EFECTIVA (cruda + offset), igual que el reloj del
      // barrido; con la cruda, la línea cambiaría en el límite
      // original mientras el barrido ya va adelantado/atrasado.
      final effectiveMs = next.positionMs + _lyricsOffsetMs;
      if (next.isPlaying && !next.isLoadingStream && !next.isBuffering) {
        _scheduleNextLine(effectiveMs);
      } else {
        // En pausa o cargando no hay timer (Mornye); al reanudar, el
        // siguiente reporte lo rearma. La línea queda donde estaba.
        _lineBoundaryTimer?.cancel();
        if (wasPlaying != next.isPlaying) {
          _setActiveLine(
            _activeIndexFor(_lines, effectiveMs),
            effectiveMs,
          );
        }
      }
    });
    // Fase 3.8: offset de sincronía (⋯ → Sincronía). Al cambiar, el
    // reloj se re-ancla en post-frame con el offset nuevo y se
    // reprograma la línea activa: el cambio se ve al momento, sin
    // esperar al siguiente reporte del host (~250 ms).
    final lyricsOffsetMs = ref.watch(lyricsOffsetMsProvider);
    if (lyricsOffsetMs != _lastAppliedOffsetMs) {
      _lastAppliedOffsetMs = lyricsOffsetMs;
      _lyricsOffsetMs = lyricsOffsetMs;
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (!mounted) return;
        _reanchorWithOffset();
      });
    }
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
        // Rebuild acotado: el ticker del reproductor (~250 ms) solo
        // reconstruye la letra cuando cambia uno de estos tres
        // booleanos (cargando / buffering / empezó a sonar). La
        // posición viva la lleva el ticker a vsync (`_clock`) y el
        // timer de límite de línea, no este watch: antes el watch
        // entero reconstruía toda la lista en cada reporte.
        final (isLoadingStream, isBuffering, hasPosition) = ref.watch(
          playerStateProvider.select(
            (p) => (p.isLoadingStream, p.isBuffering, p.positionMs > 0),
          ),
        );
        final glassFull = ref.watch(glassModeProvider) == GlassMode.full;
        final hasTiming = _hasTiming(lines);
        // Mientras carga/buffering, la activa es -1 (ninguna); tampoco
        // empieza hasta que suena o la posición > 0.
        final active =
            !hasTiming ||
                isLoadingStream ||
                isBuffering ||
                (!_hasStarted && !hasPosition)
            ? -1
            : _activeIndex;
        final viewportHeight = MediaQuery.sizeOf(context).height;
        // Mornye `_focusInset`: 6% de la altura, entre 16 y 48 dp.
        final focusInset = (viewportHeight * 0.06).clamp(16.0, 48.0);
        // Abajo: lo bastante para que la última línea llegue al mismo
        // foco que las demás (Mornye).
        final bottomPadding =
            (viewportHeight -
                    (MornyePlayer.lyricFontSize * _lyricLineHeight +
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
                  // Desenfoque por distancia (Mornye `LyricBlur`): la
                  // activa y la de foco van nítidas; las demás se
                  // desenfocan según lo lejos que estén del foco.
                  // Solo con vidrio FULL y letra con tiempos.
                  final blurredRow = _LyricDistanceBlur(
                    sigma: hasTiming
                        ? _distanceBlurSigma(index, isActive, glassFull)
                        : 0,
                    child: paddedRow,
                  );
                  // Opacidad Mornye: activa 1, inactiva 0.48, escala
                  // 0.96; sin tiempos todas a 1.0. La opacidad la
                  // pone SOLO este padre: la fila pinta a alfa 1.0
                  // por dentro (doble atenuado corregido, ver
                  // `_LyricLineRow`). Tap en línea → seek;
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
                        child: blurredRow,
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
          // Fase 3.8: Sincronía de la letra. La letra va ATRASADA
          // respecto a la voz (el resaltado llega después de lo que
          // canta): + la adelanta, − la atrasa, en pasos de 0.1 s,
          // de −2 s a +2 s, persistido. El valor se ve al momento
          // (el reloj se re-ancla al cambiar).
          Consumer(
            builder: (context, ref, _) {
              final offsetMs = ref.watch(lyricsOffsetMsProvider);
              final notifier = ref.read(lyricsOffsetMsProvider.notifier);
              return Padding(
                padding: const EdgeInsets.fromLTRB(20, 4, 20, 8),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  mainAxisSize: MainAxisSize.min,
                  children: <Widget>[
                    Text(
                      'Sincronía de la letra',
                      style: TextStyle(
                        fontSize: 15,
                        fontWeight: FontWeight.w600,
                        color: Theme.of(context).colorScheme.onSurface,
                      ),
                    ),
                    const SizedBox(height: 2),
                    Text(
                      'Si la letra va atrasada, súbela (+). '
                      'Si va adelantada, bájala (−).',
                      style: TextStyle(
                        fontSize: 13,
                        color: Theme.of(
                          context,
                        ).colorScheme.onSurfaceVariant,
                      ),
                    ),
                    const SizedBox(height: 10),
                    Row(
                      mainAxisAlignment: MainAxisAlignment.center,
                      children: <Widget>[
                        _OffsetStepButton(
                          icon: CupertinoIcons.minus,
                          onTap: () => notifier.set(offsetMs - 100),
                        ),
                        const SizedBox(width: 20),
                        SizedBox(
                          width: 72,
                          child: Text(
                            formatLyricsOffset(offsetMs),
                            textAlign: TextAlign.center,
                            style: const TextStyle(
                              fontSize: 17,
                              fontWeight: FontWeight.w700,
                            ),
                          ),
                        ),
                        const SizedBox(width: 20),
                        _OffsetStepButton(
                          icon: CupertinoIcons.plus,
                          onTap: () => notifier.set(offsetMs + 100),
                        ),
                      ],
                    ),
                    if (offsetMs != 0)
                      Center(
                        child: TextButton(
                          onPressed: notifier.reset,
                          child: const Text('Restablecer (0.0 s)'),
                        ),
                      ),
                  ],
                ),
              );
            },
          ),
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

/// Formato del offset de sincronía: "+0.3 s", "0.0 s", "-0.3 s".
String formatLyricsOffset(int ms) {
  final seconds = ms / 1000;
  final sign = ms > 0 ? '+' : '';
  return '$sign${seconds.toStringAsFixed(1)} s';
}

/// Botón redondo −/+ del control de sincronía.
class _OffsetStepButton extends StatelessWidget {
  const _OffsetStepButton({required this.icon, required this.onTap});

  final IconData icon;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return Material(
      color: Theme.of(context).colorScheme.surfaceContainerHighest,
      shape: const CircleBorder(),
      clipBehavior: Clip.antiAlias,
      child: InkWell(
        onTap: onTap,
        customBorder: const CircleBorder(),
        child: SizedBox(
          width: 40,
          height: 40,
          child: Icon(icon, size: 18),
        ),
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

/// Desenfoque por distancia de una línea (Mornye `LyricBlur`,
/// simplificado): el sigma objetivo se anima 420 ms easeInOutCubic
/// al cambiar el foco (`TweenAnimationBuilder` arranca desde el
/// valor actual, así que no salta). Mientras el valor es 0 no hay
/// filtro: la línea pinta directa. Con sigma > 0 el `ImageFiltered`
/// vive dentro de un `RepaintBoundary`, así el desenfoque no vuelve
/// a correrse al hacer scroll (Mornye rasteriza al asentarse; aquí
/// el límite lo ponen el boundary y que el sigma solo cambia al
/// cambiar de foco).
class _LyricDistanceBlur extends StatelessWidget {
  const _LyricDistanceBlur({required this.sigma, required this.child});

  final double sigma;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    return TweenAnimationBuilder<double>(
      tween: Tween(end: sigma),
      duration: const Duration(milliseconds: 420),
      curve: Curves.easeInOutCubic,
      child: RepaintBoundary(child: child),
      builder: (context, value, child) {
        if (value <= 0.01) return child!;
        return ImageFiltered(
          imageFilter: ui.ImageFilter.blur(sigmaX: value, sigmaY: value),
          child: child!,
        );
      },
    );
  }
}

/// Una línea de letra: **34 sp Bold, lineHeight 1.3** (Mornye
/// `_primaryLyricStyle`, tema `lyricsLineHeight: 1.3`). La activa se
/// distingue por alfa y barrido, no por tamaño. La opacidad la pone
/// el padre (0.48 en inactivas); aquí la inactiva pinta a alfa 1.0 —
/// el 0.45 de la 3.3 duplicaba el atenuado. La activa con barrido
/// lleva base tenue a 0.40 (Mornye) y las palabras cantadas a 1.0.
class _LyricLineRow extends StatelessWidget {
  const _LyricLineRow({
    required this.line,
    required this.isActive,
    required this.clock,
    required this.glassFull,
  });

  final LyricLine line;
  final bool isActive;
  final ValueListenable<int> clock;
  final bool glassFull;

  TextStyle _baseStyle(BuildContext context, {required double alpha}) {
    final theme = Theme.of(context);
    return (theme.textTheme.titleMedium ?? const TextStyle()).copyWith(
      fontSize: MornyePlayer.lyricFontSize,
      color: theme.colorScheme.onSurface.withValues(alpha: alpha),
      fontWeight: FontWeight.w700,
      height: _lyricLineHeight,
    );
  }

  @override
  Widget build(BuildContext context) {
    if (!isActive || line.words.isEmpty) {
      // Inactiva: alfa 1.0 por dentro; el 0.48 lo pone el padre.
      return Text(line.text, style: _baseStyle(context, alpha: 1.0));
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
/// a sus cajas (clip por palabra, no máscara de gradiente). UNA sola
/// maquetación de la línea entera con el estilo brillante — los mismos
/// glifos del texto base — así el barrido no se puede desalinear: la
/// palabra en curso se recorta a la fracción cantada, caja por caja si
/// la palabra se parte entre renglones. Cada palabra cantada se levanta
/// según su envolvente de lift (base fontSize × 0.05) y las largas
/// llevan glow (sigma fontSize × 0.2, alfa 0.55, solo vidrio FULL)
/// según su envolvente. Los rangos de palabra son por OFFSET de
/// carácter (ver `_wordRanges`): nunca se busca el texto de la palabra
/// dentro de la línea, así "traca" repetida no se casa con la
/// ocurrencia equivocada. Fin de palabra si falta (Mornye
/// `_segmentEnd`): inicio de la siguiente palabra, fin de la línea, o
/// inicio + 650 ms.
///
/// Por qué una sola capa (bug de la 3.6, coro de "La Matraca"): antes
/// cada palabra se pintaba con su propio `TextPainter` suelto en el
/// rectángulo unión de sus cajas (`getBoxesForSelection` +
/// `expandToInclude`). La palabra compuesta "matraca-traca-traca,"
/// abarca 3 renglones visuales, así que su rectángulo unión empezaba
/// en x=0 con el ancho de toda la fila y el pintor suelto (680 px de
/// ancho en una fila de 288) pintaba "traca" encimada al inicio de la
/// línea. Con una sola maquetación, los glifos brillantes son los
/// mismos glifos del texto base, en la misma posición: no hay nada que
/// se pueda desalinear.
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

  /// Rangos [start, end) de cada palabra dentro de `line.text`, por
  /// OFFSET, nunca por búsqueda de texto.
  ///
  /// Las fuentes con tiempos por palabra (TTML de Apple y LRC mejorado)
  /// construyen `line.text` como `words.join(' ')` en el host, así que
  /// el offset de la palabra i es la suma de las longitudes anteriores
  /// más un espacio por unión: exacto por construcción, también con
  /// palabras repetidas ("traca" 4 veces) o compuestas con guión
  /// ("matraca-traca-traca,"). Si el texto no es el join (otra fuente),
  /// se cae al walk por indexOf de antes; una palabra que no se
  /// encuentra queda con rango vacío y no se barre (nunca se inventa).
  List<({int start, int end})> _wordRanges() {
    final words = line.words;
    final ranges = <({int start, int end})>[];
    final joined = words.map((w) => w.text).join(' ');
    if (joined == line.text) {
      var offset = 0;
      for (final word in words) {
        ranges.add((start: offset, end: offset + word.text.length));
        offset += word.text.length + 1;
      }
      return ranges;
    }
    final text = line.text;
    var cursor = 0;
    for (final word in words) {
      final start = word.text.isEmpty ? -1 : text.indexOf(word.text, cursor);
      if (start < 0) {
        ranges.add((start: -1, end: -1));
        continue;
      }
      ranges.add((start: start, end: start + word.text.length));
      cursor = start + word.text.length;
    }
    return ranges;
  }

  /// Layout de una sola entrada: la maquetación brillante de la línea
  /// entera y las cajas de cada palabra. Solo depende de (línea,
  /// ancho, estilos); la posición solo mueve los recortes y el lift.
  /// Sin caché, cada tick re-maquetaba la línea entera — el trabajo más
  /// pesado por fotograma de la letra, ahora a 120 Hz.
  static _SweepLayout? _cachedLayout;

  _SweepLayout _layoutFor(double width) {
    final cached = _cachedLayout;
    if (cached != null &&
        identical(cached.line, line) &&
        cached.width == width &&
        cached.dimStyle == dimStyle &&
        cached.brightStyle == brightStyle) {
      return cached;
    }
    final layout = _buildLayout(width);
    _cachedLayout = layout;
    return layout;
  }

  _SweepLayout _buildLayout(double width) {
    final text = line.text;
    // La misma maquetación que el texto base (mismo texto, mismo
    // ancho, mismo tamaño/peso/altura; solo cambia el color): los
    // glifos brillantes caen EXACTO sobre los tenues.
    final brightPainter = TextPainter(
      text: TextSpan(text: text, style: brightStyle),
      textDirection: TextDirection.ltr,
      maxLines: 10,
    )..layout(maxWidth: width);
    // Glow: misma maquetación, texto transparente con sombra blanca.
    final glowPainter = TextPainter(
      text: TextSpan(
        text: text,
        style: brightStyle.copyWith(
          color: Colors.transparent,
          shadows: <Shadow>[
            Shadow(
              color: Colors.white.withValues(alpha: 0.55),
              blurRadius: MornyePlayer.lyricFontSize * 0.2,
            ),
          ],
        ),
      ),
      textDirection: TextDirection.ltr,
      maxLines: 10,
    )..layout(maxWidth: width);
    // Cajas de cada palabra, SIN unirlas: una palabra que se parte
    // entre renglones tiene una caja por renglón, y el recorte avanza
    // caja por caja. Unirlas en un solo rectángulo (reduce con
    // expandToInclude) era el bug de la 3.6: el rectángulo unión
    // empezaba en x=0 con el ancho de toda la fila.
    final ranges = _wordRanges();
    final wordBoxes = <List<Rect>>[];
    final wordEnds = <int>[];
    for (int i = 0; i < line.words.length; i++) {
      final range = ranges[i];
      if (range.start < 0) {
        wordBoxes.add(const <Rect>[]);
        wordEnds.add(_wordEndMs(i));
        continue;
      }
      final boxes = brightPainter.getBoxesForSelection(
        TextSelection(baseOffset: range.start, extentOffset: range.end),
      );
      wordBoxes.add(boxes.map((b) => b.toRect()).toList());
      wordEnds.add(_wordEndMs(i));
    }
    return _SweepLayout(
      line: line,
      width: width,
      dimStyle: dimStyle,
      brightStyle: brightStyle,
      brightPainter: brightPainter,
      glowPainter: glowPainter,
      wordBoxes: wordBoxes,
      wordEnds: wordEnds,
    );
  }

  /// Lift asentado de una palabra ya cantada (Mornye: base fontSize ×
  /// 0.05, que es a lo que se asienta la envolvente al terminar la
  /// palabra). Todas las palabras cantadas quedan 1.7 px arriba del
  /// texto base; la palabra en curso lleva su lift del momento.
  double get _settledLift => MornyePlayer.lyricFontSize * 0.05;

  /// Recortes de las cajas de una palabra hasta la fracción cantada:
  /// avanza caja por caja en orden de lectura, así el barrido cruza el
  /// salto de renglón sin saltos. El recorte se expande ±4 px en
  /// vertical para que el lift no se corte.
  List<Rect> _sungRects(List<Rect> boxes, double frac) {
    if (boxes.isEmpty || frac <= 0) return const <Rect>[];
    final totalWidth = boxes.fold<double>(0, (sum, b) => sum + b.width);
    var remaining = totalWidth * frac.clamp(0.0, 1.0);
    final rects = <Rect>[];
    for (final box in boxes) {
      if (remaining <= 0) break;
      final take = math.min(box.width, remaining);
      rects.add(
        Rect.fromLTWH(box.left, box.top - 4, take, box.height + 8),
      );
      remaining -= take;
    }
    return rects;
  }

  /// Pinta [painter] (la línea entera) recortada a [rects] y desplazada
  /// [offset] (el lift). Un solo clipPath + un solo paint por pasada.
  void _paintClipped(
    Canvas canvas,
    TextPainter painter,
    List<Rect> rects,
    Offset offset,
  ) {
    if (rects.isEmpty) return;
    final path = Path();
    for (final rect in rects) {
      path.addRect(rect);
    }
    canvas.save();
    canvas.clipPath(path);
    if (offset != Offset.zero) canvas.translate(offset.dx, offset.dy);
    painter.paint(canvas, Offset.zero);
    canvas.restore();
  }

  @override
  void paint(Canvas canvas, Size size) {
    final sweep = _layoutFor(size.width);
    final wordBoxes = sweep.wordBoxes;
    final wordEnds = sweep.wordEnds;
    // 1) Glow: halo detrás de las palabras largas que se están
    // cantando (o hasta 500 ms después), solo vidrio FULL. La fuerza
    // por palabra solo decide SI brilla (el alfa es fijo 0.55): el
    // barrido a 120 Hz no re-maqueta un pintor por palabra y tick.
    if (glassFull) {
      final glowRects = <Rect>[];
      for (int i = 0; i < line.words.length; i++) {
        final boxes = wordBoxes[i];
        if (boxes.isEmpty) continue;
        final word = line.words[i];
        final endMs = wordEnds[i];
        final durationMs = endMs - word.startMs;
        final elapsedMs = positionMs - word.startMs;
        if (elapsedMs < 0) continue;
        if (_wordGlowStrength(elapsedMs, durationMs) <= 0.01) continue;
        final frac = durationMs <= 0
            ? 1.0
            : (elapsedMs / durationMs).clamp(0.0, 1.0);
        glowRects.addAll(_sungRects(boxes, frac));
      }
      _paintClipped(canvas, sweep.glowPainter, glowRects, Offset.zero);
    }
    // 2) Barrido brillante: palabras cantadas con el lift asentado;
    // la palabra en curso, recortada a su fracción y con su lift.
    final settledRects = <Rect>[];
    List<Rect> currentRects = const <Rect>[];
    double currentLift = 0;
    for (int i = 0; i < line.words.length; i++) {
      final boxes = wordBoxes[i];
      if (boxes.isEmpty) continue;
      final word = line.words[i];
      final endMs = wordEnds[i];
      final durationMs = endMs - word.startMs;
      final elapsedMs = positionMs - word.startMs;
      if (elapsedMs < 0) continue;
      if (elapsedMs >= durationMs) {
        settledRects.addAll(_sungRects(boxes, 1.0));
      } else {
        final frac = durationMs <= 0
            ? 1.0
            : (elapsedMs / durationMs).clamp(0.0, 1.0);
        currentRects = _sungRects(boxes, frac);
        currentLift =
            MornyePlayer.lyricFontSize *
            0.05 *
            _wordLiftFactor(elapsedMs, durationMs);
      }
    }
    _paintClipped(
      canvas,
      sweep.brightPainter,
      settledRects,
      Offset(0, -_settledLift),
    );
    if (currentRects.isNotEmpty) {
      _paintClipped(
        canvas,
        sweep.brightPainter,
        currentRects,
        Offset(0, -currentLift),
      );
    }
  }

  @override
  bool shouldRepaint(_WordSweepPainter oldDelegate) {
    return oldDelegate.positionMs != positionMs || oldDelegate.line != line;
  }
}

/// Layout cacheado del barrido por palabra: la maquetación brillante
/// de la línea entera (y su gemela de glow), las cajas de cada palabra
/// y sus fines efectivos. La clave es (línea por identidad, ancho,
/// estilos): si cambia la línea, el ancho o el estilo, se reconstruye
/// una sola vez.
class _SweepLayout {
  _SweepLayout({
    required this.line,
    required this.width,
    required this.dimStyle,
    required this.brightStyle,
    required this.brightPainter,
    required this.glowPainter,
    required this.wordBoxes,
    required this.wordEnds,
  });

  final LyricLine line;
  final double width;
  final TextStyle dimStyle;
  final TextStyle brightStyle;
  final TextPainter brightPainter;
  final TextPainter glowPainter;
  final List<List<Rect>> wordBoxes;
  final List<int> wordEnds;
}
