import 'dart:async';

import 'package:flutter/cupertino.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/providers/providers.dart';
import '../../widgets/mornye_chrome.dart';
import '../../widgets/mornye_sheet.dart';
import '../update/update_controller.dart';
import 'appearance_screen.dart';
import 'profile_screen.dart';

/// Ajustes estilo Mornye (fase 3.5, frente 4).
///
/// Espejo de la lista de teléfono de Mornye (clon fresco 2026-12-09):
/// - Hoja: título "Ajustes" + botón X circular que cierra
///   (`mornye_page_sheet.dart:550`, `_SheetGlassButton` con
///   `Navigator.maybePop`).
/// - Filas como `SettingsItem` de Mornye (`settings_group.dart`):
///   icono PLANO 24 del color de la categoría (sin baldosa: la baldosa
///   `_CategoryIcon` 24×24 es solo de la lista de escritorio),
///   título `bodyLarge`, subtítulo `bodySmall`, chevron
///   `CupertinoIcons.forward`, divisor entre filas (indent 52 =
///   `rowIconDividerIndent` compacto, `app_tokens.dart:92`).
/// - Color del icono como `_iconColorFor` (`settings_tab.dart`):
///   tono 300 en oscuro, 800 en claro.
/// - Grupos como `SettingsGroup` (`settings_group.dart`):
///   `surfaceContainer`, radio 28; gap 16 entre grupos
///   (`settings_tab.dart`, `_buildCategoryList`: `mornye ? 16 : 12`).
/// - Tarjeta de perfil como `_buildList` (`settings_tab.dart`):
///   avatar 64, título `titleLarge`; sin nombre, "Configura tu perfil".
/// - Buscador que filtra destinos por título/subtítulo
///   (`_Destination.matches` en `settings_tab.dart`); sin resultados,
///   mensaje honesto.
///
/// ADAPTADO a lo que la app realmente tiene: lo que NO existe NO se
/// muestra como si existiera. Fuera: "Apoya el desarrollo" (Mornye
/// trae su meta de donación por remote config con 53,3%; aquí no hay
/// backend de donaciones), Podcasts and audiobooks, Librería local,
/// Almacenamiento en red, Mornye on your computer (Beta), Extensiones,
/// Archivos y carpetas, Metadatos, Aplicación, Teclado, Copia de
/// seguridad y Restauración.
///
/// Los ajustes ya NO son una pestaña de la barra inferior: se abren con
/// el icono de personita del encabezado del inicio, en una hoja
/// deslizante estilo Mornye (la misma hoja de "A continuación"). Las
/// subpáginas (Apariencia, Perfil, …) se abren con navegación local
/// ([_openSettingsPage], deslizamiento desde la derecha) dentro del
/// flujo de la hoja, sin agregar rutas en `app.dart`: al volver se ve
/// la hoja debajo.
class SettingsScreen extends StatelessWidget {
  const SettingsScreen({super.key});

  @override
  Widget build(BuildContext context) {
    // Ruta muerta (nadie la abre: los ajustes viven en la hoja
    // `SettingsSheet`): sin `AppBar` de Material — el cuadro del top
    // que Mornye no tiene —, con el mismo encabezado de hoja que las
    // subpáginas (fase 3.6).
    return const Scaffold(
      body: SafeArea(
        bottom: false,
        child: Column(
          children: <Widget>[
            MornyeSheetPageHeader(title: 'Ajustes'),
            Expanded(child: SettingsContent()),
          ],
        ),
      ),
    );
  }
}

/// Hoja de ajustes del icono de personita: el mismo contenido de
/// [SettingsContent] dentro de la hoja de vidrio de Mornye
/// (`showMornyeSheet`, entrada slow 500 ms / salida fast 250 ms), con
/// tirador, título "Ajustes" y botón X circular que cierra la hoja
/// (como el `_SheetGlassButton` de Mornye). El contenido es una lista
/// desplazable ([SettingsContent] es un `ListView` dentro del
/// `Expanded`), así que el arrastre hacia abajo de la hoja funciona.
class SettingsSheet extends ConsumerWidget {
  const SettingsSheet({super.key, this.fullScreen = false});

