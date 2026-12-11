import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:shared_preferences/shared_preferences.dart';

import '../channels/host_channel.dart';
import '../models/media.dart';

/// Providers de la app (Riverpod, el mismo patrón que Mornye).
///
/// En fase 1 el host nativo no está conectado: los providers devuelven
/// estado vacío y la UI lo indica. La fase 2 conecta el host real sin
/// cambiar la forma de los providers (solo su implementación).

/// Canal al host nativo (uno por app).
final hostChannelProvider = Provider<HostChannel>((ref) => HostChannel());

/// Modo de vidrio (Ajustes → FULL / FROST / OFF, como en Kotlin).
enum GlassMode { full, frost, off }

final glassModeProvider = NotifierProvider<GlassModeNotifier, GlassMode>(
  GlassModeNotifier.new,
);

/// Modo de vidrio: un Notifier simple (Riverpod 3 ya no tiene
/// StateProvider; en Mornye es un StateNotifier equivalente).
class GlassModeNotifier extends Notifier<GlassMode> {
  GlassModeNotifier([this.initial = GlassMode.full]);

  /// Modo inicial según el perfil del dispositivo (configuración de
  /// Mornye, ver main.dart): gama alta FULL, estándar FROST, baja OFF.
  /// El usuario puede cambiarlo en Ajustes cuando quiera.
  final GlassMode initial;

  @override
  GlassMode build() => initial;

  void set(GlassMode mode) => state = mode;
}

/// Vidrio armado: false en el primer frame (vidrio apagado/flat) y true
/// tras él. Lección de la v1.12.0 Kotlin: el vidrio del primer frame
/// tumbaba el A07, así que el vidrio solo se prende tras el primer frame.
class GlassArmedNotifier extends Notifier<bool> {
  @override
  bool build() => false;

  void set(bool value) => state = value;
}

final glassArmedProvider = NotifierProvider<GlassArmedNotifier, bool>(
  GlassArmedNotifier.new,
);

/// Vidrio realmente activo: modo distinto de OFF y ya armado tras el
/// primer frame.
final glassActuallyEnabledProvider = Provider<bool>((ref) {
  final mode = ref.watch(glassModeProvider);
  final armed = ref.watch(glassArmedProvider);
  return mode != GlassMode.off && armed;
});

/// Estado del reproductor.
///
/// Fase 3: se suscribe al EventChannel `playerState` del host (el ticker
/// nativo emite ~cada 250 ms, solo si algo cambió). Sin conexión, estado
/// vacío y la pastilla no se muestra.
class PlayerStateNotifier extends Notifier<PlayerState> {
  StreamSubscription<PlayerState>? _subscription;

  @override
  PlayerState build() {
    final host = ref.watch(hostChannelProvider);
    _subscription?.cancel();
    _subscription = host.playerStateStream.listen(
      (next) => state = next,
      // Sin host (o canal caído): quedarse en el estado vacío, sin
      // crashear. El EventChannel emite el error al suscribirse.
      onError: (_) {},
    );
    ref.onDispose(() => _subscription?.cancel());
    return const PlayerState();
  }

  void setState(PlayerState next) => state = next;
}

final playerStateProvider = NotifierProvider<PlayerStateNotifier, PlayerState>(
  PlayerStateNotifier.new,
);

/// Letra de una rola (por videoId; título/artista/duración para los
/// proveedores que buscan por texto). Null si no hay letra.
typedef LyricsRequest = ({
  String videoId,
  String title,
  String artist,
  int durationMs,
});

final lyricsProvider = FutureProvider.family<LyricsResult?, LyricsRequest>((
  ref,
  request,
) async {
  final host = ref.watch(hostChannelProvider);
  return host.fetchLyrics(
    request.videoId,
    request.title,
    request.artist,
    request.durationMs,
  );
});

/// Barra inferior colapsada (MornyeChromeController).
///
/// El shell la observa y pliega la barra con glassMorph; el scroll de
/// cada pestaña la maneja con `MornyeChrome.handleScroll`.
class ChromeCollapsedNotifier extends Notifier<bool> {
  @override
  bool build() => false;

  void set(bool value) {
    if (state != value) state = value;
  }
}

