import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../core/theme/mornye_motion.dart';
import 'mornye_chrome.dart';

/// Hoja inferior estilo Mornye (`showAppBottomSheet`).
///
/// Mornye real usa `showModalBottomSheet` con `enableDrag: true` y
/// `sheetAnimationStyle = surfaceEntrance` (entrada slow 500 ms,
/// salida fast 250 ms — `app_bottom_sheet.dart:524`): el arrastre
/// sigue el dedo y al soltar con velocidad cierra la hoja. El
/// `PageRouteBuilder` propio anterior no tenía arrastre: la hoja solo
/// se cerraba con la X o tocando la barrera.
///
/// `isScrollControlled: true` para que el contenido con altura propia
/// (hojas con `SizedBox` de altura fija + `Expanded` dentro, como
/// Ajustes o A continuación) siga funcionando igual que antes: la
/// hoja recibe como máximo la altura de la pantalla. `useSafeArea:
/// false` conserva el `SafeArea` interno. El tirador NO va aquí: cada
/// llamador trae su propio `MornyeSheetHandle` (salvo
/// `showUpNextSheet`, que aún no tiene — pendiente fuera de este
/// frente).
Future<T?> showMornyeSheet<T>(
  BuildContext context, {
  required Widget child,
  bool glassEnabled = true,
}) {
  return showModalBottomSheet<T>(
    context: context,
    enableDrag: true,
    isScrollControlled: true,
    isDismissible: true,
    useSafeArea: false,
    backgroundColor: Colors.transparent,
    barrierColor: Colors.black54,
    barrierLabel: 'Cerrar',
    sheetAnimationStyle: AnimationStyle(
      duration: MornyeMotion.sheetEnter,
      reverseDuration: MornyeMotion.sheetExit,
      curve: Curves.easeOutCubic,
      reverseCurve: Curves.easeIn,
    ),
    builder: (context) {
      return Padding(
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
      );
    },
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