  /// Fase 3.8: a pantalla completa (como Mornye) la hoja ocupa toda
  /// la altura disponible; en 0.78 se dejaría un hueco del 22% abajo.
  final bool fullScreen;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    return SizedBox(
      height: fullScreen
          ? double.infinity
          : MediaQuery.sizeOf(context).height * 0.78,
      // Fase 3.9: las secciones se dibujan DENTRO del mismo menú
      // (orden del usuario 2026-12-09): un Navigator anidado cuya
      // ruta inicial es la lista de opciones; `_openSettingsPage`
      // empuja la sección en este Navigator (el más cercano), así
      // que la sección se dibuja dentro de la hoja, con su botón de
      // volver a la lista, sin salir de Ajustes ni abrir otra
      // pantalla. La X cierra la hoja entera (rootNavigator: la ruta
      // inicial del Navigator anidado no se puede sacar con maybePop).
      child: Navigator(
        onGenerateRoute: (_) => MaterialPageRoute<void>(
          builder: (routeContext) => Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              const MornyeSheetHandle(),
              const SizedBox(height: 12),
              Padding(
                padding: const EdgeInsets.symmetric(horizontal: 20),
                child: Row(
                  children: <Widget>[
                    Expanded(
                      child: Text(
                        'Ajustes',
                        style: Theme.of(routeContext).textTheme.titleLarge,
                      ),
                    ),
                    Material(
                      color: Theme.of(
                        routeContext,
                      ).colorScheme.surfaceContainerHighest,
                      shape: const CircleBorder(),
                      clipBehavior: Clip.antiAlias,
                      child: InkWell(
                        onTap: () {
                          HapticFeedback.selectionClick();
                          Navigator.of(
                            routeContext,
                            rootNavigator: true,
                          ).maybePop();
                        },
                        child: const Tooltip(
                          message: 'Cerrar',
                          child: SizedBox.square(
                            dimension: 32,
                            child: Icon(CupertinoIcons.xmark, size: 20),
                          ),
                        ),
                      ),
                    ),
                  ],
                ),
              ),
              const SizedBox(height: 8),
              const Expanded(child: SettingsContent()),
            ],
          ),
        ),
      ),
    );
  }
}

/// Abre una subpágina de ajustes con navegación local (fase 3.9):
/// la página entra deslizando desde la derecha DENTRO de la hoja de
/// Ajustes (el Navigator anidado de `SettingsSheet` es el más
/// cercano), y al volver se ve la lista de opciones debajo. Sin
/// rutas en `app.dart` y sin salir de Ajustes.
void _openSettingsPage(BuildContext context, Widget page) {
  HapticFeedback.selectionClick();
  unawaited(
    Navigator.of(context).push<void>(
      PageRouteBuilder<void>(
        transitionDuration: const Duration(milliseconds: 300),
        reverseTransitionDuration: const Duration(milliseconds: 250),
        pageBuilder: (context, animation, secondaryAnimation) => page,
        transitionsBuilder: (context, animation, secondaryAnimation, child) {
          final curved = CurvedAnimation(
            parent: animation,
            curve: Curves.easeOutCubic,
            reverseCurve: Curves.easeIn,
          );
          return SlideTransition(
            position: Tween<Offset>(
              begin: const Offset(1, 0),
              end: Offset.zero,
            ).animate(curved),
            child: child,
          );
        },
      ),
    ),
  );
}

/// Una categoría de ajustes: icono + título + subtítulo +
/// la subpágina que abre. El color es el `MaterialColor` de Mornye
/// (`settings_tab.dart`, `_groups`); el tono se elige por brillo en
/// [_categoryIconColor].
class _Category {
  const _Category({
    required this.icon,
    required this.color,
    required this.title,
    required this.subtitle,
    required this.page,
  });

  final IconData icon;
  final MaterialColor color;
  final String title;
  final String subtitle;
  final Widget page;
}

/// Color del icono de categoría como en Mornye (`settings_tab.dart`,
/// `_iconColorFor`): tono 300 en oscuro, 800 en claro.
Color _categoryIconColor(BuildContext context, MaterialColor color) {
  final dark = Theme.of(context).brightness == Brightness.dark;
  return color[dark ? 300 : 800]!;
}

/// Contenido de ajustes reutilizable: lo envuelve la pantalla
/// [SettingsScreen] y la hoja [SettingsSheet].
///
/// Incluye el chequeo de actualizaciones ("Buscar actualizaciones"):
/// la hoja de versión nueva la muestra el shell cuando hay una, y aquí
/// se ve el estado (al día o error) con su SnackBar.
class SettingsContent extends ConsumerStatefulWidget {
  const SettingsContent({super.key});

