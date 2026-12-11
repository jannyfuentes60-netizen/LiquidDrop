import 'dart:async';

import 'package:flutter/cupertino.dart';
import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart' show ScrollCacheExtent;
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/l10n/app_strings.dart';
import '../../core/models/media.dart';
import '../../core/providers/providers.dart';
import '../../widgets/bottom_clearance.dart';
import '../../widgets/cover_image.dart';
import '../../widgets/mornye_menu.dart';

/// Descargas (= Biblioteca): vista general de Mornye + lista de descargas.
///
/// Diseño de la biblioteca de Mornye (verificado contra
/// mornyeapp/Mornye, clon fresco 2026-12-09, y contra los fotogramas
/// del video original):
/// - Cabecera grande de pestaña (`AppSliverHeader.tabRoot`,
///   `lib/widgets/app_sliver_header.dart`): título `titleLarge` (22),
///   contenido alineado al margen de página 20
///   (`mornyePageMargin`, `lib/utils/adaptive_layout.dart:245`).
/// - Filas de sección de la vista general
///   (`MornyeLibrarySectionRow`, mornye_library_sections.dart:148):
///   altura 51, icono 26, gap 13, etiqueta 17, chevron 18
///   `onSurfaceVariant` 0.6, padding interno 12 (así la fila se alinea
///   al margen 20 con un padding exterior de 8), badge con el conteo
///   antes del chevron en la fila de Descargas. Orden exacto del
///   video: Listas de reproducción, Artistas, Álbumes, Canciones,
///   Genres, Folders, Descargas, Open audio.
/// - "Agregados recientemente": cuadrícula de 2 columnas
///   (`_buildAlbumGrid`, mornye_library_screen.dart:908-955: ~160 pt,
///   gap 20, mainAxisSpacing 16) con las descargas COMPLETED reales
///   del host (Room, vía EventChannel).
/// - Lista de Descargas del video: encabezado "Descargando (N)" en
///   rojo, fila con anillo de progreso sobre la portada
///   ("Se están recuperando los metad…" con 0%, "Descargando… N%" con
///   progreso), botón rojo de parar. Sin bytes en el modelo Dart
///   (el host no los mapea), el "0.5 MB / 2.5 MB" del video no se
///   puede mostrar: solo el porcentaje.
/// - Filas de álbum (`_buildAlbumTile`, mornye_library_screen.dart:1769):
///   portada 48 radio 8, título 16, subtítulo 14 `onSurfaceVariant`,
///   filas alineadas al margen 20.
/// - Estado vacío (`EmptyState`, error_card.dart:120): icono 52
///   `onSurfaceVariant`, gap 16, título `titleLarge` 22 w700, mensaje
///   gap 8, `bodyLarge` 17 `onSurfaceVariant`, padding 24.
///
/// 90 fps: la pantalla solo observa el `downloadsProvider` con
/// `select` a valores estables (el estado vista: loading/error/
/// empty/data, y el conteo de activas), así los ticks de progreso
/// NO reconstruyen los slivers. La cuadrícula y la lista se suscriben
/// por su cuenta al EventChannel y solo hacen `setState` cuando
/// cambia lo que muestran: la cuadrícula solo cuando cambia el
/// conjunto de completadas, la lista solo cuando cambia la lista de
/// ids o algún estado, y cada fila solo cuando cambia SU descarga.
/// Cada portada va en `RepaintBoundary` con `ValueKey` por id.
///
/// Qué está completo y qué queda pendiente (biblioteca local):
/// - COMPLETO (fase 4.0): las filas de sección de la vista general,
///   la cuadrícula de Agregados recientemente (descargas completadas)
///   y la lista de descargas (con su badge de descargas activas y su
///   menú contextual: Reproducir / Cancelar / Borrar / Reintentar).
///   Las descargas con yt-dlp funcionan (audio a Music/PocoyiTUBE
///   Music, video a Movies/PocoyiTUBE Music) y al abrir la app por
///   primera vez se importan los archivos ya descargados con la
///   versión Kotlin (escaneo de MediaStore, una sola vez).
/// - PENDIENTE (anotado, no inventado): las páginas de Canciones,
///   Álbumes, Artistas, Listas, Géneros, Carpetas y "Open audio":
///   sus filas están visibles (para que la vista general se vea como
///   la de Mornye) pero avisan que llegan con la biblioteca local en
///   vez de abrir una página vacía o inventar contenido.
class DownloadsScreen extends ConsumerWidget {
  const DownloadsScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    // Solo el estado de la vista (loading/error/empty/data): un tick
    // de progreso no cambia este String, así que no reconstruye nada.
    final viewState = ref.watch(
      downloadsProvider.select((async) {
        // 5.0: si ya hay datos, la lista se queda en el sitio aunque
        // haya un refresco en curso: nunca volver al spinner (ese era
        // el "parece que se reinicia" de Biblioteca). El spinner y el
        // error solo salen cuando todavía no hay lista que mostrar.
        final items = async.value;
        if (items != null) return items.isEmpty ? 'empty' : 'data';
        return async.hasError ? 'error' : 'loading';
      }),
    );
    final activeCount = ref.watch(
      downloadsProvider.select(
        (async) =>
            async.value
                ?.where(
                  (d) => d.status == 'DOWNLOADING' || d.status == 'QUEUED',
                )
                .length ??
            0,
      ),
    );
    // Ancla de la lista de descargas: la fila "Descargas" de la vista
    // general baja hasta aquí.
    final downloadsKey = GlobalKey();
    return CustomScrollView(
      scrollCacheExtent: const ScrollCacheExtent.pixels(600),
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
                context.s.library,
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
        switch (viewState) {
          'loading' => const SliverFillRemaining(
            hasScrollBody: false,
            child: Center(child: CircularProgressIndicator()),
          ),
          'error' => SliverFillRemaining(
            hasScrollBody: false,
            child: Center(child: Text(context.s.downloadsLoadFailed)),
          ),
          'empty' => const SliverFillRemaining(
            hasScrollBody: false,
            child: _EmptyDownloads(),
          ),
          _ => _RecentlyAddedSection(key: const ValueKey('recently-added')),
        },
        if (viewState == 'data') ...<Widget>[
          _DownloadsListSection(downloadsKey: downloadsKey),
        ],
        // 4.2: la deslizada se extiende hasta abajo DENTRO del scroll
        // (el despeje de la pastilla/barra vive aquí, no en un padding
        // exterior que recorte la pantalla): la última descarga puede
        // subir por encima de la pastilla. Solo con datos: en
        // vacío/cargando/error el `SliverFillRemaining` ya llena la
        // pantalla y un despeje extra sería hueco negro.
        if (viewState == 'data')
          // 5.0: el despeje lo observa solo el espaciador, no esta
          // pantalla (plegar la barra al deslizar reconstruía
          // Biblioteca entera).
          const SliverToBoxAdapter(child: BottomClearanceSpace()),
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
              context.s.noDownloadsYet,
              textAlign: TextAlign.center,
              style: theme.textTheme.titleLarge?.copyWith(
                fontSize: 22,
                fontWeight: FontWeight.w700,
              ),
            ),
            const SizedBox(height: 8),
            Text(
              context.s.noDownloadsHint,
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
/// (`MornyeLibrarySectionRow`): orden exacto del video: Listas de
/// reproducción, Artistas, Álbumes, Canciones, Genres, Folders,
/// Descargas (con badge de activas) y Open audio.
///
/// Solo "Descargas" tiene datos reales hoy: baja a la lista. Las
/// demás avisan que llegan con la biblioteca local (fase 4); no abren
/// páginas vacías ni inventan contenido.
class _LibraryOverviewRows extends StatelessWidget {
  const _LibraryOverviewRows({
    required this.activeDownloads,
    required this.onOpenDownloads,
  });

  final int activeDownloads;
  final VoidCallback onOpenDownloads;

  List<({IconData icon, String label})> _rows(BuildContext context) =>
      <({IconData icon, String label})>[
        (icon: CupertinoIcons.music_note_list, label: context.s.playlists),
        (icon: CupertinoIcons.mic, label: context.s.artists),
        (icon: CupertinoIcons.square_stack, label: context.s.albums),
        (icon: CupertinoIcons.music_note, label: context.s.songs),
        (icon: CupertinoIcons.tag, label: context.s.genres),
        (icon: CupertinoIcons.folder, label: context.s.folders),
      ];
  void _phase4Notice(BuildContext context, String label) {
    HapticFeedback.selectionClick();
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text(context.s.comingWithLocalLibrary(label))),
    );
  }

