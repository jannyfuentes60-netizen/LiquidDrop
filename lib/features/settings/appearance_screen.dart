import 'package:flutter/cupertino.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/providers/providers.dart';
import '../../widgets/mornye_chrome.dart';
import '../../widgets/mornye_sheet.dart';

/// Apariencia (fase 3.4): estilo, colores, transparencia del vidrio,
/// contornos, modo de vidrio, tema y fuente.
///
/// Espejo de Mornye (`lib/screens/settings/appearance_settings_page.dart`
/// + `appearance_settings_page_widgets.dart`, clon fresco 2026-12-09):
/// - "Estilo de la aplicación": filas Material / Mornye (Beta) con
///   check en el acento; debajo, la mini-preview "Biblioteca" con la
///   barra Inicio/Biblioteca/Buscar (`_ThemePreviewCard`).
/// - "Colores": 7 muestras (`_MornyeAccentPicker`: rojo, naranja,
///   verde, celeste, azul, morado, rosa; 48 dp, check blanco en la
///   elegida).
/// - "Transparencia del vidrio": subtítulo, preview con degradado
///   (primary → 0xff277f94 → 0xffc69756) y píldora de vidrio "Mornye"
///   con play (`_MornyeGlassClaritySlider`), slider 0..1 en 20 pasos,
///   "Tintado" / "Borrar" en los extremos, aviso de rendimiento si la
///   claridad >= 0.9.
/// - "Contornos de vidrio": switch + descripción (al apagar se
///   mantienen desenfoque y refracción).
/// - "Tema": segmentado Sistema/Claro/Oscuro (`MornyeSegmentedControl`).
/// - "Usar la fuente del sistema": switch + descripción.
///
/// Qué tiene efecto real y qué no (la pantalla lo dice en su pie):
/// - El MODO DE VIDRIO (FULL/FROST/OFF, `glassModeProvider`) SÍ: cambia
///   el vidrio de toda la app al momento.
/// - Tema, acento, claridad y contornos se GUARDAN en este dispositivo
///   (`appearanceSettingsProvider`) pero la app aún no los aplica: el
///   tema lo fija `app.dart` (sistema) y la claridad/contornos viven en
///   la extensión `MornyeTheme` de `PocoyiTheme`, fija en 0.75/true.
///   Pendiente de integración (otro frente). El slider SÍ mueve la
///   preview de esta pantalla: el tinte de la píldora sigue el valor.
/// - El estilo Material no existe en esta app: la fila avisa y no
///   cambia nada. Solo Mornye.
class AppearanceScreen extends ConsumerWidget {
  const AppearanceScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final settings = ref.watch(appearanceSettingsProvider);
    final glassMode = ref.watch(glassModeProvider);
    final accent = mornyeAccentColor(settings.accent, context);
    final theme = Theme.of(context);
    return Scaffold(
      body: CustomScrollView(
        slivers: <Widget>[
          // Encabezado (fase 3.6): sin el cuadro del top — Mornye no
          // usa `SliverAppBar.large` en sus páginas de ajustes: la
          // página dentro de una hoja usa `MornyePageSheetHeader`
          // (botón redondo de vidrio + título centrado 17 w600).
          const SliverToBoxAdapter(
            child: MornyeSheetPageHeader(title: 'Apariencia'),
          ),
          const SliverToBoxAdapter(
            child: _AppearanceSectionHeader(title: 'Estilo de la aplicación'),
          ),
          SliverToBoxAdapter(
            child: _GroupCard(
              children: <Widget>[
                _ChoiceRow(
                  icon: CupertinoIcons.paintbrush,
                  title: 'Material',
                  selected: settings.style == 'material',
                  accent: accent,
                  onTap: () {
                    // No hay estilo Material en esta app: se avisa y no
                    // se cambia nada (no se finge un cambio).
                    HapticFeedback.selectionClick();
                    ScaffoldMessenger.of(context).showSnackBar(
                      const SnackBar(
                        content: Text(
                          'El estilo Material aún no existe en esta app.',
                        ),
                      ),
                    );
                  },
                ),
                const _GroupDivider(),
                _ChoiceRow(
                  icon: CupertinoIcons.music_note,
                  title: 'Mornye',
                  badge: const _BetaBadge(),
                  selected: settings.style == 'mornye',
                  accent: accent,
                  onTap: () {
                    HapticFeedback.selectionClick();
                    ref
                        .read(appearanceSettingsProvider.notifier)
                        .setStyle('mornye');
                  },
                ),
              ],
            ),
          ),
          const SliverToBoxAdapter(child: SizedBox(height: 8)),
          SliverToBoxAdapter(child: _LibraryPreview(accent: accent)),
          const SliverToBoxAdapter(
            child: _AppearanceSectionHeader(title: 'Colores'),
          ),
          SliverToBoxAdapter(
            child: _AccentSwatches(
              selected: settings.accent,
              onSelected: (value) {
                HapticFeedback.selectionClick();
                ref.read(appearanceSettingsProvider.notifier).setAccent(value);
              },
            ),
          ),
          const SliverToBoxAdapter(
            child: _AppearanceSectionHeader(title: 'Transparencia del vidrio'),
          ),
          SliverToBoxAdapter(child: _GlassClaritySection(settings: settings)),
          SliverToBoxAdapter(
            child: _GroupCard(
              children: <Widget>[
                _SwitchRow(
                  title: 'Contornos de vidrio',
                  subtitle:
                      'Mostrar bordes decorativos alrededor del cristal '
                      'de Mornye. Si desactivas esta opción, se mantendrán '
                      'el desenfoque y la refracción.',
                  value: settings.glassOutlines,
                  onChanged: (value) {
                    ref
                        .read(appearanceSettingsProvider.notifier)
                        .setGlassOutlines(value);
                  },
                ),
              ],
            ),
          ),
          const SliverToBoxAdapter(
            child: _AppearanceSectionHeader(title: 'Modo de vidrio'),
          ),
          SliverToBoxAdapter(
            child: _GroupCard(
              children: <Widget>[
                _ChoiceRow(
                  title: 'FULL',
                  subtitle: 'Vidrio líquido completo.',
                  selected: glassMode == GlassMode.full,
                  accent: accent,
                  onTap: () {
                    HapticFeedback.selectionClick();
                    ref.read(glassModeProvider.notifier).set(GlassMode.full);
                  },
                ),
                const _GroupDivider(),
                _ChoiceRow(
                  title: 'FROST',
                  subtitle: 'Solo escarcha, sin lente.',
                  selected: glassMode == GlassMode.frost,
                  accent: accent,
                  onTap: () {
                    HapticFeedback.selectionClick();
                    ref.read(glassModeProvider.notifier).set(GlassMode.frost);
                  },
                ),
                const _GroupDivider(),
                _ChoiceRow(
                  title: 'OFF',
                  subtitle: 'Sin vidrio.',
                  selected: glassMode == GlassMode.off,
                  accent: accent,
                  onTap: () {
                    HapticFeedback.selectionClick();
                    ref.read(glassModeProvider.notifier).set(GlassMode.off);
                  },
                ),
              ],
            ),
          ),
          const SliverToBoxAdapter(
            child: _AppearanceSectionHeader(title: 'Tema'),
          ),
          SliverToBoxAdapter(
            child: Padding(
              padding: const EdgeInsets.symmetric(horizontal: 16),
              child: MornyeSegmentedControl(
                labels: const <String>['Sistema', 'Claro', 'Oscuro'],
                selectedIndex: ThemeMode.values.indexOf(settings.themeMode),
                onChanged: (index) {
                  HapticFeedback.selectionClick();
                  ref
                      .read(appearanceSettingsProvider.notifier)
                      .setThemeMode(ThemeMode.values[index]);
                },
                samplesBackdrop: false,
              ),
            ),
          ),
          SliverToBoxAdapter(
            child: _GroupCard(
              children: <Widget>[
                _SwitchRow(
                  title: 'Usar la fuente del sistema',
                  subtitle:
                      'Utiliza la fuente predeterminada de tu dispositivo '
                      'para el texto de la aplicación.',
                  value: settings.useSystemFont,
                  onChanged: (value) {
                    ref
                        .read(appearanceSettingsProvider.notifier)
                        .setUseSystemFont(value);
                  },
                ),
              ],
            ),
          ),
          SliverToBoxAdapter(
            child: Padding(
              padding: const EdgeInsets.fromLTRB(20, 24, 20, 32),
              child: Text(
                'El tema, el acento, la claridad y los contornos se '
                'guardan en este dispositivo. Su efecto en toda la app '
                'está pendiente de conectar: la app aún sigue el tema '
                'del sistema y usa la claridad fija 0,75. El modo de '
                'vidrio (FULL / FROST / OFF) sí se aplica al momento.',
                style: theme.textTheme.bodySmall?.copyWith(
                  color: theme.colorScheme.onSurfaceVariant,
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }
}

/// Color del acento: los `CupertinoColors.system*` que usa Mornye en
/// `MornyeTheme.accentColor` (resueltos al brillo actual).
Color mornyeAccentColor(MornyeAccent accent, BuildContext context) {
  final dynamic = switch (accent) {
    MornyeAccent.red => CupertinoColors.systemRed,
    MornyeAccent.orange => CupertinoColors.systemOrange,
    MornyeAccent.green => CupertinoColors.systemGreen,
    MornyeAccent.teal => CupertinoColors.systemTeal,
    MornyeAccent.blue => CupertinoColors.systemBlue,
    MornyeAccent.purple => CupertinoColors.systemPurple,
    MornyeAccent.pink => CupertinoColors.systemPink,
  };
  return CupertinoDynamicColor.resolve(dynamic, context);
}

/// Encabezado de sección de ajustes (Mornye `_HomeSection`):
/// `titleMedium` w600, padding `fromLTRB(20, 24, 20, 12)`.
class _AppearanceSectionHeader extends StatelessWidget {
  const _AppearanceSectionHeader({required this.title});

  final String title;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.fromLTRB(20, 24, 20, 12),
      child: Semantics(
        header: true,
        child: Text(
          title,
          style: theme.textTheme.titleMedium?.copyWith(
            color: theme.colorScheme.onSurface,
            fontWeight: FontWeight.w600,
          ),
        ),
      ),
    );
  }
}

/// Tarjeta de grupo (Mornye `SettingsGroup`): `surfaceContainer`,
/// radio 16, margen horizontal 16.
class _GroupCard extends StatelessWidget {
  const _GroupCard({required this.children});

  final List<Widget> children;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 16),
      child: Material(
        color: theme.colorScheme.surfaceContainer,
        borderRadius: BorderRadius.circular(16),
        clipBehavior: Clip.antiAlias,
        child: Column(mainAxisSize: MainAxisSize.min, children: children),
      ),
    );
  }
}

/// Divisor entre filas de un grupo (indent 56, como en Edit Home).
class _GroupDivider extends StatelessWidget {
  const _GroupDivider();

