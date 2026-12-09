import 'dart:math' as math;

import 'package:flutter/material.dart';

import '../core/theme/mornye_motion.dart';
import '../core/theme/mornye_tokens.dart';
import 'mornye_glass.dart';

/// La píldora de selección de Mornye (`mornye_selection_pill.dart`).
///
/// Vive en la barra de pestañas y marca en qué sección estás. NO es
/// solo un indicador que se mueve al picar una pestaña:
///
/// * **Se arrastra horizontalmente para previsualizar** las secciones:
///   la píldora sigue el dedo mientras se arrastra.
/// * **Al soltar, la velocidad del dedo la lleva hasta su sitio**:
///   el slot más cercano se alcanza con `carrySpring` (480 ms / 0.15)
///   y la velocidad de soltado remapeada a unidades de alineación.
/// * **Tap en un ítem** llama `onChanged(index)` y la píldora
///   desliza hasta ese slot con el mismo spring.
///
/// Posición por slot: `_slotAlignment(index) = -1 + 2·index/(count-1)`
/// (de -1 a 1). Radio 32. Al mantenerla presionada/arrrastrada la
/// píldora crece (ancho +28%, alto +34%, los factores `held` de
/// Mornye) y el vidrio se acentúa; la lente de Mornye (refractionDepth
/// 0.34, índice 1.24, aberración 0.25) se aproxima con el `AdaptiveGlass`
/// premium del paquete + un velo claro mientras se mantiene.
class MornyeSelectionPill extends StatefulWidget {
  const MornyeSelectionPill({
    super.key,
    required this.count,
    required this.selectedIndex,
    required this.onChanged,
    required this.itemBuilder,
    this.enabled = true,
    this.glassEnabled = true,
  });

  final int count;
  final int selectedIndex;
  final ValueChanged<int> onChanged;
  final Widget Function(BuildContext context, int index, bool selected)
      itemBuilder;
  final bool enabled;
  final bool glassEnabled;

  static double slotAlignment(int index, int count) {
    if (count <= 1) return 0;
    return -1 + 2 * index / (count - 1);
  }

  @override
  State<MornyeSelectionPill> createState() => _MornyeSelectionPillState();
}

