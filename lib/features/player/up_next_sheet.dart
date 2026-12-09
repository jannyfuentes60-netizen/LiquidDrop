import 'package:flutter/cupertino.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/models/media.dart';
import '../../core/providers/providers.dart';
import '../../core/theme/mornye_tokens.dart';
import '../../widgets/mornye_sheet.dart';

/// "Seguir escuchando" — PORT FIEL de Mornye fase 3.3
/// (`mornye_player_queue.dart`, `player_queue_sheet.dart`).
///
/// En Mornye la cola es la **página 2** del reproductor (no una hoja):
/// `UpNextPage` va en el `PageView` del reproductor. La hoja
/// (`showUpNextSheet`, mismo contenido en `showMornyeSheet`) queda
/// para quien la abra desde fuera del reproductor.
///
/// * Botones de modo (shuffle / repeat / autoplay): cápsulas
///   `StadiumBorder`, fondo blanco 0.30 seleccionado / 0.12 apagado,
///   alto mínimo 44 dp, padding horizontal 8, icono 24 dp.
///   AutoMix NO va (decisión del usuario).
/// * Título "Seguir escuchando" (`titleLarge` w600) + subtítulo
///   "Autoplay desde la biblioteca" cuando el autoplay está activo y
///   no hay repeat; guardar como playlist (28 dp, icono 17) y
///   bloqueo de cola.
/// * Filas: portada 44 dp radio 6, radio de fila 16 dp; la actual con
///   fondo blanco 0.12 + play/pausa 18 dp y título en primary w600.
///   Se abre en la rola que suena (con la anterior aún visible).
/// * Cada fila tiene su press (InkWell) y su háptico ligero; tap →
///   `playAt(index)` del host.
/// * El refill de autoplay sigue siendo el del host (`fetchAutoplay`).
class UpNextPage extends ConsumerStatefulWidget {
  const UpNextPage({
    super.key,
    required this.player,
    required this.onPlayAt,
    this.onClose,
  });

  final PlayerState player;
  final ValueChanged<int> onPlayAt;

  /// Cierra la superficie que contiene la cola (hoja). En la página
  /// del reproductor es null: ahí la cola se cierra volviendo a la
  /// página 0.
  final VoidCallback? onClose;

  @override
  ConsumerState<UpNextPage> createState() => _UpNextPageState();
}

class _UpNextPageState extends ConsumerState<UpNextPage> {
  final ScrollController _scrollController = ScrollController();

  /// Bloqueo de cola (Mornye `queueLocked`): ajuste local; el host no
  /// expone reordenar, así que solo queda el estado del candado.
  bool _locked = false;

