import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/models/media.dart';
import '../../core/providers/providers.dart';

/// Inicio estilo Mornye.
///
/// Cabecera "Inicio" + botón de perfil (→ Ajustes) y secciones reales de
/// YT Music servidas por el host nativo. Cada sección se renderiza según
/// su [HomeSection.kind]: 'topPicks' (tarjetas anchas), 'quickPlay'
/// (cuadrícula 3 columnas), 'ytmList' (filas compactas) y el resto como
/// estantería horizontal de portadas 120x120.
///
/// Al final de la lista va el botón "Edit Home" (→ '/edit-home').
class HomeScreen extends ConsumerWidget {
  const HomeScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final sectionsAsync = ref.watch(homeSectionsProvider);
    return CustomScrollView(
      slivers: <Widget>[
        SliverAppBar.large(
          title: const Text('Inicio'),
          actions: <Widget>[
            IconButton(
              icon: const CircleAvatar(child: Icon(Icons.person)),
              onPressed: () => _openSettings(context),
              tooltip: 'Perfil y ajustes',
            ),
          ],
        ),
        sectionsAsync.when(
          data: (sections) {
            if (sections.isEmpty) {
              return const SliverFillRemaining(
                hasScrollBody: false,
                child: _EmptyHome(),
              );
            }
            return SliverList(
              delegate: SliverChildBuilderDelegate(
                (context, index) {
                  if (index == sections.length) {
                    return const _EditHomeButton();
                  }
                  return _HomeSectionView(section: sections[index]);
                },
                childCount: sections.length + 1,
              ),
            );
          },
          loading: () => const SliverFillRemaining(
            hasScrollBody: false,
            child: Center(child: CircularProgressIndicator()),
          ),
          error: (error, _) => SliverFillRemaining(
            hasScrollBody: false,
            child: _EmptyHome(error: error.toString()),
          ),
        ),
      ],
    );
  }

  void _openSettings(BuildContext context) {
    // La pestaña Ajustes es la 4ª del shell; en fase 3 el botón de perfil
    // navega directo a /settings.
  }
}

class _EmptyHome extends StatelessWidget {
  const _EmptyHome({this.error});

  final String? error;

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
              Icons.music_note,
              size: 64,
              color: theme.colorScheme.secondary,
            ),
            const SizedBox(height: 16),
            Text(
              'Aún no hay nada aquí',
              style: theme.textTheme.titleMedium,
            ),
            const SizedBox(height: 8),
            Text(
              error ??
                  'El motor nativo (fase 2) aún no está conectado. '
                      'Cuando lo esté, aquí aparecerán tus secciones de '
                      'YouTube Music.',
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
}

/// Botón al final del inicio: abre la edición del orden/visibilidad.
class _EditHomeButton extends StatelessWidget {
  const _EditHomeButton();

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.only(top: 28, bottom: 24),
      child: Center(
        child: TextButton.icon(
          icon: const Icon(Icons.tune),
          label: const Text('Edit Home'),
          onPressed: () => context.push('/edit-home'),
        ),
      ),
    );
  }
}

class _HomeSectionView extends ConsumerWidget {
  const _HomeSectionView({required this.section});

  final HomeSection section;

