import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/models/media.dart';
import '../../core/providers/providers.dart';
import '../../core/theme/mornye_motion.dart';
import '../../core/theme/mornye_tokens.dart';
import '../../widgets/mornye_sheet.dart';
import 'synced_lyrics_view.dart';

/// Reproductor completo (Mornye `now_playing_screen.dart`).
///
/// * Portada con el Hero `'now-playing-artwork'` compartido con la
///   pastilla: crece desde la pastilla al abrir (morph de rectángulo).
/// * Páginas: **0 = reproductor, 1 = letra, 2 = Up Next**. La portada
///   se achica de ~360 dp a 72 dp al ir a letra o Up Next.
/// * Cierre por arrastre hacia abajo (desde el tirador y la portada)
///   con `landingSpring` (500 ms / 0.22); al minimizar, la portada
///   "aterriza" en la pastilla y esta baja (dip) lo que el spring haya
///   pasado (`landingDipProvider`).
/// * Pastilla de formato con la fórmula `qualityLabel` de Mornye
///   (FORMATO + N-bit + kHz + kbps, kbps solo si bitDepth == 0).
/// * Menú de 3 puntos sin ítem "Descarga" genérico (Mornye solo lo
///   ofrece como "Guardar offline" para fuentes de red).
/// * El reproductor es oscuro en ambos temas, como en Mornye.
///
/// La salida de audio ("Playing on …") y la hoja Audio info son fase 5
/// y NO están aquí: no hay botón de salida ni etiqueta "Playing on Phone".
enum PlayerPanel { cover, lyrics, upNext }

class PlayerScreen extends ConsumerStatefulWidget {
  const PlayerScreen({super.key});

  @override
  ConsumerState<PlayerScreen> createState() => _PlayerScreenState();
}

