import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';

/// Ajustes del servidor Mornye (Ajustes → Servidor Mornye).
///
/// Las credenciales se guardan en el teléfono con
/// `flutter_secure_storage` (en Android usa EncryptedSharedPreferences
/// con Android Keystore). NUNCA van en el repo (es público) ni en el
/// código: el usuario las copia una sola vez desde Hugging Face →
/// SoundX → Settings → Variables and secrets.
///
/// - URL: prellenada con el Space del usuario.
/// - Token web: protege `/api/v1` (se manda como `?token=`).
/// - Usuario + contraseña Subsonic: protegen `/rest` (auth Subsonic).
class MornyeSettings {
  const MornyeSettings({
    this.baseUrl = defaultBaseUrl,
    this.webToken = '',
    this.subsonicUser = defaultSubsonicUser,
    this.subsonicPassword = '',
  });

  static const String defaultBaseUrl = 'https://djfaraon-soundx.hf.space';
  static const String defaultSubsonicUser = 'mornye';

  final String baseUrl;
  final String webToken;
  final String subsonicUser;
  final String subsonicPassword;

  /// Configurado = hay token web Y contraseña Subsonic. Sin ellos la
  /// hoja de descarga no puede hablar con el servidor y lo dice.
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

  Future<void> _load() async {
    final baseUrl = await _storage.read(key: _baseUrlKey);
    final webToken = await _storage.read(key: _webTokenKey);
    final subsonicUser = await _storage.read(key: _subsonicUserKey);
    final subsonicPassword = await _storage.read(key: _subsonicPasswordKey);
    if (_disposed) return;
    state = MornyeSettings(
      baseUrl: (baseUrl == null || baseUrl.trim().isEmpty)
          ? MornyeSettings.defaultBaseUrl
          : baseUrl.trim(),
      webToken: (webToken ?? '').trim(),
      subsonicUser: (subsonicUser == null || subsonicUser.trim().isEmpty)
          ? MornyeSettings.defaultSubsonicUser
          : subsonicUser.trim(),
      subsonicPassword: subsonicPassword ?? '',
    );
  }

  Future<void> save(MornyeSettings next) async {
    final trimmed = MornyeSettings(
      baseUrl: next.baseUrl.trim().isEmpty
          ? MornyeSettings.defaultBaseUrl
          : next.baseUrl.trim(),
      webToken: next.webToken.trim(),
      subsonicUser: next.subsonicUser.trim().isEmpty
          ? MornyeSettings.defaultSubsonicUser
          : next.subsonicUser.trim(),
      subsonicPassword: next.subsonicPassword,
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

  /// Borra las credenciales guardadas (deja la URL por defecto).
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