  @override
  ConsumerState<SettingsContent> createState() => _SettingsContentState();
}

class _SettingsContentState extends ConsumerState<SettingsContent> {
  final TextEditingController _searchController = TextEditingController();
  final FocusNode _searchFocus = FocusNode();
  String _query = '';

  @override
  void initState() {
    super.initState();
    _searchController.addListener(() {
      if (mounted) setState(() => _query = _searchController.text.trim());
    });
  }

  @override
  void dispose() {
    _searchController.dispose();
    _searchFocus.dispose();
    super.dispose();
  }

  bool _matches(String title, String subtitle) {
    if (_query.isEmpty) return true;
    final query = _query.toLowerCase();
    return title.toLowerCase().contains(query) ||
        subtitle.toLowerCase().contains(query);
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final glassEnabled = ref.watch(glassActuallyEnabledProvider);
    final updateState = ref.watch(updateControllerProvider);
    final profileName = ref.watch(profileNameProvider);
    final downloads = ref.watch(downloadsProvider).value ?? const [];
    final completedCount = downloads
        .where((d) => d.status == 'COMPLETED')
        .length;
    // Respuesta de la revisión manual: al día o error (la hoja de
    // actualización la muestra el shell cuando hay versión nueva).
    ref.listen(updateControllerProvider, (previous, next) {
      if (next.status == UpdateStatus.upToDate) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('Ya tienes la versión más reciente.')),
        );
      } else if (next.status == UpdateStatus.checkFailed) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text(next.error ?? 'No se pudo revisar la actualización.'),
          ),
        );
      }
    });
    final installedLabel = updateState.installedVersionName == null
        ? 'Revisar si hay una versión nueva.'
        : 'Instalada: ${updateState.installedVersionName} '
              '(build ${updateState.installedVersionCode ?? '?'})';
    final checking = updateState.status == UpdateStatus.checking;
    final groups = <List<_Category>>[
      <_Category>[
        const _Category(
          icon: CupertinoIcons.paintbrush,
          color: Colors.purple,
          title: 'Apariencia',
          subtitle: 'Estilo, colores y vidrio',
          page: AppearanceScreen(),
        ),
        const _Category(
          icon: CupertinoIcons.play_circle,
          color: Colors.indigo,
          title: 'Reproducción',
          subtitle: 'Reproductor y salida de audio',
          page: _PlaybackSettingsPage(),
        ),
        const _Category(
          icon: CupertinoIcons.quote_bubble,
          color: Colors.cyan,
          title: 'Letra',
          subtitle: 'Letra sincronizada y proveedores',
          page: _LyricsSettingsPage(),
        ),
        const _Category(
          icon: CupertinoIcons.arrow_down_circle,
          color: Colors.green,
          title: 'Descargar',
          subtitle: 'Calidades y descargas',
          page: _DownloadSettingsPage(),
        ),
      ],
      <_Category>[
        const _Category(
          icon: CupertinoIcons.archivebox,
          color: Colors.indigo,
          title: 'Almacenamiento & caché',
          subtitle: 'Descargas y caché de imágenes',
          page: _StorageSettingsPage(),
        ),
        const _Category(
          icon: CupertinoIcons.doc_text,
          color: Colors.brown,
          title: 'Registros',
          subtitle: 'Registros de la app para depurar',
          page: _LogsSettingsPage(),
        ),
        _Category(
          icon: CupertinoIcons.info_circle,
          color: Colors.grey,
          title: 'Acerca de',
          subtitle: 'Versión ${updateState.installedVersionName ?? '2.0.0'}',
          page: const _AboutSettingsPage(),
        ),
      ],
    ];
    final visibleGroups = groups
        .map(
          (group) => group.where((c) => _matches(c.title, c.subtitle)).toList(),
        )
        .where((group) => group.isNotEmpty)
        .toList();
    final showProfile =
        _query.isEmpty ||
        'perfil'.contains(_query.toLowerCase()) ||
        profileName.toLowerCase().contains(_query.toLowerCase());
    return ListView(
      padding: const EdgeInsets.only(bottom: 16),
      children: <Widget>[
        // Pegado a los bordes (fase 3.6): el campo de búsqueda abarca
        // todo el ancho de la hoja (la hoja ya trae su propio padding
        // lateral); antes quedaba con 16 de margen a cada lado.
        Padding(
          padding: const EdgeInsets.fromLTRB(0, 8, 0, 12),
          child: MornyeGlass.navigation(
            radius: 28,
            blurEnabled: glassEnabled,
            child: SizedBox(
              height: 44,
              child: TextField(
                controller: _searchController,
                focusNode: _searchFocus,
                textInputAction: TextInputAction.search,
                onTapOutside: (_) => _searchFocus.unfocus(),
                decoration: InputDecoration(
                  hintText: 'Configuración de búsqueda',
                  hintStyle: TextStyle(color: scheme.onSurfaceVariant),
                  prefixIcon: Icon(
                    CupertinoIcons.search,
                    size: 15.5,
                    color: scheme.onSurfaceVariant,
                  ),
                  prefixIconConstraints: const BoxConstraints.tightFor(
                    width: 48,
                    height: 44,
                  ),
                  suffixIcon: _searchController.text.isEmpty
                      ? null
                      : IconButton(
                          icon: const Icon(CupertinoIcons.clear_circled_solid),
                          tooltip: 'Limpiar',
                          onPressed: _searchController.clear,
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
        if (showProfile)
          // Pegado a los bordes (fase 3.6): la tarjeta abarca todo el
          // ancho de la hoja (antes 16 de margen a cada lado). El
          // padding interno de la fila (20 horizontal) se queda.
          Material(
            color: scheme.surfaceContainer,
            borderRadius: BorderRadius.circular(28),
            clipBehavior: Clip.antiAlias,
            child: InkWell(
              onTap: () => _openSettingsPage(context, const ProfileScreen()),
              child: Padding(
                padding: const EdgeInsets.symmetric(
                  horizontal: 20,
                  vertical: 16,
                ),
                child: Row(
                  children: <Widget>[
                    // Como en la captura del Mornye original: círculo
                    // oscuro con la personita en rojo. Sin foto real
                    // que mostrar (no hay selector de foto en la app).
                    Container(
                      width: 64,
                      height: 64,
                      decoration: BoxDecoration(
                        color: scheme.surfaceContainerHighest,
                        shape: BoxShape.circle,
                      ),
                      alignment: Alignment.center,
                      child: const Icon(
                        CupertinoIcons.person,
                        size: 35,
                        color: Colors.red,
                      ),
                    ),
                    const SizedBox(width: 16),
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: <Widget>[
                          Text(
                            profileName.isEmpty
                                ? 'Configura tu perfil'
                                : profileName,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: theme.textTheme.titleLarge,
                          ),
                          Text(
                            completedCount > 0
                                ? '$completedCount '
                                      '${completedCount == 1 ? 'descarga' : 'descargas'}'
                                : 'Editar nombre y foto',
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: theme.textTheme.bodySmall?.copyWith(
                              color: scheme.onSurfaceVariant,
                            ),
                          ),
                        ],
                      ),
                    ),
                    Icon(
                      CupertinoIcons.forward,
                      size: 20,
                      color: scheme.onSurfaceVariant,
                    ),
                  ],
                ),
              ),
            ),
          ),
        if (showProfile) const SizedBox(height: 16),
        for (var g = 0; g < visibleGroups.length; g++) ...<Widget>[
          if (g > 0) const SizedBox(height: 16),
          // Pegado a los bordes (fase 3.6): la tarjeta abarca todo el
          // ancho de la hoja (antes 16 de margen a cada lado). El
          // padding interno de las filas (16 horizontal) se queda.
          Material(
            color: scheme.surfaceContainer,
            borderRadius: BorderRadius.circular(28),
            clipBehavior: Clip.antiAlias,
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: <Widget>[
                for (var i = 0; i < visibleGroups[g].length; i++)
                  _CategoryRow(
                    category: visibleGroups[g][i],
                    showDivider: i != visibleGroups[g].length - 1,
                    onTap: () =>
                        _openSettingsPage(context, visibleGroups[g][i].page),
                  ),
              ],
            ),
          ),
        ],
        if (_query.isNotEmpty && visibleGroups.isEmpty && !showProfile)
          Padding(
            padding: const EdgeInsets.all(24),
            child: Text(
              'Sin resultados para "$_query".',
              textAlign: TextAlign.center,
              style: theme.textTheme.bodyMedium?.copyWith(
                color: scheme.onSurfaceVariant,
              ),
            ),
          ),
        const SizedBox(height: 16),
        const Divider(height: 1),
        ListTile(
          title: const Text('Buscar actualizaciones'),
          subtitle: Text(installedLabel),
          trailing: checking
              ? const SizedBox(
                  width: 24,
                  height: 24,
                  child: CircularProgressIndicator(strokeWidth: 2),
                )
              : const Icon(CupertinoIcons.arrow_2_circlepath),
          onTap: checking
              ? null
              : () => ref
                    .read(updateControllerProvider.notifier)
                    .checkUpdate(manual: true),
        ),
      ],
    );
  }
}

/// Una categoría de la lista, como el `SettingsItem` de Mornye en su
/// tema (`settings_group.dart`): icono plano 24 del color de la
/// categoría (sin baldosa), título `bodyLarge`, subtítulo `bodySmall`
/// `onSurfaceVariant`, chevron `CupertinoIcons.forward` 20 y divisor
/// entre filas (indent 52, `rowIconDividerIndent` compacto).
class _CategoryRow extends StatelessWidget {
  const _CategoryRow({
    required this.category,
    required this.onTap,
    this.showDivider = true,
  });

  final _Category category;
  final VoidCallback onTap;
  final bool showDivider;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: <Widget>[
        Material(
          color: Colors.transparent,
          child: InkWell(
            onTap: onTap,
            child: Padding(
              padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 12),
              child: Row(
                children: <Widget>[
                  Icon(
                    category.icon,
                    size: 24,
                    color: _categoryIconColor(context, category.color),
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      mainAxisSize: MainAxisSize.min,
                      children: <Widget>[
                        Text(category.title, style: theme.textTheme.bodyLarge),
                        Text(
                          category.subtitle,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: theme.textTheme.bodySmall?.copyWith(
                            color: scheme.onSurfaceVariant,
                          ),
                        ),
                      ],
                    ),
                  ),
                  Icon(
                    CupertinoIcons.forward,
                    size: 20,
                    color: scheme.onSurfaceVariant,
                  ),
                ],
              ),
            ),
          ),
        ),
        if (showDivider)
          Divider(
            height: 1,
            indent: 52,
            endIndent: 16,
            color: scheme.outlineVariant,
          ),
      ],
    );
  }
}