  @override
  Widget build(BuildContext context) {
    return Padding(
      // Padding exterior 8: 8 + padding interno 12 = margen 20 (Mornye).
      padding: const EdgeInsets.symmetric(horizontal: 8),
      child: Column(
        children: <Widget>[
          for (final row in _rows(context))
            _LibrarySectionRow(
              icon: row.icon,
              label: row.label,
              onOpen: () => _phase4Notice(context, row.label),
            ),
          _LibrarySectionRow(
            icon: CupertinoIcons.arrow_down_circle,
            label: context.s.downloads,
            badge: activeDownloads,
            onOpen: () {
              HapticFeedback.selectionClick();
              onOpenDownloads();
            },
          ),
          _LibrarySectionRow(
            icon: CupertinoIcons.folder_open,
            label: context.s.openAudio,
            onOpen: () => _phase4Notice(context, context.s.openAudio),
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

/// "Agregados recientemente": cuadrícula de 2 columnas con las
/// descargas COMPLETED reales del host (Mornye `_buildAlbumGrid`:
/// ~160 pt, gap 20, mainAxisSpacing 16; título 2 líneas + artista
/// debajo de la portada).
///
/// Rebuild acotado: se suscribe por su cuenta al EventChannel de
/// descargas y solo hace `setState` cuando cambia el conjunto de
/// completadas (sus ids). Un tick de progreso de una descarga activa
/// no toca esta cuadrícula. Sin completadas, la sección no ocupa
/// nada.
class _RecentlyAddedSection extends ConsumerStatefulWidget {
  const _RecentlyAddedSection({super.key});

  @override
  ConsumerState<_RecentlyAddedSection> createState() =>
      _RecentlyAddedSectionState();
}

class _RecentlyAddedSectionState extends ConsumerState<_RecentlyAddedSection> {
  List<DownloadEntity> _completed = const <DownloadEntity>[];
  String _signature = '';

  @override
  void initState() {
    super.initState();
    // 4.2: NO suscribirse al EventChannel directo (cada
    // `receiveBroadcastStream()` pisaba el handler de los demás y la
    // UI dejaba de actualizarse en vivo). La única suscripción vive
    // en `downloadsProvider`: aquí se siembra con su valor actual y
    // se escucha con `ref.listenManual` (se cierra solo al desmontar).
    // 5.1 CAUSA RAÍZ: aquí y en las otras dos secciones se usaba
    // `ref.listen` dentro de `initState`. Riverpod solo permite
    // `ref.listen` en `build`: la suscripción creada en `initState`
    // queda en la lista de listeners del elemento y el primer
    // `build` la CIERRA (ConsumerElement.build cierra `_listeners`
    // antes de construir; verificado en flutter_riverpod 3.5.0,
    // consumer.dart). En release el assert no salta, así que la
    // sección solo se sembraba en initState y nunca recibía los
    // cambios: descargar/borrar solo se veía al reiniciar. La API
    // para initState es `ref.listenManual`.
    _onDownloads(ref.read(downloadsProvider).value ?? const <DownloadEntity>[]);
    ref.listenManual(downloadsProvider, (_, next) {
      _onDownloads(next.value ?? const <DownloadEntity>[]);
    });
    // 5.0: sin bump() al montar. Antes cada sección hacía bump() en
    // initState y eso recreaba el provider (loading -> desmonte ->
    // remonte -> bump...): el parpadeo/reinicio de Biblioteca. El
    // provider ya trae la lista en vivo (siembra + stream replay=1).
  }

  void _onDownloads(List<DownloadEntity> items) {
    final completed = items
        .where((d) => d.status == 'COMPLETED')
        .toList(growable: false);
    final signature = completed.map((d) => d.id).join(',');
    if (signature == _signature) return;
    _signature = signature;
    if (!mounted) return;
    setState(() => _completed = completed);
  }

  void _play(DownloadEntity item) {
    final uri = item.fileUri ?? item.filePath;
    if (uri == null || uri.isEmpty) return;
    ref
        .read(hostChannelProvider)
        .playStream(
          MediaItem(
            id: 'local:${item.id}',
            title: item.title,
            channel: item.channel,
            thumbnailUrl: item.thumbnailUrl,
            webpageUrl: uri,
            isLocal: true,
          ),
        );
  }

  @override
  Widget build(BuildContext context) {
    if (_completed.isEmpty) {
      return const SliverToBoxAdapter(child: SizedBox.shrink());
    }
    final theme = Theme.of(context);
    final width = MediaQuery.sizeOf(context).width;
    // 2 columnas, margen 20, gap 20 (Mornye): portada cuadrada +
    // título (2 líneas) + artista.
    final tileWidth = (width - 40 - 20) / 2;
    final aspectRatio = tileWidth / (tileWidth + 64);
    // 5.0 fluidez: SliverGrid perezoso en vez de GridView shrinkWrap
    // dentro de la deslizada. El shrinkWrap construía TODAS las
    // celdas de completadas de golpe (con cientos de descargas, un
    // tirón al entrar a Biblioteca y memoria de más en gama baja);
    // el sliver solo construye las visibles (+ cacheExtent).
    return SliverMainAxisGroup(
      slivers: <Widget>[
        SliverToBoxAdapter(
          child: Padding(
            padding: const EdgeInsets.fromLTRB(20, 16, 20, 12),
            child: Text(
              context.s.addedRecently,
              style: theme.textTheme.titleMedium?.copyWith(
                fontWeight: FontWeight.w600,
              ),
            ),
          ),
        ),
        SliverPadding(
          padding: const EdgeInsets.symmetric(horizontal: 20),
          sliver: SliverGrid.builder(
            gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
              crossAxisCount: 2,
              crossAxisSpacing: 20,
              mainAxisSpacing: 16,
              childAspectRatio: aspectRatio,
            ),
            itemCount: _completed.length,
            itemBuilder: (context, index) {
              final item = _completed[index];
              return _RecentlyAddedTile(
                key: ValueKey('recent-${item.id}'),
                item: item,
                onTap: () => _play(item),
              );
            },
          ),
        ),
        const SliverToBoxAdapter(child: SizedBox(height: 8)),
      ],
    );
  }
}

/// Una celda de "Agregados recientemente": portada con radio 12,
/// título 16 w600 (2 líneas) y artista 14 tenue.
class _RecentlyAddedTile extends StatelessWidget {
  const _RecentlyAddedTile({
    super.key,
    required this.item,
    required this.onTap,
  });

  final DownloadEntity item;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Material(
      color: Colors.transparent,
      child: InkWell(
        onTap: () {
          HapticFeedback.selectionClick();
          onTap();
        },
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            Expanded(
              child: RepaintBoundary(
                // 4.1: portada con caché + archivo local (las
                // importadas guardan la carátula incrustada como
                // archivo). Sin tamaño: llena la tarjeta.
                child: CoverImage(
                  url: item.thumbnailUrl,
                  borderRadius: BorderRadius.circular(12),
                ),
              ),
            ),
            const SizedBox(height: 8),
            Text(
              item.title,
              maxLines: 2,
              overflow: TextOverflow.ellipsis,
              style: const TextStyle(fontSize: 16, fontWeight: FontWeight.w600),
            ),
            Text(
              item.channel,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: TextStyle(
                fontSize: 14,
                color: theme.colorScheme.onSurfaceVariant,
              ),
            ),
          ],
        ),
      ),
    );
  }
}

/// La lista de descargas (sección "Descargas" de Mornye).
///
/// Rebuild acotado: se suscribe por su cuenta al EventChannel y solo
/// hace `setState` cuando cambia la lista de ids o el estado de
/// alguna descarga. El progreso de cada fila lo maneja la propia
/// fila ([_DownloadRow]), no esta lista.
class _DownloadsListSection extends ConsumerStatefulWidget {
  const _DownloadsListSection({required this.downloadsKey});

  final GlobalKey downloadsKey;

  @override
  ConsumerState<_DownloadsListSection> createState() =>
      _DownloadsListSectionState();
}

class _DownloadsListSectionState extends ConsumerState<_DownloadsListSection> {
  List<DownloadEntity> _items = const <DownloadEntity>[];
  String _signature = '';

  @override
  void initState() {
    super.initState();
    // 4.2: del provider, no del canal directo (ver
    // `_RecentlyAddedSectionState`): la lista se actualiza en vivo
    // al descargar, al terminar y al borrar, sin reiniciar.
    _onDownloads(ref.read(downloadsProvider).value ?? const <DownloadEntity>[]);
    // 5.1: listenManual, no listen (ver _RecentlyAddedSectionState).
    ref.listenManual(downloadsProvider, (_, next) {
      _onDownloads(next.value ?? const <DownloadEntity>[]);
    });
    // 5.0: sin bump() al montar. Antes cada sección hacía bump() en
    // initState y eso recreaba el provider (loading -> desmonte ->
    // remonte -> bump...): el parpadeo/reinicio de Biblioteca. El
    // provider ya trae la lista en vivo (siembra + stream replay=1).
  }

  void _onDownloads(List<DownloadEntity> items) {
    final signature = items.map((d) => '${d.id}:${d.status}').join(',');
    if (signature == _signature) return;
    _signature = signature;
    if (!mounted) return;
    setState(() => _items = items);
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final dark = theme.brightness == Brightness.dark;
    final red = dark ? const Color(0xFFFF453A) : const Color(0xFFFF3B30);
    final activeCount = _items
        .where((d) => d.status == 'DOWNLOADING' || d.status == 'QUEUED')
        .length;
    return SliverList(
      delegate: SliverChildBuilderDelegate((context, index) {
        if (index == 0) {
          return Padding(
            key: widget.downloadsKey,
            padding: const EdgeInsets.fromLTRB(20, 16, 20, 12),
            child: Semantics(
              header: true,
              child: Text(
                activeCount > 0
                    ? context.s.downloadingCount(activeCount)
                    : context.s.downloads,
                style: theme.textTheme.titleMedium?.copyWith(
                  color: activeCount > 0 ? red : theme.colorScheme.onSurface,
                  fontWeight: FontWeight.w600,
                ),
              ),
            ),
          );
        }
        final item = _items[index - 1];
        return _DownloadRow(key: ValueKey('download-${item.id}'), item: item);
      }, childCount: _items.length + 1),
    );
  }
}

/// Una descarga: portada 48 radio 8, título 16, subtítulo 14
/// `onSurfaceVariant`, alineada al margen de página 20 (Mornye
/// `_buildAlbumTile`, mornye_library_screen.dart:1769).
///
/// Video: la descarga activa lleva el anillo de progreso SOBRE la
/// portada (con el porcentaje dentro) y un botón rojo de parar a la
/// derecha; la completada lleva el botón "•••". El subtítulo activo
/// es "Se están recuperando los metad…" con 0% y "Descargando… N%"
/// con progreso (los MB del video no se pueden mostrar: el modelo
/// Dart no trae bytes).
///
/// Rebuild acotado por fila: se suscribe por su cuenta al
/// EventChannel y solo hace `setState` cuando cambia SU descarga
/// (progreso, estado o título). El resto de la lista no se entera.
///
/// Long-press o el botón "•••" abre su menú contextual de vidrio
/// (Reproducir / Cancelar descarga / Ver error / Borrar /
/// Reintentar, estos dos últimos desde la fase 4.0).
class _DownloadRow extends ConsumerStatefulWidget {
  const _DownloadRow({super.key, required this.item});

  final DownloadEntity item;

  @override
  ConsumerState<_DownloadRow> createState() => _DownloadRowState();
}

class _DownloadRowState extends ConsumerState<_DownloadRow> {
  late DownloadEntity _item;

  @override
  void initState() {
    super.initState();
    _item = widget.item;
    // 4.2: del provider, no del canal directo (ver
    // `_RecentlyAddedSectionState`): el progreso y el estado de ESTA
    // descarga se actualizan en vivo, y al borrarla la fila
    // desaparece porque la lista ya no la trae.
    final current = ref
        .read(downloadsProvider)
        .value
        ?.where((d) => d.id == _item.id)
        .firstOrNull;
    if (current != null) _item = current;
    // 5.1: listenManual, no listen (ver _RecentlyAddedSectionState).
    ref.listenManual(downloadsProvider, (_, next) {
      _onDownloads(next.value ?? const <DownloadEntity>[]);
    });
  }

  @override
  void didUpdateWidget(covariant _DownloadRow oldWidget) {
    super.didUpdateWidget(oldWidget);
    // La lista le pasa un ítem nuevo cuando cambia su firma: si trae
    // datos más recientes que los de la suscripción propia, se adoptan.
    if (widget.item.id != _item.id ||
        widget.item.status != _item.status ||
        widget.item.progress != _item.progress) {
      _item = widget.item;
    }
  }

  void _onDownloads(List<DownloadEntity> items) {
    final next = items.where((d) => d.id == _item.id).firstOrNull;
    if (next == null) return;
    if (next.progress == _item.progress &&
        next.status == _item.status &&
        next.title == _item.title &&
        next.filePath == _item.filePath &&
        next.errorMessage == _item.errorMessage) {
      return;
    }
    if (!mounted) return;
    setState(() => _item = next);
  }

  bool get _active => _item.status == 'DOWNLOADING' || _item.status == 'QUEUED';

  bool get _playable =>
      _item.status == 'COMPLETED' &&
      ((_item.fileUri?.isNotEmpty ?? false) ||
          (_item.filePath?.isNotEmpty ?? false));

  void _play() {
    // Fase 3: una descarga completada suena como archivo
    // local (pastilla de formato con datos reales).
    ref
        .read(hostChannelProvider)
        .playStream(
          MediaItem(
            id: 'local:${_item.id}',
            title: _item.title,
            channel: _item.channel,
            thumbnailUrl: _item.thumbnailUrl,
            webpageUrl: _item.fileUri ?? _item.filePath,
            isLocal: true,
          ),
        );
  }

  Future<void> _stop() async {
    await ref.read(hostChannelProvider).cancelDownload(_item.id);
    // 4.4: re-leer Room para que la fila pase a cancelada en vivo y en el sitio:
    // antes solo dependía del EventChannel y si este estaba atascado
    // la fila se quedaba como "Descargando" hasta reiniciar.
    ref.read(downloadsRefreshProvider.notifier).bump();
    if (!mounted) return;
    ScaffoldMessenger.of(context)
        .showSnackBar(SnackBar(content: Text(context.s.downloadCancelled)));
  }

  Future<void> _delete() async {
    await ref.read(hostChannelProvider).deleteDownload(_item.id);
    // 4.4: re-leer Room para que la fila desaparezca en vivo y en el sitio: antes
    // solo dependía del EventChannel y si este estaba atascado la fila
    // borrada se quedaba visible hasta reiniciar.
    ref.read(downloadsRefreshProvider.notifier).bump();
    if (!mounted) return;
    ScaffoldMessenger.of(context)
        .showSnackBar(SnackBar(content: Text(context.s.downloadDeleted)));
  }

  Future<void> _retry() async {
    final newId = await ref.read(hostChannelProvider).retryDownload(_item.id);
    if (newId != null) {
      // 4.4: la descarga reintentada aparece en vivo con su fila nueva.
      ref.read(downloadsRefreshProvider.notifier).bump();
    }
    if (!mounted) return;
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(
        content: Text(
          newId != null
              ? context.s.downloadRetried
              : context.s.downloadRetryFailed,
        ),
      ),
    );
  }

  Future<void> _showMenu(Offset anchor) async {
    final failed = _item.status == 'FAILED' || _item.status == 'ERROR';
    await showMornyeContextMenu<void>(
      context,
      anchor: anchor,
      groups: <List<MornyeMenuAction>>[
        if (_playable)
          <MornyeMenuAction>[
            MornyeMenuAction(
              icon: CupertinoIcons.play_fill,
              label: context.s.play,
              onPressed: _play,
            ),
          ],
        if (_active)
          <MornyeMenuAction>[
            MornyeMenuAction(
              icon: CupertinoIcons.xmark_circle,
              label: context.s.cancelDownload,
              destructive: true,
              onPressed: _stop,
            ),
          ],
        if (failed)
          <MornyeMenuAction>[
            MornyeMenuAction(
              icon: CupertinoIcons.exclamationmark_triangle,
              label: context.s.viewError,
              subtitle: _item.errorMessage ?? context.s.downloadFailed,
              onPressed: () {
                ScaffoldMessenger.of(context).showSnackBar(
                  SnackBar(
                    content: Text(
                      _item.errorMessage ?? context.s.downloadFailed,
                    ),
                  ),
                );
              },
            ),
          ],
        if (failed || _item.status == 'CANCELLED')
          <MornyeMenuAction>[
            MornyeMenuAction(
              icon: CupertinoIcons.arrow_clockwise,
              label: context.s.retry,
              onPressed: _retry,
            ),
          ],
        if (_item.status == 'COMPLETED' ||
            failed ||
            _item.status == 'CANCELLED')
          <MornyeMenuAction>[
            MornyeMenuAction(
              icon: CupertinoIcons.trash,
              label: context.s.delete,
              destructive: true,
              onPressed: _delete,
            ),
          ],
      ],
    );
  }

  String _subtitle(BuildContext context) {
    if (_item.status == 'DOWNLOADING') {
      if (_item.progress <= 0) return context.s.recoveringMetadata;
      return context.s.downloadingPercent(_item.progress);
    }
    if (_item.status == 'QUEUED') return context.s.queued;
    if (_item.status == 'FAILED' || _item.status == 'ERROR') {
      return _item.errorMessage ?? context.s.downloadFailed;
    }
    return _item.channel;
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final dark = theme.brightness == Brightness.dark;
    final red = dark ? const Color(0xFFFF453A) : const Color(0xFFFF3B30);
    return GestureDetector(
      onLongPressStart: (details) =>
          unawaited(_showMenu(details.globalPosition)),
      child: Material(
        color: Colors.transparent,
        child: InkWell(
          onTap: _playable ? _play : null,
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 4),
            child: Row(
              children: <Widget>[
                RepaintBoundary(
                  child: ClipRRect(
                    borderRadius: BorderRadius.circular(8),
                    child: SizedBox(
                      width: 48,
                      height: 48,
                      child: Stack(
                        fit: StackFit.expand,
                        children: <Widget>[
                          // 4.1: portada con caché + archivo local.
                          CoverImage(
                            url: _item.thumbnailUrl,
                            width: 48,
                            height: 48,
                          ),
                          if (_active && _item.status == 'DOWNLOADING')
                            Container(
                              color: Colors.black.withValues(alpha: 0.35),
                              child: Center(
                                child: Stack(
                                  alignment: Alignment.center,
                                  children: <Widget>[
                                    SizedBox(
                                      width: 36,
                                      height: 36,
                                      child: CircularProgressIndicator(
                                        value: _item.progress / 100,
                                        strokeWidth: 3,
                                        color: Colors.white,
                                        backgroundColor: Colors.white
                                            .withValues(alpha: 0.25),
                                      ),
                                    ),
                                    Text(
                                      '${_item.progress}',
                                      style: const TextStyle(
                                        fontSize: 10,
                                        fontWeight: FontWeight.w700,
                                        color: Colors.white,
                                      ),
                                    ),
                                  ],
                                ),
                              ),
                            ),
                        ],
                      ),
                    ),
                  ),
                ),
                const SizedBox(width: 12),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: <Widget>[
                      Text(
                        _item.title,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(fontSize: 16),
                      ),
                      Text(
                        _subtitle(context),
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: TextStyle(
                          fontSize: 14,
                          color: _item.status == 'DOWNLOADING'
                              ? red
                              : theme.colorScheme.onSurfaceVariant,
                        ),
                      ),
                    ],
                  ),
                ),
                if (_active)
                  _StopButton(onPressed: _stop)
                else
                  IconButton(
                    icon: const Icon(CupertinoIcons.ellipsis, size: 22),
                    tooltip: context.s.options,
                    onPressed: () {
                      final box = context.findRenderObject();
                      final anchor = box is RenderBox
                          ? box.localToGlobal(
                              Offset(box.size.width - 24, box.size.height / 2),
                            )
                          : Offset(MediaQuery.sizeOf(context).width - 32, 100);
                      unawaited(_showMenu(anchor));
                    },
                  ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// Botón rojo de parar de Mornye (círculo rojo con cuadrado blanco).
class _StopButton extends StatelessWidget {
  const _StopButton({required this.onPressed});

  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final dark = theme.brightness == Brightness.dark;
    final red = dark ? const Color(0xFFFF453A) : const Color(0xFFFF3B30);
    return SizedBox(
      width: 40,
      height: 40,
      child: Material(
        color: red,
        shape: const CircleBorder(),
        clipBehavior: Clip.antiAlias,
        child: InkWell(
          onTap: () {
            HapticFeedback.selectionClick();
            onPressed();
          },
          child: const Center(
            child: Icon(
              CupertinoIcons.stop_fill,
              size: 14,
              color: Colors.white,
            ),
          ),
        ),
      ),
    );
  }
}
