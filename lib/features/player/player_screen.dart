import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/providers/providers.dart';

/// Reproductor completo (fase 3 lo convierte en el morph de Mornye).
///
/// Estructura de la v1.12.0 Kotlin / Mornye §9: 3 páginas internas
/// (carátula / letra / A continuación) con el mismo morph, portada que se
/// achica a 72 dp en letra/cola, barrido de letra palabra por palabra,
/// botón de salida de audio (48 dp, entre letra y cola) con su etiqueta
/// "Playing on …", y pastilla de formato + hoja "Audio info" solo para
/// audio local (fase 5).
///
/// Fase 1: armazón con controles básicos conectados al canal del host.
enum PlayerPanel { cover, lyrics, upNext }

class PlayerScreen extends ConsumerStatefulWidget {
  const PlayerScreen({super.key});

  @override
  ConsumerState<PlayerScreen> createState() => _PlayerScreenState();
}

class _PlayerScreenState extends ConsumerState<PlayerScreen> {
  PlayerPanel _panel = PlayerPanel.cover;

  String _formatDuration(int ms) {
    final totalSeconds = ms ~/ 1000;
    final minutes = totalSeconds ~/ 60;
    final seconds = totalSeconds % 60;
    return '$minutes:${seconds.toString().padLeft(2, '0')}';
  }

  @override
  Widget build(BuildContext context) {
    final player = ref.watch(playerStateProvider);
    final host = ref.read(hostChannelProvider);
    final theme = Theme.of(context);
    return Scaffold(
      appBar: AppBar(
        leading: IconButton(
          icon: const Icon(Icons.keyboard_arrow_down),
          onPressed: () => Navigator.of(context).pop(),
          tooltip: 'Minimizar',
        ),
        title: const Text('Reproduciendo'),
        centerTitle: true,
      ),
      body: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 24),
        child: Column(
          children: <Widget>[
            const SizedBox(height: 16),
            // Portada (fase 3: morph 360 dp máx. ↔ 72 dp compacta).
            AspectRatio(
              aspectRatio: 1,
              child: Container(
                decoration: BoxDecoration(
                  color: theme.colorScheme.surfaceContainerHigh,
                  borderRadius: BorderRadius.circular(12),
                ),
                child: player.thumbnailUrl != null
                    ? ClipRRect(
                        borderRadius: BorderRadius.circular(12),
                        child: Image.network(
                          player.thumbnailUrl!,
                          fit: BoxFit.cover,
                        ),
                      )
                    : const Icon(Icons.music_note, size: 96),
              ),
            ),
            const SizedBox(height: 24),
            Text(
              player.title ?? 'Sin pista',
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: theme.textTheme.titleLarge?.copyWith(
                fontWeight: FontWeight.w600,
              ),
            ),
            Text(
              player.channel ?? '',
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: theme.textTheme.bodyMedium?.copyWith(
                color: theme.colorScheme.secondary,
              ),
            ),
            const SizedBox(height: 8),
            // Páginas: carátula / letra / A continuación (fase 3: morph).
            SegmentedButton<PlayerPanel>(
              segments: const <ButtonSegment<PlayerPanel>>[
                ButtonSegment(
                  value: PlayerPanel.cover,
                  label: Text('Carátula'),
                ),
                ButtonSegment(
                  value: PlayerPanel.lyrics,
                  label: Text('Letra'),
                ),
                ButtonSegment(
                  value: PlayerPanel.upNext,
                  label: Text('A continuación'),
                ),
              ],
              selected: <PlayerPanel>{_panel},
              onSelectionChanged: (selected) {
                setState(() => _panel = selected.first);
              },
            ),
            Expanded(
              child: Center(
                child: Text(
                  switch (_panel) {
                    PlayerPanel.cover => 'Carátula (fase 3: morph + letra)',
                    PlayerPanel.lyrics =>
                      'Letra con barrido palabra por palabra (fase 3)',
                    PlayerPanel.upNext =>
                      'A continuación con autoplay real (fase 3)',
                  },
                  textAlign: TextAlign.center,
                  style: theme.textTheme.bodyMedium?.copyWith(
                    color: theme.colorScheme.secondary,
                  ),
                ),
              ),
            ),
            // Progreso.
            Slider(
              value: player.durationMs > 0
                  ? (player.positionMs / player.durationMs).clamp(0.0, 1.0)
                  : 0.0,
              onChanged: (value) {
                host.seekTo((value * player.durationMs).toInt());
              },
            ),
            Row(
              mainAxisAlignment: MainAxisAlignment.spaceBetween,
              children: <Widget>[
                Text(_formatDuration(player.positionMs)),
                Text(_formatDuration(player.durationMs)),
              ],
            ),
            // Acciones: letra, salida de audio, cola (Mornye §10.1).
            Row(
              mainAxisAlignment: MainAxisAlignment.spaceBetween,
              children: <Widget>[
                IconButton(
                  icon: const Icon(Icons.format_quote),
                  tooltip: 'Letra',
                  onPressed: () =>
                      setState(() => _panel = PlayerPanel.lyrics),
                ),
                IconButton(
                  icon: const Icon(Icons.speaker_group_outlined),
                  tooltip: 'Salida de audio',
                  onPressed: () => host.showSystemOutputSwitcher(),
                ),
                IconButton(
                  icon: const Icon(Icons.list),
                  tooltip: 'A continuación',
                  onPressed: () =>
                      setState(() => _panel = PlayerPanel.upNext),
                ),
              ],
            ),
            const Text(
              'Playing on Phone',
              style: TextStyle(fontSize: 12),
            ),
            const SizedBox(height: 8),
            // Transporte.
            Row(
              mainAxisAlignment: MainAxisAlignment.center,
              children: <Widget>[
                IconButton(
                  icon: const Icon(Icons.skip_previous, size: 36),
                  onPressed: () => host.previous(),
                ),
                const SizedBox(width: 16),
                IconButton(
                  icon: Icon(
                    player.isPlaying
                        ? Icons.pause_circle_filled
                        : Icons.play_circle_filled,
                    size: 64,
                  ),
                  onPressed: () {
                    ref.read(playerStateProvider.notifier).togglePlay();
                    host.togglePlay();
                  },
                ),
                const SizedBox(width: 16),
                IconButton(
                  icon: const Icon(Icons.skip_next, size: 36),
                  onPressed: () => host.next(),
                ),
              ],
            ),
            const SizedBox(height: 24),
          ],
        ),
      ),
    );
  }
}