// ---- Subpáginas (navegación local, sin rutas en app.dart) ----

/// Página de ajustes (Mornye `MornyePageSheetHeader`): botón redondo
/// de vidrio + título centrado 17 w600, contenido en lista. El
/// `SliverAppBar.large` era el cuadro del top que Mornye no tiene
/// (fase 3.6).
class _SubPage extends StatelessWidget {
  const _SubPage({required this.title, required this.children});

  final String title;
  final List<Widget> children;

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: CustomScrollView(
        slivers: <Widget>[
          SliverToBoxAdapter(child: MornyeSheetPageHeader(title: title)),
          SliverList(delegate: SliverChildListDelegate(children)),
        ],
      ),
    );
  }
}

/// Encabezado de sección de subpágina (`titleMedium` w600).
class _PageSectionHeader extends StatelessWidget {
  const _PageSectionHeader({required this.title});

  final String title;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.fromLTRB(20, 24, 20, 12),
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

/// Nota al pie de una subpágina: texto tenue `bodySmall`.
class _PageNote extends StatelessWidget {
  const _PageNote({required this.text});

  final String text;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.fromLTRB(20, 24, 20, 32),
      child: Text(
        text,
        style: theme.textTheme.bodySmall?.copyWith(
          color: theme.colorScheme.onSurfaceVariant,
        ),
      ),
    );
  }
}

