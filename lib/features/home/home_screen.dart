import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/cupertino.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../core/models/media.dart';
import '../../core/providers/providers.dart';
import '../../core/theme/mornye_motion.dart';
import '../../core/theme/mornye_tokens.dart';
import '../../widgets/mornye_chrome.dart';
import '../../widgets/mornye_glass_press.dart';
import '../../widgets/mornye_menu.dart';
import '../../widgets/mornye_sheet.dart';
import '../downloads/download_sheet.dart';
import '../settings/settings_screen.dart';
import 'visible_songs.dart';

/// Inicio fusionado BitChord + Mornye (fase 3.3).
///
/// La 3.2 alineó el inicio solo a Mornye. La fusión junta los dos
/// diseños que el usuario pidió, sobre DATOS REALES (nada inventado):
///
/// De Mornye (verificado contra mornyeapp/Mornye, clon fresco
/// 2026-12-09, `lib/screens/home_tab_intro.dart` + `lib/screens/home_tab.dart`
/// + `lib/utils/adaptive_layout.dart` + `lib/widgets/cover_caption.dart`):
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
/// De BitChord — el inicio de NUESTRA Kotlin v1.11.0
/// (`DiscoverScreen.kt`, que ya era estilo BitChord con secciones reales
/// de YT Music; solo valores de diseño, nada de código GPL de BitChord):
/// - Encabezado con título grande "Inicio" + botón de perfil circular
///   de vidrio de 40 dp con persona de 24 dp a la derecha (abre Ajustes).
/// - Las 5 secciones curadas en el orden de Edit Home, derivadas de los
///   datos reales: Top Picks (la sección de mixes de YT Music), Recently
///   Played, Quick play (9 rolas), Añadidos recientemente (descargas
///   completadas) y Recommended (resto de secciones de YT Music), y
///   después el resto de secciones reales de YT Music en el orden del
///   servidor. Cada sección que venga vacía simplemente no se muestra.
/// - El botón Edit Home al pie de las secciones.
///
/// Qué de la fusión quedó y qué no (datos reales actuales):
/// - Top Picks, Quick play, Añadidos recientemente y Recommended SÍ:
///   salen de las secciones del host y de las descargas completadas.
/// - Recently Played NO: en Flutter aún no hay historial de
///   reproducción (no hay provider ni canal del host que lo traiga);
///   la sección se salta en silencio hasta que exista, no se inventa
///   con datos falsos. Pendiente: exponer el historial del host
///   (fase 4 o cuando el motor lo emita).
/// - La sección de mixes que alimenta Top Picks no se repite abajo en
///   las secciones de YT Music (como en Kotlin).
///
/// 90 fps (fase 3.4): cada sección lleva su propio margen superior y
/// su `AnimatedSize` con el spring standard de Mornye (primera
/// `top: 8`, resto `top: 28`), y tiene `ValueKey` estable, así que al
/// llegar datos solo se reconstruye la sección que cambió. En
/// particular "Añadidos recientemente" es SU PROPIO widget
/// (`_RecentlyAddedSection`) que observa `downloadsProvider`: cuando
/// avanza una descarga solo se reconstruye esa sección, no todo el
/// inicio — y si no hay descargas no ocupa nada, ni el margen. El
/// `build` del inicio solo observa `downloadsProvider` con `select`
/// del NÚMERO de completadas (los ticks de progreso no lo cambian, así
/// que no reconstruyen nada) para decidir el estado vacío. Las
/// portadas van en `RepaintBoundary` para que el scroll no repinte
/// la imagen con cada frame.
///
/// Pulido del Inicio (fase 3.5): el encabezado compacto de Mornye
/// (título 28 en negrita en la línea del botón de perfil, 6 de aire
/// bajo la barra de estado, 16 debajo) en vez del large de Material,
/// que dejaba ~70 dp de negro vacío arriba; las tarjetas de Top Picks
/// con base teñida que nunca es negro vacío, borde fino que define la
/// tarjeta sobre arte oscuro y etiqueta superior en el bloque del pie
/// (caption de Mornye: etiqueta + título + artista); y el pie con el
/// despeje completo de la pastilla + barra inferior, para que el botón
/// Edit Home nunca quede tapado.
class HomeScreen extends ConsumerWidget {
  const HomeScreen({super.key});