class _MornyeSelectionPillState extends State<MornyeSelectionPill>
    with SingleTickerProviderStateMixin {
  late final AnimationController _controller;
  int _targetIndex = 0;
  bool _dragging = false;
  double _hold = 0;

  double get _alignment => _controller.value;

  @override
  void initState() {
    super.initState();
    _targetIndex = widget.selectedIndex;
    _controller = AnimationController.unbounded(vsync: this)
      ..value = MornyeSelectionPill.slotAlignment(
        widget.selectedIndex,
        widget.count,
      );
  }

  @override
  void didUpdateWidget(MornyeSelectionPill oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (widget.selectedIndex != _targetIndex && !_dragging) {
      _animateToSlot(widget.selectedIndex);
    }
  }

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  int _nearestSlot(double alignment) {
    if (widget.count <= 1) return 0;
    final index =
        ((alignment + 1) / 2 * (widget.count - 1)).round();
    return index.clamp(0, widget.count - 1);
  }

  Future<void> _animateToSlot(
    int index, {
    double velocity = 0,
  }) async {
    _targetIndex = index;
    final target = MornyeSelectionPill.slotAlignment(index, widget.count);
    try {
      await _controller.animateWith(
        MornyeMotion.spring(
          spring: MornyeSprings.carry,
          from: _alignment,
          to: target,
          velocity: velocity,
        ),
      );
    } catch (_) {
      // Animación cancelada por un arrastre nuevo: no es error.
    }
    if (mounted && !_dragging && _targetIndex == index) {
      _controller.value = target;
    }
  }

  void _onTap(int index) {
    if (!widget.enabled) return;
    widget.onChanged(index);
    _animateToSlot(index);
  }

  @override
  Widget build(BuildContext context) {
    return LayoutBuilder(
      builder: (context, constraints) {
        final width = constraints.maxWidth;
        final pillWidth = width / widget.count;
        final travel = math.max(width - pillWidth, 1.0);
        // Índice que la píldora previsualiza mientras se arrastra (o
        // el seleccionado en reposo): los ítems se recolorean con él.
        final previewIndex = _nearestSlot(_alignment);
        return GestureDetector(
          behavior: HitTestBehavior.translucent,
          onHorizontalDragStart: (_) {
            if (!widget.enabled) return;
            setState(() {
              _dragging = true;
              _hold = 1;
            });
            _controller.stop();
          },
          onHorizontalDragUpdate: (details) {
            if (!widget.enabled || !_dragging) return;
            // El dedo mueve la píldora en unidades de alineación.
            final delta = details.delta.dx * 2 / travel;
            _controller.value = (_alignment + delta).clamp(-1.0, 1.0);
          },
          onHorizontalDragEnd: (details) {
            if (!widget.enabled || !_dragging) return;
            setState(() {
              _dragging = false;
              _hold = 0;
            });
            // La velocidad del dedo (px/s) remapeada a alineación/s
            // lleva la píldora hasta su slot con carrySpring.
            final velocity =
                details.velocity.pixelsPerSecond.dx * 2 / travel;
            final slot = _nearestSlot(_alignment);
            _animateToSlot(slot, velocity: velocity).then((_) {
              if (mounted &&
                  !_dragging &&
                  _targetIndex == slot &&
                  slot != widget.selectedIndex) {
                widget.onChanged(slot);
              }
            });
          },
          onHorizontalDragCancel: () {
            if (!_dragging) return;
            setState(() {
              _dragging = false;
              _hold = 0;
            });
            _animateToSlot(widget.selectedIndex);
          },
          child: SizedBox(
            height: MornyeBarSizes.minItemHeight,
            child: Stack(
              clipBehavior: Clip.none,
              children: <Widget>[
                // La píldora (debajo de los ítems).
                AnimatedBuilder(
                  animation: _controller,
                  builder: (context, child) {
                    final left = (_alignment + 1) / 2 * travel;
                    return Positioned(
                      left: left,
                      top: 5,
                      bottom: 5,
                      width: pillWidth,
                      child: child!,
                    );
                  },
                  child: TweenAnimationBuilder<double>(
                    tween: Tween<double>(begin: 0, end: _hold),
                    duration: const Duration(milliseconds: 250),
                    curve: Curves.easeOut,
                    builder: (context, hold, child) {
                      return Transform.scale(
                        scaleX: 1 + 0.28 * hold,
                        scaleY: 1 + 0.34 * hold,
                        child: Stack(
                          children: <Widget>[
                            child!,
                            // Velo claro mientras se mantiene (la lente
                            // de Mornye se acentúa en hold).
                            if (hold > 0)
                              Container(
                                decoration: BoxDecoration(
                                  color: Colors.white.withValues(
                                    alpha: 0.06 * hold,
                                  ),
                                  borderRadius: BorderRadius.circular(32),
                                ),
                              ),
                          ],
                        ),
                      );
                    },
                    child: MornyeGlass(
                      radius: 32,
                      enabled: widget.glassEnabled,
                      child: const SizedBox.expand(),
                    ),
                  ),
                ),
                // Los ítems (encima, con su tap propio).
                Row(
                  children: <Widget>[
                    for (int i = 0; i < widget.count; i++)
                      Expanded(
                        child: GestureDetector(
                          behavior: HitTestBehavior.opaque,
                          onTap: () => _onTap(i),
                          child: widget.itemBuilder(
                            context,
                            i,
                            i == previewIndex,
                          ),
                        ),
                      ),
                  ],
                ),
              ],
            ),
          ),
        );
      },
    );
  }
}
