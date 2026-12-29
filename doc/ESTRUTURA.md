# Estrutura da Opus IDE

## app (`com.opus.ide`)

- `core/` — entrada e serviços da IDE: `MainActivity` (janela e
  navegação entre telas), `OpusApplication`, `CrashActivity`,
  `BuildNotifications`, `McpHostSetup` (host MCP),
  `PermissionFlow`, `NavThemeController`, `InstallActions`,
  `LanguageActions`.
- `navigation/` — `FlatNavButton` (botão flutuante).
- `components/` — `Widgets`, `Help`.
- `screens/projects/` — lista inicial: `ProjectsScreen`,
  `ProjectsOptionsMenu`, `ProjectCardFactory`, `ProjectDialogs`.
- `screens/project/` — projeto aberto: `ProjectScreen` e abas
  (`ProjectFilesTab` + pacote `explorer/` com a árvore
  de arquivos, `ProjectBuildTab`, `ProjectLoggerTab`,
  `ProjectExecutionTab`, `ProjectConsoleTab` — aba
  Console Linux: instalação, terminal ANSI e entrada —
  sobre `ProjectScreenBase`), com
  componentes `BuildMenu`,
  `BuildInstallBox`, `PreviewKeys`, `PreviewFullscreen`,
  `SandboxLauncher`.
- `screens/build/` — configurações de build: tela + seções
  (`BuildProjectSection`, `BuildCompileSection`,
  `BuildLibsSection`, `BuildSigningSection`,
  `BuildInstallSection`).
- `screens/settings/` — configurações: tela + seções
  (`SettingsAboutSection`, `SettingsAppearanceSection`,
  `SettingsStorageSection`, `SettingsInstallSection`,
  `SettingsPreferencesSection`, `SettingsSpecialSection`,
  `SettingsLanguageSection`, `SettingsSignaturesSection`),
  `McpSettingsScreen`, `ThemeEditor`.
- `screens/editor/` — `EditorScreen`, `IconEditor` (+ seções),
  `IconPreviewView`, `PathDataParser`.

## ui-lib (`com.opus.ui`)

- `theme/` — `Theme`, `DesignTokens` (inclui elevações
  padronizadas: cartão 0, elevado 2, flutuante 3).
- `core/` — `Ui` (Style/constantes), `UiStyle`, `UiLayout`,
  `UiText`, `UiButtons`, `UiRows`, `I18n`, `SectionState`.
- `components/` — `BottomNav`, `Dialogs`, `ConsoleView`
  (modo ANSI opt-in via `AnsiText`, parser de terminal
  Java puro),
  `ExpandableBox`, `OpusNotice`, `OpusProgress`,
  `OpusSegmented`, `OpusSlider`, `OpusToggle`.
- `editor/` — `CodeEditor`.
- `icon/` — `Icon`, `IconButton`, `Icons`, `IconManager`,
  `MediaEngine` (ícone quadrado, sem esticar).

## engine-lib (`com.opus.engine`)

Motor de build, Maven, MCP (tools `linux_*` na
categoria `console`, módulo `mcp/tools/LinuxTools`),
sandbox, Shizuku, Console Linux (`linux/`: instalador,
runtime proot, sessões, executor) e persistência.
Logs (fontes build/ide/app/preview/crash/mcp, id de
sessao, `LogReader`): mapa em `docs/LOGS.md`.
