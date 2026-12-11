import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:ui' show PlatformDispatcher;

import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:package_info_plus/package_info_plus.dart';
import 'package:shared_preferences/shared_preferences.dart';

import '../../core/l10n/app_strings.dart';
import '../../core/providers/providers.dart';
import '../../core/settings/app_settings.dart';

/// Actualización dentro de la app (sideload desde GitHub, NO Play Store).
///
/// Fuente de verdad: `update.json` en la raíz del repo (rama flutter-2.0),
/// leído de raw.githubusercontent (sin límite de API, sin auth).
///
/// REGLA DE VERSIONES: cada vez que sube el versionCode en `pubspec.yaml`,
/// hay que actualizar `update.json` EN EL MISMO PUSH (versionName,
/// versionCode y notes). Si no, la app vieja avisa de una versión cuyo APK
/// aún no existe (el chequeo HEAD lo ataja, pero el aviso llegaría tarde).
/// `minVersionCode` es el mecanismo para forzar: una instalada por debajo
/// de ese número ve la pantalla de actualización obligatoria, sin "Más
/// tarde". Para forzar una versión, súbelo en el mismo push que el release.
///
/// Flujo: al abrir la app se revisa como máximo 1 vez al día (la fecha
/// queda en SharedPreferences) + botón manual en Ajustes. Antes de avisar
/// se verifica con un HEAD que el apkUrl responde 200, así no se avisa en
/// la ventana en que update.json ya dice que hay versión nueva pero CI
/// aún no publicó el APK. Sin internet o si el chequeo falla, la app se
/// usa normal, sin bloquear nada.
///
/// Fase 4.0: el fallo de "Buscar actualizaciones" ya no se esconde
/// detrás del genérico "Revisa tu conexión": el motivo real (sin red /
/// tiempo agotado / respuesta inválida) va a la UI y al registro
/// (`action_plain.log`). El connectTimeout es de 30 s y el JSON se
/// decodifica a mano (raw.githubusercontent lo sirve como text/plain).
///
/// La descarga va con Dio (progreso) al caché de la app y la instalación
/// la abre el host nativo (`installApk` en MainActivity: FileProvider +
/// ACTION_VIEW). El paquete `in_app_update` NO sirve aquí: solo funciona
/// con Play Store, y esto es sideload desde GitHub.
class UpdateInfo {
  const UpdateInfo({
    required this.versionName,
    required this.versionCode,
    required this.minVersionCode,
    required this.apkUrl,
    required this.notes,
  });

  factory UpdateInfo.fromJson(Map<String, dynamic> json) => UpdateInfo(
    versionName: json['versionName'] as String? ?? '',
    versionCode: (json['versionCode'] as num?)?.toInt() ?? 0,
    minVersionCode: (json['minVersionCode'] as num?)?.toInt() ?? 0,
    apkUrl: json['apkUrl'] as String? ?? '',
    notes: json['notes'] as String? ?? '',
  );

  final String versionName;
  final int versionCode;
  final int minVersionCode;
  final String apkUrl;
  final String notes;

  Map<String, dynamic> toJson() => <String, dynamic>{
    'versionName': versionName,
    'versionCode': versionCode,
    'minVersionCode': minVersionCode,
    'apkUrl': apkUrl,
    'notes': notes,
  };
}

enum UpdateStatus {
  /// Nada pendiente (o revisión de hoy ya hecha sin novedad).
  idle,

  /// Revisando update.json.
  checking,

  /// Revisión manual: ya tienes la versión más reciente.
  upToDate,

  /// Hay versión nueva, pero se puede posponer.
  optional,

  /// Instalada < minVersionCode: bloquea la app hasta actualizar.
  forced,

  /// Descargando el APK.
  downloading,

  /// La descarga falló (reintentable desde la UI).
  downloadFailed,

  /// Falta el permiso "Instalar apps desconocidas" para esta app.
  permissionNeeded,

  /// La revisión manual falló (sin internet o update.json caído).
  checkFailed,
}

class UpdateState {
  const UpdateState({
    this.status = UpdateStatus.idle,
    this.info,
    this.installedVersionName,
    this.installedVersionCode,
    this.progress = 0,
    this.error,
    this.isForced = false,
  });

