import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import 'core/providers/providers.dart';
import 'core/theme/mornye_tokens.dart';
import 'features/downloads/downloads_screen.dart';
import 'features/home/edit_home_screen.dart';
import 'features/home/home_screen.dart';
import 'features/player/mini_player.dart';
import 'features/player/player_screen.dart';
import 'features/search/search_screen.dart';
import 'features/settings/settings_screen.dart';
import 'widgets/mornye_glass.dart';

/// App raíz: tema PocoyiTUBE (paleta exacta del Kotlin) + navegación.
///
/// Pestañas (las de la v1.12.0 Kotlin, sin Repositorio: no hay tienda de
/// extensiones en PocoyiTUBE): Inicio, Descargas (= Biblioteca), Buscar,
/// Ajustes. La pastilla del mini reproductor vive encima de la barra,
/// dentro del mismo [GlassBackdropGroup] que la barra (fase 3 lo agrupa;
/// en fase 1 cada vidrio lleva su propia capa).
class PocoyiTubeApp extends StatelessWidget {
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
          StatefulShellBranch(
            routes: <RouteBase>[
              GoRoute(
                path: '/settings',
                builder: (context, state) => const SettingsScreen(),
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
        path: '/player',
        pageBuilder: (context, state) => const MaterialPage(
          fullscreenDialog: true,
          child: PlayerScreen(),
        ),
      ),
    ],
  );

  @override
  Widget build(BuildContext context) {
    return MaterialApp.router(
      title: 'PocoyiTUBE Music',
      debugShowCheckedModeBanner: false,
      theme: PocoyiTheme.light,
      darkTheme: PocoyiTheme.dark,
      themeMode: ThemeMode.system,
      routerConfig: _router,
    );
  }
}

/// Shell con la pastilla del reproductor + barra de navegación en vidrio.
///
/// Estructura (Mornye §4.1): pastilla arriba + barra abajo, flotando con
/// 20 dp de margen lateral y 8 dp abajo. El pliegue al bajar (fase 3)
/// colapsa ambas a una sola pastilla compacta.
class _Shell extends ConsumerWidget {
  const _Shell({required this.navigationShell});

  final StatefulNavigationShell navigationShell;

  static const List<({String label, IconData icon, IconData activeIcon})>
      _tabs = <({String label, IconData icon, IconData activeIcon})>[
    (
      label: 'Inicio',
      icon: Icons.home_outlined,
      activeIcon: Icons.home,
    ),
    (
      label: 'Descargas',
      icon: Icons.library_music_outlined,
      activeIcon: Icons.library_music,
    ),
    (
      label: 'Buscar',
      icon: Icons.search,
      activeIcon: Icons.search,
    ),
    (
      label: 'Ajustes',
      icon: Icons.settings_outlined,
      activeIcon: Icons.settings,
    ),
  ];

  void _goBranch(int index) {
    navigationShell.goBranch(
      index,
      initialLocation: index == navigationShell.currentIndex,
    );
  }

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final glassEnabled = ref.watch(glassActuallyEnabledProvider);
    // Vidrio seguro en primer frame: arranca apagado (flat) y se arma
    // tras el primer frame, UNA sola vez. El vidrio del primer frame
    // tumbaba el A07 en la v1.12.0 Kotlin.
    final armed = ref.watch(glassArmedProvider);
    if (!armed) {
      WidgetsBinding.instance.addPostFrameCallback(
        (_) => ref.read(glassArmedProvider.notifier).set(true),
      );
    }
    return Scaffold(
      extendBody: true,
      body: navigationShell,
      bottomNavigationBar: SafeArea(
        top: false,
        minimum: const EdgeInsets.fromLTRB(20, 0, 20, 8),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            const MiniPlayer(),
            const SizedBox(height: 8),
            _NavBar(
              currentIndex: navigationShell.currentIndex,
              onTap: _goBranch,
              glassEnabled: glassEnabled,
            ),
          ],
        ),
      ),
    );
  }
}

class _NavBar extends StatelessWidget {
  const _NavBar({
    required this.currentIndex,
    required this.onTap,
    required this.glassEnabled,
  });

  final int currentIndex;
  final void Function(int index) onTap;
  final bool glassEnabled;

  @override
  Widget build(BuildContext context) {
    return MornyeGlass.navigation(
      radius: MornyeRadii.navBar,
      enabled: glassEnabled,
      child: Row(
        children: <Widget>[
          for (int i = 0; i < _Shell._tabs.length; i++)
            Expanded(
              child: _NavItem(
                label: _Shell._tabs[i].label,
                icon: currentIndex == i
                    ? _Shell._tabs[i].activeIcon
                    : _Shell._tabs[i].icon,
                selected: currentIndex == i,
                onTap: () => onTap(i),
              ),
            ),
        ],
      ),
    );
  }
}

class _NavItem extends StatelessWidget {
  const _NavItem({
    required this.label,
    required this.icon,
    required this.selected,
    required this.onTap,
  });

  final String label;
  final IconData icon;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final color = selected
        ? theme.colorScheme.primary
        : theme.colorScheme.onSurface;
    return Material(
      color: Colors.transparent,
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(MornyeRadii.navBar),
        child: Padding(
          padding: const EdgeInsets.symmetric(vertical: 5),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: <Widget>[
              Icon(icon, size: 25, color: color),
              const SizedBox(height: 2),
              Text(
                label,
                style: theme.textTheme.labelSmall?.copyWith(
                  fontSize: 11,
                  fontWeight: FontWeight.w600,
                  color: color,
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
