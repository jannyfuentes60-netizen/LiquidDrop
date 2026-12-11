import 'dart:async';

import 'package:flutter/cupertino.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import 'core/providers/providers.dart';
import 'core/theme/mornye_motion.dart';
import 'core/theme/mornye_tokens.dart';
import 'features/album/album_page.dart';
import 'features/downloads/download_sheet.dart';
import 'features/downloads/downloads_screen.dart';
import 'features/home/edit_home_screen.dart';
import 'features/home/home_screen.dart';
import 'features/player/player_screen.dart';
import 'features/search/search_screen.dart';
import 'features/update/update_controller.dart';
import 'features/update/update_ui.dart';
import 'widgets/mornye_bottom_bar.dart';
import 'widgets/mornye_sheet.dart';

/// App raíz: tema PocoyiTUBE (paleta exacta del Kotlin) + navegación.
///
/// Pestañas (fase 3.3): Inicio, Biblioteca, Buscar. Los Ajustes ya no
/// son pestaña: se abren con el icono de personita del encabezado del
/// inicio, en una hoja deslizante estilo Mornye. La barra inferior es
/// la de Mornye en dos estados (normal + compacta al bajar) con la
/// pastilla del reproductor y la píldora de selección arrastrable.
class PocoyiTubeApp extends ConsumerWidget {
  const PocoyiTubeApp({super.key});

  static final GoRouter _router = GoRouter(
    initialLocation: '/home',
    routes: <RouteBase>[
      StatefulShellRoute.indexedStack(
        builder: (context, state, navigationShell) =>
            _Shell(navigationShell: navigationShell),
        branches: <StatefulShellBranch>[
          StatefulShellBranch(
            routes: <RouteBase>[
              GoRoute(
                path: '/home',
                builder: (context, state) => const HomeScreen(),
              ),
            ],
          ),
          StatefulShellBranch(
            routes: <RouteBase>[
              GoRoute(
                path: '/downloads',
                builder: (context, state) => const DownloadsScreen(),
              ),
            ],
          ),
          StatefulShellBranch(
            routes: <RouteBase>[
              GoRoute(
                path: '/search',
                builder: (context, state) => const SearchScreen(),
              ),
            ],
          ),
        ],
      ),
      GoRoute(
        path: '/edit-home',
        builder: (context, state) => const EditHomeScreen(),
      ),
      GoRoute(
        // Página de álbum (fase 3.4): se abre con
        // `context.push('/album', extra: AlbumPageArgs(album: item))`.
        // Sin args muestra un aviso, no inventa un álbum.
        path: '/album',
        builder: (context, state) {
          final args = state.extra as AlbumPageArgs?;
          if (args == null) return const AlbumPageNoArgs();
          return AlbumPage(args: args);
        },
      ),
      GoRoute(
        path: '/player',
        pageBuilder: (context, state) => CustomTransitionPage<void>(
          fullscreenDialog: true,
          transitionDuration: MornyeMotion.sheetEnter,
          reverseTransitionDuration: MornyeMotion.playerClose,
          transitionsBuilder: (context, animation, secondaryAnimation, child) {
            // Apertura con slow spring 500 ms / 0 (Mornye): la superficie
            // nunca rebasa sus límites. `reverseTransitionDuration` sigue
            // en 300 ms (playerClose).
            final curved = CurvedAnimation(
              parent: animation,
              curve: SpringCurve.of(MornyeSprings.slow.description),
              reverseCurve: Curves.easeIn,
            );
            return SlideTransition(
              position: Tween<Offset>(
                begin: const Offset(0, 1),
                end: Offset.zero,
              ).animate(curved),
              child: child,
            );
          },
          child: const PlayerScreen(),
        ),
      ),
    ],
  );

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final update = ref.watch(updateControllerProvider);
    // Apariencia (fase 3.4): el tema Sistema/Claro/Oscuro elegido en
    // Apariencia tiene efecto app-wide; el resto (acento, claridad,
    // contornos, fuente) sigue pendiente de conectar al tema.
    final appearance = ref.watch(appearanceSettingsProvider);
    return MaterialApp.router(
      title: 'PocoyiTUBE Music',
      debugShowCheckedModeBanner: false,
      theme: PocoyiTheme.light,
      darkTheme: PocoyiTheme.dark,
      themeMode: appearance.themeMode,
      routerConfig: _router,
      // Actualización obligatoria: pantalla de bloqueo a pantalla completa
      // encima de todo (incluso del reproductor), sin forma de cerrarla.
      builder: (context, child) {
        final content = child ?? const SizedBox.shrink();
        if (!update.isForced) return content;
        return Stack(
          children: <Widget>[
            content,
            const Positioned.fill(child: ForcedUpdateScreen()),
          ],
        );
      },
    );
  }
}

/// Shell con la barra inferior de Mornye en dos estados.
///
/// El scroll de cada pestaña pliega la barra (MornyeChrome); al
/// minimizarse el reproductor, la pastilla baja con el spring de
/// aterrizaje (dip) que dispara `landingDipProvider`.
class _Shell extends ConsumerStatefulWidget {
  const _Shell({required this.navigationShell});

