import 'dart:async';

import 'package:flutter/cupertino.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/models/media.dart';
import '../../core/providers/providers.dart';
import '../../widgets/mornye_menu.dart';

/// Descargas (= Biblioteca): vista general de Mornye + lista de descargas.
///
/// Diseño de la biblioteca de Mornye (verificado contra
/// mornyeapp/Mornye, clon fresco 2026-12-09):
/// - Cabecera grande de pestaña (`AppSliverHeader.tabRoot`,
///   `lib/widgets/app_sliver_header.dart`): título `titleLarge` (22),
///   contenido alineado al margen de página 20
///   (`mornyePageMargin`, `lib/utils/adaptive_layout.dart:245`).
/// - Filas de sección de la vista general
///   (`MornyeLibrarySectionRow`, mornye_library_sections.dart:148):
///   altura 51, icono 26, gap 13, etiqueta 17, chevron 18
///   `onSurfaceVariant` 0.6, padding interno 12 (así la fila se alinea
///   al margen 20 con un padding exterior de 8), badge con el conteo
///   antes del chevron en la fila de Descargas.
/// - Filas de álbum (`_buildAlbumTile`, mornye_library_screen.dart:1769):
///   portada 48 radio 8, título 16, subtítulo 14 `onSurfaceVariant`,
///   filas alineadas al margen 20.
/// - Estado vacío (`EmptyState`, error_card.dart:120): icono 52
///   `onSurfaceVariant`, gap 16, título `titleLarge` 22 w700, mensaje
///   gap 8, `bodyLarge` 17 `onSurfaceVariant`, padding 24.
///
/// Qué está completo y qué queda para la fase 4 (biblioteca local):
/// - COMPLETO: las filas de sección de la vista general y la lista de
///   descargas (la sección "Descargas" de Mornye, con su badge de
///   descargas activas y su menú contextual: Reproducir / Cancelar).
/// - PENDIENTE FASE 4 (anotado, no inventado): la cuadrícula de álbumes
///   de la vista general (~160 pt, 2 columnas en teléfono, gap 20,
///   mornye_library_screen.dart:908-955) necesita los álbumes locales,
///   que hoy no existen en Flutter. Tampoco existen las páginas de
///   Canciones, Álbumes, Artistas, Listas, Géneros ni Carpetas: sus
///   filas están visibles (para que la vista general se vea como la de
///   Mornye) pero avisan que llegan con la biblioteca local en vez de
///   abrir una página vacía o inventar contenido. Al migrar, la
///   biblioteca interna (Room) NO se traspasa de la app Kotlin: la
///   primera vez se escanean los archivos ya descargados en
///   `Music/PocoyiTUBE Music` (carpeta pública compartida).
/// - PENDIENTE FASE 4: borrar y reintentar una descarga. El host hoy
///   solo expone `cancelDownload`; no hay método de borrado ni de
///   reintento, así que el menú no los ofrece (no se simulan).
class DownloadsScreen extends ConsumerWidget {
  const DownloadsScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final downloadsAsync = ref.watch(downloadsProvider);
    final activeCount =
        downloadsAsync.value
            ?.where((d) => d.status == 'DOWNLOADING' || d.status == 'QUEUED')
            .length ??
        0;
    // Ancla de la lista de descargas: la fila "Descargas" de la vista
    // general baja hasta aquí.
    final downloadsKey = GlobalKey();
    return CustomScrollView(
      slivers: <Widget>[
        SliverAppBar.large(
          // Mornye: el título grande de la pestaña es `titleLarge` (22).
          title: Text(
            'Biblioteca',
            style: Theme.of(context).textTheme.titleLarge,
          ),
        ),
        SliverToBoxAdapter(
          child: _LibraryOverviewRows(
            activeDownloads: activeCount,
            onOpenDownloads: () {
              final target = downloadsKey.currentContext;
              if (target != null) {
                Scrollable.ensureVisible(
                  target,
                  duration: const Duration(milliseconds: 350),
                  curve: Curves.easeOut,
                );
              }
            },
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
              delegate: SliverChildBuilderDelegate((context, index) {
                if (index == 0) {
                  return _DownloadsHeader(key: downloadsKey);
                }
                final item = downloads[index - 1];
                final playable =
                    item.status == 'COMPLETED' &&
                    item.filePath != null &&
                    item.filePath!.isNotEmpty;
                return _DownloadRow(
                  item: item,
                  playable: playable,
                  onTap: playable
                      ? () {
                          ref
                              .read(hostChannelProvider)
                              .playStream(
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
              }, childCount: downloads.length + 1),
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

/// Encabezado de la lista de descargas (ancla de la fila "Descargas").
class _DownloadsHeader extends StatelessWidget {
  const _DownloadsHeader({super.key});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.fromLTRB(20, 16, 20, 12),
      child: Semantics(
        header: true,
        child: Text(
          'Descargas',
          style: theme.textTheme.titleMedium?.copyWith(
            color: theme.colorScheme.onSurface,
            fontWeight: FontWeight.w600,
          ),
        ),
      ),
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

/// Filas de sección de la vista general de Mornye
/// (`MornyeLibrarySectionRow`): Canciones, Álbumes, Artistas, Listas,
/// Géneros, Carpetas y Descargas (con badge de activas).
///
/// Solo "Descargas" tiene datos reales hoy: baja a la lista. Las demás
/// avisan que llegan con la biblioteca local (fase 4); no abren páginas
/// vacías ni inventan contenido.
class _LibraryOverviewRows extends StatelessWidget {
  const _LibraryOverviewRows({
    required this.activeDownloads,
    required this.onOpenDownloads,
  });

  final int activeDownloads;
  final VoidCallback onOpenDownloads;

  static const List<({IconData icon, String label, bool phase4})> _rows =
      <({IconData icon, String label, bool phase4})>[
        (icon: CupertinoIcons.music_note, label: 'Canciones', phase4: true),
        (icon: CupertinoIcons.square_stack, label: 'Álbumes', phase4: true),
        (icon: CupertinoIcons.person, label: 'Artistas', phase4: true),
        (icon: CupertinoIcons.music_note_list, label: 'Listas', phase4: true),
        (icon: CupertinoIcons.tag, label: 'Géneros', phase4: true),
        (icon: CupertinoIcons.folder, label: 'Carpetas', phase4: true),
      ];

  @override
  Widget build(BuildContext context) {
    return Padding(
      // Padding exterior 8: 8 + padding interno 12 = margen 20 (Mornye).
      padding: const EdgeInsets.symmetric(horizontal: 8),
      child: Column(
        children: <Widget>[
          for (final row in _rows)
            _LibrarySectionRow(
              icon: row.icon,
              label: row.label,
              onOpen: () {
                HapticFeedback.selectionClick();
                ScaffoldMessenger.of(context).showSnackBar(
                  SnackBar(
                    content: Text(
                      '${row.label}: llega con la biblioteca local '
                      '(fase 4).',
                    ),
                  ),
                );
              },
            ),
          _LibrarySectionRow(
            icon: CupertinoIcons.arrow_down_circle,
            label: 'Descargas',
            badge: activeDownloads,
            onOpen: () {
              HapticFeedback.selectionClick();
              onOpenDownloads();
            },
          ),
        ],
      ),
    );
  }
}

/// Una fila de sección de Mornye: altura 51, icono 26, gap 13,
/// etiqueta 17, chevron 18 `onSurfaceVariant` 0.6, padding 12.
class _LibrarySectionRow extends StatelessWidget {
  const _LibrarySectionRow({
    required this.icon,
    required this.label,
    required this.onOpen,
    this.badge = 0,
  });

  final IconData icon;
  final String label;
  final VoidCallback onOpen;
  final int badge;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Material(
      color: Colors.transparent,
      child: InkWell(
        onTap: onOpen,
        child: SizedBox(
          height: 51,
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 12),
            child: Row(
              children: <Widget>[
                Icon(icon, size: 26, color: theme.colorScheme.onSurface),
                const SizedBox(width: 13),
                Expanded(
                  child: Text(
                    label,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(fontSize: 17),
                  ),
                ),
                if (badge > 0) ...<Widget>[
                  Badge(label: Text('$badge')),
                  const SizedBox(width: 8),
                ],
                Icon(
                  CupertinoIcons.chevron_right,
                  size: 18,
                  color: theme.colorScheme.onSurfaceVariant.withValues(
                    alpha: 0.6,
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// Una descarga: portada 48 radio 8, título 16, subtítulo 14
/// `onSurfaceVariant`, alineada al margen de página 20 (Mornye
/// `_buildAlbumTile`, mornye_library_screen.dart:1769).
///
/// Long-press o el botón "•••" abre su menú contextual de vidrio
/// (Reproducir / Cancelar descarga / Ver error). Borrar y reintentar
/// no existen en el host todavía (fase 4), así que no se ofrecen.
class _DownloadRow extends ConsumerWidget {
  const _DownloadRow({
    required this.item,
    required this.playable,
    required this.onTap,
  });

  final DownloadEntity item;
  final bool playable;
  final VoidCallback? onTap;

  Future<void> _showMenu(
    BuildContext context,
    WidgetRef ref,
    Offset anchor,
  ) async {
    final failed = item.status == 'FAILED' || item.status == 'ERROR';
    await showMornyeContextMenu<void>(
      context,
      anchor: anchor,
      groups: <List<MornyeMenuAction>>[
        if (playable)
          <MornyeMenuAction>[
            MornyeMenuAction(
              icon: CupertinoIcons.play_fill,
              label: 'Reproducir',
              onPressed: onTap,
            ),
          ],
        if (item.status == 'DOWNLOADING' || item.status == 'QUEUED')
          <MornyeMenuAction>[
            MornyeMenuAction(
              icon: CupertinoIcons.xmark_circle,
              label: 'Cancelar descarga',
              destructive: true,
              onPressed: () async {
                await ref.read(hostChannelProvider).cancelDownload(item.id);
                if (!context.mounted) return;
                ScaffoldMessenger.of(context).showSnackBar(
                  const SnackBar(content: Text('Descarga cancelada')),
                );
              },
            ),
          ],
        if (failed)
          <MornyeMenuAction>[
            MornyeMenuAction(
              icon: CupertinoIcons.exclamationmark_triangle,
              label: 'Ver error',
              subtitle: item.errorMessage ?? 'La descarga falló.',
              onPressed: () {
                ScaffoldMessenger.of(context).showSnackBar(
                  SnackBar(
                    content: Text(item.errorMessage ?? 'La descarga falló.'),
                  ),
                );
              },
            ),
          ],
      ],
    );
  }

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final theme = Theme.of(context);
    return GestureDetector(
      onLongPressStart: (details) =>
          _showMenu(context, ref, details.globalPosition),
      child: ListTile(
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
        trailing: Row(
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            if (item.status == 'DOWNLOADING')
              SizedBox(
                width: 24,
                height: 24,
                child: CircularProgressIndicator(value: item.progress / 100),
              ),
            IconButton(
              icon: const Icon(CupertinoIcons.ellipsis, size: 22),
              tooltip: 'Opciones',
              onPressed: () {
                final box = context.findRenderObject();
                final anchor = box is RenderBox
                    ? box.localToGlobal(
                        Offset(box.size.width - 24, box.size.height / 2),
                      )
                    : Offset(MediaQuery.sizeOf(context).width - 32, 100);
                unawaited(_showMenu(context, ref, anchor));
              },
            ),
          ],
        ),
        // Fase 3: una descarga completada suena como archivo
        // local (pastilla de formato con datos reales).
        onTap: onTap,
      ),
    );
  }
}
