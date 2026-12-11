import 'dart:async';

import 'package:flutter/cupertino.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../widgets/mornye_sheet.dart';
import '../downloads/mornye_client.dart';
import '../downloads/mornye_settings.dart';
import 'settings_layout.dart';

/// Ajustes → Servidor Mornye (4.5, pre-configurado en 4.6).
///
/// 4.6: la app ya trae los valores puestos (URL del Space, token web
/// y contraseña Subsonic del servidor Mornye del usuario) y funciona
/// desde el primer arranque sin que el usuario pegue nada. Esta
/// pantalla es para ver/cambiar los valores, por ejemplo si el usuario
/// rota las credenciales en Hugging Face → SoundX → Settings →
/// Variables and secrets.
///
/// Los valores que se cambian aquí se guardan en el teléfono con
/// `flutter_secure_storage` (Android: EncryptedSharedPreferences con
/// Keystore) y tienen prioridad sobre los valores por defecto.
///
/// ADVERTENCIA: el repo es público (GPL-3.0), así que las credenciales
/// por defecto van dentro del APK público. Es decisión explícita del
/// usuario (él lo pidió así para que la app pública funcione sin
/// configurar).
///
/// "Probar conexión" llama `GET /api/v1/info` con el token y luego
/// `GET /api/v1/extensions`: muestra la versión del servidor y
/// cuántas plataformas trae, o el motivo real si falla (token malo,
/// servidor dormido, sin red).
class MornyeServerScreen extends ConsumerStatefulWidget {
  const MornyeServerScreen({super.key});

  @override
  ConsumerState<MornyeServerScreen> createState() => _MornyeServerScreenState();
}

class _MornyeServerScreenState extends ConsumerState<MornyeServerScreen> {
  final _urlController = TextEditingController();
  final _tokenController = TextEditingController();
  final _userController = TextEditingController();
  final _passwordController = TextEditingController();
  bool _loaded = false;
  bool _testing = false;
  bool _saving = false;
  bool _showPassword = false;
  String? _testResult;
  bool _testOk = false;

  @override
  void dispose() {
    _urlController.dispose();
    _tokenController.dispose();
    _userController.dispose();
    _passwordController.dispose();
    super.dispose();
  }

  void _fillFrom(MornyeSettings settings) {
    _urlController.text = settings.baseUrl;
    _tokenController.text = settings.webToken;
    _userController.text = settings.subsonicUser;
    _passwordController.text = settings.subsonicPassword;
  }

  MornyeSettings _fromFields() => MornyeSettings(
    baseUrl: _urlController.text,
    webToken: _tokenController.text,
    subsonicUser: _userController.text,
    subsonicPassword: _passwordController.text,
  );

  Future<void> _save() async {
    if (_saving) return;
    setState(() => _saving = true);
    await ref.read(mornyeSettingsProvider.notifier).save(_fromFields());
    if (!mounted) return;
    setState(() => _saving = false);
    ScaffoldMessenger.of(
      context,
    ).showSnackBar(const SnackBar(content: Text('Servidor Mornye guardado.')));
  }

