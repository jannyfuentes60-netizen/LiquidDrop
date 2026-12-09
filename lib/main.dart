import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'app.dart';

/// Punto de entrada de PocoyiTUBE Music (Flutter).
///
/// La UI es 100% Flutter/Dart. El motor (yt-dlp, InnerTubeX, ExoPlayer,
/// MediaSession, servicios, Room, Cast/DLNA/FCast) vive en el host nativo
/// Android (Kotlin) y se expone por platform channels
/// (ver `lib/core/channels/host_channel.dart`).
///
/// Fase 1 del plan de migración: scaffold + CI. El canal nativo aún no está
/// conectado (fase 2): la UI arranca con estado vacío y avisa que el motor
/// no está conectado, sin crashear.
void main() {
  WidgetsFlutterBinding.ensureInitialized();
  runApp(const ProviderScope(child: PocoyiTubeApp()));
}
