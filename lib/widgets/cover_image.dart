import 'dart:io';

import 'package:cached_network_image/cached_network_image.dart';
import 'package:flutter/material.dart';

import '../core/models/media.dart';

/// Portada de una canción, con caché y con portada de verdad.
///
/// 4.1: antes las tarjetas usaban `Image.network` directo y caían al
/// icono ♪ cuando el proveedor no mandaba `thumbnailUrl` (las
/// recuperadas/importadas llegan con `thumbnailUrl` vacío). Ahora:
///
/// * Si hay `thumbnailUrl` se carga con `CachedNetworkImage` (caché en
///   disco: la portada no se vuelve a bajar cada vez que se abre Inicio).
/// * Si NO hay portada y la rola es de YouTube Music, se usa la
///   miniatura real de YouTube (`i.ytimg.com/vi/<videoId>/hqdefault.jpg`):
///   el id de la rola ES el videoId, así que la portada existe aunque
///   el browse no la haya traído.
/// * Si la portada es un archivo local (las importadas de la Kotlin
///   guardan la carátula incrustada como archivo), se carga con
///   `Image.file`.
/// * Si no hay nada, el icono ♪ (mismo placeholder de antes).
class CoverImage extends StatelessWidget {
  const CoverImage({
    super.key,
    required this.url,
    this.videoId,
    this.width,
    this.height,
    this.borderRadius = BorderRadius.zero,
    this.iconSize = 24,
    this.fit = BoxFit.cover,
  });

  /// Portada desde un [MediaItem]: aplica el fallback de YouTube solo
  /// cuando la rola es de streaming (no local) y no es una colección
  /// (las colecciones tienen `browseId`, no videoId).
  factory CoverImage.forItem(
    MediaItem item, {
    double? width,
    double? height,
    BorderRadiusGeometry borderRadius = BorderRadius.zero,
    double iconSize = 24,
    BoxFit fit = BoxFit.cover,
  }) {
    final videoId = item.isLocal || item.browseId != null ? null : item.id;
    return CoverImage(
      url: item.thumbnailUrl,
      videoId: videoId,
      width: width,
      height: height,
      borderRadius: borderRadius,
      iconSize: iconSize,
      fit: fit,
    );
  }

  /// URL de la portada (puede ser http(s) o ruta local absoluta).
  final String? url;

  /// VideoId de YouTube para el fallback cuando [url] viene vacío.
  final String? videoId;

  /// Tamaño explícito. Si no se da, la portada llena el espacio que
  /// le den (celda del grid de Quick play).
  final double? width;
  final double? height;
  final BorderRadiusGeometry borderRadius;
  final double iconSize;
  final BoxFit fit;

  /// La URL que de verdad se carga (portada del proveedor, fallback de
  /// YouTube, o null si no hay nada que mostrar).
  String? get _resolvedUrl {
    final trimmed = url?.trim();
    if (trimmed != null && trimmed.isNotEmpty) return trimmed;
    final id = videoId?.trim();
    if (id != null && looksLikeYoutubeVideoId(id)) {
      return 'https://i.ytimg.com/vi/$id/hqdefault.jpg';
    }
    return null;
  }

  Widget _placeholder(BuildContext context) {
    return Container(
      width: width,
      height: height,
      alignment: Alignment.center,
      color: Theme.of(context).colorScheme.surfaceContainerHigh,
      child: Icon(
        Icons.music_note,
        size: iconSize,
        color: Theme.of(context).colorScheme.onSurfaceVariant,
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final resolved = _resolvedUrl;
    Widget child;
    if (resolved == null) {
      child = _placeholder(context);
    } else if (resolved.startsWith('/') || resolved.startsWith('file://')) {
      child = Image.file(
        File(resolved.replaceFirst('file://', '')),
        width: width,
        height: height,
        fit: fit,
        errorBuilder: (_, _, _) => _placeholder(context),
      );
    } else {
      child = CachedNetworkImage(
        imageUrl: resolved,
        width: width,
        height: height,
        fit: fit,
        placeholder: (_, _) => _placeholder(context),
        errorWidget: (_, _, _) => _placeholder(context),
      );
    }
    if (borderRadius != BorderRadius.zero) {
      child = ClipRRect(borderRadius: borderRadius, child: child);
    }
    // Sin tamaño explícito, llena el espacio que le den (celda del
    // grid de Quick play).
    if (width == null || height == null) {
      child = SizedBox.expand(child: child);
    }
    return child;
  }
}
