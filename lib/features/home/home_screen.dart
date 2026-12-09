import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/models/media.dart';
import '../../core/providers/providers.dart';
import '../../core/theme/mornye_motion.dart';
import '../../core/theme/mornye_tokens.dart';

/// Inicio estilo Mornye (verificado contra mornyeapp/Mornye, clon fresco
/// 2026-12-09, `lib/screens/home_tab_intro.dart` + `lib/screens/home_tab.dart`
/// + `lib/utils/adaptive_layout.dart` + `lib/widgets/cover_caption.dart`).
///
/// Teléfono Mornye:
/// - Margen de página 20 (`mornyePageMargin`, adaptive_layout.dart:245);
///   las secciones llevan inset 12 (20 − 8) y el encabezado y las
///   estanterías se alinean a 20 desde el borde.
/// - Encabezado de sección (`_HomeSection`, home_tab_intro.dart:1023):
///   `titleMedium` w600, padding `fromLTRB(20, 0, 20, 12)`; con destino
///   ("Show all") el título lleva chevron 15 `onSurfaceVariant`, gap 4.
///   Nuestras secciones aún no tienen página de destino (fase 6), así que
///   el encabezado es texto plano, sin chevron.
/// - Separación entre secciones: primera `top: 8`, resto `top: 28`;
///   pie: `SizedBox(height: 28)` + botón Edit Home + `bottom: 24`
///   (home_tab_intro.dart:846-905).
/// - Las secciones cambian de tamaño con `AnimatedSize` + spring standard
///   350 ms / 0 (`sectionMotion`, home_tab.dart:1070, 1545).
/// - Estantería (`_HomeShelf`/`_HomeShelfTile`, home_tab_intro.dart:1517):
///   portada 120, radio 10, gap 16, altura `120 + 52 * textScale`,
///   caption gap 8, título `labelLarge` 13 w400 `onSurface`, subtítulo
///   `bodySmall` 13 `onSurfaceVariant`.
/// - Top Picks (`_HomeTopPicksShelf`, home_tab_intro.dart:2437): tarjeta
///   `min(0.61 * ancho, 280)`, aspecto 3/4, radio 12, gap 16; el título
///   vive DENTRO de la tarjeta sobre el degradado (caption 13: título
///   w700 blanco, subtítulo w500 blanco 0.9, padding 16).
/// - Quick play (`_HomeQuickTile`, home_tab_quick.dart:228): cuadrícula
///   de 3 columnas, gap 4, radio 10, degradado transparente → negro 0.60
///   (stops 0.45, 1.0), título `labelLarge` 13 w600 blanco, 2 líneas,
///   padding `fromLTRB(8, 0, 8, 7)`.
/// - Estado vacío (`EmptyState`, error_card.dart:120): icono 52
///   `onSurfaceVariant`, gap 16, título `titleLarge` 22 w700, mensaje
///   gap 8, `bodyLarge` 17 `onSurfaceVariant`, padding 24.
///
/// Solo diseño: la fuente de datos sigue siendo las secciones reales de
/// YT Music del host nativo; nada se inventa.
class HomeScreen extends ConsumerWidget {
  const HomeScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final sectionsAsync = ref.watch(homeSectionsProvider);
    return CustomScrollView(
      slivers: <Widget>[
        SliverAppBar.large(
          // Mornye: el título grande de la pestaña es `titleLarge` (22),
          // no `headlineMedium` (28) como el large de Material 3.
          title: Text(
            'Inicio',
            style: Theme.of(context).textTheme.titleLarge,
          ),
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
                    // Pie: gap 28 sobre el botón + 24 debajo (Mornye).
                    return const Padding(
                      padding: EdgeInsets.only(top: 28, bottom: 24),
                      child: _EditHomeButton(),
                    );
                  }
                  // Primera sección top 8, resto top 28; cada sección
                  // conserva su slot y anima su altura con el spring
                  // standard de Mornye (350 ms / 0).
                  return Padding(
                    padding: EdgeInsets.only(top: index == 0 ? 8 : 28),
                    child: AnimatedSize(
                      alignment: AlignmentDirectional.topStart,
                      duration: const Duration(milliseconds: 350),
                      curve: SpringCurve.of(
                        MornyeSprings.standard.description,
                      ),
                      child: _HomeSectionView(section: sections[index]),
                    ),
                  );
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
        padding: const EdgeInsets.all(24),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            Icon(
              Icons.music_note,
              size: 52,
              color: theme.colorScheme.onSurfaceVariant,
            ),
            const SizedBox(height: 16),
            Text(
              'Aún no hay nada aquí',
              textAlign: TextAlign.center,
              style: theme.textTheme.titleLarge?.copyWith(
                fontSize: 22,
                fontWeight: FontWeight.w700,
              ),
            ),
            const SizedBox(height: 8),
            Text(
              error ??
                  'El motor nativo (fase 2) aún no está conectado. '
                      'Cuando lo esté, aquí aparecerán tus secciones de '
                      'YouTube Music.',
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

/// Botón al final del inicio: abre la edición del orden/visibilidad.
///
/// Mornye (`_HomeEditButton`, home_tab_intro.dart:919): en teléfono es un
/// botón de texto con icono tune, centrado al pie de las secciones.
class _EditHomeButton extends StatelessWidget {
  const _EditHomeButton();

  @override
  Widget build(BuildContext context) {
    return Center(
      child: TextButton.icon(
        icon: const Icon(Icons.tune),
        label: const Text('Edit Home'),
        onPressed: () => context.push('/edit-home'),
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
          padding: const EdgeInsets.fromLTRB(20, 0, 20, 12),
          child: Semantics(
            header: true,
            child: Text(
              section.title,
              style: theme.textTheme.titleMedium?.copyWith(
                color: theme.colorScheme.onSurface,
                fontWeight: FontWeight.w600,
              ),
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

/// Título bajo una portada de estantería: `labelLarge` 13 w400 `onSurface`
/// (Mornye `_HomeShelfTile`, home_tab_intro.dart:1608).
Widget _titleText(BuildContext context, String text) {
  final theme = Theme.of(context);
  return Text(
    text,
    maxLines: 1,
    overflow: TextOverflow.ellipsis,
    style: theme.textTheme.labelLarge?.copyWith(
      color: theme.colorScheme.onSurface,
      fontSize: 13,
      fontWeight: FontWeight.w400,
    ),
  );
}

/// Artista bajo una portada de estantería: `bodySmall` 13
/// `onSurfaceVariant` (Mornye `_HomeShelfTile`).
Widget _artistText(BuildContext context, String text) {
  final theme = Theme.of(context);
  return Text(
    text,
    maxLines: 1,
    overflow: TextOverflow.ellipsis,
    style: theme.textTheme.bodySmall?.copyWith(
      color: theme.colorScheme.onSurfaceVariant,
      fontSize: 13,
    ),
  );
}

/// 'topPicks': tarjetas banner anchas (Mornye `_HomeTopPicksShelf`).
/// Ancho `min(0.61 * pantalla, 280)`, aspecto 3/4, radio 12, gap 16;
/// el título y el artista viven DENTRO de la tarjeta, abajo sobre el
/// degradado (caption 13: título w700 blanco, subtítulo w500 blanco 0.9,
/// padding 16). Sin caption de eyebrow: el host no trae ese dato.
class _TopPicksRow extends StatelessWidget {
  const _TopPicksRow({required this.items, required this.onTap});

  final List<MediaItem> items;
  final void Function(MediaItem item) onTap;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final screenWidth = MediaQuery.sizeOf(context).width;
    final cardWidth = math.min(screenWidth * 0.61, 280.0);
    final cardHeight = cardWidth * 4 / 3;
    return SizedBox(
      height: cardHeight,
      child: ListView.separated(
        scrollDirection: Axis.horizontal,
        padding: const EdgeInsets.symmetric(horizontal: 20),
        itemCount: items.length,
        separatorBuilder: (context, _) => const SizedBox(width: 16),
        itemBuilder: (context, index) {
          final item = items[index];
          return SizedBox(
            width: cardWidth,
            child: InkWell(
              onTap: () => onTap(item),
              borderRadius: BorderRadius.circular(12),
              child: ClipRRect(
                borderRadius: BorderRadius.circular(12),
                child: Stack(
                  fit: StackFit.expand,
                  children: <Widget>[
                    if (item.thumbnailUrl != null)
                      Image.network(item.thumbnailUrl!, fit: BoxFit.cover)
                    else
                      Container(
                        color: theme.colorScheme.surfaceContainerHigh,
                        child: const Icon(Icons.music_note, size: 40),
                      ),
                    Container(
                      decoration: const BoxDecoration(
                        gradient: LinearGradient(
                          begin: Alignment.topCenter,
                          end: Alignment.bottomCenter,
                          colors: <Color>[
                            Colors.transparent,
                            Color(0x99000000),
                          ],
                          stops: <double>[0.45, 1.0],
                        ),
                      ),
                    ),
                    PositionedDirectional(
                      start: 16,
                      end: 16,
                      bottom: 16,
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        mainAxisSize: MainAxisSize.min,
                        children: <Widget>[
                          Text(
                            item.title,
                            maxLines: 2,
                            overflow: TextOverflow.ellipsis,
                            style: theme.textTheme.bodyMedium?.copyWith(
                              color: Colors.white,
                              fontSize: 13,
                              fontWeight: FontWeight.w700,
                            ),
                          ),
                          if (item.channel.isNotEmpty)
                            Text(
                              item.channel,
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: theme.textTheme.bodyMedium?.copyWith(
                                color: Colors.white.withValues(alpha: 0.9),
                                fontSize: 13,
                                fontWeight: FontWeight.w500,
                              ),
                            ),
                        ],
                      ),
                    ),
                  ],
                ),
              ),
            ),
          );
        },
      ),
    );
  }
}

/// Estantería horizontal (Mornye `_HomeShelf`/`_HomeShelfTile`):
/// cover 120x120, radio 10, gap 16, altura `120 + 52 * textScale`,
/// caption gap 8, título + artista debajo.
class _ShelfRow extends StatelessWidget {
  const _ShelfRow({required this.items, required this.onTap});

  final List<MediaItem> items;
  final void Function(MediaItem item) onTap;

  @override
  Widget build(BuildContext context) {
    final textScale = MediaQuery.textScalerOf(context).scale(1);
    return SizedBox(
      height: 120 + 52 * textScale,
      child: ListView.separated(
        scrollDirection: Axis.horizontal,
        padding: const EdgeInsets.symmetric(horizontal: 20),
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
                  const SizedBox(height: 8),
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

/// 'quickPlay': cuadrícula de 3 columnas (Mornye `_HomeQuickPlay` /
/// `_HomeQuickTile`); cada cuadro es la portada cuadrada con el título
/// dentro, sobre el borde inferior oscurecido. Gap 4, radio 10.
class _QuickPlayGrid extends StatelessWidget {
  const _QuickPlayGrid({required this.items, required this.onTap});

  final List<MediaItem> items;
  final void Function(MediaItem item) onTap;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 20),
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
                            Color(0x99000000),
                          ],
                          stops: <double>[0.45, 1.0],
                        ),
                      ),
                    ),
                    Align(
                      alignment: Alignment.bottomLeft,
                      child: Padding(
                        padding: const EdgeInsets.fromLTRB(8, 0, 8, 7),
                        child: Text(
                          item.title,
                          maxLines: 2,
                          overflow: TextOverflow.ellipsis,
                          style:
                              Theme.of(context).textTheme.labelLarge?.copyWith(
                                    color: Colors.white,
                                    fontSize: 13,
                                    height: 1.2,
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
///
/// Tipografía de la portada de álbum de la biblioteca de Mornye
/// (`_buildAlbumTile`, mornye_library_screen.dart:1769): título 16,
/// subtítulo 14 `onSurfaceVariant`, portada radio 8. Filas alineadas
/// al margen de página 20.
class _YtmList extends StatelessWidget {
  const _YtmList({required this.items, required this.onTap});

  final List<MediaItem> items;
  final void Function(MediaItem item) onTap;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Column(
      children: <Widget>[
        for (final item in items)
          ListTile(
            contentPadding:
                const EdgeInsets.symmetric(horizontal: 20, vertical: 4),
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
              item.channel,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: TextStyle(
                fontSize: 14,
                color: theme.colorScheme.onSurfaceVariant,
              ),
            ),
            onTap: () => onTap(item),
          ),
      ],
    );
  }
}
