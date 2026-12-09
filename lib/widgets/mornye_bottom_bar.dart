import 'package:flutter/cupertino.dart';
import 'package:flutter/material.dart';

import '../core/theme/mornye_motion.dart';
import '../core/theme/mornye_theme.dart';
import '../core/theme/mornye_tokens.dart';
import '../features/player/mini_player.dart';
import 'mornye_chrome.dart';
import 'mornye_selection_pill.dart';

/// Controlador del scroll de la barra (Mornye `MornyeChromeController`).
///
/// Solo scroll vertical; la distancia se resetea al iniciar/terminar el
/// scroll. Se expande cuando el scroll está en `≤ minScrollExtent + 12`
/// o tras 28 px hacia arriba; colapsa a ≥ 28 px hacia abajo. Ignora el
/// scroll fuera de rango o sin arrastre del usuario.
class MornyeChrome {
  MornyeChrome(this.onCollapsedChanged);

  final ValueChanged<bool> onCollapsedChanged;

  bool _collapsed = false;
  double _down = 0;
  double _up = 0;

  bool get collapsed => _collapsed;

  void _set(bool value) {
    if (_collapsed == value) return;
    _collapsed = value;
    onCollapsedChanged(value);
  }

  bool handleScroll(ScrollNotification notification) {
    final metrics = notification.metrics;
    if (metrics.axis != Axis.vertical) return false;
    if (notification is ScrollStartNotification) {
      _down = 0;
      _up = 0;
      return false;
    }
    if (notification is ScrollUpdateNotification) {
      if (metrics.pixels <= metrics.minScrollExtent + 12) {
        _set(false);
        _down = 0;
        _up = 0;
        return false;
      }
      // Solo arrastre del usuario y dentro del rango.
      if (notification.dragDetails == null) return false;
      if (metrics.pixels >= metrics.maxScrollExtent) return false;
      final delta = notification.scrollDelta ?? 0;
      if (delta > 0) {
        _down += delta;
        _up = 0;
        if (_down >= MornyeBarSizes.foldThresholdDp) _set(true);
      } else if (delta < 0) {
        _up += -delta;
        _down = 0;
        if (_up >= MornyeBarSizes.foldThresholdDp) _set(false);
      }
    }
    return false;
  }
}

/// Barra inferior de Mornye (`mornye_bottom_bar.dart`).
///
/// Dos estados con el mismo pliegue: normal (pastilla del reproductor
/// arriba + barra de pestañas abajo) y compacta al bajar (TRES
/// superficies de vidrio separadas flotando con hueco entre ellas:
/// círculo de casa de 52, pastilla del reproductor y círculo de lupa
/// de 52 — NO una sola barra continua que los contenga, como en Mornye
/// real: los dos círculos móviles de 52 px y la fila del reproductor
/// son piezas separadas en un Stack).
///
/// Alturas exactas de Mornye (verificadas en mornye-chrome 5.5.1):
/// barra de pestañas = 8 (pad exterior) + 5 (pad píldora) + 54 (ítem)
/// + 5 + 8 = 80; fila del reproductor = 48; total normal = 128.
/// Compacto = 52, con 8 de hueco entre cada círculo y la pastilla
/// (separadores de 60: 60 − 52).
///
/// * El pliegue se anima con `glassMorph` (480 ms / 0.22).
/// * Las pestañas se desvanecen en el primer 45% del pliegue
///   (`_TabOpacity = (1 - t / 0.45)`).
/// * **Un solo `MiniPlayer` cacheado sobrevive la transición**: la
///   misma instancia (misma key) se reposiciona y cambia a compacta/
///   con su propio vidrio, así el Hero de la portada y los gestos no
///   se pierden. En compacto el botón siguiente se oculta.
/// * Círculos laterales de 52×52, icono 25, cada uno con su propio
///   vidrio Mornye (radio 26).
class MornyeBottomBar extends StatefulWidget {
  const MornyeBottomBar({
    super.key,
    required this.collapsed,
    required this.destinations,
    required this.selectedIndex,
    required this.onSelected,
    required this.onHome,
    required this.onSearch,
    required this.glassEnabled,
  });