  @override
  Widget build(BuildContext context) {
    return Divider(
      height: 1,
      thickness: 0.5,
      indent: 56,
      endIndent: 16,
      color: Theme.of(context).colorScheme.onSurface.withValues(alpha: 0.12),
    );
  }
}

/// Fila de elección (Mornye `SettingsItem`): icono, título (+ badge),
/// check del acento si está elegida.
class _ChoiceRow extends StatelessWidget {
  const _ChoiceRow({
    this.icon,
    required this.title,
    this.subtitle,
    this.badge,
    required this.selected,
    required this.accent,
    required this.onTap,
  });

  final IconData? icon;
  final String title;
  final String? subtitle;
  final Widget? badge;
  final bool selected;
  final Color accent;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Material(
      color: Colors.transparent,
      child: InkWell(
        onTap: onTap,
        child: Padding(
          padding: const EdgeInsets.fromLTRB(16, 12, 16, 12),
          child: Row(
            children: <Widget>[
              if (icon != null) ...<Widget>[
                Icon(icon, size: 24, color: theme.colorScheme.onSurface),
                const SizedBox(width: 12),
              ],
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Row(
                      children: <Widget>[
                        Text(
                          title,
                          style: theme.textTheme.bodyLarge?.copyWith(
                            fontWeight: selected
                                ? FontWeight.w600
                                : FontWeight.w400,
                          ),
                        ),
                        if (badge != null) ...<Widget>[
                          const SizedBox(width: 8),
                          badge!,
                        ],
                      ],
                    ),
                    if (subtitle != null)
                      Text(
                        subtitle!,
                        style: theme.textTheme.bodySmall?.copyWith(
                          color: theme.colorScheme.onSurfaceVariant,
                        ),
                      ),
                  ],
                ),
              ),
              if (selected)
                Icon(CupertinoIcons.checkmark_circle, color: accent, size: 24)
              else
                const SizedBox(width: 24),
            ],
          ),
        ),
      ),
    );
  }
}

