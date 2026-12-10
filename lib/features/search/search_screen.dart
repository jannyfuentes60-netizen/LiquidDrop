import 'dart:async';

import 'package:flutter/cupertino.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/models/media.dart';
import '../../core/providers/providers.dart';
import '../../core/theme/mornye_tokens.dart';
import '../../widgets/cover_image.dart';
import '../../widgets/mornye_chrome.dart';
import '../../widgets/mornye_menu.dart';
import '../../widgets/song_download_button.dart';
import '../downloads/deezer_client.dart';
import '../downloads/download_sheet.dart';

/// Buscar de Mornye (verificado contra mornyeapp/Mornye, clon fresco
/// 2026-12-09, `lib/screens/home_tab_search_results.dart` +
/// `lib/widgets/app_search_field.dart`):
/// - Campo (`AppSearchField`): píldora de vidrio (`MornyeGlass.navigation`,
///   radio 28), altura 44 (`toolbarHeight`), icono de búsqueda Cupertino
///   15.5, botón de limpiar `clear_circled_solid` solo con texto, sin
///   borde, relleno transparente dentro del vidrio, padding de contenido
///   horizontal 20 / vertical 11.
/// - Chips de filtro (`MornyeFilterChip`): Todo / Canciones /
///   Colecciones, sobre los datos reales (una rola es `browseId == null`;
///   una colección — lista, álbum o artista — trae `browseId`). El host
///   no distingue álbum de artista ni de lista, así que no se inventa
///   esa separación: las colecciones van en un solo grupo.
/// - Recientes: el historial LOCAL de consultas
///   (`recentSearchesProvider`, lo que el usuario buscó de verdad en
///   esta app, máx. 10) con "Eliminar todo" y × por fila; tocar una
///   fila vuelve a buscar. El historial del host (Room
///   `search_history`) aún no tiene canal para leerlo ni borrarlo:
///   pendiente del frente del host.
/// - Resultados en secciones como Mornye (colecciones primero, canciones
///   después): filas de 48 radio 8, título 16, subtítulo 14
///   `onSurfaceVariant`, alineadas al margen de página 20.
/// - Estados: vacío (`EmptyState`, error_card.dart:120: icono 52,
///   título 22 w700, mensaje 17), cargando (barra lineal + esqueleto),
///   sin resultados (mismo EmptyState con la consulta), error.
/// - Cada rola tiene su menú contextual de vidrio (long-press o "•••"):
///   Reproducir / Descargar. Las colecciones se abren en su pantalla
///   aparte (fase 6): el toque avisa, no inventa una página.
///
/// PENDIENTE (no se inventa): las secciones "Artistas" (con subtítulo
/// "Artista" y "Ordenar") y "Álbumes" del video, y los chips
/// Todo/Songs/Albums. El host SÍ separa canciones, videos y listas
/// (`YtmSearchResult`: songs/videos/lists; en listas, el artista lleva
/// `channel == "Artista"`), pero `HostChannel.searchYtmusic` solo
/// devuelve `songs` y descarta videos y listas. Falta que el canal
/// exponga las tres listas (frente del host): entonces Artistas sale
/// de las listas con `channel == "Artista"` y Álbumes de las listas
/// restantes.
///
/// La búsqueda es por envío (Enter), no en vivo con cada tecla: el host
/// resuelve contra YT Music y no se quiere martillarlo por carácter.
///
/// Fuente (fase 4.0): YouTube Music (host, con pre-buffer de las
/// primeras 3 visibles) o Deezer (API pública sin cuenta, solo
/// búsqueda: el audio completo no está en su API pública). Un resultado
/// de Deezer NO se reproduce: al picarlo se abre la hoja de descarga
/// (el audio se baja de YouTube vía yt-dlp).
class SearchScreen extends ConsumerStatefulWidget {
  const SearchScreen({super.key});

  @override
  ConsumerState<SearchScreen> createState() => _SearchScreenState();
}

class _SearchScreenState extends ConsumerState<SearchScreen> {
  final TextEditingController _controller = TextEditingController();
  final FocusNode _focusNode = FocusNode();
  List<MediaItem> _results = <MediaItem>[];
  bool _searching = false;
  bool _searched = false;
  String? _error;
  String _filter = 'all';

