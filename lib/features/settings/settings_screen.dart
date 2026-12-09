import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/providers/providers.dart';
import '../../widgets/mornye_chrome.dart';
import '../../widgets/mornye_sheet.dart';
import '../update/update_controller.dart';

/// Ajustes: vidrio, descargas por defecto, acerca de / licencias.
///
/// El modo de vidrio (FULL / FROST / OFF) es el mismo de Kotlin. La
/// sección "ACERCA DE" lleva la atribución de Mornye (LGPL-3.0-only,
/// Copyright 2026 zarzet) igual que en la versión Kotlin.
///
/// Los ajustes ya NO son una pestaña de la barra inferior: se abren con
/// el icono de personita del encabezado del inicio, en una hoja
/// deslizante estilo Mornye (la misma hoja de "A continuación"). El
/// contenido vive en [SettingsContent] para que la hoja y esta pantalla
/// lo compartan sin duplicarlo.
class SettingsScreen extends StatelessWidget {
  const SettingsScreen({super.key});

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('Ajustes')),
      body: const SettingsContent(),
    );
  }
}

/// Hoja de ajustes del icono de personita: el mismo contenido de
/// [SettingsContent] dentro de la hoja de vidrio de Mornye
/// (`showMornyeSheet`, entrada slow 500 ms / salida fast 250 ms), con
/// tirador y título como la hoja de "A continuación".
class SettingsSheet extends ConsumerWidget {
  const SettingsSheet({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    return SizedBox(
      height: MediaQuery.sizeOf(context).height * 0.78,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          const MornyeSheetHandle(),
          const SizedBox(height: 12),
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 20),
            child: Text(
              'Ajustes',
              style: Theme.of(context).textTheme.titleLarge,
            ),
          ),
          const SizedBox(height: 8),
          const Expanded(child: SettingsContent()),
        ],
      ),
    );
  }
}

/// Contenido de ajustes reutilizable: lo envuelve la pantalla
/// [SettingsScreen] y la hoja [SettingsSheet].
///
/// Incluye el chequeo de actualizaciones ("Buscar actualizaciones"):
/// la hoja de versión nueva la muestra el shell cuando hay una, y aquí
/// se ve el estado (al día o error) con su SnackBar.
class SettingsContent extends ConsumerWidget {
  const SettingsContent({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final glassMode = ref.watch(glassModeProvider);
    final updateState = ref.watch(updateControllerProvider);
    final theme = Theme.of(context);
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
    return ListView(
      children: <Widget>[
        ListTile(
          title: const Text('Buscar actualizaciones'),
          subtitle: Text(installedLabel),
          trailing: checking
              ? const SizedBox(
                  width: 24,
                  height: 24,
                  child: CircularProgressIndicator(strokeWidth: 2),
                )
              : const Icon(Icons.system_update),
          onTap: checking
              ? null
              : () => ref
                    .read(updateControllerProvider.notifier)
                    .checkUpdate(manual: true),
        ),
        const Divider(),
        ListTile(
          title: const Text('Vidrio líquido'),
          subtitle: const Text('Encendido con FULL o FROST; apagado es OFF.'),
          // Switch iOS 27 de BitChord (Ios27Switch): encendido =
          // vidrio activo (FULL o FROST); apagarlo pone OFF.
          trailing: Ios27Switch(
            value: glassMode != GlassMode.off,
            onChanged: (on) {
              ref
                  .read(glassModeProvider.notifier)
                  .set(on ? GlassMode.full : GlassMode.off);
            },
          ),
        ),
        const Divider(),
        ListTile(
          title: const Text('Modo de vidrio'),
          subtitle: const Text(
            'FULL: vidrio líquido completo. FROST: solo escarcha. '
            'OFF: sin vidrio.',
          ),
        ),
        RadioGroup<GlassMode>(
          groupValue: glassMode,
          onChanged: (value) {
            if (value != null) {
              ref.read(glassModeProvider.notifier).set(value);
            }
          },
          child: Column(
            children: <Widget>[
              RadioListTile<GlassMode>(
                title: const Text('FULL'),
                value: GlassMode.full,
              ),
              RadioListTile<GlassMode>(
                title: const Text('FROST'),
                value: GlassMode.frost,
              ),
              RadioListTile<GlassMode>(
                title: const Text('OFF'),
                value: GlassMode.off,
              ),
            ],
          ),
        ),
        const Divider(),
        ListTile(
          title: const Text('ACERCA DE'),
          subtitle: Text(
            'PocoyiTUBE Music ${updateState.installedVersionName ?? '2.0.0'} (Flutter)\n'
            'App ID: djfaraon.pocoyitube.music\n'
            'Licencia: GPL-3.0\n\n'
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