/// Píldora "Beta" junto al estilo Mornye.
class _BetaBadge extends StatelessWidget {
  const _BetaBadge();

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 2),
      decoration: BoxDecoration(
        color: theme.colorScheme.surfaceContainerHighest,
        borderRadius: BorderRadius.circular(6),
      ),
      child: Text(
        'Beta',
        style: theme.textTheme.labelSmall?.copyWith(
          color: theme.colorScheme.onSurfaceVariant,
        ),
      ),
    );
  }
}

/// Fila con interruptor iOS 27 (título + subtítulo + switch).
class _SwitchRow extends StatelessWidget {
  const _SwitchRow({
    required this.title,
    required this.subtitle,
    required this.value,
    required this.onChanged,
  });

  final String title;
  final String subtitle;
  final bool value;
  final ValueChanged<bool> onChanged;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 12, 16, 12),
      child: Row(
        children: <Widget>[
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Text(title, style: theme.textTheme.bodyLarge),
                const SizedBox(height: 2),
                Text(
                  subtitle,
                  style: theme.textTheme.bodySmall?.copyWith(
                    color: theme.colorScheme.onSurfaceVariant,
                  ),
                ),
              ],
            ),
          ),
          const SizedBox(width: 8),
          Ios27Switch(value: value, onChanged: onChanged),
        ],
      ),
    );
  }
}