  /// Fuente de búsqueda: 'youtube' (host, YT Music) o 'deezer'
  /// (API pública sin cuenta, solo búsqueda).
  String _source = 'youtube';

  @override
  void initState() {
    super.initState();
    _controller.addListener(() {
      // El botón de limpiar aparece y desaparece con el texto.
      if (mounted) setState(() {});
    });
  }

  @override
  void dispose() {
    // Fase 3.12: cancelar el pre-buffer de visibles al salir de
    // Buscar (la lista ya no vale).
    unawaited(
      ref.read(hostChannelProvider).prebufferVisible(const <MediaItem>[]),
    );
    _controller.dispose();
    _focusNode.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    final query = _controller.text.trim();
    if (query.isEmpty) return;
    // La consulta se guarda en el historial local de búsquedas
    // (Recientes): es lo que el usuario buscó de verdad, no un dato
    // inventado. El historial del host (Room) aún no tiene canal.
    ref.read(recentSearchesProvider.notifier).add(query);
    _focusNode.unfocus();
    setState(() {
      _searching = true;
      _searched = true;
      _error = null;
    });
    try {
      final host = ref.read(hostChannelProvider);
      // Deezer: búsqueda pública sin cuenta (los resultados traen id
      // `deezer:` y NO se reproducen: el tap abre la descarga). El
      // pre-buffer es solo para YouTube.
      final results = _source == 'deezer'
          ? await DeezerClient().search(query)
          : await host.searchYtmusic(query);
      if (!mounted) return;
      setState(() {
        _results = results;
        _searching = false;
      });
      // Fase 3.12: pre-resolver + pre-bufferear las primeras 3 rolas
      // visibles del resultado, para que el tap suene al instante en
      // vez de esperar los ~5-7 s del primer byte. Fire-and-forget;
      // una búsqueda nueva cancela el pre-buffer anterior en el host.
      if (_source == 'youtube') {
        final firstSongs = _songs
            .where((item) => !item.isLocal && item.id.isNotEmpty)
            .take(3)
            .toList();
        if (firstSongs.isNotEmpty) {
          unawaited(host.prebufferVisible(firstSongs));
        }
      }
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _results = <MediaItem>[];
        _searching = false;
        _error = e.toString();
      });
    }
  }

  void _clear() {
    _controller.clear();
    // Fase 3.12: sin resultados ya no hay visibles que pre-bufferear.
    unawaited(
      ref.read(hostChannelProvider).prebufferVisible(const <MediaItem>[]),
    );
    setState(() {
      _results = <MediaItem>[];
      _searched = false;
      _error = null;
      _filter = 'all';
    });
  }

  /// Vuelve a buscar una consulta de Recientes.
  void _runQuery(String query) {
    _controller.text = query;
    unawaited(_submit());
  }

  List<MediaItem> get _songs =>
      _results.where((item) => item.browseId == null).toList();

  List<MediaItem> get _collections =>
      _results.where((item) => item.browseId != null).toList();

  List<MediaItem> get _visibleSongs =>
      _filter == 'collections' ? const <MediaItem>[] : _songs;

  List<MediaItem> get _visibleCollections =>
      _filter == 'songs' ? const <MediaItem>[] : _collections;

  void _play(MediaItem item) {
    // Deezer (fase 4.0): el resultado no se reproduce (el audio
    // completo no está en la API pública): el tap abre la hoja de
    // descarga y el audio se baja de YouTube vía yt-dlp.
    if (item.id.startsWith('deezer:')) {
      showDownloadSheet(context, ref, track: item, initialPlatform: 'Deezer');
      return;
    }
    ref
        .read(hostChannelProvider)
        .playStream(item, isVideo: item.isVideo, fromSearch: true);
  }

  void _openCollection(MediaItem item) {
    // Una playlist/álbum/artista (browseId) no es una rola: todavía no
    // hay pantalla de lista (fase 6).
    ScaffoldMessenger.of(context).showSnackBar(
      const SnackBar(
        content: Text('Las listas se abren en una pantalla aparte'),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final glassEnabled = ref.watch(glassActuallyEnabledProvider);
    final recents = ref.watch(recentSearchesProvider);
    final query = _controller.text.trim();
    // 4.2: el despeje inferior vive DENTRO de la deslizada (en el
    // último espaciador de los resultados), no en un padding
    // exterior que recorte la pantalla (ver app.dart): la última
    // rola sube por encima de la pastilla/barra.
    final bottomClearance = MornyeBarSizes.contentBottomInset(
      collapsed: ref.watch(chromeCollapsedProvider),
      hasPlayer: ref.watch(
        playerStateProvider.select((state) => state.hasTrack),
      ),
      systemBottomInset: MediaQuery.paddingOf(context).bottom,
    );
    return CustomScrollView(
      slivers: <Widget>[
        // Encabezado (fase 3.6): como el de Inicio (3.5) — el
        // `SliverAppBar.large` es el cuadro del top que Mornye NO
        // tiene: su raíz de pestaña (`AppSliverHeader.tabRoot`) es
        // compacta, título 28 en negrita con 6 de aire bajo la barra
        // de estado y 16 debajo.
        SliverToBoxAdapter(
          child: Padding(
            padding: EdgeInsets.only(
              top: MediaQuery.paddingOf(context).top + 6,
              bottom: 16,
              left: 20,
              right: 12,
            ),
            child: Semantics(
              header: true,
              child: Text(
                'Buscar',
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: theme.textTheme.titleLarge?.copyWith(
                  fontSize: 28,
                  fontWeight: FontWeight.w700,
                  letterSpacing: -0.7,
                  color: theme.colorScheme.onSurface,
                ),
              ),
            ),
          ),
        ),
        SliverToBoxAdapter(
          child: Padding(
            padding: const EdgeInsets.fromLTRB(20, 8, 20, 12),
            child: MornyeGlass.navigation(
              radius: 28,
              blurEnabled: glassEnabled,
              child: SizedBox(
                height: 44,
                child: TextField(
                  controller: _controller,
                  focusNode: _focusNode,
                  textInputAction: TextInputAction.search,
                  onSubmitted: (_) => _submit(),
                  onTapOutside: (_) => _focusNode.unfocus(),
                  decoration: InputDecoration(
                    hintText: _source == 'deezer'
                        ? 'Canciones, artistas…'
                        : 'Canciones, artistas, listas…',
                    hintStyle: TextStyle(
                      color: theme.colorScheme.onSurfaceVariant,
                    ),
                    prefixIcon: Icon(
                      CupertinoIcons.search,
                      size: 15.5,
                      color: theme.colorScheme.onSurfaceVariant,
                    ),
                    prefixIconConstraints: const BoxConstraints.tightFor(
                      width: 48,
                      height: 44,
                    ),
                    suffixIcon: _controller.text.isEmpty
                        ? null
                        : IconButton(
                            icon: const Icon(
                              CupertinoIcons.clear_circled_solid,
                            ),
                            tooltip: 'Limpiar',
                            onPressed: _clear,
                          ),
                    suffixIconConstraints: const BoxConstraints.tightFor(
                      width: 48,
                      height: 44,
                    ),
                    border: OutlineInputBorder(
                      borderRadius: BorderRadius.circular(28),
                      borderSide: BorderSide.none,
                    ),
                    enabledBorder: OutlineInputBorder(
                      borderRadius: BorderRadius.circular(28),
                      borderSide: BorderSide.none,
                    ),
                    focusedBorder: OutlineInputBorder(
                      borderRadius: BorderRadius.circular(28),
                      borderSide: BorderSide.none,
                    ),
                    filled: true,
                    fillColor: Colors.transparent,
                    contentPadding: const EdgeInsets.symmetric(
                      horizontal: 20,
                      vertical: 11,
                    ),
                  ),
                ),
              ),
            ),
          ),
        ),
        // Fuente de búsqueda (fase 4.0): YouTube Music o Deezer
        // (búsqueda pública sin cuenta; el audio se baja de YouTube).
        SliverToBoxAdapter(
          child: Padding(
            padding: const EdgeInsets.fromLTRB(20, 0, 20, 4),
            child: Row(
              children: <Widget>[
                MornyeFilterChip(
                  label: 'YouTube Music',
                  selected: _source == 'youtube',
                  onTap: () {
                    HapticFeedback.selectionClick();
                    setState(() => _source = 'youtube');
                  },
                ),
                const SizedBox(width: 8),
                MornyeFilterChip(
                  label: 'Deezer',
                  selected: _source == 'deezer',
                  onTap: () {
                    HapticFeedback.selectionClick();
                    setState(() => _source = 'deezer');
                  },
                ),
              ],
            ),
          ),
        ),
        if (!_searched && !_searching)
          if (recents.isEmpty)
            SliverFillRemaining(
              hasScrollBody: false,
              child: _SearchEmptyState(
                icon: CupertinoIcons.search,
                title: _source == 'deezer'
                    ? 'Busca en Deezer'
                    : 'Busca en YouTube Music',
                message: _source == 'deezer'
                    ? 'Escribe una canción o un artista y pulsa buscar. '
                        'El audio se descarga de YouTube.'
                    : 'Escribe una canción, un artista o una lista y '
                        'pulsa buscar.',
              ),
            )
          else ...<Widget>[
            SliverToBoxAdapter(
              child: Padding(
                padding: const EdgeInsets.fromLTRB(20, 8, 20, 12),
                child: Row(
                  children: <Widget>[
                    Expanded(
                      child: Semantics(
                        header: true,
                        child: Text(
                          'Recientes',
                          style: theme.textTheme.titleMedium?.copyWith(
                            color: theme.colorScheme.onSurface,
                            fontWeight: FontWeight.w600,
                          ),
                        ),
                      ),
                    ),
                    GestureDetector(
                      onTap: () {
                        HapticFeedback.selectionClick();
                        ref.read(recentSearchesProvider.notifier).clear();
                      },
                      child: const Text(
                        'Eliminar todo',
                        style: TextStyle(
                          color: Color(0xFFFF3B30),
                          fontWeight: FontWeight.w600,
                        ),
                      ),
                    ),
                  ],
                ),
              ),
            ),
            SliverList(
              delegate: SliverChildBuilderDelegate((context, index) {
                final recent = recents[index];
                return _RecentSearchRow(
                  query: recent,
                  onTap: () => _runQuery(recent),
                  onDelete: () =>
                      ref.read(recentSearchesProvider.notifier).remove(recent),
                );
              }, childCount: recents.length),
            ),
          ]
        else if (_searching && _results.isEmpty)
          SliverToBoxAdapter(
            child: Column(
              children: <Widget>[
                Padding(
                  padding: const EdgeInsets.symmetric(horizontal: 20),
                  child: LinearProgressIndicator(
                    color: theme.colorScheme.tertiary,
                    backgroundColor: theme.colorScheme.surfaceContainerHigh,
                  ),
                ),
                const SizedBox(height: 12),
                const _SearchSkeleton(),
              ],
            ),
          )
        else if (_error != null)
          SliverFillRemaining(
            hasScrollBody: false,
            child: _SearchEmptyState(
              icon: CupertinoIcons.exclamationmark_triangle,
              title: 'No se pudo buscar',
              message: _error!,
            ),
          )
        else if (_results.isEmpty)
          SliverFillRemaining(
            hasScrollBody: false,
            child: _SearchEmptyState(
              icon: CupertinoIcons.search,
              title: 'Sin resultados',
              message: query.isEmpty
                  ? 'No encontramos nada para esa búsqueda.'
                  : 'No encontramos nada para "$query". '
                        'Prueba con otro nombre.',
            ),
          )
        else ...<Widget>[
          if (_searching)
            SliverToBoxAdapter(
              child: Padding(
                padding: const EdgeInsets.symmetric(horizontal: 20),
                child: LinearProgressIndicator(
                  color: theme.colorScheme.tertiary,
                  backgroundColor: theme.colorScheme.surfaceContainerHigh,
                ),
              ),
            ),
          SliverToBoxAdapter(
            child: Padding(
              padding: const EdgeInsets.fromLTRB(20, 8, 20, 4),
              child: SingleChildScrollView(
                scrollDirection: Axis.horizontal,
                child: Row(
                  children: <Widget>[
                    MornyeFilterChip(
                      label: 'Todo',
                      selected: _filter == 'all',
                      onTap: () {
                        HapticFeedback.selectionClick();
                        setState(() => _filter = 'all');
                      },
                    ),
                    const SizedBox(width: 8),
                    MornyeFilterChip(
                      label: 'Canciones',
                      selected: _filter == 'songs',
                      onTap: () {
                        HapticFeedback.selectionClick();
                        setState(() => _filter = 'songs');
                      },
                    ),
                    const SizedBox(width: 8),
                    MornyeFilterChip(
                      label: 'Colecciones',
                      selected: _filter == 'collections',
                      onTap: () {
                        HapticFeedback.selectionClick();
                        setState(() => _filter = 'collections');
                      },
                    ),
                  ],
                ),
              ),
            ),
          ),
          if (_visibleCollections.isNotEmpty) ...<Widget>[
            const SliverToBoxAdapter(
              child: _ResultSectionHeader(title: 'Listas, álbumes y artistas'),
            ),
            SliverList(
              delegate: SliverChildBuilderDelegate((context, index) {
                final item = _visibleCollections[index];
                return _SearchRow(
                  item: item,
                  isCollection: true,
                  onTap: () => _openCollection(item),
                );
              }, childCount: _visibleCollections.length),
            ),
          ],
          if (_visibleSongs.isNotEmpty) ...<Widget>[
            const SliverToBoxAdapter(
              child: _ResultSectionHeader(title: 'Canciones'),
            ),
            SliverList(
              delegate: SliverChildBuilderDelegate((context, index) {
                final item = _visibleSongs[index];
                return _SearchRow(
                  item: item,
                  isCollection: false,
                  onTap: () => _play(item),
                  onLongPress: (anchor) => showSongContextMenu(
                    context,
                    ref,
                    item,
                    anchor: anchor,
                    queue: _visibleSongs,
                    onDownload: (downloadItem) => showDownloadSheet(
                      context,
                      ref,
                      track: downloadItem,
                      initialPlatform:
                          _source == 'deezer' ? 'Deezer' : 'YouTube',
                    ),
                  ),
                );
              }, childCount: _visibleSongs.length),
            ),
          ],
          // 4.2: 16 de respiro + el despeje del cromo real dentro
          // de la deslizada: la última rola puede subir por encima
          // de la pastilla/barra y la deslizada llega hasta abajo.
          SliverToBoxAdapter(
            child: SizedBox(height: 16 + bottomClearance),
          ),
        ],
      ],
    );
  }
}

/// Una consulta de Recientes: icono de búsqueda, la consulta y una ×
/// para borrarla. Tocar la fila vuelve a buscar esa consulta.
class _RecentSearchRow extends StatelessWidget {
  const _RecentSearchRow({
    required this.query,
    required this.onTap,
    required this.onDelete,
  });

  final String query;
  final VoidCallback onTap;
  final VoidCallback onDelete;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return ListTile(
      contentPadding: const EdgeInsets.symmetric(horizontal: 20, vertical: 2),
      leading: Icon(
        CupertinoIcons.search,
        size: 18,
        color: theme.colorScheme.onSurfaceVariant,
      ),
      title: Text(
        query,
        maxLines: 1,
        overflow: TextOverflow.ellipsis,
        style: const TextStyle(fontSize: 16),
      ),
      trailing: IconButton(
        icon: const Icon(CupertinoIcons.xmark, size: 16),
        tooltip: 'Borrar',
        onPressed: () {
          HapticFeedback.selectionClick();
          onDelete();
        },
      ),
      onTap: () {
        HapticFeedback.selectionClick();
        onTap();
      },
    );
  }
}

