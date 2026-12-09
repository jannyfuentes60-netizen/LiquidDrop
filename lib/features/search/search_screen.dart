import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/models/media.dart';
import '../../core/providers/providers.dart';

/// Buscar: campo de texto + resultados de YT Music (vía host).
///
/// En fase 1 el host no está conectado: la búsqueda devuelve lista vacía
/// y lo indica, sin crashear. La fase 2 conecta `searchYtmusic` y el
/// fallback a yt-dlp (`searchYouTube`) que ya existe en Kotlin.
class SearchScreen extends ConsumerStatefulWidget {
  const SearchScreen({super.key});

  @override
  ConsumerState<SearchScreen> createState() => _SearchScreenState();
}

class _SearchScreenState extends ConsumerState<SearchScreen> {
  final TextEditingController _controller = TextEditingController();
  List<MediaItem> _results = <MediaItem>[];
  bool _searching = false;
  bool _searched = false;

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    final query = _controller.text.trim();
    if (query.isEmpty) return;
    setState(() {
      _searching = true;
      _searched = true;
    });
    final host = ref.read(hostChannelProvider);
    final results = await host.searchYtmusic(query);
    if (!mounted) return;
    setState(() {
      _results = results;
      _searching = false;
    });
  }

  @override
  Widget build(BuildContext context) {
    return CustomScrollView(
      slivers: <Widget>[
        SliverAppBar(
          title: const Text('Buscar'),
          pinned: true,
          bottom: PreferredSize(
            preferredSize: const Size.fromHeight(56),
            child: Padding(
              padding: const EdgeInsets.fromLTRB(16, 0, 16, 12),
              child: TextField(
                controller: _controller,
                textInputAction: TextInputAction.search,
                onSubmitted: (_) => _submit(),
                decoration: InputDecoration(
                  hintText: 'Canciones, artistas, listas…',
                  prefixIcon: const Icon(Icons.search),
                  suffixIcon: _searching
                      ? const Padding(
                          padding: EdgeInsets.all(12),
                          child: CircularProgressIndicator(strokeWidth: 2),
                        )
                      : IconButton(
                          icon: const Icon(Icons.clear),
                          onPressed: () {
                            _controller.clear();
                            setState(() {
                              _results = <MediaItem>[];
                              _searched = false;
                            });
                          },
                        ),
                  border: OutlineInputBorder(
                    borderRadius: BorderRadius.circular(24),
                  ),
                  filled: true,
                ),
              ),
            ),
          ),
        ),
        if (!_searched)
          const SliverFillRemaining(
            hasScrollBody: false,
            child: Center(
              child: Text('Busca en YouTube Music'),
            ),
          )
        else if (_results.isEmpty && !_searching)
          const SliverFillRemaining(
            hasScrollBody: false,
            child: Center(
              child: Padding(
                padding: EdgeInsets.all(32),
                child: Text(
                  'Sin resultados.',
                  textAlign: TextAlign.center,
                ),
              ),
            ),
          )
        else
          SliverList(
            delegate: SliverChildBuilderDelegate(
              (context, index) {
                final item = _results[index];
                return ListTile(
                  leading: item.thumbnailUrl != null
                      ? ClipRRect(
                          borderRadius: BorderRadius.circular(6),
                          child: Image.network(
                            item.thumbnailUrl!,
                            width: 48,
                            height: 48,
                            fit: BoxFit.cover,
                          ),
                        )
                      : const Icon(Icons.music_note),
                  title: Text(
                    item.title,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                  ),
                  subtitle: Text(
                    item.channel,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                  ),
                  onTap: () {
                    // Una playlist/álbum/artista (browseId) no es una
                    // rola: todavía no hay pantalla de lista (fase 6).
                    if (item.browseId != null) {
                      ScaffoldMessenger.of(context).showSnackBar(
                        const SnackBar(
                          content: Text(
                            'Las listas se abren en una pantalla aparte',
                          ),
                        ),
                      );
                      return;
                    }
                    ref.read(hostChannelProvider).playStream(
                          item,
                          isVideo: item.isVideo,
                          fromSearch: true,
                        );
                  },
                );
              },
              childCount: _results.length,
            ),
          ),
      ],
    );
  }
}
