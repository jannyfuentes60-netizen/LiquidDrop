import 'dart:async';

import 'package:flutter/cupertino.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../widgets/mornye_chrome.dart';
import '../../widgets/mornye_sheet.dart';
import 'update_controller.dart';

/// UI de actualización dentro de la app: hoja opcional + pantalla forzada.
///
/// Vidrio Mornye (`MornyeGlassPanel.overlay`) y botones pastilla estilo
/// iOS 27 (52 de alto, radio completo, semibold 17). Nada de diálogos
/// Material genéricos: la hoja usa `showMornyeSheet` como el resto de la
/// app y la pantalla forzada es a pantalla completa, sin forma de
/// cerrarla (PopScope canPop: false).

/// Botón primario estilo iOS 27: pastilla rellena con el acento del tema.
class _UpdatePrimaryButton extends StatelessWidget {
  const _UpdatePrimaryButton({required this.label, required this.onPressed});

  final String label;
  final VoidCallback? onPressed;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return SizedBox(
      width: double.infinity,
      height: 52,
      child: FilledButton(
        onPressed: onPressed,
        style: FilledButton.styleFrom(
          backgroundColor: theme.colorScheme.primary,
          foregroundColor: theme.colorScheme.onPrimary,
          disabledBackgroundColor: theme.colorScheme.primary.withValues(
            alpha: 0.4,
          ),
          shape: const StadiumBorder(),
          textStyle: const TextStyle(
            fontSize: 17,
            fontWeight: FontWeight.w600,
          ),
        ),
        child: Text(label),
      ),
    );
  }
}

/// Botón secundario estilo iOS: texto con el acento, sin relleno.
class _UpdateGhostButton extends StatelessWidget {
  const _UpdateGhostButton({required this.label, required this.onPressed});

  final String label;
  final VoidCallback? onPressed;

  @override
  Widget build(BuildContext context) {
    return SizedBox(
      width: double.infinity,
      height: 48,
      child: TextButton(
        onPressed: onPressed,
        style: TextButton.styleFrom(
          foregroundColor: Theme.of(context).colorScheme.primary,
          textStyle: const TextStyle(
            fontSize: 17,
            fontWeight: FontWeight.w600,
          ),
        ),
        child: Text(label),
      ),
    );
  }
}

/// Contenido de la hoja de actualización opcional (la hoja de vidrio la
/// pone `showMornyeSheet`). Muestra progreso mientras descarga y
/// reintento si la descarga falla.
class UpdateAvailableSheet extends ConsumerWidget {
  const UpdateAvailableSheet({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final state = ref.watch(updateControllerProvider);
    final notifier = ref.read(updateControllerProvider.notifier);
    final theme = Theme.of(context);
    final info = state.info;
    final downloading = state.status == UpdateStatus.downloading;
    final failed = state.status == UpdateStatus.downloadFailed;
    final permissionNeeded =
        state.status == UpdateStatus.permissionNeeded;
    return Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        const MornyeSheetHandle(),
        const SizedBox(height: 12),
        Row(
          children: <Widget>[
            Icon(
              CupertinoIcons.arrow_down_circle_fill,
              size: 28,
              color: theme.colorScheme.primary,
            ),
            const SizedBox(width: 10),
            Expanded(
              child: Text(
                'Actualización disponible',
                style: theme.textTheme.titleLarge?.copyWith(
                  fontWeight: FontWeight.w700,
                ),
              ),
            ),
          ],
        ),
        const SizedBox(height: 8),
        if (info != null)
          Text(
            'Versión ${info.versionName} ya está lista.',
            style: theme.textTheme.bodyLarge,
          ),
        if (info != null && info.notes.isNotEmpty) ...<Widget>[
          const SizedBox(height: 8),
          Text(
            info.notes,
            style: theme.textTheme.bodyMedium?.copyWith(
              color: theme.colorScheme.onSurfaceVariant,
            ),
          ),
        ],
        const SizedBox(height: 16),
        if (downloading) ...<Widget>[
          LinearProgressIndicator(
            value: state.progress > 0 ? state.progress : null,
            borderRadius: BorderRadius.circular(4),
          ),
          const SizedBox(height: 8),
          Text(
            'Descargando… ${(state.progress * 100).round()}%',
            style: theme.textTheme.bodyMedium?.copyWith(
              color: theme.colorScheme.onSurfaceVariant,
            ),
          ),
        ] else if (failed) ...<Widget>[
          Text(
            state.error ?? 'Falló la descarga.',
            style: theme.textTheme.bodyMedium?.copyWith(
              color: theme.colorScheme.error,
            ),
          ),
          const SizedBox(height: 12),
          _UpdatePrimaryButton(
            label: 'Reintentar',
            onPressed: notifier.startDownload,
          ),
          const SizedBox(height: 4),
          _UpdateGhostButton(
            label: 'Más tarde',
            onPressed: () {
              unawaited(notifier.dismissOptional());
              Navigator.of(context).pop();
            },
          ),
        ] else if (permissionNeeded) ...<Widget>[
          Text(
            'Para instalar, permite "Instalar apps desconocidas" para '
            'PocoyiTUBE Music en Ajustes del sistema.',
            style: theme.textTheme.bodyMedium,
          ),
          const SizedBox(height: 12),
          _UpdatePrimaryButton(
            label: 'Abrir Ajustes',
            onPressed: notifier.openInstallSettings,
          ),
          const SizedBox(height: 4),
          _UpdateGhostButton(
            label: 'Actualizar',
            onPressed: notifier.startDownload,
          ),
        ] else ...<Widget>[
          _UpdatePrimaryButton(
            label: 'Actualizar',
            onPressed: notifier.startDownload,
          ),
          const SizedBox(height: 4),
          _UpdateGhostButton(
            label: 'Más tarde',
            onPressed: () {
              unawaited(notifier.dismissOptional());
              Navigator.of(context).pop();
            },
          ),
        ],
        const SizedBox(height: 8),
      ],
    );
  }
}

