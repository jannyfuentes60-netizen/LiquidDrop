import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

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
            // 90 fps: una hoja es una superficie grande; el lente
            // cuesta por píxel en cada frame. Mornye usa `refracts:
            // false` en sus hojas (`app_bottom_sheet.dart:544`): blur
            // de fondo sin refracción.
            child: MornyeGlass.navigation(
              radius: 32,
              refracts: false,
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
          position: Tween<Offset>(
            begin: const Offset(0, 1),
            end: Offset.zero,
          ).animate(curved),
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
          color: Theme.of(context).colorScheme.onSurface.withValues(alpha: 0.3),
          borderRadius: BorderRadius.circular(2),
        ),
      ),
    );
  }
}

/// Fila de menú estilo Mornye/iOS 27 (fase 3.3, estándar de calidad
/// de menús: `mornye_context_menu.dart` denso + `MornyePlayerActionsSheet`).
///
/// 44 dp de alto, icono 21 dp en columna de 28 dp, gap 10 dp,
/// etiqueta 17 sp (letterSpacing −0.3), seleccionada en primary
/// w600, subtítulo tenue a la derecha. Cada acción tiene su press
/// (splash blanco 0.10) y su háptico ligero: nada de menús genéricos
/// de Flutter (PopupMenuButton, AlertDialog) dentro del reproductor.
class MornyeMenuRow extends StatelessWidget {
  const MornyeMenuRow({
    super.key,
    required this.icon,
    required this.label,
    this.subtitle,
    this.selected = false,
    required this.onTap,
  });

  final IconData icon;
  final String label;
  final String? subtitle;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final color = selected ? theme.colorScheme.primary : Colors.white;
    return Material(
      color: Colors.transparent,
      child: InkWell(
        borderRadius: BorderRadius.circular(14),
        splashColor: Colors.white.withValues(alpha: 0.10),
        onTap: () {
          HapticFeedback.lightImpact();
          onTap();
        },
        child: SizedBox(
          height: 44,
          child: Row(
            children: <Widget>[
              SizedBox(
                width: 28,
                child: Center(child: Icon(icon, size: 21, color: color)),
              ),
              const SizedBox(width: 10),
              Expanded(
                child: Text(
                  label,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: TextStyle(
                    fontSize: 17,
                    height: 21 / 17,
                    letterSpacing: -0.3,
                    color: color,
                    fontWeight: selected ? FontWeight.w600 : FontWeight.w400,
                  ),
                ),
              ),
              if (subtitle != null)
                Text(
                  subtitle!,
                  style: theme.textTheme.bodySmall?.copyWith(
                    color: Colors.white.withValues(alpha: 0.55),
                  ),
                ),
              const SizedBox(width: 12),
            ],
          ),
        ),
      ),
    );
  }
}
