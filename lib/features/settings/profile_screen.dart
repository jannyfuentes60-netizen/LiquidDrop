import 'package:flutter/cupertino.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/models/media.dart';
import '../../core/providers/providers.dart';
import '../../widgets/mornye_sheet.dart';
import 'appearance_screen.dart';

/// Perfil (fase 3.4): nombre + estadísticas REALES.
///
/// Mornye (`lib/screens/settings/profile_settings_page.dart` +
/// `profile_sections.dart` + `providers/profile_overview_provider.dart`)
/// muestra tiempo de escucha, rolas, artistas, racha, gustos, décadas,
/// calidad, colección, hábitos (gráfica lun–dom), día favorito,
/// artistas destacados y top álbumes — TODO derivado del historial de
/// reproducción.
///
/// En Flutter NO hay historial (ni provider ni canal del host que lo
/// traiga; el host sí guarda `recently_played_v1` en DataStore pero sin
/// canal para leerlo), así que NINGUNA de esas secciones se muestra ni
/// se inventa. Lo que sí hay, y es lo que muestra esta pantalla:
/// - Nombre para mostrar (lo escribe el usuario, se guarda en el
///   dispositivo, `profileNameProvider`).
/// - Conteos de descargas reales (`downloadsProvider`): descargadas,
///   artistas distintos y en curso.
/// - Últimas descargas completadas (título, artista, portada; tocar
///   suena el archivo local, como en "Añadidos recientemente").
///
/// Pendiente (fase futura): exponer el historial del host (canal
/// `getRecentlyPlayed` + `getSearchHistory`) y entonces añadir tiempo
/// de escucha, hábitos, día favorito, top artistas y top álbumes. La
/// foto de perfil tampoco se puede cambiar todavía (no hay selector
/// de imágenes en la app).
class ProfileScreen extends ConsumerStatefulWidget {
  const ProfileScreen({super.key});

  @override
  ConsumerState<ProfileScreen> createState() => _ProfileScreenState();
}

class _ProfileScreenState extends ConsumerState<ProfileScreen> {
  final TextEditingController _nameController = TextEditingController();
  final FocusNode _nameFocus = FocusNode();

  @override
  void initState() {
    super.initState();
    // Al salir del campo se guarda el nombre.
    _nameFocus.addListener(() {
      if (!_nameFocus.hasFocus) {
        ref.read(profileNameProvider.notifier).set(_nameController.text);
      }
    });
  }

