import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/models/media.dart';
import '../../core/providers/providers.dart';

/// Descargas (= Biblioteca): cola y archivos locales.
///
/// Diseño de la biblioteca de Mornye (verificado contra
/// mornyeapp/Mornye, clon fresco 2026-12-09):
/// - Cabecera grande de pestaña (`AppSliverHeader.tabRoot`,
///   `lib/widgets/app_sliver_header.dart`): título `titleLarge` (22),
///   contenido alineado al margen de página 20
///   (`mornyePageMargin`, `lib/utils/adaptive_layout.dart:245`).
/// - Filas de álbum (`_buildAlbumTile`, mornye_library_screen.dart:1769):
///   portada 48 radio 8, título 16, subtítulo 14 `onSurfaceVariant`,
///   filas alineadas al margen 20.
/// - Estado vacío (`EmptyState`, error_card.dart:120): icono 52
///   `onSurfaceVariant`, gap 16, título `titleLarge` 22 w700, mensaje
///   gap 8, `bodyLarge` 17 `onSurfaceVariant`, padding 24.
///
/// Solo diseño: los datos siguen siendo las descargas reales del host
/// (Room en nativo). Cuando la fase 4 traiga la biblioteca local, la
/// vista general de Mornye son filas de sección de 51 pt
/// (`MornyeLibrarySectionRow`, mornye_library_sections.dart:148: icono
/// 26, etiqueta 17, chevron 18 `onSurfaceVariant` 0.6) seguidas de la
/// cuadrícula de álbumes de ~160 pt, 2 columnas en teléfono, gap 20
/// (mornye_library_screen.dart:908-955).
///
/// En fase 4 se conecta el EventChannel `downloads` del host (Room en
/// nativo) y las acciones cancelar/borrar/reintentar. Al migrar, la
/// biblioteca interna (Room) NO se traspasa de la app Kotlin: la primera
/// vez se escanean los archivos ya descargados en
/// `Music/PocoyiTUBE Music` (carpeta pública compartida).
class DownloadsScreen extends ConsumerWidget {
  const DownloadsScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final downloadsAsync = ref.watch(downloadsProvider);
    return CustomScrollView(
      slivers: <Widget>[
        SliverAppBar.large(
          // Mornye: el título grande de la pestaña es `titleLarge` (22).
          title: Text(
            'Biblioteca',
            style: Theme.of(context).textTheme.titleLarge,
          ),
        ),
        downloadsAsync.when(
          data: (downloads) {
            if (downloads.isEmpty) {
              return const SliverFillRemaining(
                hasScrollBody: false,
                child: _EmptyDownloads(),
              );
            }
            return SliverList(
              delegate: SliverChildBuilderDelegate(
                (context, index) {
                  final item = downloads[index];
                  final playable = item.status == 'COMPLETED' &&
                      item.filePath != null &&
                      item.filePath!.isNotEmpty;
                  return _DownloadRow(
                    item: item,
                    playable: playable,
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
                childCount: downloads.length,
              ),
            );
          },
          loading: () => const SliverFillRemaining(
            hasScrollBody: false,
            child: Center(child: CircularProgressIndicator()),
          ),
          error: (error, _) => SliverFillRemaining(
            hasScrollBody: false,
            child: Center(child: Text('Error: $error')),
          ),
        ),
      ],
    );
  }
}

class _EmptyDownloads extends StatelessWidget {
  const _EmptyDownloads();

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Center(
      child: Padding(
        padding: const EdgeInsets.all(24),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            Icon(
              Icons.download_done,
              size: 52,
              color: theme.colorScheme.onSurfaceVariant,
            ),
            const SizedBox(height: 16),
            Text(
              'No hay descargas todavía',
              textAlign: TextAlign.center,
              style: theme.textTheme.titleLarge?.copyWith(
                fontSize: 22,
                fontWeight: FontWeight.w700,
              ),
            ),
            const SizedBox(height: 8),
            Text(
              'Las canciones que descargues aparecerán aquí. '
              'Los archivos que ya bajaste con la versión Kotlin '
              'siguen en Music/PocoyiTUBE Music y se importarán '
              'al abrir la app por primera vez (fase 4).',
              textAlign: TextAlign.center,
              style: theme.textTheme.bodyLarge?.copyWith(
                fontSize: 17,
                color: theme.colorScheme.onSurfaceVariant,
              ),
            ),
          ],
        ),
      ),
    );
  }
}

/// Una descarga: portada 48 radio 8, título 16, subtítulo 14
/// `onSurfaceVariant`, alineada al margen de página 20 (Mornye
/// `_buildAlbumTile`, mornye_library_screen.dart:1769).
class _DownloadRow extends StatelessWidget {
  const _DownloadRow({
    required this.item,
    required this.playable,
    required this.onTap,
  });

  final DownloadEntity item;
  final bool playable;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return ListTile(
      contentPadding: const EdgeInsets.symmetric(horizontal: 20, vertical: 4),
      leading: ClipRRect(
        borderRadius: BorderRadius.circular(8),
        child: Container(
          width: 48,
          height: 48,
          color: theme.colorScheme.surfaceContainerHigh,
          child: item.thumbnailUrl != null
              ? Image.network(item.thumbnailUrl!, fit: BoxFit.cover)
              : const Icon(Icons.music_note),
        ),
      ),
      title: Text(
        item.title,
        maxLines: 1,
        overflow: TextOverflow.ellipsis,
        style: const TextStyle(fontSize: 16),
      ),
      subtitle: Text(
        '${item.channel} · ${item.status}',
        maxLines: 1,
        overflow: TextOverflow.ellipsis,
        style: TextStyle(
          fontSize: 14,
          color: theme.colorScheme.onSurfaceVariant,
        ),
      ),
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
      onTap: onTap,
    );
  }
}