/// Fila informativa de subpágina (título + subtítulo; con `onTap` es
/// una acción, sin él es solo lectura).
class _InfoTile extends StatelessWidget {
  const _InfoTile({
    this.icon,
    required this.title,
    required this.subtitle,
    this.onTap,
  });

  final IconData? icon;
  final String title;
  final String subtitle;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return ListTile(
      contentPadding: const EdgeInsets.symmetric(horizontal: 20, vertical: 2),
      leading: icon == null
          ? null
          : Icon(icon, color: theme.colorScheme.onSurfaceVariant),
      title: Text(title),
      subtitle: Text(
        subtitle,
        style: theme.textTheme.bodySmall?.copyWith(
          color: theme.colorScheme.onSurfaceVariant,
        ),
      ),
      trailing: onTap != null
          ? Icon(
              CupertinoIcons.chevron_right,
              size: 15,
              color: theme.colorScheme.onSurfaceVariant,
            )
          : null,
      onTap: onTap,
    );
  }
}

/// Reproducción: lo que existe de verdad en esta app.
///
/// - "Salida de audio": acción real (`showSystemOutputSwitcher` del
///   host: el selector de salida del sistema, teléfono/Bluetooth).
/// - "Estado actual": valores EN VIVO del reproductor
///   (`playerStateProvider`): repetición (0 sin repetir, 1 todo,
///   2 una), aleatorio, velocidad y volumen. Son controles de sesión
///   del reproductor, no ajustes guardados.
/// - AutoMix, fundido y demás ajustes de Mornye NO existen en el
///   motor: no se muestran como si existieran.
class _PlaybackSettingsPage extends ConsumerWidget {
  const _PlaybackSettingsPage();

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final player = ref.watch(playerStateProvider);
    final repeat = switch (player.repeatMode) {
      1 => 'Repetir todo',
      2 => 'Repetir una',
      _ => 'Sin repetir',
    };
    return _SubPage(
      title: 'Reproducción',
      children: <Widget>[
        _InfoTile(
          icon: CupertinoIcons.speaker_2,
          title: 'Salida de audio',
          subtitle: 'Elige dónde suena la música: teléfono, Bluetooth…',
          onTap: () async {
            final ok = await ref
                .read(hostChannelProvider)
                .showSystemOutputSwitcher();
            if (!context.mounted) return;
            if (!ok) {
              ScaffoldMessenger.of(context).showSnackBar(
                const SnackBar(
                  content: Text('La salida de audio llega en fase 5'),
                ),
              );
            }
          },
        ),
        const _PageSectionHeader(title: 'Estado actual'),
        if (!player.hasTrack)
          const _InfoTile(
            title: 'No hay nada sonando',
            subtitle: 'El estado aparece cuando suene una rola.',
          )
        else ...<Widget>[
          _InfoTile(title: 'Repetición', subtitle: repeat),
          _InfoTile(
            title: 'Aleatorio',
            subtitle: player.shuffle ? 'Activado' : 'Desactivado',
          ),
          _InfoTile(
            title: 'Velocidad',
            subtitle: '${player.playbackSpeed.toStringAsFixed(1)}x',
          ),
          _InfoTile(
            title: 'Volumen',
            subtitle: '${(player.volume * 100).round()}%',
          ),
        ],
        const _PageNote(
          text:
              'Los ajustes de reproducción (AutoMix, fundido entre rolas '
              'y otros) aún no existen en el motor de esta app.',
        ),
      ],
    );
  }
}

