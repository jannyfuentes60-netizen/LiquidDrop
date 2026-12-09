import 'package:flutter/material.dart';

import '../core/theme/mornye_motion.dart';
import 'mornye_chrome.dart';

/// Hoja inferior estilo Mornye (`showAppBottomSheet`).
///
/// Entra con **slow 500 ms** y sale con **fast 250 ms**
/// (`surfaceEntrance` de Mornye). `showGeneralDialog` no acepta
/// duración de salida distinta, así que la hoja es un `PageRouteBuilder`
/// propio (que sí tiene `reverseTransitionDuration`). La curva es
/// easeOut (un spring críticamente amortiguado se ve igual); Flutter no
/// deja inyectar una SpringSimulation en el controlador que maneja el
/// navegador.
Future<T?> showMornyeSheet<T>(
  BuildContext context, {
  required Widget child,
  bool glassEnabled = true,
}) {
  return Navigator.of(context).push<T>(
    PageRouteBuilder<T>(
      opaque: false,
      barrierDismissible: true,
      barrierColor: Colors.black54,
      barrierLabel: 'Cerrar',
      transitionDuration: MornyeMotion.sheetEnter,
      reverseTransitionDuration: MornyeMotion.sheetExit,
      pageBuilder: (context, animation, secondaryAnimation) {
        return Align(
          alignment: Alignment.bottomCenter,
          child: Padding(
            padding: const EdgeInsets.fromLTRB(12, 0, 12, 12),
            child: MornyeGlass.navigation(
              radius: 32,
              blurEnabled: glassEnabled,
              child: Material(
                color: Colors.transparent,
                child: SafeArea(
                  top: false,
                  child: Padding(
                    padding: const EdgeInsets.fromLTRB(8, 8, 8, 8),
                    child: child,
                  ),
                ),
              ),
            ),
          ),
        );
      },
      transitionsBuilder: (context, animation, secondaryAnimation, child) {
        final curved = CurvedAnimation(
          parent: animation,
          curve: Curves.easeOutCubic,
          reverseCurve: Curves.easeIn,
        );
        return SlideTransition(
          position:
              Tween<Offset>(begin: const Offset(0, 1), end: Offset.zero)
                  .animate(curved),
          child: FadeTransition(opacity: curved, child: child),
        );
      },
    ),
  );
}

/// Tirador superior de las hojas (la barrita de arrastre).
class MornyeSheetHandle extends StatelessWidget {
  const MornyeSheetHandle({super.key});

  @override
  Widget build(BuildContext context) {
    return Center(
      child: Container(
        width: 36,
        height: 4,
        decoration: BoxDecoration(
          color: Theme.of(context).colorScheme.onSurface.withValues(
            alpha: 0.3,
          ),
          borderRadius: BorderRadius.circular(2),
        ),
      ),
    );
  }
}
