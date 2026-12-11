import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';

/// Ajustes del servidor Mornye (Ajustes → Servidor Mornye).
///
/// 4.6: la app viene PRE-CONFIGURADA. Las credenciales del servidor
/// Mornye del usuario (SoundX, Hugging Face) van como valores por
/// defecto en el código, así la app funciona desde el primer arranque
/// sin que el usuario tenga que pegar nada: al abrir la hoja de
/// descarga Mornye, `isConfigured` ya es verdadero. Ajustes →
/// Servidor Mornye sigue existiendo para ver/cambiar los valores (por
/// ejemplo si el usuario rota las credenciales en Hugging Face).
///
/// - URL: prellenada con el Space del usuario.
/// - Token web: protege `/api/v1` (se manda como `?token=`).
/// - Usuario + contraseña Subsonic: protegen `/rest` (auth Subsonic).
///
/// Las credenciales que el usuario CAMBIA en Ajustes se guardan en el
/// teléfono con `flutter_secure_storage` (en Android usa
/// EncryptedSharedPreferences con Android Keystore) y tienen prioridad
/// sobre los valores por defecto.
///
/// ADVERTENCIA: el repo es público (GPL-3.0), así que las credenciales
/// por defecto quedan dentro del APK público y cualquiera puede
/// extraerlas y usar el servidor. Es decisión explícita del usuario
/// (él lo pidió así para que la app pública funcione sin configurar).
/// No "arreglar" esto quitando los valores por defecto sin que él lo
/// pida.
class MornyeSettings {
  const MornyeSettings({
    this.baseUrl = defaultBaseUrl,
    this.webToken = defaultWebToken,
    this.subsonicUser = defaultSubsonicUser,
    this.subsonicPassword = defaultSubsonicPassword,
  });

  static const String defaultBaseUrl = 'https://djfaraon-soundx.hf.space';
  static const String defaultSubsonicUser = 'mornye';

  /// Token web del servidor Mornye (`MORNYE_WEB_TOKEN` en el Space
  /// DJFARAON/SoundX, HF → SoundX → Settings → Variables and secrets).
  /// Protege `/api/v1`.
  ///
  /// VALOR PRE-CONFIGURADO (4.6). PENDIENTE: reemplazar el marcador
  /// por el valor real del secreto antes del push; sin el valor real
  /// la 4.6 se comporta como la 4.5 (pide configurar).
  static const String defaultWebToken = 'Robuxgratis';

  /// Contraseña Subsonic (`MORNYE_SUBSONIC_PASSWORD` en el Space
  /// DJFARAON/SoundX, HF → SoundX → Settings → Variables and secrets).
  /// Protege `/rest` (usuario `mornye`).
  ///
  /// VALOR PRE-CONFIGURADO (4.6). PENDIENTE: reemplazar el marcador
  /// por el valor real del secreto antes del push; sin el valor real
  /// la 4.6 se comporta como la 4.5 (pide configurar).
  static const String defaultSubsonicPassword =
      'Djfaraonontop';

  final String baseUrl;
  final String webToken;
  final String subsonicUser;
  final String subsonicPassword;

  /// Configurado = hay token web Y contraseña Subsonic. Con los
  /// valores por defecto de la 4.6 esto ya es verdadero desde el
  /// primer arranque, sin que el usuario pegue nada.
  bool get isConfigured =>
      baseUrl.trim().isNotEmpty &&
      webToken.trim().isNotEmpty &&
      subsonicPassword.isNotEmpty;

  MornyeSettings copyWith({
    String? baseUrl,
    String? webToken,
    String? subsonicUser,
    String? subsonicPassword,
  }) => MornyeSettings(
    baseUrl: baseUrl ?? this.baseUrl,
    webToken: webToken ?? this.webToken,
    subsonicUser: subsonicUser ?? this.subsonicUser,
    subsonicPassword: subsonicPassword ?? this.subsonicPassword,
  );
}

class MornyeSettingsNotifier extends Notifier<MornyeSettings> {
  static const _baseUrlKey = 'mornye_base_url';
  static const _webTokenKey = 'mornye_web_token';
  static const _subsonicUserKey = 'mornye_subsonic_user';
  static const _subsonicPasswordKey = 'mornye_subsonic_password';

  static const _storage = FlutterSecureStorage();

