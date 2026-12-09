import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/providers/providers.dart';

/// Edit Home: orden y visibilidad de las 5 secciones del inicio.
///
/// Carga el layout con `host.getHomeLayout()`; cada reorden o Switch se
/// guarda INMEDIATO con `host.setHomeLayout(ids)` (ids en orden, con "-"
/// delante de los ocultos). Al salir se invalida `homeSectionsProvider`
/// para que el inicio se recargue con el layout nuevo.
class EditHomeScreen extends ConsumerStatefulWidget {
  const EditHomeScreen({super.key});

  @override
  ConsumerState<EditHomeScreen> createState() => _EditHomeScreenState();
}

class _EditHomeScreenState extends ConsumerState<EditHomeScreen> {
  static const List<({String id, bool visible})> _factoryLayout =
      <({String id, bool visible})>[
    (id: 'topPicks', visible: true),
    (id: 'recentlyPlayed', visible: true),
    (id: 'quickPlay', visible: true),
    (id: 'recentlyAdded', visible: true),
    (id: 'recommended', visible: true),
  ];

  static const Map<String, String> _titles = <String, String>{
    'topPicks': 'Top Picks for You',
    'recentlyPlayed': 'Recently Played',
    'quickPlay': 'Quick play',
    'recentlyAdded': 'Añadidos recientemente',
    'recommended': 'Recommended for you',
  };

  List<({String id, bool visible})>? _layout;
  bool _loading = true;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    final layout = await ref.read(hostChannelProvider).getHomeLayout();
    if (!mounted) return;
    setState(() {
      // Sin host conectado el layout viene vacío: se muestra el de
      // fábrica para que la lista no quede en blanco.
      _layout = layout.isEmpty ? List.of(_factoryLayout) : layout;
      _loading = false;
    });
  }

  List<String> get _ids => _layout!
      .map((e) => e.visible ? e.id : '-${e.id}')
      .toList();

  Future<void> _save() async {
    await ref.read(hostChannelProvider).setHomeLayout(_ids);
  }

  Future<void> _reset() async {
    setState(() => _layout = List.of(_factoryLayout));
    await _save();
  }

  @override
  Widget build(BuildContext context) {
    return PopScope(
      onPopInvokedWithResult: (didPop, _) {
        if (didPop) ref.invalidate(homeSectionsProvider);
      },
      child: Scaffold(
        appBar: AppBar(
          title: const Text('Edit Home'),
          actions: <Widget>[
            TextButton(
              onPressed: _loading ? null : _reset,
              child: const Text('Restablecer'),
            ),
          ],
        ),
        body: _loading || _layout == null
            ? const Center(child: CircularProgressIndicator())
            : ReorderableListView.builder(
                buildDefaultDragHandles: false,
                itemCount: _layout!.length,
                onReorderItem: (oldIndex, newIndex) async {
                  setState(() {
                    final item = _layout!.removeAt(oldIndex);
                    _layout!.insert(newIndex, item);
                  });
                  await _save();
                },
                itemBuilder: (context, index) {
                  final entry = _layout![index];
                  return ListTile(
                    key: ValueKey<String>(entry.id),
                    leading: ReorderableDragStartListener(
                      index: index,
                      child: const Icon(Icons.drag_handle),
                    ),
                    title: Text(_titles[entry.id] ?? entry.id),
                    trailing: Switch(
                      value: entry.visible,
                      onChanged: (value) async {
                        setState(() {
                          _layout![index] =
                              (id: entry.id, visible: value);
                        });
                        await _save();
                      },
                    ),
                  );
                },
              ),
      ),
    );
  }
}