  /// Orden de fábrica de las secciones curadas (el mismo de Edit Home).
  static const List<String> _factoryOrder = <String>[
    'topPicks',
    'recentlyPlayed',
    'quickPlay',
    'recentlyAdded',
    'recommended',
  ];

  static const Map<String, String> _curatedTitles = <String, String>{
    'topPicks': 'Top Picks for You',
    'quickPlay': 'Quick play',
    'recentlyAdded': 'Añadidos recientemente',
    'recommended': 'Recommended for you',
  };

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final sectionsAsync = ref.watch(homeSectionsProvider);
    // Fase 3.12: cuando cargan las secciones, pre-resolver +
    // pre-bufferear las primeras 3 rolas visibles (las que se ven sin
    // hacer scroll). El host resuelve su URL y descarga el primer
    // pedazo al caché de ExoPlayer; si el usuario pica una de estas
    // rolas, el primer byte sale del caché y suena al instante.
    // Fire-and-forget. Si las secciones se recargan, la llamada nueva
    // cancela el pre-buffer anterior en el host.
    ref.listen(homeSectionsProvider, (previous, next) {
      next.whenData((sections) {
        final first = firstVisibleSongs(sections);
        if (first.isNotEmpty) {
          unawaited(ref.read(hostChannelProvider).prebufferVisible(first));
        }
      });
    });
    final layoutAsync = ref.watch(homeLayoutProvider);
    final glassEnabled = ref.watch(glassActuallyEnabledProvider);
    return CustomScrollView(
      slivers: <Widget>[
        // Encabezado (fase 3.5): el `SliverAppBar.large` dejaba ~70 dp
        // de negro vacío arriba — su alto expandido (~128 + barra de
        // estado) está hecho para un título de 28 con su fila de
        // acciones arriba, y el nuestro era de 22 en la fila de abajo.
        // Mornye no usa el large de Material: su raíz de pestaña
        // (`AppSliverHeader.tabRoot`, caso titleLed, en el clon
        // `mornyeapp/Mornye`) es compacta — 6 de aire bajo la barra de
        // estado (`_tabRootTopGap`), título grande 28 en negrita
        // (`headerExpandedTitleSize: 28`, `letterSpacing: -0.7`) y 16
        // (`gapLg`) debajo antes del contenido — con el botón de perfil
        // EN la línea del título (`titleTrailing`), no arriba. Aquí lo
        // mismo, como caja fija: se desplaza con el contenido igual que
        // el large no fijado de antes. (Corrección: el doc anterior
        // decía que el título grande de Mornye era `titleLarge` 22;
        // ese 22 es el del aviso de búsqueda, no el del título de la
        // pestaña.)
        SliverToBoxAdapter(
          child: Padding(
            padding: EdgeInsets.only(
              top: MediaQuery.paddingOf(context).top + 6,
              bottom: 16,
              left: 20,
              right: 12,
            ),
            child: Row(
              children: <Widget>[
                Expanded(
                  child: Semantics(
                    header: true,
                    child: Text(
                      'Inicio',
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: Theme.of(context).textTheme.titleLarge?.copyWith(
                        fontSize: 28,
                        fontWeight: FontWeight.w700,
                        letterSpacing: -0.7,
                        color: Theme.of(context).colorScheme.onSurface,
                      ),
                    ),
                  ),
                ),
                // Botón de perfil estilo BitChord/Kotlin (DiscoverScreen):
                // círculo de vidrio de 40 dp con persona de 24 dp, en la
                // línea del título. Abre los ajustes en la hoja
                // deslizante de Mornye.
                MornyeGlassPress(
                  radius: 20,
                  child: GestureDetector(
                    onTap: () => _openSettings(context, ref),
                    child: MornyeGlass.navigation(
                      radius: 20,
                      blurEnabled: glassEnabled,
                      child: const SizedBox(
                        width: 40,
                        height: 40,
                        child: Center(
                          child: Icon(CupertinoIcons.person, size: 24),
                        ),
                      ),
                    ),
                  ),
                ),
              ],
            ),
          ),
        ),
        sectionsAsync.when(
          data: (sections) {
            // Solo el NÚMERO de descargas completadas: los ticks de
            // progreso no cambian el conteo y por tanto no reconstruyen
            // el inicio. Sirve para el estado vacío: sin secciones de
            // YT Music ni descargas, el inicio muestra su EmptyState
            // (sin esto, el slot de "Añadidos recientemente" — vacío —
            // lo taparía).
            final completedCount = ref.watch(
              downloadsProvider.select(
                (async) =>
                    (async.value ?? const <DownloadEntity>[])
                        .where(
                          (d) =>
                              d.status == 'COMPLETED' &&
                              d.filePath != null &&
                              d.filePath!.isNotEmpty,
                        )
                        .length,
              ),
            );
            final widgets = _buildHomeWidgets(
              context,
              ref,
              sections,
              layoutAsync.value ?? _factoryLayout,
            );
            if (widgets.isEmpty ||
                (sections.isEmpty && completedCount == 0)) {
              return const SliverFillRemaining(
                hasScrollBody: false,
                child: _EmptyHome(),
              );
            }
            return SliverList(
              delegate: SliverChildBuilderDelegate((context, index) {
                if (index == widgets.length) {
                  // Pie: gap 28 sobre el botón (Mornye) + 24 de respiro
                  // debajo. El despeje de la pastilla/barra ya lo pone
                  // el shell de app.dart (padding inferior compartido,
                  // fase 4.0): aquí NO se duplica, o el botón quedaría
                  // flotando muy arriba.
                  return const Padding(
                    padding: EdgeInsets.only(top: 28, bottom: 24),
                    child: _EditHomeButton(),
                  );
                }
                // Cada sección lleva su propio margen superior y su
                // AnimatedSize (ver el doc de la clase).
                return widgets[index];
              }, childCount: widgets.length + 1),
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

  static List<({String id, bool visible})> get _factoryLayout =>
      _factoryOrder.map((id) => (id: id, visible: true)).toList();

  /// Secciones curadas (BitChord) en el orden de Edit Home + resto de
  /// secciones reales de YT Music en el orden del servidor.
  ///
  /// Cada sección lleva su `top` (8 la primera, 28 el resto) y su
  /// `ValueKey` estable: al llegar datos solo se reconstruye la que
  /// cambió.
  List<Widget> _buildHomeWidgets(
    BuildContext context,
    WidgetRef ref,
    List<HomeSection> sections,
    List<({String id, bool visible})> layout,
  ) {
    // Top Picks: la sección de mixes de YT Music (Kotlin DiscoverScreen:
    // primera sección no-lista con "mix" en el título, si no la primera
    // no-lista). Quick play: 9 rolas de la primera sección no-lista.
    final nonList = sections.where((s) => !s.isList).toList();
    HomeSection? mixes;
    for (final section in nonList) {
      if (section.title.toLowerCase().contains('mix')) {
        mixes = section;
        break;
      }
    }
    mixes ??= nonList.isEmpty ? null : nonList.first;
    final quickPlayItems = nonList.isEmpty
        ? const <MediaItem>[]
        : nonList.first.items.take(9).toList();
    // Recommended: resto de secciones de YT Music (sin la de mixes y
    // sin video), en el orden del servidor.
    final recommended = sections
        .where((s) => s != mixes && !s.isList && !_isVideoSection(s.title))
        .expand((s) => s.items)
        .take(12)
        .toList();

    final widgets = <Widget>[];
    // Margen superior de la siguiente sección que se añada.
    double topForNext() => widgets.isEmpty ? 8 : 28;
    for (final entry in layout) {
      if (!entry.visible) continue;
      switch (entry.id) {
        case 'topPicks':
          if (mixes != null && mixes.items.isNotEmpty) {
            widgets.add(
              _CuratedSection(
                key: const ValueKey<String>('curated:topPicks'),
                top: topForNext(),
                title: _curatedTitles['topPicks']!,
                child: _TopPicksRow(
                  items: mixes.items,
                  onTap: (item) => _play(context, ref, item, mixes!.items),
                  onLongPress: (item, anchor) => showSongContextMenu(
                    context,
                    ref,
                    item,
                    anchor: anchor,
                    queue: mixes!.items,
                    onDownload: (downloadItem) => showDownloadSheet(
                      context,
                      ref,
                      track: downloadItem,
                    ),
                  ),
                ),
              ),
            );
          }
        case 'recentlyPlayed':
          // Sin historial de reproducción en Flutter todavía: no hay
          // provider ni canal del host que lo traiga. Se salta, no se
          // inventa. Pendiente fase 4 / motor.
          break;
        case 'quickPlay':
          if (quickPlayItems.isNotEmpty) {
            widgets.add(
              _CuratedSection(
                key: const ValueKey<String>('curated:quickPlay'),
                top: topForNext(),
                title: _curatedTitles['quickPlay']!,
                child: _QuickPlayGrid(
                  items: quickPlayItems,
                  onTap: (item) => _play(context, ref, item, quickPlayItems),
                  onLongPress: (item, anchor) => showSongContextMenu(
                    context,
                    ref,
                    item,
                    anchor: anchor,
                    queue: quickPlayItems,
                    onDownload: (downloadItem) => showDownloadSheet(
                      context,
                      ref,
                      track: downloadItem,
                    ),
                  ),
                ),
              ),
            );
          }
        case 'recentlyAdded':
          // Widget aparte con su propio provider (ver su doc): si no
          // hay descargas no ocupa nada, ni el margen.
          widgets.add(
            _RecentlyAddedSection(
              key: const ValueKey<String>('curated:recentlyAdded'),
              top: topForNext(),
            ),
          );
        case 'recommended':
          if (recommended.isNotEmpty) {
            widgets.add(
              _CuratedSection(
                key: const ValueKey<String>('curated:recommended'),
                top: topForNext(),
                title: _curatedTitles['recommended']!,
                child: _ShelfRow(
                  items: recommended,
                  onTap: (item) => _play(context, ref, item, recommended),
                  onLongPress: (item, anchor) => showSongContextMenu(
                    context,
                    ref,
                    item,
                    anchor: anchor,
                    queue: recommended,
                    onDownload: (downloadItem) => showDownloadSheet(
                      context,
                      ref,
                      track: downloadItem,
                    ),
                  ),
                ),
              ),
            );
          }
      }
    }
    // Resto de secciones REALES de YouTube Music en el orden del
    // servidor; la de mixes ya vive en Top Picks y no se repite.
    for (final section in sections) {
      if (section == mixes) continue;
      widgets.add(
        _HomeSectionView(
          key: ValueKey<String>('ytm:${section.source}:${section.title}'),
          section: section,
          top: topForNext(),
        ),
      );
    }
    return widgets;
  }

  static bool _isVideoSection(String title) =>
      title.toLowerCase().contains('video');

  static void _play(
    BuildContext context,
    WidgetRef ref,
    MediaItem item,
    List<MediaItem>? queue,
  ) {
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
    // Un archivo local suena solo, sin cola de respaldo (como en
    // Biblioteca).
    if (item.isLocal || queue == null) {
      ref.read(hostChannelProvider).playStream(item, isVideo: item.isVideo);
      return;
    }
    // La cola de respaldo es la sección de donde salió la rola.
    ref
        .read(hostChannelProvider)
        .playStream(item, isVideo: item.isVideo, queue: queue);
  }

  void _openSettings(BuildContext context, WidgetRef ref) {
    HapticFeedback.selectionClick();
    // Fase 3.8 (Ajustes a pantalla completa, como Mornye): mientras
    // la hoja está abierta el shell esconde la barra inferior y la
    // pastilla; al cerrarse vuelven. El `settingsOpen` se lee antes
    // de mostrar la hoja para que siga válido aunque el widget se
    // desmonte mientras está abierta.
    final settingsOpen = ref.read(settingsOpenProvider.notifier);
    settingsOpen.set(true);
    unawaited(
      showMornyeSheet<void>(
        context,
        glassEnabled: ref.read(glassActuallyEnabledProvider),
        fullScreen: true,
        child: const SettingsSheet(fullScreen: true),
      ).then((_) => settingsOpen.set(false)),
    );
  }
}

/// Sección curada con su encabezado Mornye (`titleMedium` w600,
/// padding `fromLTRB(20, 0, 20, 12)`).
///
/// Lleva su propio margen superior ([top]: 8 la primera, 28 el resto)
/// y anima su altura con el spring standard de Mornye (350 ms / 0).
class _CuratedSection extends StatelessWidget {
  const _CuratedSection({
    super.key,
    required this.title,
    required this.child,
    this.top = 28,
  });

  final String title;
  final Widget child;

  /// Margen superior (8 la primera sección, 28 el resto).
  final double top;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: EdgeInsets.only(top: top),
      child: AnimatedSize(
        alignment: AlignmentDirectional.topStart,
        duration: const Duration(milliseconds: 350),
        curve: SpringCurve.of(MornyeSprings.standard.description),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            Padding(
              padding: const EdgeInsets.fromLTRB(20, 0, 20, 12),
              child: Semantics(
                header: true,
                child: Text(
                  title,
                  style: theme.textTheme.titleMedium?.copyWith(
                    color: theme.colorScheme.onSurface,
                    fontWeight: FontWeight.w600,
                  ),
                ),
              ),
            ),
            child,
          ],
        ),
      ),
    );
  }
}

/// "Añadidos recientemente": descargas completadas con archivo.
///
/// Es SU PROPIO widget que observa `downloadsProvider`: cuando avanza
/// una descarga solo se reconstruye esta sección, no todo el inicio
/// (rebuild acotado). Si no hay descargas no ocupa nada, ni el margen
/// superior.
class _RecentlyAddedSection extends ConsumerWidget {
  const _RecentlyAddedSection({super.key, this.top = 28});

