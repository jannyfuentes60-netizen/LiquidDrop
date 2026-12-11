import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pocoyitube_music/core/channels/host_channel.dart';
import 'package:pocoyitube_music/core/models/media.dart';
import 'package:pocoyitube_music/core/providers/providers.dart';

/// Host falso: foto de Room mutable + stream en vivo controlable.
class _FakeHost extends HostChannel {
  List<DownloadEntity> room = const <DownloadEntity>[];
  final StreamController<List<DownloadEntity>> live =
      StreamController<List<DownloadEntity>>.broadcast();

  @override
  Future<List<DownloadEntity>> getDownloads() async => room;

  @override
  Stream<List<DownloadEntity>> get downloadsStream => live.stream;
}

DownloadEntity _item(String id, String status) => DownloadEntity(
  id: id,
  title: 'Rola $id',
  channel: 'Artista',
  status: status,
  filePath: '/music/$id.flac',
);

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  test('5.0 Biblioteca en vivo: descargar/borrar actualiza en el sitio, '
      'sin volver a loading (sin parpadeo/reinicio)', () async {
    final host = _FakeHost()..room = <DownloadEntity>[_item('a', 'COMPLETED')];
    final container = ProviderContainer(
      overrides: [hostChannelProvider.overrideWithValue(host)],
    );
    addTearDown(container.dispose);
    addTearDown(host.live.close);

    final states = <AsyncValue<List<DownloadEntity>>>[];
    final sub = container.listen<AsyncValue<List<DownloadEntity>>>(
      downloadsProvider,
      (_, next) => states.add(next),
      fireImmediately: true,
    );
    addTearDown(sub.close);

    // Siembra: la lista inicial llega sin quedarse en loading.
    await Future<void>.delayed(Duration.zero);
    expect(container.read(downloadsProvider).value?.length, 1);

    // Termina una descarga: el stream en vivo la agrega en el sitio.
    host.room = <DownloadEntity>[
      _item('a', 'COMPLETED'),
      _item('b', 'COMPLETED'),
    ];
    host.live.add(host.room);
    await Future<void>.delayed(Duration.zero);
    expect(container.read(downloadsProvider).value?.length, 2);

    // Borrar: bump() de refresco re-lee Room y quita la fila en el
    // sitio. Antes esto recreaba el provider y pasaba por loading
    // (spinner + desmonte de la lista = "parece que se reinicia").
    host.room = <DownloadEntity>[_item('b', 'COMPLETED')];
    container.read(downloadsRefreshProvider.notifier).bump();
    await Future<void>.delayed(Duration.zero);
    final afterDelete = container.read(downloadsProvider);
    expect(afterDelete.value?.map((d) => d.id), <String>['b']);

    // Ningún estado tras el primer dato fue loading.
    final firstData = states.indexWhere((s) => s.hasValue);
    expect(firstData, greaterThanOrEqualTo(0));
    for (final state in states.skip(firstData)) {
      expect(state.isLoading, isFalse);
      expect(state.hasValue, isTrue);
    }
  });
}
