import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/models/media.dart';
import '../../core/providers/providers.dart';

/// Inicio estilo Mornye.
///
/// Cabecera "Inicio" + botón de perfil (→ Ajustes) y secciones reales de
/// YT Music (Top Picks, Recently Played, Quick play, Añadidos
/// recientemente, Recommended) servidas por el host nativo. En fase 1 el
/// host no está conectado: muestra el estado vacío, sin inventar contenido
/// (igual que Mornye cuando la biblioteca está vacía).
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
                (context, index) => _HomeSectionView(
                  section: sections[index],
                ),
                childCount: sections.length,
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

class _HomeSectionView extends StatelessWidget {
  const _HomeSectionView({required this.section});

  final HomeSection section;

  @override
  Widget build(BuildContext context) {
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
        SizedBox(
          height: 172,
          child: ListView.separated(
            scrollDirection: Axis.horizontal,
            padding: const EdgeInsets.symmetric(horizontal: 16),
            itemCount: section.items.length,
            separatorBuilder: (context, _) => const SizedBox(width: 16),
            itemBuilder: (context, index) =>
                _CoverCard(item: section.items[index]),
          ),
        ),
      ],
    );
  }
}

class _CoverCard extends StatelessWidget {
  const _CoverCard({required this.item});

  final MediaItem item;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return SizedBox(
      width: 120,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          ClipRRect(
            borderRadius: BorderRadius.circular(10),
            child: Container(
              width: 120,
              height: 120,
              color: theme.colorScheme.surfaceContainerHigh,
              child: item.thumbnailUrl != null
                  ? Image.network(item.thumbnailUrl!, fit: BoxFit.cover)
                  : const Icon(Icons.music_note, size: 40),
            ),
          ),
          const SizedBox(height: 6),
          Text(
            item.title,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: theme.textTheme.bodyMedium,
          ),
          Text(
            item.channel,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: theme.textTheme.bodySmall?.copyWith(
              color: theme.colorScheme.secondary,
            ),
          ),
        ],
      ),
    );
  }
}
