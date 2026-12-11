import 'dart:typed_data';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pocoyitube_music/core/models/media.dart';
import 'package:pocoyitube_music/core/providers/providers.dart';
import 'package:pocoyitube_music/widgets/collection_chrome.dart';
import 'package:pocoyitube_music/widgets/song_row.dart';

MediaItem song(String id, {bool explicit = false}) => MediaItem(
  id: id,
  title: 'Rola $id',
  channel: 'Emi Blue',
  explicit: explicit,
  artistBrowseId: 'UCartist',
  albumBrowseId: 'MPREb_album',
  albumTitle: 'Álbum',
  year: 2026,
);

void main() {
  group('5.5 explícito', () {
    testWidgets('la E solo sale cuando explicit es true', (tester) async {
      await tester.pumpWidget(
        const MaterialApp(
          home: Scaffold(
            body: Column(
              children: [
                ExplicitTitle(title: 'Limpia', explicit: false),
                ExplicitTitle(title: 'Explícita', explicit: true),
              ],
            ),
          ),
        ),
      );
      expect(find.text('E'), findsOneWidget);
      expect(find.text('Limpia'), findsOneWidget);
      expect(find.text('Explícita'), findsOneWidget);
    });

    test('explicit viaja en JSON y por defecto es false', () {
      expect(song('a').explicit, isFalse);
      final roundTrip = MediaItem.fromJson(song('b', explicit: true).toJson());
      expect(roundTrip.explicit, isTrue);
      expect(roundTrip.artistBrowseId, 'UCartist');
      expect(roundTrip.albumBrowseId, 'MPREb_album');
      expect(roundTrip.year, 2026);
    });
  });

  group('5.5 búsqueda categorizada', () {
    test('artistas: solo registrados, perfiles fuera; canciones > 25', () {
      final results = CategorizedSearchResults.fromJson(<String, dynamic>{
        'songs': [
          for (var i = 0; i < 40; i++)
            {'id': 'vid$i', 'title': 'S$i', 'channel': 'A', 'kind': 'song'},
        ],
        'videos': <dynamic>[],
        'albums': [
          {
            'id': 'MPREb_1',
            'title': 'Álbum',
            'channel': 'A',
            'browseId': 'MPREb_1',
            'kind': 'album',
            'pageType': 'MUSIC_PAGE_TYPE_ALBUM',
            'explicit': true,
          },
        ],
        'playlists': [
          {
            'id': 'VLPL1',
            'title': 'Lista',
            'channel': 'Creador',
            'browseId': 'VLPL1',
            'kind': 'playlist',
            'pageType': 'MUSIC_PAGE_TYPE_PLAYLIST',
          },
        ],
        'artists': [
          {
            'id': 'UC1',
            'title': 'Emi Blue',
            'channel': 'Artista',
            'browseId': 'UC1',
            'kind': 'artist',
            'pageType': 'MUSIC_PAGE_TYPE_ARTIST',
          },
          {
            'id': 'UC2',
            'title': 'Canal cualquiera',
            'channel': 'Perfil',
            'browseId': 'UC2',
            'kind': 'profile',
            'pageType': 'MUSIC_PAGE_TYPE_USER_CHANNEL',
          },
        ],
      });
      expect(results.songs.length, 40);
      expect(results.songs.length, greaterThan(25));
      expect(results.artists.map((a) => a.title), ['Emi Blue']);
      expect(results.albums.single.explicit, isTrue);
      expect(results.playlists.single.isPlaylist, isTrue);
    });

    test('enlace copiado es de YouTube Music, nunca Tidal', () {
      const track = MediaItem(
        id: 'abcdefghijk',
        title: 'LOBA',
        channel: 'Emi Blue',
      );
      expect(
        track.youtubeMusicUrl,
        'https://music.youtube.com/watch?v=abcdefghijk',
      );
      const playlist = MediaItem(
        id: 'VLPLabc',
        title: 'Lista',
        channel: 'Creador',
        browseId: 'VLPLabc',
        kind: 'playlist',
      );
      expect(
        playlist.youtubeMusicUrl,
        'https://music.youtube.com/playlist?list=PLabc',
      );
    });
  });

  group('5.5 biblioteca del usuario', () {
    test('favoritos, deseos y listas sobreviven encode/decode', () {
      final state = UserLibraryState(
        favorites: [song('fav', explicit: true)],
        wishlist: [song('wish')],
        playlists: [
          UserPlaylist(
            id: 'pl_1',
            name: 'Mis rolas',
            tracks: [song('a'), song('b')],
            createdAtMs: 123,
          ),
        ],
        loaded: true,
      );
      final decoded = UserLibraryState.decode(state.encode());
      expect(decoded.favorites.single.id, 'fav');
      expect(decoded.favorites.single.explicit, isTrue);
      expect(decoded.wishlist.single.id, 'wish');
      expect(decoded.playlists.single.name, 'Mis rolas');
      expect(decoded.playlists.single.tracks.length, 2);
      expect(decoded.isFavorite(song('fav')), isTrue);
      expect(decoded.isWishlisted(song('wish')), isTrue);
    });

    test('JSON dañado no crashea y empieza vacío', () {
      final decoded = UserLibraryState.decode('{no es json');
      expect(decoded.favorites, isEmpty);
      expect(decoded.loaded, isTrue);
    });
  });

  group('5.5 color de portada', () {
    test('promedio pondera píxeles saturados', () {
      // 3 píxeles grises + 1 rojo saturado: el tinte debe tirar a rojo.
      final rgba = Uint8List.fromList(<int>[
        128, 128, 128, 255, //
        128, 128, 128, 255,
        128, 128, 128, 255,
        255, 0, 0, 255,
      ]);
      final color = averageColorFromRgba(rgba, 4, 1);
      expect(color.r, greaterThan(color.g));
      expect(color.r, greaterThan(color.b));
    });

    test('sin píxeles válidos devuelve el tinte de respaldo', () {
      expect(averageColorFromRgba(Uint8List(0), 0, 0), const Color(0xFF2A1215));
      expect(
        averageColorFromRgba(Uint8List.fromList(<int>[0, 0, 0, 0]), 1, 1),
        const Color(0xFF2A1215),
      );
    });
  });
}
