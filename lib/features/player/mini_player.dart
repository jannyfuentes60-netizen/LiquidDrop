import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/providers/providers.dart';
import '../../widgets/mornye_glass.dart';

/// La pastilla del mini reproductor (Mornye §4.5).
///
/// Altura fija de 48 dp; el texto de artistas va en una sola línea con
/// elipsis (aunque sean muchos). Aparece al instante al picar una rola
/// (el host muestra el estado "cargando") y no bloquea el resto de la app.
/// Sin pista cargada no se muestra y la barra queda sola.
///
/// Fase 3: gestos (deslizar arriba abre el reproductor, de lado cambia de
/// pista), portada Hero hacia el reproductor completo y estado compacto al
/// colapsar la barra.
class MiniPlayer extends ConsumerWidget {
  const MiniPlayer({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final player = ref.watch(playerStateProvider);
    final glassMode = ref.watch(glassModeProvider);
    if (!player.hasTrack) return const SizedBox.shrink();

    final theme = Theme.of(context);
    return MornyeGlass.chrome(
      enabled: glassMode != GlassMode.off,
      child: Material(
        color: Colors.transparent,
        child: InkWell(
          onTap: () => context.push('/player'),
          borderRadius: BorderRadius.circular(32),
          child: SizedBox(
            height: 48,
            child: Row(
              children: <Widget>[
                const SizedBox(width: 12),
                ClipRRect(
                  borderRadius: BorderRadius.circular(12),
                  child: Container(
                    width: 38,
                    height: 38,
                    color: theme.colorScheme.surfaceContainerHigh,
                    child: player.thumbnailUrl != null
                        ? Image.network(
                            player.thumbnailUrl!,
                            fit: BoxFit.cover,
                          )
                        : const Icon(Icons.music_note),
                  ),
                ),
                const SizedBox(width: 12),
                Expanded(
                  child: Column(
                    mainAxisAlignment: MainAxisAlignment.center,
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: <Widget>[
                      Text(
                        player.title ?? '',
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: theme.textTheme.titleSmall?.copyWith(
                          fontWeight: FontWeight.w600,
                        ),
                      ),
                      Text(
                        player.channel ?? '',
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: theme.textTheme.bodySmall?.copyWith(
                          color: theme.colorScheme.secondary,
                        ),
                      ),
                    ],
                  ),
                ),
                IconButton(
                  icon: Icon(
                    player.isPlaying ? Icons.pause : Icons.play_arrow,
                  ),
                  onPressed: () {
                    ref.read(playerStateProvider.notifier).togglePlay();
                    ref.read(hostChannelProvider).togglePlay();
                  },
                ),
                IconButton(
                  icon: const Icon(Icons.skip_next),
                  onPressed: () =>
                      ref.read(hostChannelProvider).next(),
                ),
                const SizedBox(width: 4),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