  void _play(BuildContext context, WidgetRef ref, MediaItem item) {
    // Una playlist/álbum/artista (browseId) no es una rola: en Kotlin
    // abre su pantalla de lista; aquí todavía no hay pantalla de
    // lista (fase 6), así que se avisa en vez de intentar sonar.
    if (item.browseId != null) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text('Las listas se abren en una pantalla aparte'),
        ),
      );
      return;
    }
    // La cola de respaldo es la sección de donde salió la rola.
    ref.read(hostChannelProvider).playStream(
          item,
          isVideo: item.isVideo,
          queue: section.items,
        );
  }

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final theme = Theme.of(context);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Padding(
          padding: const EdgeInsets.fromLTRB(24, 16, 24, 12),
          child: Text(
            section.title,
            style: theme.textTheme.titleMedium?.copyWith(
              fontWeight: FontWeight.w600,
            ),
          ),
        ),
        switch (section.kind) {
          'topPicks' => _TopPicksRow(
              items: section.items,
              onTap: (item) => _play(context, ref, item),
            ),
          'quickPlay' => _QuickPlayGrid(
              items: section.items,
              onTap: (item) => _play(context, ref, item),
            ),
          'ytmList' => _YtmList(
              items: section.items,
              onTap: (item) => _play(context, ref, item),
            ),
          // 'recentlyPlayed', 'recentlyAdded', 'recommended', 'ytmShelf'
          // y cualquier kind desconocido: estantería horizontal. Si el
          // host marcó la sección como lista, también va en vertical.
          _ => section.isList
              ? _YtmList(
                  items: section.items,
                  onTap: (item) => _play(context, ref, item),
                )
              : _ShelfRow(
                  items: section.items,
                  onTap: (item) => _play(context, ref, item),
                ),
        },
      ],
    );
  }
}

/// Portada cuadrada con título y artista debajo.
Widget _coverImage(
  BuildContext context,
  MediaItem item, {
  required double width,
  required double height,
  required double radius,
}) {
  final theme = Theme.of(context);
  return ClipRRect(
    borderRadius: BorderRadius.circular(radius),
    child: Container(
      width: width,
      height: height,
      color: theme.colorScheme.surfaceContainerHigh,
      child: item.thumbnailUrl != null
          ? Image.network(item.thumbnailUrl!, fit: BoxFit.cover)
          : const Icon(Icons.music_note, size: 40),
    ),
  );
}

Widget _titleText(BuildContext context, String text) {
  final theme = Theme.of(context);
  return Text(
    text,
    maxLines: 1,
    overflow: TextOverflow.ellipsis,
    style: theme.textTheme.bodyMedium,
  );
}

Widget _artistText(BuildContext context, String text) {
  final theme = Theme.of(context);
  return Text(
    text,
    maxLines: 1,
    overflow: TextOverflow.ellipsis,
    style: theme.textTheme.bodySmall?.copyWith(
      color: theme.colorScheme.secondary,
    ),
  );
}

/// 'topPicks': tarjetas horizontales anchas, portada 4:3 + título y
/// artista debajo.
class _TopPicksRow extends StatelessWidget {
  const _TopPicksRow({required this.items, required this.onTap});

  final List<MediaItem> items;
  final void Function(MediaItem item) onTap;

  @override
  Widget build(BuildContext context) {
    final screenWidth = MediaQuery.sizeOf(context).width;
    final cardWidth = math.min(screenWidth * 0.61, 280.0);
    final coverHeight = cardWidth * 4 / 3;
    return SizedBox(
      // Portada + título + artista.
      height: coverHeight + 48,
      child: ListView.separated(
        scrollDirection: Axis.horizontal,
        padding: const EdgeInsets.symmetric(horizontal: 16),
        itemCount: items.length,
        separatorBuilder: (context, _) => const SizedBox(width: 16),
        itemBuilder: (context, index) {
          final item = items[index];
          return SizedBox(
            width: cardWidth,
            child: InkWell(
              onTap: () => onTap(item),
              borderRadius: BorderRadius.circular(12),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  _coverImage(
                    context,
                    item,
                    width: cardWidth,
                    height: coverHeight,
                    radius: 12,
                  ),
                  const SizedBox(height: 6),
                  _titleText(context, item.title),
                  _artistText(context, item.channel),
                ],
              ),
            ),
          );
        },
      ),
    );
  }
}

/// Estantería horizontal: cover 120x120, radio 10, gap 16, título +
/// artista debajo (altura total 172).
class _ShelfRow extends StatelessWidget {
  const _ShelfRow({required this.items, required this.onTap});

  final List<MediaItem> items;
  final void Function(MediaItem item) onTap;

