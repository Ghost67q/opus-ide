# Building

## Layout

This repository uses the self-build layout: the same structure
the IDE uses for a native project.

- `config.json` — project definition (package `com.opus.ide`,
  Java 17, minSdk 26, targetSdk 34).
- `app/src/main/java` — all sources, compiled together:
  `com.opus.ide` (the app), `com.opus.engine` (build engine,
  Gradle, sandbox, MCP, Linux, plugins) and `com.opus.ui`
  (theme and components).
- `app/src/main/AndroidManifest.xml`, `res/`, `assets/` —
  manifest, resources, templates, i18n (Portuguese and English)
  and the bundled toolchain assets.
- `app/src/main/jniLibs/arm64-v8a` — PRoot binaries for the
  Linux console.
- `app/libs/` — external jars used as-is (D8, Shizuku, JSch,
  AndroidSVG, cloudfare-java-url and others).
- `app/libs.json` — Maven dependencies (Sora Editor, Kotlin
  stdlib, AndroidX collection/annotation) and the local jars.
- `templates/`, `native/`, `scripts/`, `toolchain/` — support
  sources (project templates, PRoot patches, exec shims). They
  are not part of the APK.
- `docs/` — internal engineering notes, in Portuguese.
- `doc/` — this documentation, in English.

## Compiling inside Opus IDE

Open this project in Opus IDE and use Build/Run. Editing any
source (ide, engine or ui) recompiles together; there is no
intermediate module jar. This is how the current version was
verified: the IDE compiles its own source on the device.

## Known limits of this layout

- `build.js` at the root is from the original Termux layout,
  where engine and ui were separate modules built as jars. It
  does not run in this layout.
- `app/src/main/assets/templates.zip` and
  `app/src/main/assets/toolchain/` are shipped ready-made.
  Editing `templates/` or `toolchain/` does not regenerate them
  in the self-build.
- The build is ARM64 only, matching the device the IDE runs on.
