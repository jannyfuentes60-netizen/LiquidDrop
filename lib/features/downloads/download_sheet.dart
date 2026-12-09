import 'package:flutter/cupertino.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/models/media.dart';
import '../../core/providers/providers.dart';
import '../../widgets/mornye_sheet.dart';

/// Hoja de descarga estilo Mornye (`DownloadServicePicker`,
/// `download_service_picker.dart` en el clon de Mornye).
///
/// Diseño copiado del video de Mornye original (fotograma de
/// "Descargar Desde"):
/// - Cabecera con portada 56 radio 8, "N pista(s)" en negrita y el
///   título debajo.
/// - Sección "Descargar Desde" con chips de proveedores.
/// - Sección "Seleccionar Calidad" con filas (icono 22, título w600,
///   subtítulo tenue, chevron) separadas por divisores con indent 52.
/// - Entra con el spring de hoja de Mornye (slow 500 ms, sale en
///   250 ms) vía [showMornyeSheet].
///
/// COPIA EL DISEÑO, NO LOS PROVEEDORES: Mornye muestra Amazon, Apple
/// Music, Beatport, Deezer, Jellyfin, Qobuz, SoundCloud, Tidal y
/// YouTube Music porque tiene sistema de extensiones. Nosotros NO
/// tenemos eso: la única fuente real es YouTube Music (vía yt-dlp en
/// el host), así que la hoja ofrece solo ese chip. No se inventa
/// ningún proveedor.
///
/// Calidades reales (mapeo 1:1 con `startDownload` del canal host y
/// con `AudioFormatOption` + `--audio-quality` de yt-dlp en Kotlin):
/// - Best Audio: OPUS a máxima calidad (`--audio-quality 0`).
///   Subtítulo literal de Mornye: "Opus/M4A audio direct from
///   YouTube". Sin tamaño: el tamaño real sale de los formatos de
///   yt-dlp, que Dart no recibe; se conoce al descargar.
/// - FLAC sin pérdida: 16-bit (el `DownloadConfig` del host usa 16
///   por defecto y el canal Dart no pasa la profundidad de bits;
///   24/32-bit quedan para la fase 4). Tamaño estimado con la fórmula
///   real de Kotlin (`estimateFlacSizeBytes`: 44.1 kHz, ~60% de
///   compresión) a partir de la duración.
/// - MP3 320 kbps: tamaño estimado duración × bitrate.
///
/// Los tamaños con "~" son estimados, no promesas: la fuente de
/// YouTube es con pérdida y el FLAC guarda eso tal cual.
///
/// El host Kotlin todavía NO implementa el método `startDownload`
/// (MainActivity no lo tiene en su `when`): la llamada devuelve null
/// y la hoja avisa honestamente en vez de fingir que la descarga
/// empezó. Cuando el host lo implemente, el mismo código funciona
/// sin cambios.
Future<void> showDownloadSheet(
  BuildContext context,
  WidgetRef ref, {
  required MediaItem track,
  List<MediaItem>? albumTracks,
  String? albumTitle,
}) {
  final tracks = albumTracks != null && albumTracks.isNotEmpty
      ? albumTracks
      : <MediaItem>[track];
  return showMornyeSheet<void>(
    context,
    glassEnabled: ref.read(glassActuallyEnabledProvider),
    child: _DownloadSheet(tracks: tracks, title: albumTitle ?? track.title),
  );
}

class _DownloadSheet extends ConsumerStatefulWidget {
  const _DownloadSheet({required this.tracks, required this.title});

  final List<MediaItem> tracks;
  final String title;

  @override
  ConsumerState<_DownloadSheet> createState() => _DownloadSheetState();
}

class _DownloadSheetState extends ConsumerState<_DownloadSheet> {
  bool _starting = false;

  int get _totalDurationMs =>
      widget.tracks.fold<int>(0, (sum, t) => sum + (t.durationMs ?? 0));

  String get _countLabel =>
      widget.tracks.length == 1 ? '1 pista' : '${widget.tracks.length} pistas';

  /// Tamaño estimado de un FLAC (fórmula real de Kotlin,
  /// `estimateFlacSizeBytes(durationSeconds, 16)` en MediaModels.kt:
  /// PCM 44.1 kHz estéreo a 16-bit comprimido a ~60%).
  String _flacSizeLabel() {
    if (_totalDurationMs <= 0) return '';
    final bytes = (_totalDurationMs / 1000) * 44100 * 2 * 2 * 0.6;
    return '~${_formatBytes(bytes)}';
  }

  /// Tamaño estimado de un audio con pérdida: duración × bitrate.
  String _lossySizeLabel(int kbps) {
    if (_totalDurationMs <= 0) return '';
    final bytes = (_totalDurationMs / 1000) * kbps * 1000 / 8;
    return '~${_formatBytes(bytes)}';
  }