final chromeCollapsedProvider = NotifierProvider<ChromeCollapsedNotifier, bool>(
  ChromeCollapsedNotifier.new,
);

/// Impulso de aterrizaje de la portada (dip de la pastilla).
///
/// El reproductor completo incrementa el contador al minimizarse; la
/// pastilla lo observa y baja con el spring de aterrizaje (landing
/// 500 ms / 0.22) lo que el cierre haya pasado — el "rebote" de la
/// portada al pegarse a la pastilla (Mornye `landingDip`).
class LandingDipNotifier extends Notifier<int> {
  @override
  int build() => 0;

  void trigger() => state++;
}

final landingDipProvider = NotifierProvider<LandingDipNotifier, int>(
  LandingDipNotifier.new,
);

/// Secciones del inicio (YT Music real, vía host).
///
/// 5.3: si la primera carga viene vacía (la red aún no estaba lista
/// al abrir, o el browse falló una vez), se reintenta UNA vez tras
/// 1.5 s antes de mostrar el estado vacío. Antes un solo vacío
/// dejaba el placeholder de desarrollo para siempre, aunque la red
/// volviera un segundo después: el proveedor es de una sola carga y
/// nada lo volvía a pedir. Sin datos de verdad no se inventan
/// secciones: el inicio muestra su estado vacío con Reintentar.
final homeSectionsProvider = FutureProvider<List<HomeSection>>((ref) async {
  final host = ref.watch(hostChannelProvider);
  // Calienta el motor sin bloquear la carga de las secciones.
  unawaited(host.ensureEngineReady());
  final first = await host.getHomeSections();
  if (first.isNotEmpty) return first;
  await Future<void>.delayed(const Duration(milliseconds: 1500));
  return host.getHomeSections();
});

/// ¿Hay un scroll vertical en curso en alguna sección? (5.1 fluidez)
/// El shell lo prende con las notificaciones de scroll y lo apaga
/// ~140 ms después del ScrollEnd. El vidrio (MornyeGlass) lo observa:
/// mientras se desliza, la lente premium (shader de refracción +
/// frost, el costo dominante en gama baja tipo Mali-G57) se degrada
/// a un blur simple de sigma bajo, y al parar vuelve el vidrio
/// completo tal cual. Sin tope de fps: vsync manda (90/120/144).
final scrollingProvider = NotifierProvider<ScrollingNotifier, bool>(
  ScrollingNotifier.new,
);

class ScrollingNotifier extends Notifier<bool> {
  @override
  bool build() => false;

  void set(bool value) {
    if (state != value) state = value;
  }
}

/// Contador para forzar una re-lectura de las descargas: al encolar,
/// borrar, cancelar o reintentar, `DownloadsNotifier` re-lee Room y
/// actualiza la lista en el sitio (5.0: ya NO recrea el provider ni
/// pasa por `loading`, que era el parpadeo/reinicio de Biblioteca).
/// (Riverpod 3 ya no tiene StateProvider: es un Notifier, como el resto.)
final downloadsRefreshProvider =
    NotifierProvider<DownloadsRefreshNotifier, int>(
      DownloadsRefreshNotifier.new,
    );

class DownloadsRefreshNotifier extends Notifier<int> {
  @override
  int build() => 0;

  void bump() => state++;
}

/// Descargas (Room en nativo, vía EventChannel).
///
/// 5.0 — arreglo de la Biblioteca en vivo. Antes esto era un
/// `StreamProvider` que observaba `downloadsRefreshProvider`: cada
/// `bump()` (al encolar, borrar, cancelar, reintentar y al montar las
/// secciones de Biblioteca) RECREABA el stream y el estado pasaba a
/// `AsyncLoading`, así que la Biblioteca reemplazaba la lista por el
/// spinner ("parece que se reinicia"), las secciones se desmontaban y
/// al volver los datos se remontaban y volvían a hacer `bump()`: un
/// ciclo de parpadeo/reinicio, y el cambio solo se veía al cambiar de
/// pestaña. El canal nativo (SharedFlow replay=1 de la 4.4) ya emitía
/// bien; el problema era esta recreación en Dart.
///
/// Ahora es un Notifier con UNA sola suscripción al stream compartido:
/// siembra con la foto actual de Room, cada emisión actualiza el
/// estado EN EL SITIO (nunca vuelve a `loading` si ya hay datos) y el
/// `bump()` de refresco solo re-lee Room y actualiza en el sitio, sin
/// recrear la suscripción ni desmontar la lista.
class DownloadsNotifier extends Notifier<AsyncValue<List<DownloadEntity>>> {
  StreamSubscription<List<DownloadEntity>>? _subscription;

