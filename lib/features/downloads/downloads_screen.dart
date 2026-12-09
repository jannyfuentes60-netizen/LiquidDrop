import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/models/media.dart';
import '../../core/providers/providers.dart';

/// Descargas (= Biblioteca): cola y archivos locales.
///
/// En fase 4 se conecta el EventChannel `downloads` del host (Room en
/// nativo) y las acciones cancelar/borrar/reintentar. En fase 1 muestra
/// el estado vacío. Al migrar, la biblioteca interna (Room) NO se traspasa
/// de la app Kotlin: la primera vez se escanean los archivos ya
/// descargados en `Music/PocoyiTUBE Music` (carpeta pública compartida).
class DownloadsScreen extends ConsumerWidget {
  const DownloadsScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final downloadsAsync = ref.watch(downloadsProvider);
    final theme = Theme.of(context);
    return Scaffold(
      appBar: AppBar(title: const Text('Descargas')),
      body: downloadsAsync.when(
        data: (downloads) {
          if (downloads.isEmpty) {
            return Center(
              child: Padding(
                padding: const EdgeInsets.all(32),
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  children: <Widget>[
                    Icon(
                      Icons.download_done,
                      size: 64,
                      color: theme.colorScheme.secondary,
                    ),
                    const SizedBox(height: 16),
                    Text(
                      'No hay descargas todavía',
                      style: theme.textTheme.titleMedium,
                    ),
                    const SizedBox(height: 8),
                    Text(
                      'Las canciones que descargues aparecerán aquí. '
                      'Los archivos que ya bajaste con la versión Kotlin '
                      'siguen en Music/PocoyiTUBE Music y se importarán '
                      'al abrir la app por primera vez (fase 4).',
                      textAlign: TextAlign.center,
                      style: theme.textTheme.bodyMedium?.copyWith(
                        color: theme.colorScheme.secondary,
                      ),
                    ),
                  ],
                ),
              ),
            );
          }
          return ListView.builder(
            itemCount: downloads.length,
            itemBuilder: (context, index) {
              final item = downloads[index];
              final playable = item.status == 'COMPLETED' &&
                  item.filePath != null &&
                  item.filePath!.isNotEmpty;
              return ListTile(
                leading: const Icon(Icons.music_note),
                title: Text(
                  item.title,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                ),
                subtitle: Text('${item.channel} · ${item.status}'),
                trailing: item.status == 'DOWNLOADING'
                    ? SizedBox(
                        width: 24,
                        height: 24,
                        child: CircularProgressIndicator(
                          value: item.progress / 100,
                        ),
                      )
                    : null,
                // Fase 3: una descarga completada suena como archivo
                // local (pastilla de formato con datos reales).
                onTap: playable
                    ? () {
                        ref.read(hostChannelProvider).playStream(
                              MediaItem(
                                id: 'local:${item.id}',
                                title: item.title,
                                channel: item.channel,
                                thumbnailUrl: item.thumbnailUrl,
                                webpageUrl: item.filePath,
                                isLocal: true,
                              ),
                            );
                      }
                    : null,
              );
            },
          );
        },
        loading: () => const Center(child: CircularProgressIndicator()),
        error: (error, _) => Center(child: Text('Error: $error')),
      ),
    );
  }
}