  static const double _rowHeight = 58;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted || !_scrollController.hasClients) return;
      final index = widget.player.currentIndex.clamp(0, 1000000);
      final offset = (index * _rowHeight - 100).clamp(
        0.0,
        _scrollController.position.maxScrollExtent,
      );
      _scrollController.jumpTo(offset);
    });
  }

  @override
  void dispose() {
    _scrollController.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final host = ref.read(hostChannelProvider);
    final player = widget.player;
    final messenger = ScaffoldMessenger.of(context);
    void snack(String message) {
      messenger.showSnackBar(SnackBar(content: Text(message)));
    }

    final autoplayOn = true; // El autoplay lo maneja el host siempre.
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        // Botones de modo: shuffle / repeat / autoplay (Mornye).
        Padding(
          padding: const EdgeInsets.fromLTRB(28, 8, 28, 0),
          child: Row(
            children: <Widget>[
              _ModeButton(
                icon: CupertinoIcons.shuffle,
                label: player.shuffle ? 'Aleatorio on' : 'Aleatorio off',
                selected: player.shuffle,
                onPressed: () {
                  HapticFeedback.lightImpact();
                  host.toggleShuffle();
                },
              ),
              const SizedBox(width: 12),
              _ModeButton(
                icon: player.repeatMode == 2
                    ? CupertinoIcons.repeat_1
                    : CupertinoIcons.repeat,
                label: switch (player.repeatMode) {
                  1 => 'Repetir todo',
                  2 => 'Repetir una',
                  _ => 'Sin repetir',
                },
                selected: player.repeatMode != 0,
                onPressed: () {
                  HapticFeedback.lightImpact();
                  host.cycleRepeatMode();
                },
              ),
              const SizedBox(width: 12),
              _ModeButton(
                icon: CupertinoIcons.infinite,
                label: 'Autoplay on',
                selected: true,
                onPressed: () => snack('El autoplay lo maneja el host'),
              ),
            ],
          ),
        ),
        // Título + guardar como playlist + bloqueo de cola.
        Padding(
          padding: const EdgeInsets.fromLTRB(28, 12, 12, 12),
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.center,
            children: <Widget>[
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Text(
                      'Seguir escuchando',
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: theme.textTheme.titleLarge?.copyWith(
                        fontWeight: FontWeight.w600,
                        color: Colors.white,
                      ),
                    ),
                    if (autoplayOn && player.repeatMode == 0)
                      Text(
                        'Autoplay desde la biblioteca',
                        style: theme.textTheme.bodySmall?.copyWith(
                          color: Colors.white.withValues(alpha: 0.7),
                        ),
                      ),
                  ],
                ),
              ),
              IconButton(
                icon: const Icon(CupertinoIcons.text_badge_plus, size: 20),
                color: Colors.white,
                tooltip: 'Guardar como playlist',
                onPressed: () => snack('Guardar como playlist llega en fase 6'),
              ),
              IconButton(
                icon: Icon(
                  _locked ? CupertinoIcons.lock_fill : CupertinoIcons.lock,
                  size: 20,
                ),
                color: Colors.white,
                tooltip: _locked ? 'Cola bloqueada' : 'Bloquear cola',
                onPressed: () {
                  HapticFeedback.lightImpact();
                  setState(() => _locked = !_locked);
                },
              ),
            ],
          ),
        ),
        if (player.queue.isEmpty)
          const Expanded(child: Center(child: Text('La cola está vacía')))
        else
          Expanded(
            child: ListView.builder(
              controller: _scrollController,
              padding: const EdgeInsets.symmetric(horizontal: 12),
              itemCount: player.queue.length,
              itemExtent: _rowHeight,
              itemBuilder: (context, index) {
                final track = player.queue[index];
                final isCurrent = index == player.currentIndex;
                return Padding(
                  padding: const EdgeInsets.symmetric(vertical: 1),
                  child: Material(
                    color: Colors.transparent,
                    child: InkWell(
                      borderRadius: BorderRadius.circular(16),
                      splashColor: Colors.white.withValues(alpha: 0.10),
                      onTap: () {
                        HapticFeedback.lightImpact();
                        widget.onClose?.call();
                        widget.onPlayAt(index);
                      },
                      child: Container(
                        decoration: BoxDecoration(
                          color: isCurrent
                              ? Colors.white.withValues(alpha: 0.12)
                              : Colors.transparent,
                          borderRadius: BorderRadius.circular(16),
                        ),
                        child: ListTile(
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
                            style: theme.textTheme.bodyMedium?.copyWith(
                              color: PocoyiColors.darkSecondary,
                            ),
                          ),
                          trailing: isCurrent
                              ? Icon(
                                  player.isPlaying
                                      ? Icons.pause
                                      : Icons.play_arrow,
                                  size: 18,
                                )
                              : null,
                        ),
                      ),
                    ),
                  ),
                );
              },
            ),
          ),
      ],
    );
  }
}

/// Botón de modo de la cola (Mornye `modeButton`): cápsula con fondo
/// blanco 0.30 seleccionado / 0.12 apagado, alto mínimo 44 dp.
class _ModeButton extends StatelessWidget {
  const _ModeButton({
    required this.icon,
    required this.label,
    required this.selected,
    required this.onPressed,
  });

  final IconData icon;
  final String label;
  final bool selected;
  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) {
    return Expanded(
      child: Semantics(
        selected: selected,
        child: Tooltip(
          message: label,
          child: FilledButton(
            style: FilledButton.styleFrom(
              backgroundColor: Colors.white.withValues(
                alpha: selected ? 0.30 : 0.12,
              ),
              foregroundColor: Colors.white,
              minimumSize: const Size(0, 44),
              padding: const EdgeInsets.symmetric(horizontal: 8),
              shape: const StadiumBorder(),
            ),
            onPressed: onPressed,
            child: Icon(icon, semanticLabel: label, size: 24),
          ),
        ),
      ),
    );
  }
}

/// Hoja "A continuación" con el mismo contenido de la página 2, en
/// `showMornyeSheet` (vidrio real, entrada slow 500 ms / salida fast
/// 250 ms). El arrastre hacia abajo en la hoja minimiza el
/// reproductor (no solo la hoja); el scrim y Atrás solo cierran la hoja.
Future<void> showUpNextSheet(
  BuildContext context, {
  required PlayerState player,
  required ValueChanged<int> onPlayAt,
  required VoidCallback onMinimizePlayer,
}) {
  return showMornyeSheet<void>(
    context,
    child: GestureDetector(
      behavior: HitTestBehavior.opaque,
      // El arrastre hacia abajo en la hoja minimiza el reproductor
      // (no solo la hoja); el scrim y Atrás solo cierran la hoja.
      onVerticalDragEnd: (details) {
        if ((details.primaryVelocity ?? 0) > 1000) {
          Navigator.of(context).pop();
          onMinimizePlayer();
        }
      },
      child: SizedBox(
        height: MediaQuery.sizeOf(context).height * 0.72,
        child: UpNextPage(
          player: player,
          onPlayAt: onPlayAt,
          onClose: () => Navigator.of(context).pop(),
        ),
      ),
    ),
  );
}