/// Encabezado de sección de resultados (Mornye `_HomeSection`):
/// `titleMedium` w600, padding `fromLTRB(20, 16, 20, 12)`.
class _ResultSectionHeader extends StatelessWidget {
  const _ResultSectionHeader({required this.title});

  final String title;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.fromLTRB(20, 16, 20, 12),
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
    );
  }
}

/// Estado vacío / sin resultados / error (Mornye `EmptyState`):
/// icono 52 `onSurfaceVariant`, gap 16, título 22 w700, mensaje 17.
class _SearchEmptyState extends StatelessWidget {
  const _SearchEmptyState({
    required this.icon,
    required this.title,
    required this.message,
  });

  final IconData icon;
  final String title;
  final String message;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Center(
      child: Padding(
        padding: const EdgeInsets.all(24),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            Icon(icon, size: 52, color: theme.colorScheme.onSurfaceVariant),
            const SizedBox(height: 16),
            Text(
              title,
              textAlign: TextAlign.center,
              style: theme.textTheme.titleLarge?.copyWith(
                fontSize: 22,
                fontWeight: FontWeight.w700,
              ),
            ),
            const SizedBox(height: 8),
            Text(
              message,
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

/// Esqueleto de carga (Mornye `HomeSearchSkeleton`): filas con portada
/// y barras en `surfaceContainerHigh`, sin contenido inventado.
class _SearchSkeleton extends StatelessWidget {
  const _SearchSkeleton();

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final fill = theme.colorScheme.surfaceContainerHigh;
    return Column(
      children: <Widget>[
        for (var i = 0; i < 6; i++)
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 6),
            child: Row(
              children: <Widget>[
                Container(
                  width: 48,
                  height: 48,
                  decoration: BoxDecoration(
                    color: fill,
                    borderRadius: BorderRadius.circular(8),
                  ),
                ),
                const SizedBox(width: 12),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: <Widget>[
                      Container(
                        height: 14,
                        width: double.infinity,
                        decoration: BoxDecoration(
                          color: fill,
                          borderRadius: BorderRadius.circular(7),
                        ),
                      ),
                      const SizedBox(height: 8),
                      Container(
                        height: 12,
                        width: 160,
                        decoration: BoxDecoration(
                          color: fill,
                          borderRadius: BorderRadius.circular(6),
                        ),
                      ),
                    ],
                  ),
                ),
              ],
            ),
          ),
      ],
    );
  }
}