  final UpdateStatus status;
  final UpdateInfo? info;
  final String? installedVersionName;
  final int? installedVersionCode;

  /// Progreso de descarga 0..1.
  final double progress;
  final String? error;

  /// True mientras el flujo es el forzado (pantalla de bloqueo): se
  /// mantiene en downloading/downloadFailed/permissionNeeded para que la
  /// pantalla de bloqueo no se quite a media descarga.
  final bool isForced;

  UpdateState copyWith({
    UpdateStatus? status,
    UpdateInfo? info,
    String? installedVersionName,
    int? installedVersionCode,
    double? progress,
    String? error,
    bool? isForced,
  }) => UpdateState(
    status: status ?? this.status,
    info: info ?? this.info,
    installedVersionName: installedVersionName ?? this.installedVersionName,
    installedVersionCode: installedVersionCode ?? this.installedVersionCode,
    progress: progress ?? this.progress,
    error: error,
    isForced: isForced ?? this.isForced,
  );
}

class UpdateController extends Notifier<UpdateState> {
  static const String updateJsonUrl =
      'https://raw.githubusercontent.com/jannyfuentes60-netizen/'
      'PocoyiTUBE-Music/flutter-2.0/update.json';

  static const String _kLastCheckMs = 'update_last_check_ms';
  static const String _kLastInfo = 'update_last_info_json';
  static const String _kDismissedVersion = 'update_dismissed_version_code';

  static const Duration _checkInterval = Duration(hours: 24);
  static const String _apkFileName = 'pocoyitube-update.apk';

  late final Dio _dio = Dio(
    BaseOptions(
      // Fase 4.0: 30 s de conexión (la red del teléfono ha medido
      // hasta 5-7 s de primer byte en los streams; 10 s era corto).
      connectTimeout: const Duration(seconds: 30),
      receiveTimeout: const Duration(seconds: 30),
    ),
  );

  AppStrings get _strings {
    final selected = ref.read(appLanguageProvider);
    final code = switch (selected) {
      AppLanguage.spanish => 'es',
      AppLanguage.english => 'en',
      AppLanguage.system =>
        PlatformDispatcher.instance.locale.languageCode == 'en' ? 'en' : 'es',
    };
    return AppStrings(code);
  }

  @override
  UpdateState build() {
    // Sin red: la última info guardada ya decide si hay una forzada,
    // para que la pantalla de bloqueo aparezca al instante al abrir.
    unawaited(_loadCached());
    return const UpdateState();
  }

  Future<void> _loadCached() async {
    final prefs = await SharedPreferences.getInstance();
    final packageInfo = await PackageInfo.fromPlatform();
    final installed = int.tryParse(packageInfo.buildNumber) ?? 0;
    final raw = prefs.getString(_kLastInfo);
    if (raw == null) {
      state = state.copyWith(
        installedVersionName: packageInfo.version,
        installedVersionCode: installed,
      );
      return;
    }
    final info = UpdateInfo.fromJson(jsonDecode(raw) as Map<String, dynamic>);
    _apply(
      info,
      installed: installed,
      installedVersionName: packageInfo.version,
      dismissedVersion: prefs.getInt(_kDismissedVersion) ?? 0,
      manual: false,
    );
  }

