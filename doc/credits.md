# Credits

Opus IDE is built on open source projects by third parties.
This is the list of what the IDE embeds or uses at runtime,
with version, use, license and official link. The same list is
shown in the app under Settings, About, Credits.

## Creator

| Project | Role | Link |
|---|---|---|
| Ghost67q | Creator of Opus IDE | https://github.com/Ghost67q |

## Build

| Project | Version | Role | License | Link |
|---|---|---|---|---|
| AAPT2 | 2.19 (NDK r27c) | Android resources, R.java | Apache-2.0 | https://github.com/android/platform_frameworks_base/tree/master/tools/aapt2 |
| ECJ (Eclipse JDT) | 3.40.0 | Java compiler inside the app | EPL-2.0 | https://github.com/eclipse-jdt/eclipse.jdt.core |
| D8/R8 | 8.6.2 | Dex and bytecode optimization | Apache-2.0 | https://r8.googlesource.com/r8 |
| apksigner (apksig) | — | Signing generated APKs | Apache-2.0 | https://android.googlesource.com/platform/tools/apksig |
| Kotlin | 1.8.22 | Kotlin compiler and stdlib | Apache-2.0 | https://github.com/JetBrains/kotlin |
| Clang/LLVM/LLD/libc++ | 21.1.8 | C/C++ compile and link | Apache-2.0 with LLVM exception | https://github.com/llvm/llvm-project |

## Editor and libraries

| Project | Version | Role | License | Link |
|---|---|---|---|---|
| Sora Editor (+ language-java) | 0.24.6 | Code editor | LGPL-2.1 | https://github.com/Rosemoe/sora-editor |
| AndroidX Collection/Annotation | 1.5.0 / 1.10.0 | Editor dependencies | Apache-2.0 | https://github.com/androidx/androidx |
| Shizuku API | 13.1.5 | Permissions and install via Shizuku | Apache-2.0 | https://github.com/RikkaApps/Shizuku-API |
| AndroidSVG | 1.4 | SVG icon rendering | Apache-2.0 | https://github.com/BigBadaboom/androidsvg |
| PRoot | 5.5.0 | Linux console, patches in `native/proot/` | GPL-2.0-or-later | https://github.com/proot-me/proot |
| talloc | 2.4.2 | PRoot dependency | LGPL-3.0-or-later | https://talloc.samba.org/ |
| Debian | 13 (trixie) | Linux console rootfs, on demand | DFSG | https://www.debian.org/ |
| JSch | 0.1.55 | SSH client for the srv.us tunnel | BSD-style | http://www.jcraft.com/jsch/ |
| cloudfare-java-url | 1.2.0 | Cloudflare tunnel client | Apache-2.0 | https://github.com/Ghost67q/cloudfare-java-url |

## Icons

| Project | Role | Repository |
|---|---|---|
| icon.js | Interface icons | https://github.com/made-in-common/icones |

## Notes

- CMake support is the IDE's own evaluator over the integrated
  Clang; no CMake binary is embedded.
- Libraries users add to their own projects (Maven or the C
  library registry) are the responsibility of those projects
  and are not listed here.
- Developer of Opus IDE: Ghost67q — https://github.com/Ghost67q
