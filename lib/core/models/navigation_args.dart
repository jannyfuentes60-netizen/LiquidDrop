import 'media.dart';

/// Argumentos de navegación de álbum/playlist (5.5). Si
/// [userPlaylistId] no es null, es una lista propia y sus pistas
/// salen de la biblioteca del usuario, no de YouTube Music.
///
/// [heroTag]/[heroFromRadius] llevan la transición compartida de la
/// portada desde el origen (tarjeta/fila) hasta la portada grande;
/// sin origen vienen null y no hay vuelo.
class CollectionPageArgs {
  const CollectionPageArgs({
    required this.item,
    this.tracks = const <MediaItem>[],
    this.userPlaylistId,
    this.heroTag,
    this.heroFromRadius,
  });

  final MediaItem item;
  final List<MediaItem> tracks;
  final String? userPlaylistId;
  final String? heroTag;
  final double? heroFromRadius;
}

/// Nombre anterior de la página de álbum, conservado para la ruta
/// `/album` y para quien ya construía estos argumentos.
typedef AlbumPageArgs = CollectionPageArgs;

class ArtistPageArgs {
  const ArtistPageArgs({required this.item, this.heroTag, this.heroFromRadius});

  final MediaItem item;
  final String? heroTag;
  final double? heroFromRadius;
}

/// Detalle de una rola descargada/agregada en Biblioteca (5.5).
/// Solo lleva el id: la página lee la descarga en vivo de
/// `downloadsProvider`, así si se borra o cambia se refleja al
/// instante y no se muestra una copia vieja.
class LibrarySongArgs {
  const LibrarySongArgs({
    required this.downloadId,
    this.heroTag,
    this.heroFromRadius,
  });

  final String downloadId;
  final String? heroTag;
  final double? heroFromRadius;
}