  @override
  AsyncValue<List<DownloadEntity>> build() {
    final host = ref.watch(hostChannelProvider);
    // El refresco manual (encolar/borrar/cancelar/reintentar) re-lee
    // Room SIN recrear este provider: la lista se actualiza en el
    // sitio, sin spinner ni reinicio de la pantalla.
    ref.listen(downloadsRefreshProvider, (previous, next) {
      if (previous != next) unawaited(refresh());
    });
    _subscription?.cancel();
    _subscription = host.downloadsStream.listen(
      _apply,
      onError: (Object error, StackTrace stackTrace) {
        // Sin datos todavía, el error se muestra; con datos, se
        // conserva la lista y el siguiente cambio la corrige.
        if (state.value == null) state = AsyncError(error, stackTrace);
      },
    );
    ref.onDispose(() => _subscription?.cancel());
    unawaited(_seed(host));
    return const AsyncLoading<List<DownloadEntity>>();
  }

  /// Siembra con la foto actual de Room (la fila aparece al abrir la
  /// pantalla aunque el EventChannel no haya emitido todavía). No
  /// pisa datos más recientes que ya haya traído el stream.
  Future<void> _seed(HostChannel host) async {
    try {
      final items = await host.getDownloads();
      if (state.value == null) _apply(items);
    } catch (_) {
      // Sin host conectado el stream corrige al emitir (replay=1).
    }
  }

  /// Re-lectura manual de Room tras una acción (descargar/borrar/…):
  /// actualiza la lista en el sitio, sin pasar por `loading`.
  Future<void> refresh() async {
    try {
      _apply(await ref.read(hostChannelProvider).getDownloads());
    } catch (_) {
      // Si la re-lectura falla, el stream en vivo sigue mandando.
    }
  }

  void _apply(List<DownloadEntity> items) {
    final current = state.value;
    if (current != null && _sameDownloads(current, items)) return;
    state = AsyncData<List<DownloadEntity>>(items);
  }

  static bool _sameDownloads(List<DownloadEntity> a, List<DownloadEntity> b) {
    if (a.length != b.length) return false;
    for (var i = 0; i < a.length; i++) {
      final x = a[i];
      final y = b[i];
      if (x.id != y.id ||
          x.status != y.status ||
          x.progress != y.progress ||
          x.title != y.title ||
          x.channel != y.channel ||
          x.thumbnailUrl != y.thumbnailUrl ||
          x.filePath != y.filePath ||
          x.fileUri != y.fileUri ||
          x.errorMessage != y.errorMessage) {
        return false;
      }
    }
    return true;
  }
}

final downloadsProvider =
    NotifierProvider<DownloadsNotifier, AsyncValue<List<DownloadEntity>>>(
      DownloadsNotifier.new,
    );

/// Orden/visibilidad de las secciones del inicio (Edit Home).
///
/// Sin host conectado viene vacío y el inicio usa el orden de fábrica
/// (Top Picks, Recently Played, Quick play, Añadidos recientemente,
/// Recommended for you).
final homeLayoutProvider = FutureProvider<List<({String id, bool visible})>>((
  ref,
) async {
  final host = ref.watch(hostChannelProvider);
  return host.getHomeLayout();
});

// ---- Apariencia, búsquedas recientes y perfil (fase 3.4) ----

/// Acento de Mornye (los 7 de Mornye, `MornyeAccent` en
/// `lib/models/theme_settings.dart` del clon): rojo, naranja, verde,
/// celeste, azul, morado, rosa. En Mornye el defecto es azul; aquí el
/// rojo es el que muestra el video de Mornye original y el que usa el
/// check de estilo.
enum MornyeAccent { red, orange, green, teal, blue, purple, pink }