/// Una fila de resultado: portada 48 radio 8, título 16, subtítulo 14
/// `onSurfaceVariant`, alineada al margen de página 20. Las rolas
/// llevan el botón de descarga VISIBLE a la derecha (4.1: antes solo
/// el "•••" que escondía Descargar en un menú, y el usuario no lo
/// encontraba); el long-press sigue abriendo el menú contextual. Las
/// colecciones llevan chevron y se abren en su pantalla (fase 6).
class _SearchRow extends StatelessWidget {
  const _SearchRow({
    required this.item,
    required this.isCollection,
    required this.onTap,
    this.onLongPress,
  });

  final MediaItem item;
  final bool isCollection;
  final VoidCallback onTap;
  final void Function(Offset anchor)? onLongPress;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final tile = ListTile(
      contentPadding: const EdgeInsets.symmetric(horizontal: 20, vertical: 4),
      leading: RepaintBoundary(
        child: CoverImage.forItem(
          item,
          width: 48,
          height: 48,
          borderRadius: BorderRadius.circular(8),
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
      // 4.1: la descarga se ve en la fila misma (botón directo a la
      // hoja), no escondida en el "•••" ni en long-press. Las
      // colecciones siguen con chevron.
      trailing: isCollection
          ? Icon(
              CupertinoIcons.chevron_right,
              size: 18,
              color: theme.colorScheme.onSurfaceVariant.withValues(alpha: 0.6),
            )
          : item.isDownloadable
              ? SongDownloadButton(item: item)
              : null,
      onTap: onTap,
    );
    if (isCollection || onLongPress == null) return tile;
    return GestureDetector(
      onLongPressStart: (details) => onLongPress!(details.globalPosition),
      child: tile,
    );
  }
}