  /// Revisa si hay actualización. `manual: true` (botón de Ajustes)
  /// ignora el intervalo de 24 h y la versión pospuesta con "Más tarde".
  Future<void> checkUpdate({bool manual = false}) async {
    if (state.status == UpdateStatus.checking ||
        state.status == UpdateStatus.downloading) {
      return;
    }
    final prefs = await SharedPreferences.getInstance();
    final now = DateTime.now().millisecondsSinceEpoch;
    final lastCheck = prefs.getInt(_kLastCheckMs) ?? 0;
    if (!manual && now - lastCheck < _checkInterval.inMilliseconds) {
      // Revisado hoy: re-evalúa lo guardado, sin red.
      await _loadCached();
      return;
    }
    state = state.copyWith(status: UpdateStatus.checking);
    try {
      // Fase 4.0: raw.githubusercontent sirve el JSON con
      // Content-Type text/plain, así que Dio lo devuelve como String:
      // se decodifica a mano en vez de asumir Map.
      final response = await _dio.get<String>(
        updateJsonUrl,
        options: Options(responseType: ResponseType.plain),
      );
      final body = response.data;
      if (response.statusCode != 200 || body == null) {
        throw DioException(
          requestOptions: response.requestOptions,
          response: response,
          type: DioExceptionType.badResponse,
        );
      }
      final decoded = jsonDecode(body);
      if (decoded is! Map<String, dynamic>) {
        throw const FormatException('update.json no es un objeto JSON');
      }
      final info = UpdateInfo.fromJson(decoded);
      if (info.versionCode <= 0 || info.apkUrl.isEmpty) {
        throw const FormatException('update.json inválido');
      }
      await prefs.setInt(_kLastCheckMs, now);
      await prefs.setString(_kLastInfo, jsonEncode(info.toJson()));
      final packageInfo = await PackageInfo.fromPlatform();
      final installed = int.tryParse(packageInfo.buildNumber) ?? 0;
      await _evaluate(
        info,
        installed: installed,
        installedVersionName: packageInfo.version,
        dismissedVersion: prefs.getInt(_kDismissedVersion) ?? 0,
        manual: manual,
      );
    } catch (e) {
      // Fase 4.0: el motivo real, no el genérico "Revisa tu
      // conexión": la UI lo muestra y el registro lo guarda.
      final reason = _checkFailureReason(e, _strings);
      unawaited(
        ref
            .read(hostChannelProvider)
            .logLine('actualizador: fallo al revisar ($reason)'),
      );
      state = state.copyWith(
        status: manual ? UpdateStatus.checkFailed : UpdateStatus.idle,
        error: manual ? reason : null,
      );
    }
  }

  /// Motivo real de un fallo de revisión, para la UI y el registro.
  static String _checkFailureReason(Object e, AppStrings strings) {
    if (e is DioException) {
      return switch (e.type) {
        DioExceptionType.connectionTimeout ||
        DioExceptionType.sendTimeout ||
        DioExceptionType.receiveTimeout => strings.updateCheckTimeout,
        DioExceptionType.connectionError => strings.updateCheckConnection,
        DioExceptionType.badResponse => strings.updateCheckHttp(
          e.response?.statusCode ?? '?',
        ),
        DioExceptionType.cancel => strings.updateCheckCancelled,
        _ => strings.updateCheckNetwork(e.message ?? strings.networkError),
      };
    }
    if (e is FormatException) {
      return strings.updateJsonInvalid;
    }
    return strings.updateCheckFailed;
  }

  Future<void> _evaluate(
    UpdateInfo info, {
    required int installed,
    required String installedVersionName,
    required int dismissedVersion,
    required bool manual,
  }) async {
    if (info.versionCode <= installed) {
      state = state.copyWith(
        status: manual ? UpdateStatus.upToDate : UpdateStatus.idle,
        info: info,
        installedVersionName: installedVersionName,
        installedVersionCode: installed,
        isForced: false,
      );
      return;
    }
    // Hay versión nueva: ANTES de avisar, el APK tiene que existir
    // (CI puede tardar minutos en publicarlo tras el push).
    final apkReady = await _apkAvailable(info.apkUrl);
    if (apkReady == null) {
      // Error de red en el HEAD, no "aún no está lista": no se inventa
      // el motivo (fase 4.0).
      state = state.copyWith(
        status: manual ? UpdateStatus.checkFailed : UpdateStatus.idle,
        info: info,
        installedVersionName: installedVersionName,
        installedVersionCode: installed,
        error: manual ? _strings.updateReadyCheckFailed : null,
      );
      return;
    }
    if (!apkReady) {
      state = state.copyWith(
        status: manual ? UpdateStatus.checkFailed : UpdateStatus.idle,
        info: info,
        installedVersionName: installedVersionName,
        installedVersionCode: installed,
        error: manual ? _strings.updateNotReady : null,
      );
      return;
    }
    _apply(
      info,
      installed: installed,
      installedVersionName: installedVersionName,
      dismissedVersion: dismissedVersion,
      manual: manual,
    );
  }

