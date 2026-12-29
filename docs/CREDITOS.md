# Créditos — projetos utilizados pela Opus IDE

A Opus IDE é construída sobre projetos open source de
terceiros. Esta é a lista padronizada de tudo que a IDE
embute ou usa em runtime, com versão, uso, licença e
link oficial. A mesma lista aparece no app em
Configurações > Sobre > Créditos (toque abre o link,
segure copia). Ao adicionar ou atualizar uma
dependência, atualize este arquivo e a seção no app
(`SettingsAboutSection.creditsSection`) juntos.

## Criador

| Projeto | Uso na IDE | Link |
|---|---|---|
| Ghost67q | Criador da Opus IDE | https://github.com/Ghost67q |

## Compilação e build

| Projeto | Versão | Uso na IDE | Licença | Link |
|---|---|---|---|---|
| AAPT2 | 2.19 (NDK r27c) | Compilar e vincular recursos Android, gerar R.java | Apache-2.0 | https://github.com/android/platform_frameworks_base/tree/master/tools/aapt2 |
| ECJ (Eclipse JDT) | 3.40.0 | Compilador Java dentro do app | EPL-2.0 | https://github.com/eclipse-jdt/eclipse.jdt.core |
| D8/R8 | 8.6.2 | Dex e otimização do bytecode | Apache-2.0 | https://r8.googlesource.com/r8 |
| apksigner (apksig) | — | Assinatura dos APKs gerados | Apache-2.0 | https://android.googlesource.com/platform/tools/apksig |
| Kotlin | 1.8.22 | Compilador e stdlib de projetos Kotlin | Apache-2.0 | https://github.com/JetBrains/kotlin |
| Clang/LLVM/LLD/libc++ | 21.1.8 | Compilação e link C/C++ (JNI/CMake) | Apache-2.0 com exceção LLVM | https://github.com/llvm/llvm-project |

## Editor e bibliotecas

| Projeto | Versão | Uso na IDE | Licença | Link |
|---|---|---|---|---|
| Sora Editor (+ language-java) | 0.24.6 | Editor de código | LGPL-2.1 | https://github.com/Rosemoe/sora-editor |
| AndroidX Collection/Annotation | 1.5.0 / 1.10.0 | Dependências do editor | Apache-2.0 | https://github.com/androidx/androidx |
| Shizuku API | 13.1.5 | Permissões e instalação via Shizuku | Apache-2.0 | https://github.com/RikkaApps/Shizuku-API |
| AndroidSVG | 1.4 | Renderização dos ícones SVG | Apache-2.0 | https://github.com/BigBadaboom/androidsvg |
| PRoot | 5.5.0 | Console Linux (patches em `native/proot/`) | GPL-2.0-or-later | https://github.com/proot-me/proot |
| talloc | 2.4.2 | Dependência do PRoot | LGPL-3.0-or-later | https://talloc.samba.org/ |
| Debian | 13 (trixie) | Rootfs do Console Linux, sob demanda | DFSG | https://www.debian.org/ |

## Ícones

| Projeto | Uso na IDE | Repositório |
|---|---|---|
| icon.js | Ícones da interface | https://github.com/made-in-common/icones |

## Notas

- O suporte a `CMakeLists.txt` é um avaliador próprio
  da IDE sobre o Clang integrado; nenhum binário CMake
  é embutido.
- Bibliotecas que o usuário adiciona aos próprios
  projetos (Maven ou registro de libs C) são de
  responsabilidade do projeto dele e não entram aqui.
- Desenvolvedor da Opus IDE: Ghost67q —
  https://github.com/Ghost67q