/// Pantalla de bloqueo de actualización obligatoria: a pantalla completa,
/// sin forma de cerrarla ni usar la app, solo Actualizar (con progreso y
/// reintento). Se muestra encima de todo desde `PocoyiTubeApp` cuando el
/// estado de actualización es forzado.
class ForcedUpdateScreen extends ConsumerWidget {
  const ForcedUpdateScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final state = ref.watch(updateControllerProvider);
    final notifier = ref.read(updateControllerProvider.notifier);
    final theme = Theme.of(context);
    final info = state.info;
    final downloading = state.status == UpdateStatus.downloading;
    final failed = state.status == UpdateStatus.downloadFailed;
    final permissionNeeded =
        state.status == UpdateStatus.permissionNeeded;
    return PopScope(
      canPop: false,
      child: Scaffold(
        body: Container(
          color: theme.scaffoldBackgroundColor,
          child: SafeArea(
            child: Center(
              child: SingleChildScrollView(
                padding: const EdgeInsets.all(20),
                child: MornyeGlassPanel.overlay(
                  radius: 32,
                  child: Padding(
                    padding: const EdgeInsets.fromLTRB(24, 28, 24, 24),
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: <Widget>[
                        Icon(
                          CupertinoIcons.arrow_down_circle_fill,
                          size: 56,
                          color: theme.colorScheme.primary,
                        ),
                        const SizedBox(height: 16),
                        Text(
                          'Actualización obligatoria',
                          textAlign: TextAlign.center,
                          style: theme.textTheme.titleLarge?.copyWith(
                            fontWeight: FontWeight.w700,
                          ),
                        ),
                        const SizedBox(height: 8),
                        Text(
                          'Tu versión ya es muy vieja. Tienes que '
                          'actualizar para seguir usando PocoyiTUBE Music.',
                          textAlign: TextAlign.center,
                          style: theme.textTheme.bodyMedium?.copyWith(
                            color: theme.colorScheme.onSurfaceVariant,
                          ),
                        ),
                        if (info != null) ...<Widget>[
                          const SizedBox(height: 16),
                          Text(
                            'Versión ${info.versionName}',
                            textAlign: TextAlign.center,
                            style: theme.textTheme.bodyLarge?.copyWith(
                              fontWeight: FontWeight.w600,
                            ),
                          ),
                          if (info.notes.isNotEmpty) ...<Widget>[
                            const SizedBox(height: 8),
                            Text(
                              info.notes,
                              textAlign: TextAlign.center,
                              style: theme.textTheme.bodyMedium?.copyWith(
                                color:
                                    theme.colorScheme.onSurfaceVariant,
                              ),
                            ),
                          ],
                        ],
                        const SizedBox(height: 24),
                        if (downloading) ...<Widget>[
                          LinearProgressIndicator(
                            value: state.progress > 0
                                ? state.progress
                                : null,
                            borderRadius: BorderRadius.circular(4),
                          ),
                          const SizedBox(height: 8),
                          Text(
                            'Descargando… '
                            '${(state.progress * 100).round()}%',
                            style: theme.textTheme.bodyMedium?.copyWith(
                              color:
                                  theme.colorScheme.onSurfaceVariant,
                            ),
                          ),
                        ] else if (failed) ...<Widget>[
                          Text(
                            state.error ?? 'Falló la descarga.',
                            textAlign: TextAlign.center,
                            style: theme.textTheme.bodyMedium?.copyWith(
                              color: theme.colorScheme.error,
                            ),
                          ),
                          const SizedBox(height: 16),
                          _UpdatePrimaryButton(
                            label: 'Reintentar',
                            onPressed: notifier.startDownload,
                          ),
                        ] else if (permissionNeeded) ...<Widget>[
                          Text(
                            'Para instalar, permite "Instalar apps '
                            'desconocidas" para PocoyiTUBE Music en '
                            'Ajustes del sistema. Después vuelve aquí y '
                            'toca Actualizar.',
                            textAlign: TextAlign.center,
                            style: theme.textTheme.bodyMedium,
                          ),
                          const SizedBox(height: 16),
                          _UpdatePrimaryButton(
                            label: 'Abrir Ajustes',
                            onPressed: notifier.openInstallSettings,
                          ),
                          const SizedBox(height: 8),
                          _UpdatePrimaryButton(
                            label: 'Actualizar',
                            onPressed: notifier.startDownload,
                          ),
                        ] else ...<Widget>[
                          _UpdatePrimaryButton(
                            label: 'Actualizar',
                            onPressed: notifier.startDownload,
                          ),
                        ],
                      ],
                    ),
                  ),
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}
