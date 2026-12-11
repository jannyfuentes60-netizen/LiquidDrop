import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'app.dart';
import 'core/providers/providers.dart';
import 'core/providers/runtime_profile_provider.dart';
import 'core/settings/app_settings.dart';

/// Punto de entrada de PocoyiTUBE Music (Flutter).
///
/// La UI es 100% Flutter/Dart. El motor (yt-dlp, InnerTubeX, ExoPlayer,
/// MediaSession, servicios, Room, Cast/DLNA/FCast) vive en el host nativo
/// Android (Kotlin) y se expone por platform channels
/// (ver `lib/core/channels/host_channel.dart`).
///
/// Perfil de runtime como Mornye (mornyeapp/Mornye, main.dart
/// `_resolveRuntimeProfile`, commit a5ee06b): el vidrio se configura
/// por gama del dispositivo, no igual para todos:
///   - RAM >= ~6 GB (high): vidrio líquido premium, caché de imágenes
///     320 / 80 MB.
///   - RAM estándar (standard): SIN lente líquida ni blur de fondo por
///     defecto (nivel frosted: un blur simple compartido), caché
///     240 / 60 MB. Es el caso del Galaxy A07 de 4 GB: Mornye ahí no
///     usa la lente premium, y por eso se siente fluido.
///   - RAM <= ~2.5 GB (low): superficies planas, caché 120 / 24 MB.
/// El usuario puede forzar FULL/FROST/OFF en Ajustes; esto solo fija
/// el arranque. Sin tope de fps: vsync manda (90/120/144 Hz).
Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  final tier = await _resolveTier();
  // 5.4: idioma, bandera de configuración inicial, vidrio elegido y
  // formato/calidad por defecto se precargan para que el primer
  // frame ya salga como el usuario lo dejó (sin parpadeo de idioma
  // ni de onboarding en quien ya lo completó).
  final prefs = await SharedPreferences.getInstance();
  final language = AppLanguage.fromName(
    prefs.getString(AppLanguageNotifier.preferenceKey),
  );
  final setupCompleted =
      prefs.getBool(InitialSetupNotifier.preferenceKey) ?? false;
  final savedGlass = GlassMode.values.firstWhere(
    (mode) => mode.name == prefs.getString(GlassModeNotifier.preferenceKey),
    orElse: () => tier.initialGlassMode,
  );
  final savedFormat = prefs.getString('download_default_format_v1');
  final savedBitrate = prefs.getString('download_default_bitrate_v1');
  final savedDepth = prefs.getInt('download_default_flac_depth_v1');
  final savedHeight = prefs.getInt('download_default_video_height_v1');
  final downloadDefaults = DownloadDefaults(
    format: DownloadDefaults.formats.contains(savedFormat)
        ? savedFormat!
        : 'MP3',
    audioBitrate: DownloadDefaults.audioBitrates.contains(savedBitrate)
        ? savedBitrate!
        : '320',
    flacBitDepth: DownloadDefaults.flacBitDepths.contains(savedDepth)
        ? savedDepth!
        : 16,
    videoHeight: savedHeight == null || savedHeight < 0 ? null : savedHeight,
  );
  final imageCache = PaintingBinding.instance.imageCache;
  imageCache.maximumSize = tier.imageCacheMaximumSize;
  imageCache.maximumSizeBytes = tier.imageCacheMaximumSizeBytes;
  runApp(
    ProviderScope(
      overrides: [
        lowEndDeviceProvider.overrideWithValue(tier.lowEnd),
        deviceSupportsBackdropBlurProvider.overrideWithValue(
          tier.enableBackdropBlur,
        ),
        deviceSupportsLiquidGlassProvider.overrideWithValue(
          tier.enableBackdropBlur,
        ),
        glassModeProvider.overrideWith(() => GlassModeNotifier(savedGlass)),
        appLanguageProvider.overrideWith(() => AppLanguageNotifier(language)),
        initialSetupCompletedProvider.overrideWith(
          () => InitialSetupNotifier(setupCompleted),
        ),
        downloadDefaultsProvider.overrideWith(
          () => DownloadDefaultsNotifier(downloadDefaults),
        ),
      ],
      child: const PocoyiTubeApp(),
    ),
  );
}

class _Tier {
  const _Tier({
    required this.lowEnd,
    required this.enableBackdropBlur,
    required this.initialGlassMode,
    required this.imageCacheMaximumSize,
    required this.imageCacheMaximumSizeBytes,
  });

  final bool lowEnd;
  final bool enableBackdropBlur;
  final GlassMode initialGlassMode;
  final int imageCacheMaximumSize;
  final int imageCacheMaximumSizeBytes;

  static const low = _Tier(
    lowEnd: true,
    enableBackdropBlur: false,
    initialGlassMode: GlassMode.off,
    imageCacheMaximumSize: 120,
    imageCacheMaximumSizeBytes: 24 << 20,
  );
  static const standard = _Tier(
    lowEnd: false,
    enableBackdropBlur: false,
    initialGlassMode: GlassMode.frost,
    imageCacheMaximumSize: 240,
    imageCacheMaximumSizeBytes: 60 << 20,
  );
  static const high = _Tier(
    lowEnd: false,
    enableBackdropBlur: true,
    initialGlassMode: GlassMode.full,
    imageCacheMaximumSize: 320,
    imageCacheMaximumSizeBytes: 80 << 20,
  );
}

/// RAM total desde /proc/meminfo (sin plugin nuevo). Si no se puede
/// leer, estándar (el default seguro de Mornye).
Future<_Tier> _resolveTier() async {
  try {
    final meminfo = await File('/proc/meminfo').readAsString();
    final match = RegExp(r'MemTotal:\s+(\d+)\s+kB').firstMatch(meminfo);
    final totalMb = (int.tryParse(match?.group(1) ?? '') ?? 0) ~/ 1024;
    if (totalMb <= 0) return _Tier.standard;
    if (totalMb <= 2500) return _Tier.low;
    if (totalMb >= 6000) return _Tier.high;
    return _Tier.standard;
  } catch (_) {
    return _Tier.standard;
  }
}