/// Letra: los 5 proveedores reales del host (`fetchLyrics` en
/// `YoutubeDlRepository.kt`: en paralelo, gana el primero con tiempos
/// por palabra). La letra se muestra como la da el proveedor, sin
/// acomodos de tiempo (orden del usuario, fase 3.9): el barrido por
/// palabra solo existe cuando el proveedor trae tiempos por palabra;
/// el tamaño del texto y el desenfoque siguen pendientes.
class _LyricsSettingsPage extends StatelessWidget {
  const _LyricsSettingsPage();

  @override
  Widget build(BuildContext context) {
    return const _SubPage(
      title: 'Letra',
      children: <Widget>[
        _PageNote(
          text:
              'La letra sincronizada se busca sola para cada rola, en '
              'paralelo en estos proveedores; gana el primero que traiga '
              'tiempos por palabra. El reproductor muestra qué proveedor '
              'la dio.',
        ),
        _InfoTile(title: 'lrc.red', subtitle: 'Letra sincronizada'),
        _InfoTile(title: 'LRCLIB', subtitle: 'Letra sincronizada'),
        _InfoTile(title: 'Unison', subtitle: 'Letra sincronizada'),
        _InfoTile(title: 'YouTube Music', subtitle: 'Letra de YouTube Music'),
        _InfoTile(title: 'InnerTubeX', subtitle: 'Transcripción del video'),
        _PageNote(
          text:
              'La letra se muestra como la da el proveedor, sin '
              'acomodos de tiempo. El tamaño del texto y el '
              'desenfoque siguen pendientes.',
        ),
      ],
    );
  }
}