  /// Margen superior (8 si es la primera sección, 28 si no).
  final double top;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final downloadsAsync = ref.watch(downloadsProvider);
    final recentlyAdded =
        (downloadsAsync.value ?? const <DownloadEntity>[])
            .where(
              (d) =>
                  d.status == 'COMPLETED' &&
                  d.filePath != null &&
                  d.filePath!.isNotEmpty,
            )
            .map(
              (d) => MediaItem(
                id: 'local:${d.id}',
                title: d.title,
                channel: d.channel,
                thumbnailUrl: d.thumbnailUrl,
                webpageUrl: d.filePath,
                isLocal: true,
              ),
            )
            .toList();
    if (recentlyAdded.isEmpty) return const SizedBox.shrink();
    return _CuratedSection(
      title: HomeScreen._curatedTitles['recentlyAdded']!,
      top: top,
      child: _ShelfRow(
        items: recentlyAdded,
        onTap: (item) => HomeScreen._play(context, ref, item, null),
        onLongPress: null,
      ),
    );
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
  const _HomeSectionView({super.key, required this.section, this.top = 28});

  final HomeSection section;

  /// Margen superior (8 la primera sección, 28 el resto).
  final double top;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final theme = Theme.of(context);
    return Padding(
      padding: EdgeInsets.only(top: top),
      child: AnimatedSize(
        alignment: AlignmentDirectional.topStart,
        duration: const Duration(milliseconds: 350),
        curve: SpringCurve.of(MornyeSprings.standard.description),
        child: Column(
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
                onTap: (item) =>
                    HomeScreen._play(context, ref, item, section.items),
                onLongPress: (item, anchor) => showSongContextMenu(
                  context,
                  ref,
                  item,
                  anchor: anchor,
                  queue: section.items,
                  onDownload: (downloadItem) => showDownloadSheet(
                    context,
                    ref,
                    track: downloadItem,
                  ),
                ),
              ),
              'quickPlay' => _QuickPlayGrid(
                items: section.items,
                onTap: (item) =>
                    HomeScreen._play(context, ref, item, section.items),
                onLongPress: (item, anchor) => showSongContextMenu(
                  context,
                  ref,
                  item,
                  anchor: anchor,
                  queue: section.items,
                  onDownload: (downloadItem) => showDownloadSheet(
                    context,
                    ref,
                    track: downloadItem,
                  ),
                ),
              ),
              'ytmList' => _YtmList(
                items: section.items,
                onTap: (item) =>
                    HomeScreen._play(context, ref, item, section.items),
                onLongPress: (item, anchor) => showSongContextMenu(
                  context,
                  ref,
                  item,
                  anchor: anchor,
                  queue: section.items,
                  onDownload: (downloadItem) => showDownloadSheet(
                    context,
                    ref,
                    track: downloadItem,
                  ),
                ),
              ),
              // 'recentlyPlayed', 'recentlyAdded', 'recommended',
              // 'ytmShelf' y cualquier kind desconocido: estantería
              // horizontal. Si el host marcó la sección como lista,
              // también va en vertical.
              _ =>
                section.isList
                    ? _YtmList(
                        items: section.items,
                        onTap: (item) => HomeScreen._play(
                          context,
                          ref,
                          item,
                          section.items,
                        ),
                        onLongPress: (item, anchor) => showSongContextMenu(
                          context,
                          ref,
                          item,
                          anchor: anchor,
                          queue: section.items,
                          onDownload: (downloadItem) => showDownloadSheet(
                            context,
                            ref,
                            track: downloadItem,
                          ),
                        ),
                      )
                    : _ShelfRow(
                        items: section.items,
                        onTap: (item) => HomeScreen._play(
                          context,
                          ref,
                          item,
                          section.items,
                        ),
                        onLongPress: (item, anchor) => showSongContextMenu(
                          context,
                          ref,
                          item,
                          anchor: anchor,
                          queue: section.items,
                          onDownload: (downloadItem) => showDownloadSheet(
                            context,
                            ref,
                            track: downloadItem,
                          ),
                        ),
                      ),
            },
          ],
        ),
      ),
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
  // RepaintBoundary: el scroll no repinta la portada con cada frame.
  return RepaintBoundary(
    child: ClipRRect(
      borderRadius: BorderRadius.circular(radius),
      child: Container(
        width: width,
        height: height,
        color: theme.colorScheme.surfaceContainerHigh,
        child: item.thumbnailUrl != null
            ? Image.network(item.thumbnailUrl!, fit: BoxFit.cover)
            : const Icon(Icons.music_note, size: 40),
      ),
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

/// Envuelve una tarjeta de rola con el long-press que abre su menú
/// contextual anclado en el punto tocado. Solo para rolas
/// (`browseId == null` y no locales): las listas no tienen menú.
Widget _withSongMenu(
  MediaItem item,
  void Function(MediaItem item, Offset anchor)? onLongPress, {
  required Widget child,
}) {
  if (onLongPress == null || item.browseId != null || item.isLocal) {
    return child;
  }
  return GestureDetector(
    onLongPressStart: (details) => onLongPress(item, details.globalPosition),
    child: child,
  );
}

/// 'topPicks': tarjetas banner anchas (Mornye `_HomeTopPicksShelf`).
/// Ancho `min(0.61 * pantalla, 280)`, aspecto 3/4, radio 12, gap 16;
/// el título y el artista viven DENTRO de la tarjeta, abajo sobre el
/// degradado (caption 13: título w700 blanco, subtítulo w500 blanco 0.9,
/// padding 16). Sin caption de eyebrow: el host no trae ese dato.
class _TopPicksRow extends StatelessWidget {
  const _TopPicksRow({
    required this.items,
    required this.onTap,
    required this.onLongPress,
  });

  final List<MediaItem> items;
  final void Function(MediaItem item) onTap;
  final void Function(MediaItem item, Offset anchor) onLongPress;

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
        // El 20 simétrico incluye el padding de fin de lista: la última
        // tarjeta descansa con 20 a la derecha. El corte de la segunda
        // tarjeta en el borde es el vistazo intencional de Mornye
        // ("A phone shows one card and a good part of the next").
        padding: const EdgeInsets.symmetric(horizontal: 20),
        itemCount: items.length,
        separatorBuilder: (context, _) => const SizedBox(width: 16),
        itemBuilder: (context, index) {
          final item = items[index];
          return _withSongMenu(
            item,
            onLongPress,
            child: RepaintBoundary(
              child: SizedBox(
                width: cardWidth,
                child: InkWell(
                  onTap: () => onTap(item),
                  borderRadius: BorderRadius.circular(12),
                  child: ClipRRect(
                    borderRadius: BorderRadius.circular(12),
                    child: Stack(
                      fit: StackFit.expand,
                      children: <Widget>[
                        // Base teñida que nunca es negro vacío: mientras
                        // la portada carga (o si falla) la tarjeta es
                        // una superficie diseñada, no un hueco. Mornye
                        // hace lo mismo en sus picks sin portada
                        // (`_bare = 0xff2c2c2e`, mornye_album_pick.dart).
                        Container(
                          decoration: BoxDecoration(
                            gradient: LinearGradient(
                              begin: Alignment.topCenter,
                              end: Alignment.bottomCenter,
                              colors: <Color>[
                                theme.colorScheme.surfaceContainerHigh,
                                theme.colorScheme.surfaceContainer,
                              ],
                            ),
                          ),
                        ),
                        if (item.thumbnailUrl != null)
                          Image.network(
                            item.thumbnailUrl!,
                            fit: BoxFit.cover,
                            errorBuilder: (context, _, _) => Center(
                              child: Icon(
                                Icons.music_note,
                                size: 40,
                                color: theme.colorScheme.onSurfaceVariant,
                              ),
                            ),
                          )
                        else
                          Center(
                            child: Icon(
                              Icons.music_note,
                              size: 40,
                              color: theme.colorScheme.onSurfaceVariant,
                            ),
                          ),
                      Container(
                        decoration: BoxDecoration(
                          gradient: const LinearGradient(
                            begin: Alignment.topCenter,
                            end: Alignment.bottomCenter,
                            colors: <Color>[
                              Colors.transparent,
                              Color(0x99000000),
                            ],
                            stops: <double>[0.45, 1.0],
                          ),
                          // Borde fino que define la tarjeta: con arte
                          // oscuro (p. ej. "Marlboro Rojo", negro con
                          // el ojo rojo) la tarjeta se perdía en el
                          // fondo negro de la página y su parte superior
                          // se leía como hueco vacío.
                          border: Border.all(
                            color: Colors.white.withValues(alpha: 0.08),
                          ),
                          borderRadius: BorderRadius.circular(12),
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
                            // Etiqueta superior del caption, como en
                            // Mornye (`MornyeMixBanner` /
                            // `MornyeAlbumPick`: etiqueta 13 w500
                            // blanca 0.82 + título + artista).
                            Text(
                              'Hecho para ti',
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: theme.textTheme.bodySmall?.copyWith(
                                color: Colors.white.withValues(alpha: 0.82),
                                fontSize: 13,
                                fontWeight: FontWeight.w500,
                              ),
                            ),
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
  const _ShelfRow({
    required this.items,
    required this.onTap,
    required this.onLongPress,
  });

  final List<MediaItem> items;
  final void Function(MediaItem item) onTap;
  final void Function(MediaItem item, Offset anchor)? onLongPress;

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
          return _withSongMenu(
            item,
            onLongPress,
            child: SizedBox(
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
  const _QuickPlayGrid({
    required this.items,
    required this.onTap,
    required this.onLongPress,
  });

  final List<MediaItem> items;
  final void Function(MediaItem item) onTap;
  final void Function(MediaItem item, Offset anchor) onLongPress;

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
            _withSongMenu(
              item,
              onLongPress,
              child: RepaintBoundary(
                child: InkWell(
                  onTap: () => onTap(item),
                  borderRadius: BorderRadius.circular(10),
                  child: ClipRRect(
                    borderRadius: BorderRadius.circular(10),
                    child: Stack(
                      fit: StackFit.expand,
                      children: <Widget>[
                        // Base teñida que nunca es negro vacío, igual
                        // que en Top Picks: mientras la portada carga
                        // (o si falla) el cuadro es una superficie
                        // diseñada, no un hueco.
                        Container(
                          color: Theme.of(
                            context,
                          ).colorScheme.surfaceContainerHigh,
                        ),
                        if (item.thumbnailUrl != null)
                          Image.network(
                            item.thumbnailUrl!,
                            fit: BoxFit.cover,
                            errorBuilder: (context, _, _) => Center(
                              child: Icon(
                                Icons.music_note,
                                size: 40,
                                color: Theme.of(
                                  context,
                                ).colorScheme.onSurfaceVariant,
                              ),
                            ),
                          )
                        else
                          Center(
                            child: Icon(
                              Icons.music_note,
                              size: 40,
                              color: Theme.of(
                                context,
                              ).colorScheme.onSurfaceVariant,
                            ),
                          ),
                        Container(
                          decoration: BoxDecoration(
                            gradient: const LinearGradient(
                              begin: Alignment.topCenter,
                              end: Alignment.bottomCenter,
                              colors: <Color>[
                                Colors.transparent,
                                Color(0x99000000),
                              ],
                              stops: <double>[0.45, 1.0],
                            ),
                            // Borde fino que define el cuadro sobre arte
                            // oscuro, igual que en Top Picks.
                            border: Border.all(
                              color: Colors.white.withValues(alpha: 0.08),
                            ),
                            borderRadius: BorderRadius.circular(10),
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
                              style: Theme.of(context).textTheme.labelLarge
                                  ?.copyWith(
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
  const _YtmList({
    required this.items,
    required this.onTap,
    required this.onLongPress,
  });

  final List<MediaItem> items;
  final void Function(MediaItem item) onTap;
  final void Function(MediaItem item, Offset anchor) onLongPress;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Column(
      children: <Widget>[
        for (final item in items)
          _withSongMenu(
            item,
            onLongPress,
            child: ListTile(
              contentPadding: const EdgeInsets.symmetric(
                horizontal: 20,
                vertical: 4,
              ),
              leading: RepaintBoundary(
                child: ClipRRect(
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
          ),
      ],
    );
  }
}