  static String _formatBytes(double bytes) {
    if (bytes <= 0) return '';
    final mb = bytes / 1024 / 1024;
    if (mb >= 1) return '${mb.toStringAsFixed(1)} MB';
    final kb = bytes / 1024;
    return '${kb.toStringAsFixed(0)} KB';
  }

  Future<void> _select(String audioFormat, String audioBitrate) async {
    if (_starting) return;
    setState(() => _starting = true);
    final host = ref.read(hostChannelProvider);
    String? startedId;
    for (final track in widget.tracks) {
      final id = await host.startDownload(
        track,
        audioFormat: audioFormat,
        audioBitrate: audioBitrate,
      );
      startedId ??= id;
    }
    if (!mounted) return;
    // El messenger se captura ANTES del pop: tras cerrar la hoja el
    // contexto se desmonta y el snackbar ya no lo encontraría.
    final messenger = ScaffoldMessenger.of(context);
    Navigator.of(context).pop();
    messenger.showSnackBar(
      SnackBar(
        content: Text(
          startedId != null
              ? widget.tracks.length == 1
                    ? 'Descarga iniciada'
                    : 'Descarga iniciada (${widget.tracks.length} pistas)'
              : 'No se pudo iniciar la descarga: el motor de descargas '
                    'aún no está conectado (falta startDownload en el host).',
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final first = widget.tracks.first;
    final flacSize = _flacSizeLabel();
    final mp3Size = _lossySizeLabel(320);
    return SafeArea(
      top: false,
      child: SingleChildScrollView(
        physics: const ClampingScrollPhysics(),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            const MornyeSheetHandle(),
            const SizedBox(height: 8),
            _TrackInfoHeader(
              countLabel: _countLabel,
              title: widget.title,
              artistName: first.channel,
              coverUrl: first.thumbnailUrl,
            ),
            Divider(
              height: 1,
              color: theme.colorScheme.outlineVariant.withValues(alpha: 0.5),
            ),
            Padding(
              padding: const EdgeInsets.fromLTRB(24, 16, 24, 8),
              child: Text(
                'Descargar Desde',
                style: theme.textTheme.titleMedium?.copyWith(
                  fontWeight: FontWeight.bold,
                ),
              ),
            ),
            const Padding(
              padding: EdgeInsets.symmetric(horizontal: 20),
              child: Wrap(
                spacing: 8,
                runSpacing: 8,
                children: <Widget>[
                  // Única fuente real: YouTube Music (vía yt-dlp).
                  // Mornye muestra más proveedores porque tiene
                  // extensiones; aquí no existen y no se inventan.
                  _ServiceChip(label: 'YouTube Music', isSelected: true),
                ],
              ),
            ),
            Padding(
              padding: const EdgeInsets.fromLTRB(24, 24, 24, 12),
              child: Text(
                'Seleccionar Calidad',
                style: theme.textTheme.titleMedium?.copyWith(
                  fontWeight: FontWeight.bold,
                ),
              ),
            ),
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 20),
              child: RepaintBoundary(
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  children: <Widget>[
                    _QualityOption(
                      title: 'Best Audio',
                      subtitle: 'Opus/M4A audio direct from YouTube',
                      icon: Icons.graphic_eq,
                      enabled: !_starting,
                      onTap: () => _select('OPUS', '320'),
                    ),
                    Divider(
                      height: 0.5,
                      indent: 52,
                      endIndent: 16,
                      color: theme.colorScheme.onSurface.withValues(
                        alpha: 0.12,
                      ),
                    ),
                    _QualityOption(
                      title: 'FLAC sin pérdida',
                      subtitle: flacSize.isEmpty
                          ? '16-bit · el tamaño se calcula al descargar'
                          : '16-bit · $flacSize estimado',
                      icon: Icons.music_note,
                      enabled: !_starting,
                      onTap: () => _select('FLAC', '320'),
                    ),
                    Divider(
                      height: 0.5,
                      indent: 52,
                      endIndent: 16,
                      color: theme.colorScheme.onSurface.withValues(
                        alpha: 0.12,
                      ),
                    ),
                    _QualityOption(
                      title: 'MP3 · 320 kbps',
                      subtitle: mp3Size.isEmpty
                          ? 'Compatible con todo'
                          : '$mp3Size estimado · compatible con todo',
                      icon: Icons.audiotrack,
                      enabled: !_starting,
                      onTap: () => _select('MP3', '320'),
                    ),
                  ],
                ),
              ),
            ),
            Padding(
              padding: const EdgeInsets.fromLTRB(24, 12, 24, 16),
              child: Text(
                'Los tamaños con ~ son estimados a partir de la duración. '
                'FLAC 24/32-bit llega cuando el canal del host pase la '
                'profundidad de bits (fase 4); hoy el host descarga FLAC '
                'a 16-bit.',
                style: theme.textTheme.bodySmall?.copyWith(
                  color: theme.colorScheme.onSurfaceVariant,
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

/// Cabecera de la hoja: portada 56 radio 8 + "N pista(s)" en negrita
/// + título (Mornye `_TrackInfoHeader`, `download_service_picker.dart`).
class _TrackInfoHeader extends StatelessWidget {
  const _TrackInfoHeader({
    required this.countLabel,
    required this.title,
    required this.artistName,
    required this.coverUrl,
  });

  final String countLabel;
  final String title;
  final String artistName;
  final String? coverUrl;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 12, 16, 12),
      child: Row(
        children: <Widget>[
          RepaintBoundary(
            child: ClipRRect(
              borderRadius: BorderRadius.circular(8),
              child: Container(
                width: 56,
                height: 56,
                color: theme.colorScheme.surfaceContainerHigh,
                child: coverUrl != null
                    ? Image.network(
                        coverUrl!,
                        fit: BoxFit.cover,
                        cacheWidth:
                            (56 * MediaQuery.devicePixelRatioOf(context))
                                .ceil(),
                        cacheHeight:
                            (56 * MediaQuery.devicePixelRatioOf(context))
                                .ceil(),
                        errorBuilder: (_, _, _) => Icon(
                          Icons.music_note,
                          color: theme.colorScheme.onSurfaceVariant,
                        ),
                      )
                    : Icon(
                        Icons.music_note,
                        color: theme.colorScheme.onSurfaceVariant,
                      ),
              ),
            ),
          ),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Text(
                  countLabel,
                  style: theme.textTheme.titleMedium?.copyWith(
                    fontWeight: FontWeight.w600,
                  ),
                ),
                const SizedBox(height: 2),
                Text(
                  title,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: theme.textTheme.bodyMedium?.copyWith(
                    color: theme.colorScheme.onSurfaceVariant,
                  ),
                ),
                if (artistName.isNotEmpty)
                  Text(
                    artistName,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: theme.textTheme.bodyMedium?.copyWith(
                      color: theme.colorScheme.onSurfaceVariant,
                    ),
                  ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

/// Chip de proveedor estilo Mornye (`_ServiceChip`): radio 24,
/// padding 16/12, seleccionado con fondo primary 0.14 + checkmark.
/// Aquí solo existe YouTube Music: el chip no es una elección, es
/// la fuente real que usa el host.
class _ServiceChip extends StatelessWidget {
  const _ServiceChip({required this.label, required this.isSelected});

  final String label;
  final bool isSelected;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final foreground = isSelected
        ? theme.colorScheme.primary
        : theme.colorScheme.onSurface;
    return Semantics(
      button: true,
      selected: isSelected,
      child: Container(
        padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 12),
        decoration: BoxDecoration(
          color: isSelected
              ? theme.colorScheme.primary.withValues(alpha: 0.14)
              : theme.colorScheme.onSurface.withValues(alpha: 0.05),
          borderRadius: BorderRadius.circular(24),
        ),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            if (isSelected) ...<Widget>[
              Icon(CupertinoIcons.checkmark, color: foreground, size: 18),
              const SizedBox(width: 8),
            ],
            Flexible(
              child: Text(
                label,
                style: theme.textTheme.bodyMedium?.copyWith(
                  color: foreground,
                  fontWeight: FontWeight.w600,
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

/// Una opción de calidad estilo Mornye (`_QualityOption`): icono 22
/// en columna de 24, gap 12, título w600, subtítulo tenue, chevron
/// 14 a la derecha.
class _QualityOption extends StatelessWidget {
  const _QualityOption({
    required this.title,
    required this.subtitle,
    required this.icon,
    required this.onTap,
    this.enabled = true,
  });

  final String title;
  final String subtitle;
  final IconData icon;
  final VoidCallback onTap;
  final bool enabled;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Material(
      color: Colors.transparent,
      child: InkWell(
        onTap: enabled
            ? () {
                HapticFeedback.lightImpact();
                onTap();
              }
            : null,
        child: Padding(
          padding: const EdgeInsets.all(16),
          child: Row(
            children: <Widget>[
              SizedBox(
                width: 24,
                child: Icon(icon, color: theme.colorScheme.primary, size: 22),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Text(
                      title,
                      style: theme.textTheme.bodyLarge?.copyWith(
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                    const SizedBox(height: 4),
                    Text(
                      subtitle,
                      style: theme.textTheme.bodySmall?.copyWith(
                        color: theme.colorScheme.onSurfaceVariant,
                      ),
                    ),
                  ],
                ),
              ),
              const SizedBox(width: 12),
              Icon(
                CupertinoIcons.chevron_right,
                size: 14,
                color: theme.colorScheme.onSurfaceVariant,
              ),
            ],
          ),
        ),
      ),
    );
  }
}