/// Descargar: las calidades reales de la hoja de descarga
/// (`download_sheet.dart`, mapeo 1:1 con `startDownload` del host) +
/// conteos reales de descargas. No hay calidad por defecto guardada:
/// cada descarga elige su calidad en su hoja.
class _DownloadSettingsPage extends ConsumerWidget {
  const _DownloadSettingsPage();

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final downloads = ref.watch(downloadsProvider).value ?? const [];
    final completed = downloads.where((d) => d.status == 'COMPLETED').length;
    final inProgress = downloads
        .where((d) => d.status == 'DOWNLOADING' || d.status == 'QUEUED')
        .length;
    final failed = downloads
        .where((d) => d.status == 'FAILED' || d.status == 'ERROR')
        .length;
    return _SubPage(
      title: 'Descargar',
      children: <Widget>[
        const _PageSectionHeader(title: 'Calidades'),
        const _InfoTile(
          icon: CupertinoIcons.waveform,
          title: 'Best Audio',
          subtitle: 'OPUS directo de YouTube, máxima calidad',
        ),
        const _InfoTile(
          icon: CupertinoIcons.music_note,
          title: 'FLAC sin pérdida',
          subtitle: '16-bit · el tamaño se calcula al descargar',
        ),
        const _InfoTile(
          icon: CupertinoIcons.music_note_2,
          title: 'MP3 · 320 kbps',
          subtitle: 'Compatible con todo',
        ),
        const _PageSectionHeader(title: 'Descarga rápida'),
        const _InfoTile(
          title: 'Menú ••• de una rola',
          subtitle: 'Descarga en MP3 · 320 kbps',
        ),
        const _PageSectionHeader(title: 'Descargas'),
        _InfoTile(title: 'Completadas', subtitle: '$completed'),
        _InfoTile(title: 'En curso', subtitle: '$inProgress'),
        _InfoTile(title: 'Fallidas', subtitle: '$failed'),
        const _PageNote(
          text:
              'La calidad por defecto aún no se puede cambiar: cada '
              'descarga elige su calidad en su hoja. FLAC 24/32-bit '
              'llega cuando el canal del host pase la profundidad de '
              'bits.',
        ),
      ],
    );
  }
}

/// Almacenamiento & caché: conteos reales de descargas + borrado real
/// del caché de imágenes en memoria (`imageCache`). No hay caché en
/// disco en Dart (las portadas usan `Image.network`) ni canal que
/// exponga el tamaño en disco de las descargas.
class _StorageSettingsPage extends ConsumerWidget {
  const _StorageSettingsPage();

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final downloads = ref.watch(downloadsProvider).value ?? const [];
    final completed = downloads.where((d) => d.status == 'COMPLETED').length;
    final inProgress = downloads
        .where((d) => d.status == 'DOWNLOADING' || d.status == 'QUEUED')
        .length;
    final failed = downloads
        .where((d) => d.status == 'FAILED' || d.status == 'ERROR')
        .length;
    return _SubPage(
      title: 'Almacenamiento & caché',
      children: <Widget>[
        const _PageSectionHeader(title: 'Descargas'),
        _InfoTile(title: 'Completadas', subtitle: '$completed'),
        _InfoTile(title: 'En curso', subtitle: '$inProgress'),
        _InfoTile(title: 'Fallidas', subtitle: '$failed'),
        const _PageSectionHeader(title: 'Caché'),
        _InfoTile(
          icon: CupertinoIcons.trash,
          title: 'Borrar caché de imágenes',
          subtitle: 'Libera las portadas guardadas en memoria',
          onTap: () {
            PaintingBinding.instance.imageCache.clear();
            PaintingBinding.instance.imageCache.clearLiveImages();
            ScaffoldMessenger.of(context).showSnackBar(
              const SnackBar(content: Text('Caché de imágenes borrada.')),
            );
          },
        ),
        const _PageNote(
          text:
              'Las descargas viven en la carpeta de descargas de la app. '
              'El tamaño en disco y la ubicación aún no se exponen en '
              'Flutter.',
        ),
      ],
    );
  }
}