/// Mini-preview "Biblioteca" (Mornye `_ThemePreviewCard` para el
/// estilo Mornye): título grande, fila de Mornye y mini barra
/// Inicio/Biblioteca/Buscar con Biblioteca elegida. Estática
/// (IgnorePointer + ExcludeSemantics), con RepaintBoundary.
class _LibraryPreview extends StatelessWidget {
  const _LibraryPreview({required this.accent});

  /// Acento elegido: tiñe la pestaña seleccionada de la preview.
  final Color accent;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 16),
      child: RepaintBoundary(
        child: ExcludeSemantics(
          child: IgnorePointer(
            child: Container(
              padding: const EdgeInsets.all(20),
              decoration: BoxDecoration(
                color: scheme.surfaceContainer,
                borderRadius: BorderRadius.circular(20),
              ),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  Text(
                    'Biblioteca',
                    style: theme.textTheme.titleLarge?.copyWith(
                      fontSize: 28,
                      fontWeight: FontWeight.w700,
                      letterSpacing: -0.7,
                    ),
                  ),
                  const SizedBox(height: 16),
                  Row(
                    children: <Widget>[
                      Icon(CupertinoIcons.music_albums, color: scheme.primary),
                      const SizedBox(width: 16),
                      Text('Mornye', style: theme.textTheme.bodyLarge),
                    ],
                  ),
                  const SizedBox(height: 20),
                  Container(
                    padding: const EdgeInsets.symmetric(
                      horizontal: 6,
                      vertical: 5,
                    ),
                    decoration: BoxDecoration(
                      color: scheme.surfaceContainerHigh,
                      borderRadius: BorderRadius.circular(32),
                    ),
                    child: Row(
                      children: <Widget>[
                        _MiniTab(
                          icon: CupertinoIcons.house,
                          label: 'Inicio',
                          selected: false,
                          accent: accent,
                        ),
                        _MiniTab(
                          icon: CupertinoIcons.arrow_down_circle,
                          label: 'Biblioteca',
                          selected: true,
                          accent: accent,
                        ),
                        _MiniTab(
                          icon: CupertinoIcons.search,
                          label: 'Buscar',
                          selected: false,
                          accent: accent,
                        ),
                      ],
                    ),
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class _MiniTab extends StatelessWidget {
  const _MiniTab({
    required this.icon,
    required this.label,
    required this.selected,
    required this.accent,
  });

  final IconData icon;
  final String label;
  final bool selected;

  /// Acento elegido (tiñe la pestaña seleccionada).
  final Color accent;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final color = selected ? accent : theme.colorScheme.onSurface;
    return Expanded(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          Icon(icon, size: 22, color: color),
          const SizedBox(height: 2),
          Text(
            label,
            style: theme.textTheme.labelSmall?.copyWith(
              fontSize: 11,
              fontWeight: FontWeight.w600,
              color: color,
            ),
          ),
        ],
      ),
    );
  }
}

/// Muestras de acento (Mornye `_MornyeAccentPicker`): 7 círculos de
/// 48 dp (se achican si no caben en una fila), check blanco en la
/// elegida.
class _AccentSwatches extends StatelessWidget {
  const _AccentSwatches({required this.selected, required this.onSelected});

  final MornyeAccent selected;
  final ValueChanged<MornyeAccent> onSelected;

  static const Map<MornyeAccent, String> _labels = <MornyeAccent, String>{
    MornyeAccent.red: 'Rojo',
    MornyeAccent.orange: 'Naranja',
    MornyeAccent.green: 'Verde',
    MornyeAccent.teal: 'Celeste',
    MornyeAccent.blue: 'Azul',
    MornyeAccent.purple: 'Morado',
    MornyeAccent.pink: 'Rosa',
  };

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 20),
      child: LayoutBuilder(
        builder: (context, constraints) {
          const count = 7;
          final width = constraints.maxWidth;
          final size = width >= count * 48 + (count - 1) * 8
              ? 48.0
              : ((width - (count - 1) * 6) / count).clamp(36.0, 48.0);
          return Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: <Widget>[
              for (final accent in MornyeAccent.values)
                Semantics(
                  button: true,
                  selected: selected == accent,
                  label: _labels[accent],
                  child: GestureDetector(
                    onTap: () => onSelected(accent),
                    child: Container(
                      width: size,
                      height: size,
                      alignment: Alignment.center,
                      decoration: BoxDecoration(
                        color: mornyeAccentColor(accent, context),
                        shape: BoxShape.circle,
                      ),
                      child: selected == accent
                          ? Icon(
                              CupertinoIcons.checkmark,
                              color: Colors.white,
                              size: size < 40 ? 18 : 24,
                            )
                          : null,
                    ),
                  ),
                ),
            ],
          );
        },
      ),
    );
  }
}

