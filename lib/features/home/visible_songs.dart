import '../../core/models/media.dart';

/// Primeras rolas VISIBLES del inicio, en el orden en que se muestran
/// (fase 3.12: pre-buffer de visibles).
///
/// Es el mismo orden que `_buildHomeWidgets` en `home_screen.dart`
/// dibuja: Top Picks (la sección de mixes), Quick Play (las primeras
/// 9 de la primera sección que no es lista) y el resto de secciones
/// de YT Music en el orden del servidor. Son las rolas que el usuario
/// puede picar sin hacer scroll: si ya tienen su URL resuelta y su
/// primer pedazo en el caché de ExoPlayer, el tap suena al instante
/// en vez de esperar los ~5-7 s del primer byte de googlevideo.
///
/// Solo rolas reproducibles (sin `browseId`, no locales, con id) y
/// sin duplicados. Máx. 3, 256 KB cada una en el host: ~768 KB de
/// datos como mucho por carga de inicio.
///
/// Lógica pura (sin widgets ni host) para poder probarla sin el
/// motor: `test/visible_songs_312_test.dart`.
List<MediaItem> firstVisibleSongs(List<HomeSection> sections) {
  const maxVisible = 3;
  // Top Picks: la sección de mixes (o la primera que no es lista).
  final nonList = sections.where((s) => !s.isList).toList();
  HomeSection? mixes;
  for (final section in nonList) {
    if (section.title.toLowerCase().contains('mix')) {
      mixes = section;
      break;
    }
  }
  mixes ??= nonList.isEmpty ? null : nonList.first;

  final ordered = <MediaItem>[];
  void addFrom(List<MediaItem> items) {
    for (final item in items) {
      if (ordered.length >= maxVisible) return;
      if (item.browseId == null &&
          !item.isLocal &&
          item.id.isNotEmpty &&
          ordered.every((e) => e.id != item.id)) {
        ordered.add(item);
      }
    }
  }

  if (mixes != null) addFrom(mixes.items);
  if (nonList.isNotEmpty) addFrom(nonList.first.items);
  for (final section in sections) {
    addFrom(section.items);
  }
  return ordered;
}