/// Muestra un mensaje sobre el registro: SnackBar si hay
/// ScaffoldMessenger, diálogo si no (fase 3.10: el fallo de
/// Compartir quedaba en silencio si el SnackBar no se veía en el
/// contexto de la hoja de Ajustes, así que el usuario no veía ni
/// chooser ni aviso). El mensaje dura 5 s para que dé tiempo a
/// leer el motivo real.
/// Registros: las rutas EXACTAS donde el host escribe sus logs
/// (`AppLog` en Kotlin). No hay visor dentro de la app: leerlos
/// necesita un canal del host (pendiente).
/// Registros: archivos reales que la app escribe en el teléfono, con
/// botón para compartir el registro confiable sin buscar carpetas
/// (fase 3.5: el usuario no encontró la carpeta djfaraon en
/// Android/data). `action_plain.log` es el que hay que mandar si una
/// rola se cuelga.
void _showLogMessage(BuildContext context, String message) {
  final messenger = ScaffoldMessenger.maybeOf(context);
  if (messenger != null) {
    messenger.showSnackBar(
      SnackBar(
        content: Text(message),
        duration: const Duration(seconds: 5),
      ),
    );
    return;
  }
  showDialog<void>(
    context: context,
    builder: (context) => AlertDialog(
      content: Text(message),
      actions: [
        TextButton(
          onPressed: () => Navigator.of(context).pop(),
          child: const Text('OK'),
        ),
      ],
    ),
  );
}

class _LogsSettingsPage extends ConsumerWidget {
  const _LogsSettingsPage();

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    return _SubPage(
      title: 'Registros',
      children: <Widget>[
        const _PageSectionHeader(title: 'Archivos de registro'),
        const _InfoTile(
          title: 'last_action.log',
          subtitle: 'Descargas/PocoyiTUBE Music/last_action.log',
        ),
        const _InfoTile(
          title: 'crash.log',
          subtitle: 'Descargas/PocoyiTUBE Music/crash.log',
        ),
        const _InfoTile(
          title: 'action_plain.log',
          subtitle:
              'Android/data/djfaraon.pocoyitube.music/files/action_plain.log',
        ),
        const _InfoTile(
          title: 'startup.log',
          subtitle: 'Android/data/djfaraon.pocoyitube.music/files/startup.log',
        ),
        _InfoTile(
          icon: CupertinoIcons.square_arrow_up,
          title: 'Compartir registro',
          subtitle: 'Manda action_plain.log por WhatsApp, correo…',
          onTap: () async {
            final reason = await ref.read(hostChannelProvider).shareLog();
            if (!context.mounted) return;
            if (reason != null) {
              _showLogMessage(context, 'No se pudo compartir: $reason');
            }
          },
        ),
        _InfoTile(
          icon: CupertinoIcons.doc_on_clipboard,
          title: 'Copiar registro',
          subtitle:
              'Copia el registro al portapapeles para pegarlo en el chat',
          onTap: () async {
            final text = await ref.read(hostChannelProvider).getLogText();
            if (!context.mounted) return;
            if (text == null || text.isEmpty) {
              _showLogMessage(context, 'Aún no hay registro para copiar');
              return;
            }
            await Clipboard.setData(ClipboardData(text: text));
            if (!context.mounted) return;
            _showLogMessage(context, 'Copiado, pégalo en el chat');
          },
        ),
        const _PageNote(
          text:
              'La app escribe estos registros en el teléfono. Si una '
              'rola se cuelga, usa "Compartir registro" y manda el '
              'archivo: ahí se ve en qué peldaño se atoró la carga.',
        ),
      ],
    );
  }
}

/// Acerca de: versión real instalada + atribución Mornye (LGPL-3.0-only,
/// Copyright 2026 zarzet), igual que en la versión Kotlin.
class _AboutSettingsPage extends ConsumerWidget {
  const _AboutSettingsPage();

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final updateState = ref.watch(updateControllerProvider);
    final theme = Theme.of(context);
    final version =
        '${updateState.installedVersionName ?? '2.0.0'} '
        '(build ${updateState.installedVersionCode ?? '?'})';
    return _SubPage(
      title: 'Acerca de',
      children: <Widget>[
        _InfoTile(title: 'Versión', subtitle: version),
        const _InfoTile(title: 'App ID', subtitle: 'djfaraon.pocoyitube.music'),
        const _InfoTile(title: 'Licencia', subtitle: 'GPL-3.0'),
        Padding(
          padding: const EdgeInsets.fromLTRB(20, 24, 20, 32),
          child: Text(
            'PocoyiTUBE Music (Flutter)\n\n'
            'El inicio, el liquid glass y la barra inferior están '
            'adaptados de Mornye (https://github.com/mornyeapp/Mornye), '
            'Copyright 2026 zarzet, bajo GNU Lesser General Public '
            'License v3.0 only (LGPL-3.0-only).',
            style: theme.textTheme.bodySmall?.copyWith(
              color: theme.colorScheme.secondary,
            ),
          ),
        ),
      ],
    );
  }
}
