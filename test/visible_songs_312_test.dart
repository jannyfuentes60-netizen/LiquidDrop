import 'package:flutter_test/flutter_test.dart';
import 'package:pocoyitube_music/core/models/media.dart';
import 'package:pocoyitube_music/features/home/visible_songs.dart';

// Fase 3.12: pre-buffer de visibles — la selección de las primeras
// 3 rolas visibles del inicio, en el orden en que se muestran
// (Top Picks → Quick Play → resto de secciones). Las secciones y
// rolas de ejemplo son inventadas para la prueba; el orden es el que
// dibuja `_buildHomeWidgets` en `home_screen.dart`.
void main() {
  MediaItem song(String id, {bool isVideo = false}) => MediaItem(
        id: id,
        title: 'Rola $id',
        channel: 'Canal',
        isVideo: isVideo,
      );

  MediaItem collection(String id) => MediaItem(
        id: id,
        title: 'Lista $id',
        channel: 'Canal',
        browseId: 'browse-$id',
      );

  MediaItem local(String id) => MediaItem(
        id: id,
        title: 'Local $id',
        channel: 'Canal',
        isLocal: true,
      );

  HomeSection section(
    String title,
    List<MediaItem> items, {
    bool isList = false,
  }) =>
      HomeSection(title: title, items: items, source: 'home', isList: isList);

  test('Top Picks (mixes) va primero, luego Quick Play, máx. 3', () {
    final sections = <HomeSection>[
      section('Mixes para ti', <MediaItem>[
        song('a'),
        song('b'),
      ]),
      section('Escuchado recientemente', <MediaItem>[
        song('c'),
        song('d'),
      ]),
      section('Recomendado', <MediaItem>[song('e')]),
    ];
    final first = firstVisibleSongs(sections);
    expect(first.map((e) => e.id).toList(), <String>['a', 'b', 'c']);
  });

  test('sin sección de mixes, la primera no-lista hace de Top Picks', () {
    final sections = <HomeSection>[
      section('Novedades', <MediaItem>[song('x'), song('y')]),
      section('Charts', <MediaItem>[song('z')]),
    ];
    final first = firstVisibleSongs(sections);
    expect(first.map((e) => e.id).toList(), <String>['x', 'y', 'z']);
  });

  test('salta listas, locales, ids vacíos y duplicados', () {
    final sections = <HomeSection>[
      section('Mixes para ti', <MediaItem>[
        collection('lista1'),
        local('loc1'),
        song(''),
        song('a'),
        song('a'),
      ]),
      section('Otra', <MediaItem>[song('b'), song('c'), song('d')]),
    ];
    final first = firstVisibleSongs(sections);
    expect(first.map((e) => e.id).toList(), <String>['a', 'b', 'c']);
  });

  test('las secciones de lista solo traen colecciones, que se saltan', () {
    final sections = <HomeSection>[
      section('Mis listas', <MediaItem>[
        collection('p1'),
        collection('p2'),
      ], isList: true),
      section('Mixes', <MediaItem>[song('m1')]),
    ];
    final first = firstVisibleSongs(sections);
    expect(first.map((e) => e.id).toList(), <String>['m1']);
  });

  test('sin secciones no hay visibles', () {
    expect(firstVisibleSongs(const <HomeSection>[]), isEmpty);
  });
}