MornyeAccent mornyeAccentFromName(String? name) =>
    MornyeAccent.values.firstWhere(
      (accent) => accent.name == name,
      orElse: () => MornyeAccent.red,
    );

ThemeMode _themeModeFromName(String? name) => ThemeMode.values.firstWhere(
  (mode) => mode.name == name,
  orElse: () => ThemeMode.system,
);

/// Ajustes de apariencia (pantalla Apariencia, fase 3.4).
///
/// Se guardan en SharedPreferences y la pantalla los lee de aquí. OJO:
/// hoy SOLO el modo de vidrio (FULL/FROST/OFF, `glassModeProvider`)
/// tiene efecto real en la app. El tema, el acento, la claridad y los
/// contornos se GUARDAN pero la app aún no los aplica: el tema lo fija
/// `app.dart` (sistema) y la claridad/contornos viven en la extensión
/// `MornyeTheme` de `PocoyiTheme`, fija en 0.75/true. Pendiente de
/// integración (otro frente): que `app.dart` lea este provider y
/// reconstruya el tema. La pantalla de Apariencia lo dice en su pie.
class AppearanceSettings {
  const AppearanceSettings({
    this.style = 'mornye',
    this.accent = MornyeAccent.red,
    this.glassClarity = 0.75,
    this.glassOutlines = true,
    this.themeMode = ThemeMode.system,
    this.useSystemFont = true,
  });

  /// 'mornye' o 'material'. Solo existe Mornye en esta app: la fila
  /// Material avisa y no cambia nada.
  final String style;
  final MornyeAccent accent;

  /// Transparencia del vidrio 0..1 (Mornye: 0.75 por defecto).
  final double glassClarity;
  final bool glassOutlines;
  final ThemeMode themeMode;

  /// La app no trae fuente propia, así que hoy siempre usa la del
  /// sistema; el interruptor se guarda para cuando haya una.
  final bool useSystemFont;

  AppearanceSettings copyWith({
    String? style,
    MornyeAccent? accent,
    double? glassClarity,
    bool? glassOutlines,
    ThemeMode? themeMode,
    bool? useSystemFont,
  }) => AppearanceSettings(
    style: style ?? this.style,
    accent: accent ?? this.accent,
    glassClarity: glassClarity ?? this.glassClarity,
    glassOutlines: glassOutlines ?? this.glassOutlines,
    themeMode: themeMode ?? this.themeMode,
    useSystemFont: useSystemFont ?? this.useSystemFont,
  );
}

/// Ajustes abiertos (pantalla completa estilo Mornye): mientras la
/// hoja de Ajustes está abierta, el shell esconde la barra inferior
/// y la pastilla del mini-reproductor.
class SettingsOpenNotifier extends Notifier<bool> {
  @override
  bool build() => false;

  void set(bool value) => state = value;
}

final settingsOpenProvider = NotifierProvider<SettingsOpenNotifier, bool>(
  SettingsOpenNotifier.new,
);

class AppearanceSettingsNotifier extends Notifier<AppearanceSettings> {
  bool _disposed = false;

  @override
  AppearanceSettings build() {
    ref.onDispose(() => _disposed = true);
    unawaited(_load());
    return const AppearanceSettings();
  }

  Future<void> _load() async {
    final prefs = await SharedPreferences.getInstance();
    if (_disposed) return;
    state = AppearanceSettings(
      style: prefs.getString('appearance_style') ?? 'mornye',
      accent: mornyeAccentFromName(prefs.getString('appearance_accent')),
      glassClarity: (prefs.getDouble('appearance_glass_clarity') ?? 0.75).clamp(
        0.0,
        1.0,
      ),
      glassOutlines: prefs.getBool('appearance_glass_outlines') ?? true,
      themeMode: _themeModeFromName(prefs.getString('appearance_theme_mode')),
      useSystemFont: prefs.getBool('appearance_use_system_font') ?? true,
    );
  }

