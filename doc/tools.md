# Tools used

Compilers, runtimes and libraries that Opus IDE embeds or
installs on demand. Versions are the ones in the current build;
see [Credits](credits.md) for licenses and links.

## Build toolchain

| Tool | Version | Role |
|---|---|---|
| ECJ (Eclipse JDT) | 3.40.0 | Java compiler inside the app |
| Kotlin | 1.8.22 | Kotlin compiler and stdlib for projects |
| Clang/LLVM/LLD/libc++ | 21.1.8 | C/C++ compile and link (JNI/CMake) |
| AAPT2 | 2.19 (NDK r27c) | Android resources and R.java |
| D8/R8 | 8.6.2 | Dex conversion and optimization |
| apksigner (apksig) | — | Signing generated APKs |
| Gradle + Android Gradle Plugin | per project | Real Gradle builds, version from the project |
| JDK | 17 / 21 | Gradle daemon, chosen by project declaration |

The Android SDK platforms, build-tools and NDK are downloaded
from Google's official repository when a project needs them.
CMake support is the IDE's own evaluator over the integrated
Clang; no CMake binary is embedded.

## Editor and runtime

| Tool | Version | Role |
|---|---|---|
| Sora Editor (+ language-java) | 0.24.6 | Code editor |
| AndroidX Collection/Annotation | 1.5.0 / 1.10.0 | Editor dependencies |
| Shizuku API | 13.1.5 | Permissions and install through Shizuku |
| AndroidSVG | 1.4 | SVG icon rendering |
| PRoot | 5.5.0 | Linux console (own patches in `native/proot/`) |
| talloc | 2.4.2 | PRoot dependency |
| Debian | 13 (trixie) | Linux console rootfs, on demand |
| QuickJS | 2025.04.26 | JavaScript plugin engine, via Debian |
| JSch | 0.1.55 | SSH client for the srv.us tunnel |
| cloudfare-java-url | 1.2.0 | Cloudflare quick tunnel client, pure Java |

## Storage note

Toolchain pieces are downloaded on demand and cached. With the
JDKs, SDK platforms, NDK, Gradle versions, the Debian rootfs and
project caches all present, the total can pass 10 GB.
