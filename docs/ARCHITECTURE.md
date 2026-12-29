# Arquitetura da Opus IDE

IDE Android em Java puro (sem Kotlin, sem AndroidX), autocontida:
o motor de compilação roda dentro do app, sem JS e sem Termux.

## Módulos

| Módulo | Pacote | Responsabilidade |
|---|---|---|
| `ui-lib` | `com.opus.ui` | Tema, widgets iOS/HyperOS, editor, diálogos sheet, console de logs |
| `engine-lib` | `com.opus.engine` | Build (aapt2+ECJ+D8+apksig), Maven, projetos, Shizuku, instalador, logger |
| `app` | `com.opus.ide` | Telas: projetos, projeto (arquivos/editor/build/logger), configurações |

## Toolchain integrada (confirmada no build e no app)

- **ECJ 3.40.0** dexado, com `javax.lang.model/tools/annotation.processing`
  relocados para `opusx.*` (ver `docs/TOOLCHAIN.md`).
- **D8 8.6.2** e **apksig** dexados.
- **aapt2** nativo arm64 como `libaapt2.so` em `jniLibs`
  (`extractNativeLibs=true`, executado de `nativeLibraryDir`).
- **Rikka Shizuku 13.1.5**: api + provider + **aidl + shared**
  (todas as dependências do Maven).
- `android.jar`, `kotlin-stdlib` e `debug.keystore` como assets.

## Dados

- Códigos-fonte: pasta root configurável no storage
  (padrão `OpusProjects/aplications`), editáveis por fora.
- Execução (build, cache Maven, logs, APK): pasta privada do app
  (`files/builds/<projeto>`, `files/libs-cache`), nunca no storage.

## Build da própria IDE

`node build.js` no Termux: baixa/verifica a toolchain, reloca o
ECJ, compila ui-lib/engine-lib/app com o compiler do Opus e
verifica o APK final (entradas, dex, assinatura) antes de entregar.