  final bool collapsed;
  final List<({String label, IconData icon, IconData activeIcon})> destinations;
  final int selectedIndex;
  final ValueChanged<int> onSelected;
  final VoidCallback onHome;
  final VoidCallback onSearch;
  final bool glassEnabled;

  @override
  State<MornyeBottomBar> createState() => _MornyeBottomBarState();
}

class _MornyeBottomBarState extends State<MornyeBottomBar>
    with SingleTickerProviderStateMixin {
  late final AnimationController _fold;

  @override
  void initState() {
    super.initState();
    _fold = AnimationController.unbounded(vsync: this)
      ..value = widget.collapsed ? 1.0 : 0.0;
  }

  @override
  void didUpdateWidget(MornyeBottomBar oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (widget.collapsed != oldWidget.collapsed) {
      _fold.animateWith(
        MornyeMotion.spring(
          spring: MornyeSprings.glassMorph,
          from: _fold.value,
          to: widget.collapsed ? 1.0 : 0.0,
        ),
      );
    }
  }

  @override
  void dispose() {
    _fold.dispose();
    super.dispose();
  }

  // En compacto el botón izquierdo es la pestaña activa actual, y solo
  // si esa es 0 actúa como casa (Mornye `leadingIndex`).
  int get _leadingIndex {
    const searchIndex = 2;
    return widget.selectedIndex == searchIndex ? 0 : widget.selectedIndex;
  }

  void _onLeadingTap() {
    final leading = _leadingIndex;
    if (leading == 0) {
      widget.onHome();
    } else {
      widget.onSelected(leading);
    }
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    // Alturas exactas de Mornye (mornye-chrome 5.5.1):
    // barra de pestañas 80 = 8 + 5 + 54 + 5 + 8; fila del reproductor 48.
    const openHeight = MornyeBarSizes.playerRowHeight + 80.0; // 128
    const compactHeight = MornyeBarSizes.compactCircle; // 52
    return AnimatedBuilder(
      animation: _fold,
      builder: (context, child) {
        final t = _fold.value.clamp(0.0, 1.0);
        final height = openHeight - (openHeight - compactHeight) * t;
        final tabOpacity = (1 - t / 0.45).clamp(0.0, 1.0);
        final leading = _leadingIndex;
        final leadingSelected = leading == widget.selectedIndex;
        return SizedBox(
          height: height,
          child: Stack(
            clipBehavior: Clip.none,
            children: <Widget>[
              // En compacto NO hay un vidrio único que contenga todo:
              // cada pieza (círculo de casa, pastilla del reproductor,
              // círculo de lupa) trae su propio MornyeGlass (abajo).
              // Vidrio + pestañas en estado normal: altura exacta de
              // MornyeTabBar (80 = 8 pad exterior + 5 pad píldora +
              // 54 ítem + 5 + 8). Antes era solo 54 y la barra quedaba
              // muy chaparra.
              Positioned(
                left: 0,
                right: 0,
                bottom: 0,
                height: 80,
                child: Opacity(
                  opacity: 1 - t,
                  child: MornyeGlass.navigation(
                    radius: MornyeRadii.navBar,
                    blurEnabled: widget.glassEnabled,
                    tintOpacity: MornyeTheme.navigationOpacity(context),
                    child: Opacity(
                      opacity: tabOpacity,
                      // Píldora real de Mornye: recibe `labels` (no
                      // `count`) y `liquidInteraction` (no `glassEnabled`).
                      // Padding idéntico al de MornyeTabBar: 8 exterior
                      // y 6/5 en la píldora.
                      child: Padding(
                        padding: const EdgeInsets.symmetric(vertical: 8),
                        child: MornyeSelectionPill(
                          labels: <String>[
                            for (final dest in widget.destinations)
                              dest.label,
                          ],
                          selectedIndex: widget.selectedIndex,
                          onChanged: widget.onSelected,
                          liquidInteraction: widget.glassEnabled,
                          padding: const EdgeInsets.symmetric(
                            horizontal: 6,
                            vertical: 5,
                          ),
                          itemBuilder: (context, index, selected) {
                            final dest = widget.destinations[index];
                            final color = selected
                                ? theme.colorScheme.primary
                                : theme.colorScheme.onSurface;
                            // Ítem con minHeight 54 como MornyeTabBar.
                            return ConstrainedBox(
                              constraints: const BoxConstraints(
                                minHeight: MornyeBarSizes.minItemHeight,
                              ),
                              child: Column(
                                mainAxisAlignment: MainAxisAlignment.center,
                                mainAxisSize: MainAxisSize.min,
                                children: <Widget>[
                                  Icon(
                                    selected ? dest.activeIcon : dest.icon,
                                    size: MornyeBarSizes.iconSize,
                                    color: color,
                                  ),
                                  const SizedBox(height: 2),
                                  Text(
                                    dest.label,
                                    style: theme.textTheme.labelSmall
                                        ?.copyWith(
                                          fontSize: MornyeBarSizes.labelSize,
                                          fontWeight: FontWeight.w600,
                                          color: color,
                                        ),
                                  ),
                                ],
                              ),
                            );
                          },
                        ),
                      ),
                    ),
                  ),
                ),
              ),
              // La pastilla del reproductor (UNA sola instancia: sobrevive
              // el pliegue). En compacto lleva SU PROPIO vidrio
              // (bare: false): ya no hay una pastilla compacta única
              // que la contenga; es una de las tres superficies
              // separadas. Los laterales 60*t son los separadores de
              // Mornye (60 − 52 = 8 de hueco con cada círculo).
              Positioned(
                top: 2 * t,
                left: 60 * t,
                right: 60 * t,
                height: 48,
                child: MiniPlayer(
                  key: const ValueKey<String>('mornye-mini-player'),
                  compact: t > 0.5,
                  bare: false,
                ),
              ),
              // Círculo izquierdo (casa o pestaña activa), con SU
              // PROPIO vidrio Mornye (radio 26), separado de la
              // pastilla del reproductor.
              Positioned(
                left: 0,
                top: height - compactHeight,
                width: MornyeBarSizes.compactCircle,
                height: MornyeBarSizes.compactCircle,
                child: Opacity(
                  opacity: t,
                  child: IgnorePointer(
                    ignoring: t < 0.5,
                    child: Stack(
                      alignment: Alignment.center,
                      children: <Widget>[
                        Positioned.fill(
                          child: MornyeGlass.navigation(
                            radius: MornyeRadii.compactCircle,
                            blurEnabled: widget.glassEnabled,
                            tintOpacity: MornyeTheme.navigationOpacity(
                              context,
                            ),
                            child: const SizedBox.expand(),
                          ),
                        ),
                        IconButton(
                          iconSize: MornyeBarSizes.iconSize,
                          onPressed: _onLeadingTap,
                          icon: Icon(
                            leadingSelected
                                ? widget.destinations[leading].activeIcon
                                : widget.destinations[leading].icon,
                            color: leadingSelected
                                ? theme.colorScheme.primary
                                : theme.colorScheme.onSurface,
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
              // Círculo derecho (lupa), con SU PROPIO vidrio Mornye
              // (radio 26), separado de la pastilla del reproductor.
              // Icono iOS 27 (CupertinoIcons.search, el de Mornye),
              // no el de Material.
              Positioned(
                right: 0,
                top: height - compactHeight,
                width: MornyeBarSizes.compactCircle,
                height: MornyeBarSizes.compactCircle,
                child: Opacity(
                  opacity: t,
                  child: IgnorePointer(
                    ignoring: t < 0.5,
                    child: Stack(
                      alignment: Alignment.center,
                      children: <Widget>[
                        Positioned.fill(
                          child: MornyeGlass.navigation(
                            radius: MornyeRadii.compactCircle,
                            blurEnabled: widget.glassEnabled,
                            tintOpacity: MornyeTheme.navigationOpacity(
                              context,
                            ),
                            child: const SizedBox.expand(),
                          ),
                        ),
                        IconButton(
                          iconSize: MornyeBarSizes.iconSize,
                          onPressed: widget.onSearch,
                          icon: Icon(
                            CupertinoIcons.search,
                            color: theme.colorScheme.onSurface,
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
            ],
          ),
        );
      },
    );
  }
}
