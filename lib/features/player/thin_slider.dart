import 'package:flutter/material.dart';

/// Barra fina sin perilla (BitChord / Kotlin `ThinSlider`, v1.10.1).
///
/// Cápsula de 7 dp en reposo y 12 dp al presionarla (volumen 6/10),
/// activa blanco 0.92, inactiva blanco 0.26, esquinas totalmente
/// redondeadas. La zona táctil es la altura de la barra + 22 dp.
/// Arrastre y tap: al soltar se confirma el valor (`onChangeEnd`).
class ThinSlider extends StatefulWidget {
  const ThinSlider({
    super.key,
    required this.value,
    required this.onChanged,
    this.onChangeEnd,
    this.restHeight = 7,
    this.pressedHeight = 12,
  });

  /// Fracción 0..1.
  final double value;

  /// Se llama en vivo mientras se arrastra o se toca.
  final ValueChanged<double> onChanged;

  /// Se llama al soltar (confirmar el valor).
  final ValueChanged<double>? onChangeEnd;

  final double restHeight;
  final double pressedHeight;

  @override
  State<ThinSlider> createState() => _ThinSliderState();
}

class _ThinSliderState extends State<ThinSlider> {
  bool _pressed = false;

  double _fractionFor(Offset localPosition, double width) {
    if (width <= 0) return 0;
    return (localPosition.dx / width).clamp(0.0, 1.0);
  }

  @override
  Widget build(BuildContext context) {
    final height = _pressed ? widget.pressedHeight : widget.restHeight;
    return GestureDetector(
      behavior: HitTestBehavior.opaque,
      onTapDown: (details) {
        final box = context.findRenderObject() as RenderBox?;
        if (box == null) return;
        setState(() => _pressed = true);
        widget.onChanged(
          _fractionFor(box.globalToLocal(details.globalPosition), box.size.width),
        );
      },
      onTapUp: (_) {
        setState(() => _pressed = false);
        widget.onChangeEnd?.call(widget.value);
      },
      onTapCancel: () => setState(() => _pressed = false),
      onHorizontalDragStart: (details) {
        final box = context.findRenderObject() as RenderBox?;
        if (box == null) return;
        setState(() => _pressed = true);
        widget.onChanged(
          _fractionFor(box.globalToLocal(details.globalPosition), box.size.width),
        );
      },
      onHorizontalDragUpdate: (details) {
        final box = context.findRenderObject() as RenderBox?;
        if (box == null) return;
        widget.onChanged(
          _fractionFor(box.globalToLocal(details.globalPosition), box.size.width),
        );
      },
      onHorizontalDragEnd: (_) {
        setState(() => _pressed = false);
        widget.onChangeEnd?.call(widget.value);
      },
      onHorizontalDragCancel: () => setState(() => _pressed = false),
      child: SizedBox(
        // Zona táctil: altura de la barra + 22 dp.
        height: widget.pressedHeight + 22,
        child: Center(
          child: AnimatedContainer(
            duration: const Duration(milliseconds: 150),
            height: height,
            decoration: BoxDecoration(
              borderRadius: BorderRadius.circular(height / 2),
            ),
            child: CustomPaint(
              painter: _ThinSliderPainter(fraction: widget.value.clamp(0.0, 1.0)),
              size: Size.infinite,
            ),
          ),
        ),
      ),
    );
  }
}

class _ThinSliderPainter extends CustomPainter {
  _ThinSliderPainter({required this.fraction});

  final double fraction;

  @override
  void paint(Canvas canvas, Size size) {
    final radius = Radius.circular(size.height / 2);
    canvas.drawRRect(
      RRect.fromRectAndRadius(
        Offset.zero & size,
        radius,
      ),
      Paint()..color = Colors.white.withValues(alpha: 0.26),
    );
    if (fraction > 0) {
      canvas.drawRRect(
        RRect.fromRectAndRadius(
          Rect.fromLTWH(0, 0, size.width * fraction, size.height),
          radius,
        ),
        Paint()..color = Colors.white.withValues(alpha: 0.92),
      );
    }
  }

  @override
  bool shouldRepaint(_ThinSliderPainter oldDelegate) =>
      oldDelegate.fraction != fraction;
}
