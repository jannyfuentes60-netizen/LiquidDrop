## Licencia

Esta app es software libre bajo la **GNU General Public License v3.0** (ver `LICENSE`). El streaming usa [InnerTubeX](https://github.com/MetrolistGroup/innertubex) (GPL-3.0); las descargas usan yt-dlp.

Partes de la pantalla de inicio, del efecto liquid glass y del comportamiento de la barra inferior están adaptadas de [Mornye](https://github.com/mornyeapp/Mornye), Copyright 2026 zarzet, bajo la GNU Lesser General Public License v3.0 (LGPL-3.0-only). Ver `NOTICE` y `licenses/Mornye-LGPL-3.0.txt` para los términos completos.

<div align="center">
<img width="1200" height="475" alt="GHBanner" src="https://ai.google.dev/static/site-assets/images/share-ais-513315318.png" />
</div>

# Run and deploy your AI Studio app

This contains everything you need to run your app locally.

View your app in AI Studio: https://ai.studio/apps/05d5297e-67dd-46f4-993d-14a437105935

## Run Locally

**Prerequisites:**  [Android Studio](https://developer.android.com/studio)


1. Open Android Studio
2. Select **Open** and choose the directory containing this project
3. Allow Android Studio to fix any incompatibilities as it imports the project.
4. Create a file named `.env` in the project directory and set `GEMINI_API_KEY` in that file to your Gemini API key (see `.env.example` for an example)
5. Remove this line from the app's `build.gradle.kts` file: `signingConfig = signingConfigs.getByName("debugConfig")`
6. Run the app on an emulator or physical device
7. If you have already published your app in AI Studio, please [request upload key reset](https://support.google.com/googleplay/android-developer/answer/9842756#zippy=%2Crequest-an-upload-key-reset) in Google Play Console.