  void _apply(
    UpdateInfo info, {
    required int installed,
    required String installedVersionName,
    required int dismissedVersion,
    required bool manual,
  }) {
    if (info.versionCode <= installed) {
      state = state.copyWith(
        status: UpdateStatus.idle,
        info: info,
        installedVersionName: installedVersionName,
        installedVersionCode: installed,
        isForced: false,
      );
      return;
    }
    if (installed < info.minVersionCode) {
      state = state.copyWith(
        status: UpdateStatus.forced,
        info: info,
        installedVersionName: installedVersionName,
        installedVersionCode: installed,
        isForced: true,
      );
      return;
    }
    if (!manual && dismissedVersion >= info.versionCode) {
      // Pospuesta con "Más tarde": no insistir hasta la próxima revisión.
      state = state.copyWith(
        status: UpdateStatus.idle,
        info: info,
        installedVersionName: installedVersionName,
        installedVersionCode: installed,
        isForced: false,
      );
      return;
    }
    state = state.copyWith(
      status: UpdateStatus.optional,
      info: info,
      installedVersionName: installedVersionName,
      installedVersionCode: installed,
      isForced: false,
    );
  }

  /// El APK del release ya está publicado (HEAD 200). Devuelve null
  /// si el HEAD falló por red (distinto de "aún no publicado").
  Future<bool?> _apkAvailable(String url) async {
    try {
      final response = await _dio.head(url);
      return response.statusCode == 200;
    } on DioException catch (e) {
      unawaited(
        ref
            .read(hostChannelProvider)
            .logLine(
              'actualizador: HEAD del APK falló (${e.type}: ${e.message})',
            ),
      );
      return null;
    }
  }

  /// "Más tarde": no volver a avisar de esta versión hasta la próxima
  /// revisión (manual o al día siguiente).
  Future<void> dismissOptional() async {
    final versionCode = state.info?.versionCode;
    if (versionCode != null) {
      final prefs = await SharedPreferences.getInstance();
      await prefs.setInt(_kDismissedVersion, versionCode);
    }
    state = state.copyWith(status: UpdateStatus.idle, isForced: false);
  }

  /// Descarga el APK al caché de la app y abre el instalador del sistema.
  /// Si falta el permiso de "Instalar apps desconocidas", el estado pasa
  /// a permissionNeeded y la UI guía a Ajustes del sistema.
  Future<void> startDownload() async {
    final info = state.info;
    if (info == null) return;
    final host = ref.read(hostChannelProvider);
    final canInstall = await host.canInstallPackages();
    if (!canInstall) {
      state = state.copyWith(status: UpdateStatus.permissionNeeded);
      return;
    }
    state = state.copyWith(status: UpdateStatus.downloading, progress: 0);
    // Directory.systemTemp en Android es el caché de la app, que es justo
    // lo que sirve el FileProvider ya declarado (cache-path en
    // file_paths.xml). Nada de /sdcard ni del navegador.
    final file = File('${Directory.systemTemp.path}/$_apkFileName');
    try {
      await _dio.download(
        info.apkUrl,
        file.path,
        options: Options(receiveTimeout: const Duration(minutes: 10)),
        onReceiveProgress: (received, total) {
          if (total > 0) {
            state = state.copyWith(
              status: UpdateStatus.downloading,
              progress: received / total,
            );
          }
        },
        deleteOnError: true,
      );
      final launched = await host.installApk(file.path);
      if (!launched) {
        state = state.copyWith(
          status: UpdateStatus.downloadFailed,
          error: _strings.installerOpenFailed,
        );
      }
      // Si el instalador abrió, la app pasa a segundo plano; al volver,
      // la versión nueva ya está instalada (o el usuario canceló).
    } on DioException catch (e) {
      state = state.copyWith(
        status: UpdateStatus.downloadFailed,
        error: _strings.updateDownloadFailedReason(
          e.message ?? _strings.networkError,
        ),
      );
    }
  }

  /// Abre Ajustes del sistema en "Instalar apps desconocidas" para esta
  /// app. Al volver, el usuario toca Actualizar de nuevo.
  Future<void> openInstallSettings() async {
    await ref.read(hostChannelProvider).openUnknownSourcesSettings();
  }
}

final updateControllerProvider =
    NotifierProvider<UpdateController, UpdateState>(UpdateController.new);