  bool _disposed = false;

  @override
  MornyeSettings build() {
    ref.onDispose(() => _disposed = true);
    unawaited(_load());
    return const MornyeSettings();
  }

  /// 4.6: migración única. En la 4.5 el usuario tenía que pegar las
  /// credenciales a mano; si pegó una contraseña inventada (o dejó los
  /// campos vacíos), esa quedó guardada y la 4.6 seguiría usándola.
  /// La primera vez que corre la 4.6, se escriben los valores
  /// pre-configurados por encima de lo guardado y se marca la
  /// migración como hecha (idempotente: si la app muere a mitad, la
  /// próxima corrida la reintenta). Después de eso, lo que el usuario
  /// cambie en Ajustes se respeta.
  static const _defaultsV46Key = 'mornye_defaults_v46_applied';

  Future<void> _load() async {
    final baseUrl = await _storage.read(key: _baseUrlKey);
    final webToken = await _storage.read(key: _webTokenKey);
    final subsonicUser = await _storage.read(key: _subsonicUserKey);
    final subsonicPassword = await _storage.read(key: _subsonicPasswordKey);
    if (_disposed) return;
    final migrated = await _storage.read(key: _defaultsV46Key);
    if (migrated != '1') {
      const defaults = MornyeSettings();
      state = defaults;
      await _storage.write(key: _baseUrlKey, value: defaults.baseUrl);
      await _storage.write(key: _webTokenKey, value: defaults.webToken);
      await _storage.write(
        key: _subsonicUserKey,
        value: defaults.subsonicUser,
      );
      await _storage.write(
        key: _subsonicPasswordKey,
        value: defaults.subsonicPassword,
      );
      await _storage.write(key: _defaultsV46Key, value: '1');
      return;
    }
    state = MornyeSettings(
      baseUrl: (baseUrl == null || baseUrl.trim().isEmpty)
          ? MornyeSettings.defaultBaseUrl
          : baseUrl.trim(),
      // Sin valor guardado (primer arranque) o campo vacío: usar el
      // valor pre-configurado de la 4.6.
      webToken: (webToken == null || webToken.trim().isEmpty)
          ? MornyeSettings.defaultWebToken
          : webToken.trim(),
      subsonicUser: (subsonicUser == null || subsonicUser.trim().isEmpty)
          ? MornyeSettings.defaultSubsonicUser
          : subsonicUser.trim(),
      subsonicPassword:
          (subsonicPassword == null || subsonicPassword.isEmpty)
          ? MornyeSettings.defaultSubsonicPassword
          : subsonicPassword,
    );
  }

  Future<void> save(MornyeSettings next) async {
    final trimmed = MornyeSettings(
      baseUrl: next.baseUrl.trim().isEmpty
          ? MornyeSettings.defaultBaseUrl
          : next.baseUrl.trim(),
      // Campo vacío = volver al valor pre-configurado de la app.
      webToken: next.webToken.trim().isEmpty
          ? MornyeSettings.defaultWebToken
          : next.webToken.trim(),
      subsonicUser: next.subsonicUser.trim().isEmpty
          ? MornyeSettings.defaultSubsonicUser
          : next.subsonicUser.trim(),
      subsonicPassword: next.subsonicPassword.isEmpty
          ? MornyeSettings.defaultSubsonicPassword
          : next.subsonicPassword,
    );
    state = trimmed;
    await _storage.write(key: _baseUrlKey, value: trimmed.baseUrl);
    await _storage.write(key: _webTokenKey, value: trimmed.webToken);
    await _storage.write(key: _subsonicUserKey, value: trimmed.subsonicUser);
    await _storage.write(
      key: _subsonicPasswordKey,
      value: trimmed.subsonicPassword,
    );
  }

  /// Borra las credenciales guardadas por el usuario y vuelve a los
  /// valores pre-configurados de la app (4.6).
  Future<void> clearCredentials() async {
    state = const MornyeSettings();
    await _storage.delete(key: _webTokenKey);
    await _storage.delete(key: _subsonicPasswordKey);
    await _storage.delete(key: _subsonicUserKey);
  }
}

final mornyeSettingsProvider =
    NotifierProvider<MornyeSettingsNotifier, MornyeSettings>(
      MornyeSettingsNotifier.new,
    );