  @override
  Widget build(BuildContext context) {
    return SizedBox(
      height: 172,
      child: ListView.separated(
        scrollDirection: Axis.horizontal,
        padding: const EdgeInsets.symmetric(horizontal: 16),
        itemCount: items.length,
        separatorBuilder: (context, _) => const SizedBox(width: 16),
        itemBuilder: (context, index) {
          final item = items[index];
          return SizedBox(
            width: 120,
            child: InkWell(
              onTap: () => onTap(item),
              borderRadius: BorderRadius.circular(10),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  _coverImage(
                    context,
                    item,
                    width: 120,
                    height: 120,
                    radius: 10,
                  ),
                  const SizedBox(height: 6),
                  _titleText(context, item.title),
                  _artistText(context, item.channel),
                ],
              ),
            ),
          );
        },
      ),
    );
  }
}

/// 'quickPlay': cuadrícula de 3 columnas; cada cuadro es la portada
/// cuadrada con el título dentro, sobre el borde inferior oscurecido.
class _QuickPlayGrid extends StatelessWidget {
  const _QuickPlayGrid({required this.items, required this.onTap});

  final List<MediaItem> items;
  final void Function(MediaItem item) onTap;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 16),
      child: GridView.count(
        crossAxisCount: 3,
        mainAxisSpacing: 4,
        crossAxisSpacing: 4,
        childAspectRatio: 1,
        shrinkWrap: true,
        physics: const NeverScrollableScrollPhysics(),
        children: <Widget>[
          for (final item in items)
            InkWell(
              onTap: () => onTap(item),
              borderRadius: BorderRadius.circular(10),
              child: ClipRRect(
                borderRadius: BorderRadius.circular(10),
                child: Stack(
                  fit: StackFit.expand,
                  children: <Widget>[
                    if (item.thumbnailUrl != null)
                      Image.network(item.thumbnailUrl!, fit: BoxFit.cover)
                    else
                      Container(
                        color: Theme.of(context)
                            .colorScheme
                            .surfaceContainerHigh,
                        child: const Icon(Icons.music_note, size: 40),
                      ),
                    Container(
                      decoration: const BoxDecoration(
                        gradient: LinearGradient(
                          begin: Alignment.topCenter,
                          end: Alignment.bottomCenter,
                          colors: <Color>[
                            Colors.transparent,
                            Colors.black54,
                            Colors.black87,
                          ],
                          stops: <double>[0.45, 0.75, 1.0],
                        ),
                      ),
                    ),
                    Align(
                      alignment: Alignment.bottomLeft,
                      child: Padding(
                        padding: const EdgeInsets.all(8),
                        child: Text(
                          item.title,
                          maxLines: 2,
                          overflow: TextOverflow.ellipsis,
                          style:
                              Theme.of(context).textTheme.bodySmall?.copyWith(
                                    color: Colors.white,
                                    fontWeight: FontWeight.w600,
                                  ),
                        ),
                      ),
                    ),
                  ],
                ),
              ),
            ),
        ],
      ),
    );
  }
}

/// 'ytmList': lista vertical de filas compactas.
class _YtmList extends StatelessWidget {
  const _YtmList({required this.items, required this.onTap});

  final List<MediaItem> items;
  final void Function(MediaItem item) onTap;

  @override
  Widget build(BuildContext context) {
    return Column(
      children: <Widget>[
        for (final item in items)
          ListTile(
            leading: ClipRRect(
              borderRadius: BorderRadius.circular(6),
              child: Container(
                width: 48,
                height: 48,
                color: Theme.of(context).colorScheme.surfaceContainerHigh,
                child: item.thumbnailUrl != null
                    ? Image.network(item.thumbnailUrl!, fit: BoxFit.cover)
                    : const Icon(Icons.music_note),
              ),
            ),
            title: Text(
              item.title,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
            ),
            subtitle: Text(
              item.channel,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
            ),
            onTap: () => onTap(item),
          ),
      ],
    );
  }
}