  Future<void> _save() async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString('appearance_style', state.style);
    await prefs.setString('appearance_accent', state.accent.name);
    await prefs.setDouble('appearance_glass_clarity', state.glassClarity);
    await prefs.setBool('appearance_glass_outlines', state.glassOutlines);
    await prefs.setString('appearance_theme_mode', state.themeMode.name);
    await prefs.setBool('appearance_use_system_font', state.useSystemFont);
  }

  void setStyle(String style) {
    state = state.copyWith(style: style);
    unawaited(_save());
  }

  void setAccent(MornyeAccent accent) {
    state = state.copyWith(accent: accent);
    unawaited(_save());
  }

  /// Como Mornye: mientras se arrastra solo cambia el estado (la
  /// preview sigue el valor); al soltar se guarda.
  void setGlassClarity(double value, {bool persist = true}) {
    state = state.copyWith(glassClarity: value.clamp(0.0, 1.0));
    if (persist) unawaited(_save());
  }

  void setGlassOutlines(bool value) {
    state = state.copyWith(glassOutlines: value);
    unawaited(_save());
  }

  void setThemeMode(ThemeMode mode) {
    state = state.copyWith(themeMode: mode);
    unawaited(_save());
  }

  void setUseSystemFont(bool value) {
    state = state.copyWith(useSystemFont: value);
    unawaited(_save());
  }
}

final appearanceSettingsProvider =
    NotifierProvider<AppearanceSettingsNotifier, AppearanceSettings>(
      AppearanceSettingsNotifier.new,
    );

/// Búsquedas recientes de la pestaña Buscar (fase 3.4).
///
/// Historial LOCAL de consultas: se guarda la consulta que el usuario
/// envía (máx. 10, la más reciente primero, sin duplicados) y se
/// muestra en "Recientes" hasta que se borra con "Eliminar todo".
///
/// NO es el historial del host: el host sí guarda cada búsqueda en
/// Room (`search_history`, `ORDER BY lastUsedAt DESC LIMIT 12`) pero
/// no hay canal Dart para leerlo ni borrarlo. Pendiente (frente del
/// host): exponer `getSearchHistory`/`clearSearchHistory` y entonces
/// este provider se alimenta de ahí en vez de empezar vacío.
class RecentSearchesNotifier extends Notifier<List<String>> {
  static const _key = 'recent_searches_v1';
  static const _max = 10;
  bool _disposed = false;

  @override
  List<String> build() {
    ref.onDispose(() => _disposed = true);
    unawaited(_load());
    return const <String>[];
  }

  Future<void> _load() async {
    final prefs = await SharedPreferences.getInstance();
    if (_disposed) return;
    state = prefs.getStringList(_key) ?? const <String>[];
  }

  Future<void> _save() async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setStringList(_key, state);
  }

  void add(String query) {
    final trimmed = query.trim();
    if (trimmed.isEmpty) return;
    // Ya es la más reciente: no se toca nada.
    if (state.isNotEmpty && state.first == trimmed) return;
    final next = <String>[
      trimmed,
      ...state.where((entry) => entry != trimmed),
    ].take(_max).toList();
    state = next;
    unawaited(_save());
  }

  void remove(String query) {
    if (!state.contains(query)) return;
    state = state.where((entry) => entry != query).toList();
    unawaited(_save());
  }

  void clear() {
    if (state.isEmpty) return;
    state = const <String>[];
    unawaited(_save());
  }
}

final recentSearchesProvider =
    NotifierProvider<RecentSearchesNotifier, List<String>>(
      RecentSearchesNotifier.new,
    );

/// Nombre para mostrar del perfil (fase 3.4).
///
/// Lo escribe el usuario en la pantalla Perfil y se guarda en el
/// dispositivo. No hay cuenta ni foto: la foto queda pendiente (no hay
/// selector de imágenes en la app).
class ProfileNameNotifier extends Notifier<String> {
  static const _key = 'profile_name';
  bool _disposed = false;

  @override
  String build() {
    ref.onDispose(() => _disposed = true);
    unawaited(_load());
    return '';
  }

  Future<void> _load() async {
    final prefs = await SharedPreferences.getInstance();
    if (_disposed) return;
    state = prefs.getString(_key) ?? '';
  }

  Future<void> _save() async {
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString(_key, state);
  }

  void set(String name) {
    final value = name.trim();
    if (state == value) return;
    state = value;
    unawaited(_save());
  }
}

final profileNameProvider = NotifierProvider<ProfileNameNotifier, String>(
  ProfileNameNotifier.new,
);