class _PlayerScreenState extends ConsumerState<PlayerScreen>
    with SingleTickerProviderStateMixin {
  late final PageController _pageController;
  late final AnimationController _dragAnim;
  double _page = 0;
  bool _artistsExpanded = false;
  bool _seeking = false;
  double _seekValue = 0;
  Timer? _sleepTimer;
  int? _sleepMinutes;

  @override
  void initState() {
    super.initState();
    _pageController = PageController();
    _dragAnim = AnimationController.unbounded(vsync: this);
    _pageController.addListener(() {
      final page = _pageController.page;
      if (page != null && page != _page) {
        setState(() => _page = page);
      }
    });
  }

  @override
  void dispose() {
    _pageController.dispose();
    _dragAnim.dispose();
    _sleepTimer?.cancel();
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
    final host = ref.read(hostChannelProvider);
    final screenWidth = MediaQuery.sizeOf(context).width;
    final maxCover = (screenWidth - 48).clamp(0.0, 360.0);
    final coverSize =
        maxCover - (maxCover - 72) * _page.clamp(0.0, 1.0);
    final currentPanel = PlayerPanel.values[_page.round().clamp(0, 2)];
    return Theme(
      data: PocoyiTheme.dark,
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
          backgroundColor: PocoyiColors.darkBackground,
          body: SafeArea(
            child: Column(
              children: <Widget>[
                // Tirador + minimizar (el arrastre de cierre vive aquí
                // y en la portada; la letra tiene su propio scroll).
                GestureDetector(
                  behavior: HitTestBehavior.opaque,
                  onVerticalDragUpdate: (details) {
                    _dragAnim.value =
                        (_dragAnim.value + details.delta.dy).clamp(0.0, 600.0);
                  },
                  onVerticalDragEnd: (details) {
                    final velocity = details.primaryVelocity ?? 0;
                    if (_dragAnim.value > 120 || velocity > 500) {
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
                  },
                  child: Padding(
                    padding: const EdgeInsets.only(top: 8, bottom: 4),
                    child: Row(
                      children: <Widget>[
                        IconButton(
                          icon: const Icon(Icons.keyboard_arrow_down),
                          onPressed: _minimize,
                          tooltip: 'Minimizar',
                        ),
                        const Expanded(child: MornyeSheetHandle()),
                        const SizedBox(width: 48),
                      ],
                    ),
                  ),
                ),
                // Portada (Hero desde la pastilla; se achica a 72 dp en
                // letra / Up Next).
                GestureDetector(
                  onVerticalDragUpdate: (details) {
                    _dragAnim.value =
                        (_dragAnim.value + details.delta.dy).clamp(0.0, 600.0);
                  },
                  onVerticalDragEnd: (details) {
                    final velocity = details.primaryVelocity ?? 0;
                    if (_dragAnim.value > 120 || velocity > 500) {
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
                  },
                  child: Hero(
                    tag: 'now-playing-artwork',
                    child: SizedBox(
                      width: coverSize,
                      height: coverSize,
                      child: ClipRRect(
                        borderRadius: BorderRadius.circular(12),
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
                const SizedBox(height: 16),
                // Título + artistas (con "ver más" si son muchos).
                Padding(
                  padding: const EdgeInsets.symmetric(horizontal: 24),
                  child: Column(
                    children: <Widget>[
                      Text(
                        player.title ?? 'Sin pista',
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        textAlign: TextAlign.center,
                        style: Theme.of(context)
                            .textTheme
                            .titleLarge
                            ?.copyWith(fontWeight: FontWeight.w600),
                      ),
                      const SizedBox(height: 4),
                      GestureDetector(
                        onTap: () => setState(
                          () => _artistsExpanded = !_artistsExpanded,
                        ),
                        child: Text(
                          player.channel ?? '',
                          maxLines: _artistsExpanded ? null : 1,
                          overflow: _artistsExpanded
                              ? TextOverflow.visible
                              : TextOverflow.ellipsis,
                          textAlign: TextAlign.center,
                          style: Theme.of(context)
                              .textTheme
                              .bodyMedium
                              ?.copyWith(
                                color: PocoyiColors.darkSecondary,
                              ),
                        ),
                      ),
                      if (!_artistsExpanded &&
                          (player.channel ?? '').length > 40)
                        TextButton(
                          onPressed: () => setState(
                            () => _artistsExpanded = true,
                          ),
                          child: const Text('ver más'),
                        ),
                      const SizedBox(height: 8),
                      // Pastilla de formato (qualityLabel de Mornye).
                      // Oculta si no hay metadata de formato (streams).
                      if (player.formatInfo != null &&
                          player.formatInfo!.qualityLabel.isNotEmpty)
                        _QualityBadge(
                          label: player.formatInfo!.qualityLabel,
                        ),
                    ],
                  ),
                ),
                const SizedBox(height: 8),
                // Páginas: 0 reproductor / 1 letra / 2 Up Next.
                Expanded(
                  child: PageView(
                    controller: _pageController,
                    children: <Widget>[
                      _ControlsPage(
                        player: player,
                        seeking: _seeking,
                        seekValue: _seekValue,
                        onSeekStart: (value) {
                          setState(() {
                            _seeking = true;
                            _seekValue = value;
                          });
                        },
                        onSeekChanged: (value) {
                          setState(() => _seekValue = value);
                        },
                        onSeekEnd: (value) {
                          setState(() => _seeking = false);
                          host.seekTo(
                            (value * player.durationMs).toInt(),
                          );
                        },
                        onLyrics: () => _goToPage(PlayerPanel.lyrics),
                        onUpNext: () => _goToPage(PlayerPanel.upNext),
                        onMenu: () => _showActionsMenu(context, player),
                      ),
                      SyncedLyricsView(
                        videoId: player.videoId,
                        title: player.title ?? '',
                        artist: player.channel ?? '',
                        durationMs: player.durationMs,
                      ),
                      _UpNextPage(
                        player: player,
                        onPlayAt: (index) => host.playAt(index),
                      ),
                    ],
                  ),
                ),
                // Indicador de página (solo si hay más de una).
                Padding(
                  padding: const EdgeInsets.only(bottom: 8),
                  child: Row(
                    mainAxisAlignment: MainAxisAlignment.center,
                    children: <Widget>[
                      for (int i = 0; i < 3; i++)
                        Container(
                          width: 6,
                          height: 6,
                          margin: const EdgeInsets.symmetric(horizontal: 3),
                          decoration: BoxDecoration(
                            shape: BoxShape.circle,
                            color: i == currentPanel.index
                                ? Colors.white
                                : Colors.white.withValues(alpha: 0.3),
                          ),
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

  Future<void> _showActionsMenu(
    BuildContext context,
    PlayerState player,
  ) async {
    final host = ref.read(hostChannelProvider);
    final glassEnabled = ref.read(glassActuallyEnabledProvider);
    final messenger = ScaffoldMessenger.of(context);
    void snack(String message) {
      messenger.showSnackBar(SnackBar(content: Text(message)));
    }

    await showMornyeSheet<void>(
      context,
      glassEnabled: glassEnabled,
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          const MornyeSheetHandle(),
          const SizedBox(height: 8),
          _MenuItem(
            icon: player.isLiked ? Icons.star : Icons.star_border,
            label: 'Favorito',
            selected: player.isLiked,
            onTap: () {
              Navigator.of(context).pop();
              host.toggleLike();
            },
          ),
          _MenuItem(
            icon: Icons.share,
            label: 'Compartir',
            onTap: () {
              Navigator.of(context).pop();
              final link = player.videoId.isNotEmpty
                  ? 'https://music.youtube.com/watch?v=${player.videoId}'
                  : '${player.title ?? ''} - ${player.channel ?? ''}';
              Clipboard.setData(ClipboardData(text: link));
              snack('Enlace copiado');
            },
          ),
          _MenuItem(
            icon: Icons.playlist_add,
            label: 'Añadir a lista',
            onTap: () {
              Navigator.of(context).pop();
              snack('Las listas llegan en fase 6');
            },
          ),
          _MenuItem(
            icon: Icons.album_outlined,
            label: 'Ir al álbum',
            onTap: () {
              Navigator.of(context).pop();
              snack('Aún no disponible');
            },
          ),
          _MenuItem(
            icon: Icons.mic_none,
            label: 'Ir a artista',
            onTap: () {
              Navigator.of(context).pop();
              snack('Aún no disponible');
            },
          ),
          _MenuItem(
            icon: Icons.info_outline,
            label: 'Detalles',
            onTap: () {
              Navigator.of(context).pop();
              _showDetails(context, player);
            },
          ),
          _MenuItem(
            icon: Icons.format_quote,
            label: 'Share lyrics',
            onTap: () async {
              Navigator.of(context).pop();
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
              await Clipboard.setData(ClipboardData(text: text));
              snack('Letra copiada');
            },
          ),
          _MenuItem(
            icon: Icons.tune,
            label: 'Equalizer',
            onTap: () {
              Navigator.of(context).pop();
              snack('El ecualizador llega en fase 6');
            },
          ),
          _MenuItem(
            icon: Icons.speed,
            label: 'Tempo',
            subtitle: '${player.playbackSpeed}×',
            onTap: () {
              Navigator.of(context).pop();
              _showTempoMenu(context, player);
            },
          ),
          _MenuItem(
            icon: Icons.bedtime_outlined,
            label: 'Sleep timer',
            subtitle: _sleepMinutes == null
                ? 'Apagado'
                : '$_sleepMinutes min',
            onTap: () {
              Navigator.of(context).pop();
              _showSleepMenu(context);
            },
          ),
        ],
      ),
    );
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
      subtitle: subtitle != null ? Text(subtitle!) : null,
      onTap: onTap,
    );
  }
}

/// Página 0 del reproductor: progreso, transporte, volumen y acciones.
class _ControlsPage extends ConsumerWidget {
  const _ControlsPage({
    required this.player,
    required this.seeking,
    required this.seekValue,
    required this.onSeekStart,
    required this.onSeekChanged,
    required this.onSeekEnd,
    required this.onLyrics,
    required this.onUpNext,
    required this.onMenu,
  });

  final PlayerState player;
  final bool seeking;
  final double seekValue;
  final ValueChanged<double> onSeekStart;
  final ValueChanged<double> onSeekChanged;
  final ValueChanged<double> onSeekEnd;
  final VoidCallback onLyrics;
  final VoidCallback onUpNext;
  final VoidCallback onMenu;

  String _formatDuration(int ms) {
    final totalSeconds = ms ~/ 1000;
    final minutes = totalSeconds ~/ 60;
    final seconds = totalSeconds % 60;
    return '$minutes:${seconds.toString().padLeft(2, '0')}';
  }

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final host = ref.read(hostChannelProvider);
    final sliderValue = seeking
        ? seekValue
        : (player.durationMs > 0
            ? (player.positionMs / player.durationMs).clamp(0.0, 1.0)
            : 0.0);
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 24),
      child: Column(
        mainAxisAlignment: MainAxisAlignment.center,
        children: <Widget>[
          Slider(
            value: sliderValue,
            onChangeStart: onSeekStart,
            onChanged: onSeekChanged,
            onChangeEnd: onSeekEnd,
          ),
          Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: <Widget>[
              Text(
                _formatDuration(
                  seeking
                      ? (seekValue * player.durationMs).toInt()
                      : player.positionMs,
                ),
              ),
              Text(_formatDuration(player.durationMs)),
            ],
          ),
          const SizedBox(height: 8),
          Row(
            mainAxisAlignment: MainAxisAlignment.center,
            children: <Widget>[
              IconButton(
                icon: Icon(
                  player.shuffle ? Icons.shuffle_on : Icons.shuffle,
                ),
                color: player.shuffle
                    ? Theme.of(context).colorScheme.primary
                    : null,
                onPressed: () => host.toggleShuffle(),
                tooltip: 'Aleatorio',
              ),
              IconButton(
                icon: const Icon(Icons.skip_previous, size: 36),
                onPressed: () => host.previous(),
              ),
              const SizedBox(width: 8),
              IconButton(
                icon: Icon(
                  player.isPlaying
                      ? Icons.pause_circle_filled
                      : Icons.play_circle_filled,
                  size: 64,
                ),
                onPressed: () => host.togglePlay(),
              ),
              const SizedBox(width: 8),
              IconButton(
                icon: const Icon(Icons.skip_next, size: 36),
                onPressed: () => host.next(),
              ),
              IconButton(
                icon: Icon(
                  switch (player.repeatMode) {
                    1 => Icons.repeat_on,
                    2 => Icons.repeat_one_on,
                    _ => Icons.repeat,
                  },
                ),
                color: player.repeatMode != 0
                    ? Theme.of(context).colorScheme.primary
                    : null,
                onPressed: () => host.cycleRepeatMode(),
                tooltip: 'Repetir',
              ),
            ],
          ),
          const SizedBox(height: 8),
          Row(
            children: <Widget>[
              const Icon(Icons.volume_down, size: 20),
              Expanded(
                child: Slider(
                  value: player.volume.clamp(0.0, 1.0),
                  onChanged: (value) => host.setVolume(value),
                ),
              ),
              const Icon(Icons.volume_up, size: 20),
            ],
          ),
          const SizedBox(height: 8),
          Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: <Widget>[
              IconButton(
                icon: const Icon(Icons.format_quote),
                tooltip: 'Letra',
                onPressed: onLyrics,
              ),
              IconButton(
                icon: const Icon(Icons.more_horiz),
                tooltip: 'Más opciones',
                onPressed: onMenu,
              ),
              IconButton(
                icon: const Icon(Icons.list),
                tooltip: 'A continuación',
                onPressed: onUpNext,
              ),
            ],
          ),
        ],
      ),
    );
  }
}

/// Página 2 del reproductor: "Seguir escuchando" (Up Next).
///
/// Fuente: la cola real del reproductor (`PlayerState.queue`) + el
/// índice actual. El refill de autoplay lo hace el host (PlayerHost)
/// cuando la cola se acaba, con el motor Kotlin (fetchAutoplay
/// next→automix RDAMVM de la v1.11.0); en el repo de Mornye no existe
/// `fetchAutoplay`.
class _UpNextPage extends StatelessWidget {
  const _UpNextPage({required this.player, required this.onPlayAt});

  final PlayerState player;
  final ValueChanged<int> onPlayAt;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    if (player.queue.isEmpty) {
      return const Center(child: Text('La cola está vacía'));
    }
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Padding(
          padding: const EdgeInsets.fromLTRB(24, 8, 24, 12),
          child: Text(
            'Seguir escuchando',
            style: theme.textTheme.titleMedium?.copyWith(
              fontWeight: FontWeight.w600,
            ),
          ),
        ),
        Expanded(
          child: ListView.builder(
            padding: const EdgeInsets.symmetric(horizontal: 12),
            itemCount: player.queue.length,
            itemBuilder: (context, index) {
              final track = player.queue[index];
              final isCurrent = index == player.currentIndex;
              return ListTile(
                leading: ClipRRect(
                  borderRadius: BorderRadius.circular(6),
                  child: Container(
                    width: 44,
                    height: 44,
                    color: PocoyiColors.darkSurfaceVariant,
                    child: track.thumbnailUrl != null
                        ? Image.network(
                            track.thumbnailUrl!,
                            fit: BoxFit.cover,
                          )
                        : const Icon(Icons.music_note),
                  ),
                ),
                title: Text(
                  track.title,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: isCurrent
                      ? TextStyle(
                          color: theme.colorScheme.primary,
                          fontWeight: FontWeight.w600,
                        )
                      : null,
                ),
                subtitle: Text(
                  track.channel,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                ),
                trailing: isCurrent
                    ? Icon(
                        Icons.equalizer,
                        color: theme.colorScheme.primary,
                      )
                    : null,
                onTap: () => onPlayAt(index),
              );
            },
          ),
        ),
      ],
    );
  }
}