/// Transparencia del vidrio (Mornye `_MornyeGlassClaritySlider`):
/// subtítulo, preview con degradado y píldora de vidrio, slider
/// 0..1 en 20 pasos, "Tintado" / "Borrar" en los extremos, aviso de
/// rendimiento si la claridad >= 0.9.
///
/// La píldora de la preview SÍ sigue el slider: su tinte se aclara
/// con la claridad (mapeo local, solo para esta preview). El vidrio
/// de toda la app aún usa la claridad fija del tema (ver pie).
class _GlassClaritySection extends ConsumerWidget {
  const _GlassClaritySection({required this.settings});

  final AppearanceSettings settings;

  /// Tinte de la píldora de la preview según la claridad: 0.95 muy
  /// tintada, 0.40 casi clara.
  static double _previewTint(double clarity) =>
      (0.95 - clarity * 0.55).clamp(0.30, 0.95);

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final theme = Theme.of(context);
    final clarity = settings.glassClarity;
    final gradientColors =
        <Color>[
          theme.colorScheme.primary,
          const Color(0xff277f94),
          const Color(0xffc69756),
        ].map((color) {
          // Preview con vidrio claro sobre fondo claro, como en Mornye.
          return theme.brightness == Brightness.light
              ? Color.lerp(Colors.white, color, 0.4)!
              : color;
        }).toList();
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 20),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text(
            'Ajusta la transparencia en los menús y la navegación de '
            'Mornye. Se conserva el contraste del texto.',
            style: theme.textTheme.bodySmall,
          ),
          const SizedBox(height: 16),
          ExcludeSemantics(
            child: ClipRRect(
              borderRadius: BorderRadius.circular(20),
              child: DecoratedBox(
                decoration: BoxDecoration(
                  gradient: LinearGradient(colors: gradientColors),
                ),
                child: Padding(
                  padding: const EdgeInsets.all(18),
                  child: MornyeGlassPanel(
                    radius: 22,
                    tintOpacity: _previewTint(clarity),
                    child: Padding(
                      padding: const EdgeInsets.symmetric(
                        horizontal: 18,
                        vertical: 14,
                      ),
                      child: Row(
                        children: <Widget>[
                          const Icon(CupertinoIcons.music_note),
                          const SizedBox(width: 12),
                          Expanded(
                            child: Text(
                              'Mornye',
                              style: theme.textTheme.titleMedium,
                            ),
                          ),
                          const Icon(CupertinoIcons.play_fill),
                        ],
                      ),
                    ),
                  ),
                ),
              ),
            ),
          ),
          Slider(
            value: clarity,
            min: 0,
            max: 1,
            divisions: 20,
            label: '${(clarity * 100).round()}%',
            onChanged: (value) => ref
                .read(appearanceSettingsProvider.notifier)
                .setGlassClarity(value, persist: false),
            onChangeEnd: (value) => ref
                .read(appearanceSettingsProvider.notifier)
                .setGlassClarity(value),
          ),
          Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: <Widget>[
              Text('Tintado', style: theme.textTheme.bodySmall),
              Text('Borrar', style: theme.textTheme.bodySmall),
            ],
          ),
          if (clarity >= 0.9) ...<Widget>[
            const SizedBox(height: 8),
            Text(
              'El vidrio muy transparente puede consumir más energía y '
              'dar una sensación menos fluida en dispositivos más '
              'antiguos. Reduce la claridad si es necesario.',
              style: theme.textTheme.bodySmall?.copyWith(
                color: theme.colorScheme.onSurfaceVariant,
              ),
            ),
          ],
          const SizedBox(height: 8),
        ],
      ),
    );
  }
}
