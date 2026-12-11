import 'dart:ui' show lerpDouble;

import 'package:flutter/material.dart';

import '../core/models/media.dart';

import 'dart:io';

/// Tag Hero único y estable para una portada (5.5).
///
/// Incluye el contexto de origen (sección/fila y su índice) además de
/// la identidad (kind + browseId/id): la misma rola o álbum puede
/// estar visible dos veces en la misma ruta (dos estanterías de
/// Inicio, Buscar con Todo + Álbumes) y dos Hero con el mismo tag en
/// una ruta rompen la transición. El tag viaja en los argumentos de
/// navegación para que el destino use exactamente el mismo.
String coverHeroTag(String origin, MediaItem item) =>
    'cover:$origin:${item.kind}:${item.browseId ?? item.id}';

/// Portada compartida entre origen y destino (cuadrícula/lista →
/// detalle, álbum/playlist, cabecera de artista).
///
/// - La imagen vuela y crece mientras la ruta se abre, y al volver
///   hace el camino inverso. Sin blur nuevo durante el vuelo: solo
///   se mueve/recorta la imagen ya cacheada, así que en gama baja no
///   hay tirones y no hay tope de fps (manda vsync).
/// - `flightShuttleBuilder` pinta la misma imagen con el radio
///   interpolado entre el del origen y el del destino, para que el
///   recorte no salte al aterrizar.
/// - `placeholderBuilder` deja la portada del origen en su sitio
///   mientras vuela la copia: el hueco no parpadea.
/// - Con "reducir animaciones" no hay Hero en ningún extremo: la
///   navegación es directa, sin vuelo.
class CoverHero extends StatelessWidget {
  const CoverHero({
    super.key,
    required this.tag,
    required this.radius,
    required this.otherRadius,
    required this.imageUrl,
    this.videoId,
    this.fit = BoxFit.cover,
    required this.child,
  });

  /// Null = sin transición compartida (p. ej. se llegó sin origen).
  final String? tag;

  /// Radio de ESTE extremo; [otherRadius] es el del otro extremo.
  final double radius;
  final double otherRadius;
  final String? imageUrl;
  final String? videoId;
  final BoxFit fit;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    final heroTag = tag;
    if (heroTag == null || MediaQuery.disableAnimationsOf(context)) {
      return child;
    }
    return Hero(
      tag: heroTag,
      transitionOnUserGestures: true,
      curve: Curves.easeOutCubic,
      reverseCurve: Curves.easeInOutCubic,
      flightShuttleBuilder:
          (flightContext, animation, direction, fromHero, toHero) {
            return AnimatedBuilder(
              animation: animation,
              builder: (context, _) {
                // En push la animación va 0→1 y el radio pasa del
                // origen (otherRadius en el destino) al destino. En
                // pop el builder que manda es el del origen y la
                // animación baja 1→0: en ambos casos el radio sale
                // de interpolar entre este extremo y el otro.
                final t = direction == HeroFlightDirection.push
                    ? 1 - animation.value
                    : animation.value;
                final flightRadius = lerpDouble(radius, otherRadius, t)!;
                return ClipRRect(
                  borderRadius: BorderRadius.circular(flightRadius),
                  child: _FlightCover(
                    imageUrl: imageUrl,
                    videoId: videoId,
                    fit: fit,
                  ),
                );
              },
            );
          },
      placeholderBuilder: (context, heroSize, child) => child,
      child: child,
    );
  }
}

/// La imagen en vuelo, decodificada a un tamaño FIJO: si el tamaño
/// de decodificación siguiera al rectángulo que crece, la imagen se
/// re-decodificaría en cada frame del vuelo (tirones en gama baja).
/// 720 px cubre la portada grande del detalle en pantallas típicas
/// sin cargar la fuente completa.
class _FlightCover extends StatelessWidget {
  const _FlightCover({required this.imageUrl, this.videoId, required this.fit});

  final String? imageUrl;
  final String? videoId;
  final BoxFit fit;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final placeholder = ColoredBox(
      color: theme.colorScheme.surfaceContainerHigh,
      child: Center(
        child: Icon(
          Icons.music_note,
          size: 48,
          color: theme.colorScheme.onSurfaceVariant,
        ),
      ),
    );
    var url = imageUrl?.trim();
    if ((url == null || url.isEmpty) &&
        videoId != null &&
        looksLikeYoutubeVideoId(videoId!)) {
      url = 'https://i.ytimg.com/vi/$videoId/maxresdefault.jpg';
    }
    if (url == null || url.isEmpty) return placeholder;
    if (url.startsWith('/') || url.startsWith('file://')) {
      return Image.file(
        File(url.replaceFirst('file://', '')),
        fit: fit,
        cacheWidth: 720,
        errorBuilder: (_, _, _) => placeholder,
      );
    }
    return Image.network(
      url,
      fit: fit,
      cacheWidth: 720,
      errorBuilder: (_, _, _) => placeholder,
    );
  }
}
