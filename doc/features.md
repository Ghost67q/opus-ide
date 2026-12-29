# Features

Opus IDE is a beta Android IDE that runs on the device. This page
lists what it supports today. Anything not listed here should be
assumed unsupported or unfinished.

## Projects

- Native projects: Java, Kotlin, and C/C++ with JNI/CMake.
  ABIs: arm64-v8a and armeabi-v7a by default, x86_64 and x86
  optional.
- Gradle projects: real Gradle with the Android Gradle Plugin,
  keeping the original Android Studio structure. The IDE prepares
  the environment (JDK 17/21, Android SDK, NDK, host tools) and
  Gradle resolves the project's own dependencies.
- Clone projects from GitHub, including Git submodules.
- Project list showing each app's real icon, resolved from its
  manifest (bitmap, adaptive icon and vector drawable).
- Pin, archive and delete-to-backup for projects.

## Editor

- Code editor based on Sora Editor, with syntax highlighting for
  Java, Kotlin, C/C++, XML, JSON and CMake.
- File explorer that opens files by content: text in the editor,
  images and SVG in a viewer, zip/jar/aar as read-only browsing.

## Build

- On-device toolchain: ECJ (Java), Kotlin compiler, Clang/LLD
  (C/C++), AAPT2 (resources), D8/R8 (dex and optimization) and
  apksig (signing).
- Maven dependencies from `libs.json`, plus local jars.
- Configurable signing keystore, applied to native and Gradle
  projects.
- Build console with grouped, compact logs and a copyable log
  summary.

## Preview

- Run the app inside the IDE without installing it.
- Isolated mode (default): the app runs in a separate process, so
  a crash does not close the IDE. Embedded mode is also available.
- Floating diagnostics panel: FPS, frame times, heap, threads,
  process PSS, a mini log of the app's printed output, and a live
  internet on/off switch that applies without restarting.
- Virtual environment controls: internet, cache and RAM limits,
  and receive/emit toggles (sensors, volume keys, sound,
  vibration, orientation, clipboard, notifications).
- Logger fed by injected debug output from the app, in preview
  and in the installed APK.

## Linux console

- Debian 13 (arm64) under PRoot, with Bash and APT.
- Installed on demand from the IDE setup screen; no Termux and no
  root required. Shared between projects, with the project
  available at its logical path.
- Line-based terminal (no PTY): full-screen programs such as vim
  and htop do not work.

## Plugins

- JavaScript plugins running on QuickJS, provided through the
  Linux environment. Without the Linux environment, plugins do
  not run.
- Manifest with permissions (none granted by default), storage,
  events, commands, editor and build/preview APIs, and an
  HTML/CSS interface in a shared WebView.
- Install from a zip file or a repository link.

## MCP server

- Built-in MCP server with 91 tools for AI agents: projects,
  files, build, preview inspection and actions, logs, sandbox
  files and permissions, cache and the Linux console.
- Bearer token always required, with per-client permissions
  (allow / confirm / block).
- Optional public access through srv.us or Cloudflare tunnels.
  Cloudflare may create the URL before its DNS answers, so the
  first connection can take a while.

## Limits

- ARM64 only. The IDE itself does not run on x86 devices.
- Storage can pass 10 GB with everything installed.
- Beta software: expect bugs. Report them at
  https://discord.gg/ZUnCftEhT