  final StatefulNavigationShell navigationShell;

  // Iconos estilo iOS 27: los mismos glifos Cupertino (SF Symbols) que
  // usa Mornye en su barra (main_shell.dart:890-936) y los mismos que
  // BitChord dibuja a mano en su set propio (BitChordIcons). Nada de
  // iconos Material en la navegación.
  static const List<({String label, IconData icon, IconData activeIcon})>
  _tabs = <({String label, IconData icon, IconData activeIcon})>[
    (
      label: 'Inicio',
      icon: CupertinoIcons.house,
      activeIcon: CupertinoIcons.house_fill,
    ),
    (
      label: 'Biblioteca',
      // Mornye usa arrow_down_circle para las filas de descarga.
      icon: CupertinoIcons.arrow_down_circle,
      activeIcon: CupertinoIcons.arrow_down_circle_fill,
    ),
    (
      label: 'Buscar',
      icon: CupertinoIcons.search,
      activeIcon: CupertinoIcons.search,
    ),
  ];

  @override
  ConsumerState<_Shell> createState() => _ShellState();
}

class _ShellState extends ConsumerState<_Shell>
    with TickerProviderStateMixin {
  late final MornyeChrome _chrome;
  late final AnimationController _dip;

  /// Desvanecido al cambiar de sección (5.1): velo del color de fondo
  /// que entra opaco en el frame del cambio y se desvanece en
  /// ~220 ms. No se toca el IndexedStack (las páginas siguen vivas
  /// con su estado) ni se agrupa la página en una capa de opacidad
  /// (eso encarecería el vidrio); solo un rectángulo que se apaga.
  late final AnimationController _fade = AnimationController(
    vsync: this,
    duration: const Duration(milliseconds: 220),
    value: 0,
  );
  late final Animation<double> _fadeOpacity = CurvedAnimation(
    parent: _fade,
    curve: Curves.easeOutCubic,
  );

  /// Apaga el estado "deslizando" un poco después del ScrollEnd
  /// (5.1 fluidez): el vidrio vuelve a lente completa al parar.
  Timer? _scrollIdleTimer;

  /// Suscripción al enlace compartido (ACTION_SEND en caliente).
  StreamSubscription<String>? _shareSubscription;

  /// Anti doble-apertura de la hoja de descarga por compartir.
  bool _shareSheetOpen = false;

  @override
  void initState() {
    super.initState();
    _chrome = MornyeChrome(
      (collapsed) => ref.read(chromeCollapsedProvider.notifier).set(collapsed),
    );
    _dip = AnimationController.unbounded(vsync: this)..value = 0;
    // Revisión de actualización al abrir (máximo 1 vez al día, la
    // throttle vive en el controlador).
    WidgetsBinding.instance.addPostFrameCallback(
      (_) => ref.read(updateControllerProvider.notifier).checkUpdate(),
    );
    // Fase 4.0: importar las descargas de la versión Kotlin (una sola
    // vez, con bandera en DataStore) + abrir la hoja de descarga si
    // la app se abrió compartiendo un link de YouTube (arranque en
    // frío). El compartir en caliente llega por `shareUrlStream`.
    WidgetsBinding.instance.addPostFrameCallback((_) => _handleLaunchShare());
    _shareSubscription = ref
        .read(hostChannelProvider)
        .shareUrlStream
        .listen(_openShareSheet);
  }

  @override
  void didUpdateWidget(covariant _Shell oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.navigationShell.currentIndex !=
        widget.navigationShell.currentIndex) {
      if (MediaQuery.disableAnimationsOf(context)) {
        _fade.value = 0;
      } else {
        _fade.forward(from: 1);
      }
    }
  }

  bool _handleScroll(ScrollNotification notification) {
    if (notification.metrics.axis == Axis.vertical) {
      if (notification is ScrollStartNotification ||
          notification is ScrollUpdateNotification ||
          notification is OverscrollNotification) {
        _scrollIdleTimer?.cancel();
        ref.read(scrollingProvider.notifier).set(true);
      } else if (notification is ScrollEndNotification) {
        _scrollIdleTimer?.cancel();
        _scrollIdleTimer = Timer(const Duration(milliseconds: 140), () {
          if (mounted) ref.read(scrollingProvider.notifier).set(false);
        });
      }
    }
    return _chrome.handleScroll(notification);
  }

  @override
  void dispose() {
    _shareSubscription?.cancel();
    _scrollIdleTimer?.cancel();
    _dip.dispose();
    _fade.dispose();
    super.dispose();
  }

  Future<void> _handleLaunchShare() async {
    unawaited(ref.read(hostChannelProvider).importKotlinDownloads());
    final url = await ref.read(hostChannelProvider).consumePendingShareUrl();
    if (url != null && url.isNotEmpty) _openShareSheet(url);
  }

  /// Abre la hoja de descarga flotante con los datos del video del
  /// enlace compartido (como el ShareOverlayActivity de Kotlin).
  Future<void> _openShareSheet(String url) async {
    if (_shareSheetOpen || !mounted) return;
    _shareSheetOpen = true;
    final details = await ref.read(hostChannelProvider).fetchVideoDetails(url);
    if (!mounted) {
      _shareSheetOpen = false;
      return;
    }
    if (details == null) {
      _shareSheetOpen = false;
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('No se pudo leer ese video de YouTube.')),
      );
      return;
    }
    await showDownloadSheet(context, ref, track: details);
    _shareSheetOpen = false;
  }

  void _triggerDip() {
    _dip.value = 1.0;
    _dip.animateWith(
      MornyeMotion.spring(spring: MornyeSprings.landing, from: 1.0, to: 0.0),
    );
  }

  void _goBranch(int index) {
    widget.navigationShell.goBranch(
      index,
      initialLocation: index == widget.navigationShell.currentIndex,
    );
  }

  @override
  Widget build(BuildContext context) {
    final glassEnabled = ref.watch(glassActuallyEnabledProvider);
    final collapsed = ref.watch(chromeCollapsedProvider);
    // Vidrio seguro en primer frame: arranca apagado (flat) y se arma
    // tras el primer frame, UNA sola vez. El vidrio del primer frame
    // tumbaba el A07 en la v1.12.0 Kotlin.
    final armed = ref.watch(glassArmedProvider);
    if (!armed) {
      WidgetsBinding.instance.addPostFrameCallback(
        (_) => ref.read(glassArmedProvider.notifier).set(true),
      );
    }
    ref.listen(landingDipProvider, (previous, next) {
      if (previous != next) _triggerDip();
    });
    // Hay versión nueva (opcional): hoja de vidrio con Actualizar /
    // Más tarde. Cerrar la hoja por fuera equivale a "Más tarde".
    ref.listen(updateControllerProvider, (previous, next) {
      if (next.status == UpdateStatus.optional &&
          previous?.status != UpdateStatus.optional) {
        unawaited(
          showMornyeSheet<void>(
            context,
            child: const UpdateAvailableSheet(),
          ).then((_) {
            if (!mounted) return;
            final current = ref.read(updateControllerProvider);
            if (current.status == UpdateStatus.optional) {
              unawaited(
                ref.read(updateControllerProvider.notifier).dismissOptional(),
              );
            }
          }),
        );
      }
    });
    return Scaffold(
      extendBody: true,
      body: NotificationListener<ScrollNotification>(
        onNotification: _handleScroll,
        // Fase 4.2: NADA recorta la pantalla de abajo, ni por la
        // pastilla de secciones (corrección del usuario, tercera
        // vez): el `Padding` inferior de la 4.1 achicaba el viewport
        // y dejaba hueco negro abajo. Ahora el contenido usa TODA
        // la pantalla (`extendBody: true`, la barra flota encima) y
        // el despeje vive DENTRO de la deslizada de cada pestaña
        // (último sliver/ítem con el alto del cromo real), así que
        // se desliza hasta el final sin recortar nada.
        child: Stack(
          children: <Widget>[
            widget.navigationShell,
            // Desvanecido de cambio de sección (5.1): velo opaco que
            // se apaga sobre la sección nueva. IgnorePointer: nunca
            // bloquea toques, ni durante los 220 ms.
            Positioned.fill(
              child: IgnorePointer(
                child: FadeTransition(
                  opacity: _fadeOpacity,
                  child: ColoredBox(
                    color: Theme.of(context).scaffoldBackgroundColor,
                  ),
                ),
              ),
            ),
          ],
        ),
      ),
      // Fase 3.8: Ajustes a pantalla completa (como Mornye) — sin
      // barra inferior ni pastilla del mini-reproductor mientras la
      // hoja de Ajustes está abierta. La pastilla vive DENTRO de
      // MornyeBottomBar, así que esconder la barra esconde ambas.
      bottomNavigationBar: ref.watch(settingsOpenProvider)
          ? null
          : AnimatedBuilder(
              animation: _dip,
              builder: (context, child) {
                // Dip de la pastilla al aterrizar la portada: baja lo que el
                // spring de cierre haya pasado (Mornye `landingDip`).
                return Transform.translate(
                  offset: Offset(0, _dip.value * 12),
                  child: child,
                );
              },
              child: SafeArea(
                top: false,
                // 4.1: la barra va pegada hasta abajo (sin el margen
                // flotante de 8 dp de la 4.0): el usuario pidió extender
                // la navegación hasta el borde inferior, no recortar nada.
                minimum: const EdgeInsets.fromLTRB(20, 0, 20, 0),
                // 5.0 fluidez: la barra de vidrio (blur sobre el contenido
                // que se desliza debajo) en su propia capa: su repintado no
                // arrastra al resto y viceversa.
                child: RepaintBoundary(
                  child: MornyeBottomBar(
                    collapsed: collapsed,
                    destinations: _Shell._tabs,
                    selectedIndex: widget.navigationShell.currentIndex,
                    onSelected: _goBranch,
                    onHome: () => _goBranch(0),
                    onSearch: () => _goBranch(2),
                    glassEnabled: glassEnabled,
                  ),
                ),
              ),
            ),
    );
  }
}