  @override
  void dispose() {
    _nameController.dispose();
    _nameFocus.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final name = ref.watch(profileNameProvider);
    // Sincroniza el campo cuando llega el nombre guardado (o cambia
    // fuera); mientras se escribe no se toca.
    if (!_nameFocus.hasFocus && _nameController.text != name) {
      _nameController.text = name;
    }
    final accent = mornyeAccentColor(
      ref.watch(appearanceSettingsProvider).accent,
      context,
    );
    final downloadsAsync = ref.watch(downloadsProvider);
    final downloads = downloadsAsync.value ?? const <DownloadEntity>[];
    final completed = downloads.where((d) => d.status == 'COMPLETED').toList();
    final inProgress = downloads
        .where((d) => d.status == 'DOWNLOADING' || d.status == 'QUEUED')
        .toList();
    final artists = completed.map((d) => d.channel).toSet().length;
    return Scaffold(
      body: CustomScrollView(
        slivers: <Widget>[
          // Encabezado (fase 3.6): sin el cuadro del top — Mornye no
          // usa `SliverAppBar.large` en sus páginas de ajustes: la
          // página dentro de una hoja usa `MornyePageSheetHeader`
          // (botón redondo de vidrio + título centrado 17 w600).
          const SliverToBoxAdapter(
            child: MornyeSheetPageHeader(title: 'Perfil'),
          ),
          SliverToBoxAdapter(
            child: Padding(
              padding: const EdgeInsets.fromLTRB(20, 8, 20, 24),
              child: Row(
                children: <Widget>[
                  Container(
                    width: 72,
                    height: 72,
                    decoration: BoxDecoration(
                      color: accent,
                      shape: BoxShape.circle,
                    ),
                    alignment: Alignment.center,
                    child: const Icon(
                      CupertinoIcons.person,
                      size: 36,
                      color: Colors.white,
                    ),
                  ),
                  const SizedBox(width: 16),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: <Widget>[
                        Text(
                          name.isEmpty ? 'Sin nombre' : name,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: theme.textTheme.titleLarge?.copyWith(
                            fontWeight: FontWeight.w700,
                          ),
                        ),
                        const SizedBox(height: 2),
                        Text(
                          completed.isEmpty
                              ? 'Aún no hay descargas'
                              : '${completed.length} '
                                    '${completed.length == 1 ? 'descarga' : 'descargas'}',
                          style: theme.textTheme.bodyMedium?.copyWith(
                            color: scheme.onSurfaceVariant,
                          ),
                        ),
                      ],
                    ),
                  ),
                ],
              ),
            ),
          ),
          SliverToBoxAdapter(
            child: Padding(
              padding: const EdgeInsets.symmetric(horizontal: 16),
              child: Material(
                color: scheme.surfaceContainer,
                borderRadius: BorderRadius.circular(16),
                clipBehavior: Clip.antiAlias,
                child: Padding(
                  padding: const EdgeInsets.fromLTRB(16, 4, 16, 4),
                  child: TextField(
                    controller: _nameController,
                    focusNode: _nameFocus,
                    textInputAction: TextInputAction.done,
                    textCapitalization: TextCapitalization.words,
                    onSubmitted: (_) {
                      ref
                          .read(profileNameProvider.notifier)
                          .set(_nameController.text);
                      _nameFocus.unfocus();
                    },
                    onTapOutside: (_) => _nameFocus.unfocus(),
                    decoration: InputDecoration(
                      labelText: 'Nombre',
                      hintText: 'Tu nombre',
                      border: InputBorder.none,
                      suffixIcon: IconButton(
                        icon: const Icon(CupertinoIcons.checkmark),
                        tooltip: 'Guardar',
                        onPressed: () {
                          HapticFeedback.selectionClick();
                          ref
                              .read(profileNameProvider.notifier)
                              .set(_nameController.text);
                          _nameFocus.unfocus();
                        },
                      ),
                    ),
                  ),
                ),
              ),
            ),
          ),
          const SliverToBoxAdapter(
            child: _ProfileSectionHeader(title: 'Tu colección'),
          ),
          SliverToBoxAdapter(
            child: Padding(
              padding: const EdgeInsets.symmetric(horizontal: 16),
              child: Material(
                color: scheme.surfaceContainer,
                borderRadius: BorderRadius.circular(16),
                clipBehavior: Clip.antiAlias,
                child: Padding(
                  padding: const EdgeInsets.symmetric(vertical: 16),
                  child: Row(
                    children: <Widget>[
                      _StatCell(
                        value: '${completed.length}',
                        label: 'Descargadas',
                      ),
                      _StatCell(value: '$artists', label: 'Artistas'),
                      _StatCell(
                        value: '${inProgress.length}',
                        label: 'En curso',
                      ),
                    ],
                  ),
                ),
              ),
            ),
          ),
          if (completed.isNotEmpty) ...<Widget>[
            const SliverToBoxAdapter(
              child: _ProfileSectionHeader(title: 'Descargas recientes'),
            ),
            SliverList(
              delegate: SliverChildBuilderDelegate((context, index) {
                final item = completed[index];
                return _RecentDownloadRow(
                  download: item,
                  onTap: () => _playLocal(ref, item),
                );
              }, childCount: completed.take(5).length),
            ),
          ],
          SliverToBoxAdapter(
            child: Padding(
              padding: const EdgeInsets.fromLTRB(20, 24, 20, 32),
              child: Text(
                'Las estadísticas de escucha — tiempo total, racha, '
                'hábitos por día, día favorito, artistas destacados y '
                'top álbumes — necesitan el historial de reproducción '
                'del host, que aún no tiene canal en Flutter. Tampoco '
                'se puede cambiar la foto de perfil todavía.',
                style: theme.textTheme.bodySmall?.copyWith(
                  color: scheme.onSurfaceVariant,
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }

  void _playLocal(WidgetRef ref, DownloadEntity download) {
    if (download.filePath == null || download.filePath!.isEmpty) return;
    HapticFeedback.selectionClick();
    ref
        .read(hostChannelProvider)
        .playStream(
          MediaItem(
            id: 'local:${download.id}',
            title: download.title,
            channel: download.channel,
            thumbnailUrl: download.thumbnailUrl,
            webpageUrl: download.filePath,
            isLocal: true,
          ),
        );
  }
}

/// Encabezado de sección (`titleMedium` w600, como en el inicio).
class _ProfileSectionHeader extends StatelessWidget {
  const _ProfileSectionHeader({required this.title});

  final String title;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.fromLTRB(20, 24, 20, 12),
      child: Semantics(
        header: true,
        child: Text(
          title,
          style: theme.textTheme.titleMedium?.copyWith(
            color: theme.colorScheme.onSurface,
            fontWeight: FontWeight.w600,
          ),
        ),
      ),
    );
  }
}

/// Una cifra de la colección: número grande + etiqueta tenue.
class _StatCell extends StatelessWidget {
  const _StatCell({required this.value, required this.label});

  final String value;
  final String label;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Expanded(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          Text(
            value,
            style: theme.textTheme.titleLarge?.copyWith(
              fontWeight: FontWeight.w700,
            ),
          ),
          const SizedBox(height: 2),
          Text(
            label,
            style: theme.textTheme.bodySmall?.copyWith(
              color: theme.colorScheme.onSurfaceVariant,
            ),
          ),
        ],
      ),
    );
  }
}

/// Una descarga completada: portada 48 radio 8, título 16, artista 14.
class _RecentDownloadRow extends StatelessWidget {
  const _RecentDownloadRow({required this.download, required this.onTap});

  final DownloadEntity download;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return ListTile(
      contentPadding: const EdgeInsets.symmetric(horizontal: 20, vertical: 4),
      leading: RepaintBoundary(
        child: ClipRRect(
          borderRadius: BorderRadius.circular(8),
          child: Container(
            width: 48,
            height: 48,
            color: theme.colorScheme.surfaceContainerHigh,
            child: download.thumbnailUrl != null
                ? Image.network(download.thumbnailUrl!, fit: BoxFit.cover)
                : const Icon(CupertinoIcons.music_note),
          ),
        ),
      ),
      title: Text(
        download.title,
        maxLines: 1,
        overflow: TextOverflow.ellipsis,
        style: const TextStyle(fontSize: 16),
      ),
      subtitle: Text(
        download.channel,
        maxLines: 1,
        overflow: TextOverflow.ellipsis,
        style: TextStyle(
          fontSize: 14,
          color: theme.colorScheme.onSurfaceVariant,
        ),
      ),
      onTap: onTap,
    );
  }
}
