import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/models/media.dart';
import '../../core/providers/providers.dart';
import '../../core/theme/mornye_tokens.dart';
import '../../widgets/mornye_chrome.dart';

/// Hoja "A continuación" (Kotlin `UpNextPanel`, v1.12.0).
///
/// Sube desde abajo sobre la portada: 72% de alto, radio superior 32 dp,
/// scrim negro 0.30, tirador arriba. Entrada slow + fade 200 ms, salida
/// 180 ms. El arrastre hacia abajo en la hoja **minimiza el reproductor**
/// (no solo la hoja); scrim, botón de cola y Atrás solo cierran la hoja.
///
/// Cabecera (Mornye): "Seguir escuchando" + guardar como playlist +
/// bloqueo de cola + autoplay / repeat / shuffle. Filas (Mornye +
/// BitChord): portada 44 dp radio 6, radio de fila 16 dp, gap 2 dp;
/// actual con fondo blanco 0.12 + play/pausa 18 dp; se abre en la rola
/// que suena (con la anterior aún visible).
///
/// El refill de autoplay sigue siendo el del host (`fetchAutoplay`
/// next → automix RDAMVM).
Future<void> showUpNextSheet(
  BuildContext context, {
  required PlayerState player,
  required ValueChanged<int> onPlayAt,
  required VoidCallback onMinimizePlayer,
  required bool glassEnabled,
}) {
  return Navigator.of(context).push<void>(
    PageRouteBuilder<void>(
      opaque: false,
      barrierDismissible: true,
      barrierColor: Colors.black.withValues(alpha: 0.30),
      barrierLabel: 'Cerrar',
      transitionDuration: const Duration(milliseconds: 200),
      reverseTransitionDuration: const Duration(milliseconds: 180),
      pageBuilder: (context, animation, secondaryAnimation) {
        return _UpNextSheet(
          player: player,
          onPlayAt: onPlayAt,
          onMinimizePlayer: onMinimizePlayer,
          glassEnabled: glassEnabled,
        );
      },
      transitionsBuilder: (context, animation, secondaryAnimation, child) {
        final curved = CurvedAnimation(
          parent: animation,
          curve: Curves.easeOut,
          reverseCurve: Curves.easeIn,
        );
        return SlideTransition(
          position:
              Tween<Offset>(begin: const Offset(0, 1), end: Offset.zero)
                  .animate(curved),
          child: FadeTransition(opacity: curved, child: child),
        );
      },
    ),
  );
}

class _UpNextSheet extends ConsumerStatefulWidget {
  const _UpNextSheet({
    required this.player,
    required this.onPlayAt,
    required this.onMinimizePlayer,
    required this.glassEnabled,
  });

  final PlayerState player;
  final ValueChanged<int> onPlayAt;
  final VoidCallback onMinimizePlayer;
  final bool glassEnabled;

  @override
  ConsumerState<_UpNextSheet> createState() => _UpNextSheetState();
}

class _UpNextSheetState extends ConsumerState<_UpNextSheet> {
  final ScrollController _scrollController = ScrollController();

  /// Bloqueo de cola (Mornye): ajuste local; desactiva el reordenar
  /// (que el host no expone, así que solo queda el estado del candado).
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

  void _minimizeFromSheet(DragEndDetails details) {
    final velocity = details.primaryVelocity ?? 0;
    // El arrastre hacia abajo en la hoja minimiza el reproductor.
    // (El desplazamiento en vivo no se sigue: solo el umbral al soltar,
    // igual que el cierre por arrastre del reproductor.)
    if (velocity > 1000) {
      Navigator.of(context).pop();
      widget.onMinimizePlayer();
    }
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

    return Align(
      alignment: Alignment.bottomCenter,
      child: SizedBox(
        height: MediaQuery.sizeOf(context).height * 0.72,
        width: double.infinity,
        child: MornyeGlass.navigation(
          radius: 32,
          firstInGroup: true,
          lastInGroup: false,
          blurEnabled: widget.glassEnabled,
          child: Material(
            color: Colors.transparent,
            child: SafeArea(
              top: false,
              child: Column(
                children: <Widget>[
                  // Tirador: el arrastre hacia abajo minimiza el
                  // reproductor, no solo la hoja.
                  GestureDetector(
                    behavior: HitTestBehavior.opaque,
                    onVerticalDragEnd: _minimizeFromSheet,
                    child: const Padding(
                      padding: EdgeInsets.only(top: 8, bottom: 4),
                      child: _SheetHandle(),
                    ),
                  ),
                  Padding(
                    padding: const EdgeInsets.fromLTRB(24, 4, 12, 12),
                    child: Row(
                      children: <Widget>[
                        Expanded(
                          child: Text(
                            'Seguir escuchando',
                            style: theme.textTheme.titleMedium?.copyWith(
                              fontWeight: FontWeight.w600,
                            ),
                          ),
                        ),
                        IconButton(
                          icon: const Icon(Icons.playlist_add),
                          tooltip: 'Guardar como playlist',
                          onPressed: () => snack(
                            'Guardar como playlist llega en fase 6',
                          ),
                        ),
                        IconButton(
                          icon: Icon(
                            _locked ? Icons.lock : Icons.lock_open,
                          ),
                          tooltip: _locked
                              ? 'Cola bloqueada'
                              : 'Bloquear cola',
                          onPressed: () =>
                              setState(() => _locked = !_locked),
                        ),
                        IconButton(
                          icon: const Icon(Icons.auto_awesome),
                          tooltip: 'Autoplay',
                          onPressed: () => snack(
                            'El autoplay lo maneja el host',
                          ),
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
                              ? theme.colorScheme.primary
                              : null,
                          tooltip: 'Repetir',
                          onPressed: () => host.cycleRepeatMode(),
                        ),
                        IconButton(
                          icon: Icon(
                            player.shuffle ? Icons.shuffle_on : Icons.shuffle,
                          ),
                          color: player.shuffle
                              ? theme.colorScheme.primary
                              : null,
                          tooltip: 'Aleatorio',
                          onPressed: () => host.toggleShuffle(),
                        ),
                      ],
                    ),
                  ),
                  if (player.queue.isEmpty)
                    const Expanded(
                      child: Center(child: Text('La cola está vacía')),
                    )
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
                                onTap: () {
                                  Navigator.of(context).pop();
                                  widget.onPlayAt(index);
                                },
                              ),
                            ),
                          );
                        },
                      ),
                    ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class _SheetHandle extends StatelessWidget {
  const _SheetHandle();

  @override
  Widget build(BuildContext context) {
    return Center(
      child: Container(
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
      ),
    );
  }
}