  Future<void> _test() async {
    if (_testing) return;
    setState(() {
      _testing = true;
      _testResult = null;
    });
    final settings = _fromFields();
    if (!settings.isConfigured) {
      if (!mounted) return;
      setState(() {
        _testing = false;
        _testOk = false;
        _testResult = 'Faltan el token web y la contraseña Subsonic.';
      });
      return;
    }
    try {
      final client = MornyeClient(settings);
      final info = await client.info();
      final providers = await client.extensions();
      final name = info['name'] as String? ?? 'Mornye';
      final version = info['version'] as String? ?? '';
      final installed = providers.where((p) => p.installed).length;
      if (!mounted) return;
      setState(() {
        _testing = false;
        _testOk = true;
        _testResult =
            'Conectado: $name ${version.isEmpty ? '' : 'v$version'} · '
            '$installed ${installed == 1 ? 'plataforma' : 'plataformas'} '
            'instaladas.';
      });
    } on MornyeException catch (e) {
      if (!mounted) return;
      setState(() {
        _testing = false;
        _testOk = false;
        _testResult = e.message;
      });
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _testing = false;
        _testOk = false;
        _testResult = 'No se pudo probar la conexión: $e';
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    final settings = ref.watch(mornyeSettingsProvider);
    // El provider carga async desde el almacén seguro: cuando llegan
    // los valores guardados, rellenar los campos (sin pisar lo que el
    // usuario ya escribió).
    ref.listen<MornyeSettings>(mornyeSettingsProvider, (previous, next) {
      if (_tokenController.text.isEmpty && _passwordController.text.isEmpty) {
        _fillFrom(next);
      }
    });
    if (!_loaded) {
      _loaded = true;
      _fillFrom(settings);
    }
    final theme = Theme.of(context);
    return Scaffold(
      body: CustomScrollView(
        slivers: <Widget>[
          const SliverToBoxAdapter(
            child: MornyeSheetPageHeader(title: 'Servidor Mornye'),
          ),
          SliverPadding(
            padding: const EdgeInsets.only(top: 8, bottom: 96),
            sliver: SliverList(
              delegate: SliverChildListDelegate(<Widget>[
                SettingsGroupCard(
                  children: <Widget>[
                    _Field(
                      label: 'URL del servidor',
                      controller: _urlController,
                      hint: MornyeSettings.defaultBaseUrl,
                      keyboardType: TextInputType.url,
                    ),
                    _Field(
                      label: 'Token web',
                      controller: _tokenController,
                      hint: 'MORNYE_WEB_TOKEN',
                      obscure: true,
                    ),
                    _Field(
                      label: 'Usuario Subsonic',
                      controller: _userController,
                      hint: MornyeSettings.defaultSubsonicUser,
                    ),
                    _Field(
                      label: 'Contraseña Subsonic',
                      controller: _passwordController,
                      hint: 'MORNYE_SUBSONIC_PASSWORD',
                      obscure: !_showPassword,
                      suffix: IconButton(
                        icon: Icon(
                          _showPassword
                              ? CupertinoIcons.eye_slash
                              : CupertinoIcons.eye,
                        ),
                        tooltip: _showPassword ? 'Ocultar' : 'Mostrar',
                        onPressed: () =>
                            setState(() => _showPassword = !_showPassword),
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 16),
                SettingsGroupCard(
                  children: <Widget>[
                    SettingsRow(
                      icon: CupertinoIcons.checkmark_shield,
                      title: 'Probar conexión',
                      subtitle: 'Revisa que el servidor responda',
                      trailing: _testing
                          ? const SizedBox(
                              width: 24,
                              height: 24,
                              child: CircularProgressIndicator(strokeWidth: 2),
                            )
                          : null,
                      onTap: _testing ? null : _test,
                    ),
                    SettingsRow(
                      icon: CupertinoIcons.checkmark_circle,
                      title: 'Guardar',
                      subtitle: settings.isConfigured
                          ? 'Servidor configurado'
                          : 'Faltan el token y la contraseña',
                      trailing: _saving
                          ? const SizedBox(
                              width: 24,
                              height: 24,
                              child: CircularProgressIndicator(strokeWidth: 2),
                            )
                          : null,
                      onTap: _saving ? null : _save,
                    ),
                  ],
                ),
                if (_testResult != null)
                  Padding(
                    padding: const EdgeInsets.fromLTRB(24, 12, 24, 0),
                    child: Text(
                      _testResult!,
                      style: theme.textTheme.bodyMedium?.copyWith(
                        color: _testOk ? Colors.green : theme.colorScheme.error,
                      ),
                    ),
                  ),
                const SettingsNote(
                  text:
                      'La app ya viene pre-configurada con el servidor '
                      'Mornye del usuario (SoundX, Hugging Face): URL, '
                      'token web y contraseña Subsonic. Los valores de '
                      'esta pantalla son los que usa la app; si rotas '
                      'las credenciales en Hugging Face → SoundX → '
                      'Settings → Variables and secrets, actualízalos '
                      'aquí. Lo que cambias se guarda solo en este '
                      'teléfono; los valores de fábrica van dentro del '
                      'APK público.',
                ),
                const SettingsNote(
                  text:
                      'Si el servidor está dormido, la primera prueba '
                      'puede tardar: el Space despierta y Mornye '
                      'arranca. Si no responde, la hoja de descarga '
                      'ofrece bajar por YouTube.',
                ),
              ]),
            ),
          ),
        ],
      ),
    );
  }
}

/// Campo de texto de la subpágina, estilo fila de ajustes.
class _Field extends StatelessWidget {
  const _Field({
    required this.label,
    required this.controller,
    this.hint,
    this.obscure = false,
    this.keyboardType,
    this.suffix,
  });

  final String label;
  final TextEditingController controller;
  final String? hint;
  final bool obscure;
  final TextInputType? keyboardType;
  final Widget? suffix;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 12, 16, 12),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text(
            label,
            style: theme.textTheme.bodyMedium?.copyWith(
              fontWeight: FontWeight.w600,
            ),
          ),
          const SizedBox(height: 8),
          TextField(
            controller: controller,
            obscureText: obscure,
            keyboardType: keyboardType,
            autocorrect: false,
            enableSuggestions: false,
            onTapOutside: (_) => FocusManager.instance.primaryFocus?.unfocus(),
            decoration: InputDecoration(
              hintText: hint,
              suffixIcon: suffix,
              border: OutlineInputBorder(
                borderRadius: BorderRadius.circular(12),
              ),
              contentPadding: const EdgeInsets.symmetric(
                horizontal: 12,
                vertical: 12,
              ),
            ),
          ),
        ],
      ),
    );
  }
}
