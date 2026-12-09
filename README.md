# PocoyiTUBE Music — versión Flutter (2.0.0)

Rewrite desde cero en Flutter de la app Android PocoyiTUBE Music
(antes Kotlin nativo + Jetpack Compose). La UI es Flutter/Dart; el motor
sigue en el host nativo Android (Kotlin) y se expone por platform
channels, así no se pierde nada de lo que ya jala.

## Estado

Fase 1 (scaffold): la app arranca con Inicio / Buscar / Descargas /
Ajustes, barra inferior de dos estados con vidrio Mornye y mini
reproductor. El motor nativo NO está conectado todavía: las pantallas
muestran estado vacío y lo dicen. Ver
`../goals/liquiddrop-apk/hidden_files/flutter-migracion-plan.md`
(en el workspace del agente; no se versiona aquí).

## App distinta

- **applicationId: `djfaraon.pocoyitube.music`** (decisión del usuario,
  2026-12-08). Es una app DISTINTA en Android: **no instala encima de la
  versión Kotlin** (`com.aistudio.liquiddrop.vrmxkp`). Hay que desinstalar
  la vieja primero, o convivirán las dos.
- Misma firma (keystore SHA-256 `72:6B:…:90:42`, secreto `KEYSTORE_BASE64`
  en GitHub). La biblioteca interna (Room, historial) no se traspasa;
  solo quedan en disco los archivos ya descargados en
  `Music/PocoyiTUBE Music`.
- Versión: 2.0.0+1 (el "2.0 pública").

## Arquitectura

```
lib/
  main.dart                  Punto de entrada (ProviderScope)
  app.dart                   GoRouter: shell con 4 pestañas + /player
  core/
    models/media.dart        MediaItem, HomeSection, PlayerState, ...
    theme/mornye_tokens.dart Paleta y springs exactos de Mornye
    channels/host_channel.dart MethodChannel + EventChannels al host
    providers/providers.dart Riverpod (mismo patrón que Mornye)
  widgets/mornye_glass.dart  LiquidGlass (liquid_glass_widgets 1.26.1)
  features/
    home/ search/ downloads/ settings/ player/
android/app/src/main/kotlin/djfaraon/pocoyitube/music/
  MainActivity.kt            Canales esbozados (fase 1: notImplemented)
```

Motor nativo (fase 2+, se copia del proyecto Kotlin sin tocarlo):
yt-dlp (youtubedl-android), escalera InnerTubeX → VISIONOS →
ANDROID_VR → yt-dlp android → yt-dlp web, ExoPlayer + MediaSession,
servicios en primer plano, Room/DataStore, Cast/DLNA/FCast,
LocalMediaServer, AppLog, ShareOverlayActivity.

## Vidrio

`liquid_glass_widgets` 1.26.1 (pub.dev, MIT, Sebastian Degenaar) — el
mismo paquete que usa Mornye (ellos usan 1.23.0). Presets ios27Light /
ios27Dark / ios27Indicator con los valores exactos de Mornye, bodyShade
oscuro 0.55. NADA de AGSL: el port de shaders AGSL es lo que mataba el
RenderThread del Galaxy A07 (Mali-G57). Modos FULL / FROST / OFF en
Ajustes.

## Compilar

Flutter **3.47.9** (fijado, el mismo que sí abre en el A07), JDK 17,
Android SDK con la plataforma de `compileSdk` (fase 2: 37).

```bash
flutter pub get
flutter analyze
flutter build apk --debug
```

En CI (`.github/workflows/build.yml`) el keystore se restaura del
secreto `KEYSTORE_BASE64` a `~/.android/debug.keystore` y el APK se
publica en el release `debug-latest` (descarga directa).

## Licencias

- Este proyecto: **GPL-3.0** (`LICENSE`).
- Mornye (inicio, vidrio, barra, animaciones): **LGPL-3.0-only**,
  Copyright 2026 zarzet — ver `NOTICE` y
  `licenses/Mornye-LGPL-3.0.txt`.
- `liquid_glass_widgets`: MIT.
- InnerTubeX (motor, fase 2): GPL-3.0.
