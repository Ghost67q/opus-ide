package com.opus.engine.mcp;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * MCP tool registry: name, category, English description,
 * default permission, mandatory confirmation, consequences
 * and typed parameters (type, required, enum, description).
 * The AI-facing surface is English; the IDE UI stays pt-BR.
 * To add a tool: register it here and implement it in the
 * category module under tools/ (or McpTools).
 *
 * Permission policy: reads allow, writes confirm,
 * destructive alwaysConfirm.
 */
public final class McpToolRegistry {

    public static final class Param {
        public final String name;
        public final String type;
        public final boolean required;
        public final String description;
        public final String[] enumValues;

        Param(String name, String type, boolean required,
              String description, String[] enumValues) {
            this.name = name;
            this.type = type;
            this.required = required;
            this.description = description;
            this.enumValues = enumValues;
        }
    }

    public static final class Tool {
        public final String name;
        public final String category;
        public final String description;
        public final String defaultLevel;
        public final boolean alwaysConfirm;
        public final String consequences;
        public final Param[] params;
        /** Parameter names only (compatibility). */
        public final String[] properties;

        Tool(String name, String category, String description,
             String defaultLevel, boolean alwaysConfirm,
             String consequences, Param... params) {
            this.name = name;
            this.category = category;
            this.description = description;
            this.defaultLevel = defaultLevel;
            this.alwaysConfirm = alwaysConfirm;
            this.consequences = consequences;
            this.params = params;
            this.properties = new String[params.length];
            for (int i = 0; i < params.length; i++) {
                this.properties[i] = params[i].name;
            }
        }
    }

    private static final List<Tool> TOOLS = new ArrayList<Tool>();
    private static final Map<String, String> PARAM_DESCRIPTIONS =
            new HashMap<String, String>();

    private static Param p(String name, String type,
                           boolean required, String... enumValues) {
        String description = PARAM_DESCRIPTIONS.get(name);
        return new Param(name, type, required,
                description == null ? name : description, enumValues);
    }

    /** Param com descricao propria (nome reusado com outro
     *  sentido em outra tool, ex.: type/id do preview). */
    private static Param pd(String name, String type,
                            boolean required,
                            String description,
                            String... enumValues) {
        return new Param(name, type, required, description,
                enumValues);
    }

    private static void add(String name, String category,
                            String description, String level,
                            boolean alwaysConfirm, String consequences,
                            Param... params) {
        TOOLS.add(new Tool(name, category, description, level,
                alwaysConfirm, consequences, params));
    }

    static {

        PARAM_DESCRIPTIONS.put("project", "Project name, folder name or absolute path; defaults to the project open in the IDE.");
        PARAM_DESCRIPTIONS.put("path", "Path relative to the project root (or to the sandbox area).");
        PARAM_DESCRIPTIONS.put("paths", "Array of paths relative to the project root (or sandbox area), max 200. Combined with path when both are given; duplicates are removed.");
        PARAM_DESCRIPTIONS.put("files", "Array of {path, content} objects to create/overwrite in one call, max 200. All items are validated before any file is written.");
        PARAM_DESCRIPTIONS.put("message", "Commit message for the saved version.");
        PARAM_DESCRIPTIONS.put("title", "Short notification title (max 80 chars).");
        PARAM_DESCRIPTIONS.put("notificationMessage", "Short notification message (max 240 chars).");
        PARAM_DESCRIPTIONS.put("allowEmpty", "Snapshot even when nothing changed since the last commit.");
        PARAM_DESCRIPTIONS.put("ramLimitDeltaMb", "Add this many MB to the current finite RAM limit (negative lowers it, min 0). Unlimited stays unlimited.");
        PARAM_DESCRIPTIONS.put("cacheLimitDeltaMb", "Add this many MB to the current finite cache limit (negative lowers it, min 0). Unlimited stays unlimited.");
        PARAM_DESCRIPTIONS.put("action", "Action to perform; see the tool description for the accepted values.");
        PARAM_DESCRIPTIONS.put("name", "Name.");
        PARAM_DESCRIPTIONS.put("package", "Android package name, e.g. com.example.myapp.");
        PARAM_DESCRIPTIONS.put("type", "Project language: java, kotlin or both.");
        PARAM_DESCRIPTIONS.put("kind", "Project kind. New projects are always app; jar/aar only exist on legacy library projects (readable, not creatable).");
        PARAM_DESCRIPTIONS.put("useDx", "Use AndroidX (DX) libraries.");
        PARAM_DESCRIPTIONS.put("pinned", "Pinned to the top of the project list.");
        PARAM_DESCRIPTIONS.put("archived", "Archived: hidden from the project list unless archived projects are shown.");
        PARAM_DESCRIPTIONS.put("includeArchived", "Include archived projects (default false: archived projects are left out).");
        PARAM_DESCRIPTIONS.put("javaVersion", "Java version: 8, 11, 17 or 21.");
        PARAM_DESCRIPTIONS.put("minSdk", "Minimum Android API level.");
        PARAM_DESCRIPTIONS.put("targetSdk", "Target Android API level.");
        PARAM_DESCRIPTIONS.put("versionName", "Version name, e.g. 1.0.");
        PARAM_DESCRIPTIONS.put("versionCode", "Integer version code.");
        PARAM_DESCRIPTIONS.put("deviceType", "Target device: phone or tv.");
        PARAM_DESCRIPTIONS.put("tvOnly", "TV-only app.");
        PARAM_DESCRIPTIONS.put("gradle", "Gradle/Android Studio project (built by the native Gradle engine, no conversion).");
        PARAM_DESCRIPTIONS.put("gradleRoot", "Gradle root relative to the project folder (monorepo subproject); empty = project folder.");
        PARAM_DESCRIPTIONS.put("gradleModule", "Application module relative to the Gradle root; empty = auto.");
        PARAM_DESCRIPTIONS.put("buildMode", "Saved build mode: debug or release.");
        PARAM_DESCRIPTIONS.put("minify", "Minify (R8) in release builds.");
        PARAM_DESCRIPTIONS.put("obfuscate", "Obfuscate in release builds.");
        PARAM_DESCRIPTIONS.put("transitiveDeps", "Resolve transitive Maven dependencies.");
        PARAM_DESCRIPTIONS.put("signMode", "Signing mode: debug or custom (saved key).");
        PARAM_DESCRIPTIONS.put("repositories", "Extra Maven repository URLs.");
        PARAM_DESCRIPTIONS.put("gradleStacktrace", "Gradle --stacktrace.");
        PARAM_DESCRIPTIONS.put("gradleInfo", "Gradle --info logging.");
        PARAM_DESCRIPTIONS.put("gradleOffline", "Gradle --offline.");
        PARAM_DESCRIPTIONS.put("gradleParallel", "Gradle parallel execution.");
        PARAM_DESCRIPTIONS.put("gradleWorkers", "Gradle max workers.");
        PARAM_DESCRIPTIONS.put("gradleHeapMb", "Gradle daemon heap in MB.");
        PARAM_DESCRIPTIONS.put("gradleFlags", "Extra Gradle command-line flags.");
        PARAM_DESCRIPTIONS.put("gradleAbis", "Comma-separated APK ABIs for Gradle builds: arm64-v8a, armeabi-v7a, x86_64, x86. Empty keeps the project default.");
        PARAM_DESCRIPTIONS.put("nativeEnabled", "Native C/C++ build enabled.");
        PARAM_DESCRIPTIONS.put("nativeLanguage", "Native language: c, cpp or both.");
        PARAM_DESCRIPTIONS.put("nativeLibraryName", "Native library name (lib<name>.so).");
        PARAM_DESCRIPTIONS.put("nativeAbi", "Primary native ABI.");
        PARAM_DESCRIPTIONS.put("nativeAbis", "Comma-separated native ABIs: arm64-v8a, armeabi-v7a, x86_64, x86. x86 ABIs download their sysroot on first build.");
        PARAM_DESCRIPTIONS.put("nativeApiLevel", "Native API level.");
        PARAM_DESCRIPTIONS.put("nativeBuildType", "Native build type: debug or release.");
        PARAM_DESCRIPTIONS.put("nativeCStandard", "C standard, e.g. c17.");
        PARAM_DESCRIPTIONS.put("nativeCppStandard", "C++ standard, e.g. c++17.");
        PARAM_DESCRIPTIONS.put("nativeOptimization", "Optimization level, e.g. O2.");
        PARAM_DESCRIPTIONS.put("nativeDebugSymbols", "Keep native debug symbols.");
        PARAM_DESCRIPTIONS.put("nativePic", "Position-independent code.");
        PARAM_DESCRIPTIONS.put("nativeLto", "Link-time optimization.");
        PARAM_DESCRIPTIONS.put("nativeWarnings", "Warning level.");
        PARAM_DESCRIPTIONS.put("nativeCompilerFlags", "Extra compiler flags.");
        PARAM_DESCRIPTIONS.put("nativeLinkerFlags", "Extra linker flags.");
        PARAM_DESCRIPTIONS.put("nativeIncludeDirs", "Extra include dirs (comma-separated).");
        PARAM_DESCRIPTIONS.put("nativeLibraryDirs", "Extra library dirs (comma-separated).");
        PARAM_DESCRIPTIONS.put("nativeDependencies", "Native dependencies (comma-separated).");
        PARAM_DESCRIPTIONS.put("nativeUseCmake", "Use CMake for the native build.");
        PARAM_DESCRIPTIONS.put("nativeParallelJobs", "Native parallel jobs; 0 = auto.");
        PARAM_DESCRIPTIONS.put("url", "GitHub repository URL (https://github.com/owner/repo).");
        PARAM_DESCRIPTIONS.put("branch", "Branch to clone; empty = default branch.");
        PARAM_DESCRIPTIONS.put("shape", "Icon shape.");
        PARAM_DESCRIPTIONS.put("cornerRadius", "Icon corner radius 0..54.");
        PARAM_DESCRIPTIONS.put("borderWidth", "Icon border width 0..12.");
        PARAM_DESCRIPTIONS.put("padding", "Icon padding 0..24.");
        PARAM_DESCRIPTIONS.put("symbolSize", "Icon symbol size 16..96.");
        PARAM_DESCRIPTIONS.put("symbol", "Built-in symbol name or custom.");
        PARAM_DESCRIPTIONS.put("background", "Background color #RRGGBB.");
        PARAM_DESCRIPTIONS.put("background2", "Gradient end color #RRGGBB.");
        PARAM_DESCRIPTIONS.put("gradient", "Gradient background.");
        PARAM_DESCRIPTIONS.put("gradientAngle", "Gradient angle in degrees.");
        PARAM_DESCRIPTIONS.put("borderColor", "Border color #RRGGBB.");
        PARAM_DESCRIPTIONS.put("symbolColor", "Symbol color #RRGGBB.");
        PARAM_DESCRIPTIONS.put("customSymbolPath", "Custom symbol pathData.");
        PARAM_DESCRIPTIONS.put("customSymbolName", "Custom symbol name.");
        PARAM_DESCRIPTIONS.put("imageFit", "Icon image fit: crop, fit or stretch.");
        PARAM_DESCRIPTIONS.put("imageScale", "Icon image zoom percent 50..300.");
        PARAM_DESCRIPTIONS.put("imageOffsetX", "Icon image X offset -54..54.");
        PARAM_DESCRIPTIONS.put("imageOffsetY", "Icon image Y offset -54..54.");
        PARAM_DESCRIPTIONS.put("xml", "Raw XML (icon drawable or symbol with pathData).");
        PARAM_DESCRIPTIONS.put("mode", "Mode value; see the tool description for the accepted values.");
        PARAM_DESCRIPTIONS.put("primary", "Primary color #RRGGBB.");
        PARAM_DESCRIPTIONS.put("surface", "Surface color #RRGGBB.");
        PARAM_DESCRIPTIONS.put("text", "Text color #RRGGBB.");
        PARAM_DESCRIPTIONS.put("dark", "Dark theme.");
        PARAM_DESCRIPTIONS.put("depth", "Directory depth to list: 1 = one level, 0 = recursive.");
        PARAM_DESCRIPTIONS.put("limit", "Maximum number of entries/lines returned.");
        PARAM_DESCRIPTIONS.put("startLine", "First line (1-based).");
        PARAM_DESCRIPTIONS.put("endLine", "Last line (inclusive); omitted = end of file.");
        PARAM_DESCRIPTIONS.put("query", "Search text.");
        PARAM_DESCRIPTIONS.put("regex", "Treat the query/find as a regular expression.");
        PARAM_DESCRIPTIONS.put("caseSensitive", "Case-sensitive match.");
        PARAM_DESCRIPTIONS.put("wholeWord", "Whole-word match only.");
        PARAM_DESCRIPTIONS.put("multiline", "Multiline/dotall regex mode.");
        PARAM_DESCRIPTIONS.put("include", "Include filter: glob or comma-separated extensions.");
        PARAM_DESCRIPTIONS.put("exclude", "Exclude filter: glob or comma-separated extensions.");
        PARAM_DESCRIPTIONS.put("context", "Context lines around each match.");
        PARAM_DESCRIPTIONS.put("maxPerFile", "Maximum matches per file.");
        PARAM_DESCRIPTIONS.put("includeNames", "Also match file names.");
        PARAM_DESCRIPTIONS.put("find", "Text or regex to find.");
        PARAM_DESCRIPTIONS.put("replace", "Replacement text ($1 groups in regex mode).");
        PARAM_DESCRIPTIONS.put("dryRun", "Preview only, do not write.");
        PARAM_DESCRIPTIONS.put("content", "File content to write/insert.");
        PARAM_DESCRIPTIONS.put("all", "Replace all occurrences (default true).");
        PARAM_DESCRIPTIONS.put("line", "Line number (1-based) to insert at.");
        PARAM_DESCRIPTIONS.put("newName", "New name.");
        PARAM_DESCRIPTIONS.put("destination", "Destination path relative to the project root.");
        PARAM_DESCRIPTIONS.put("variant", "Build variant for this run only; does not change the saved config.");
        PARAM_DESCRIPTIONS.put("taskId", "Async task id returned by the starting tool.");
        PARAM_DESCRIPTIONS.put("level", "Minimum log level: V, D, I, W or E.");
        PARAM_DESCRIPTIONS.put("coordinate", "Maven coordinate group:artifact:version.");
        PARAM_DESCRIPTIONS.put("scope", "Dependency scope.");
        PARAM_DESCRIPTIONS.put("fullscreen", "Open the preview fullscreen.");
        PARAM_DESCRIPTIONS.put("minimize", "True to minimize, false to restore.");
        PARAM_DESCRIPTIONS.put("area", "Sandbox area: files, cache or external.");
        PARAM_DESCRIPTIONS.put("permission", "Android permission name, e.g. android.permission.CAMERA.");
        PARAM_DESCRIPTIONS.put("granted", "Granted state for the permission.");
        PARAM_DESCRIPTIONS.put("network", "Sandbox internet toggle (legacy alias of internet). Off blocks guest Java sockets and reports no network.");
        PARAM_DESCRIPTIONS.put("internet", "Virtual environment internet. Off blocks guest Java TCP/UDP sockets and reports no network; native code, WebView and DNS are not blocked (same uid).");
        PARAM_DESCRIPTIONS.put("cacheLimitMb", "Virtual environment cache limit in MB (0 = unlimited). Oldest cache files are pruned to fit.");
        PARAM_DESCRIPTIONS.put("sensors", "Virtual environment sensors toggle (default on). Off: guest SensorManager has no sensors/events.");
        PARAM_DESCRIPTIONS.put("vibration", "Virtual environment vibration toggle (default off). Off: guest Vibrator reports no vibrator and vibrate does nothing. On: real device vibration.");
        PARAM_DESCRIPTIONS.put("clipboard", "Virtual environment clipboard toggle (default off = session-local clipboard). On: guest reads/writes the real device clipboard.");
        PARAM_DESCRIPTIONS.put("notifications", "Virtual environment notifications toggle (default off = contained, never posted). On: guest posts real notifications as the IDE (same uid).");
        PARAM_DESCRIPTIONS.put("volumeKeys", "Alias of volume: volume keys reach the preview and guest volume changes apply (default on).");
        PARAM_DESCRIPTIONS.put("sound", "Virtual environment sound toggle (default on). Off: preview muted on the AudioManager path; direct MediaPlayer/AudioTrack/native playback is a same-uid limit.");
        PARAM_DESCRIPTIONS.put("volume", "Virtual environment volume toggle (default on). Off: guest cannot change device volume through AudioManager.");
        PARAM_DESCRIPTIONS.put("orientation", "Virtual environment orientation toggle (default on). Off: guest setRequestedOrientation is ignored.");
        PARAM_DESCRIPTIONS.put("ramLimitMb", "Virtual environment RAM limit in MB (0 = unlimited). Session stops when guest heap growth passes it.");
        PARAM_DESCRIPTIONS.put("clearCache", "Clear the virtual environment cache now.");
        PARAM_DESCRIPTIONS.put("permissions", "Array of {permission, granted} objects to apply at once.");
        PARAM_DESCRIPTIONS.put("cache", "Which cache: all, lib-dex, maven or build-cache.");
        PARAM_DESCRIPTIONS.put("id", "Saved signing key id.");
        PARAM_DESCRIPTIONS.put("alias", "Key alias.");
        PARAM_DESCRIPTIONS.put("password", "Keystore password (never returned).");
        PARAM_DESCRIPTIONS.put("owner", "Certificate owner name.");
        PARAM_DESCRIPTIONS.put("years", "Certificate validity in years.");
        PARAM_DESCRIPTIONS.put("accent", "Accent color name or #RRGGBB.");
        PARAM_DESCRIPTIONS.put("scale", "UI scale percent 85..125.");
        PARAM_DESCRIPTIONS.put("keepAlive", "Keep the IDE session alive in background (foreground service).");
        PARAM_DESCRIPTIONS.put("isolatedPreview", "Run the preview in an isolated process; applies on next launch.");
        PARAM_DESCRIPTIONS.put("navStyle", "Navigation bar style: floating or flat.");
        PARAM_DESCRIPTIONS.put("glassOpacity", "Glass opacity percent.");
        PARAM_DESCRIPTIONS.put("glassBlur", "Glass blur radius.");
        PARAM_DESCRIPTIONS.put("accentTonePrimary", "Primary accent tone -40 (dark) .. 40 (light).");
        PARAM_DESCRIPTIONS.put("accentToneSecondary", "Secondary accent tone -40 (dark) .. 40 (light).");
        PARAM_DESCRIPTIONS.put("language", "IDE language, e.g. pt-BR or en.");
        PARAM_DESCRIPTIONS.put("confirmationId", "Confirmation request id.");
        PARAM_DESCRIPTIONS.put("includeLogs", "Also return project logs in logs{}: saved build log, last crash and preview black box tail, in this same result (no polling).");
        PARAM_DESCRIPTIONS.put("includeIdeLogs", "Also request the IDE's own log. Requires user confirmation in the IDE: without approval the result contains project logs only, logs.ideLogsIncluded=false and logs.ideLogsConfirmationId; after approval read the full result with confirmations_get.");
        PARAM_DESCRIPTIONS.put("logLimit", "Max log lines per source with includeLogs/includeIdeLogs (default 200, cap 1000).");
        PARAM_DESCRIPTIONS.put("category", "Log category.");
        PARAM_DESCRIPTIONS.put("enabled", "Debug collection enabled.");
        PARAM_DESCRIPTIONS.put("paused", "Debug collection paused.");
        PARAM_DESCRIPTIONS.put("log", "Collect app log events.");
        PARAM_DESCRIPTIONS.put("lifecycle", "Collect lifecycle events.");
        PARAM_DESCRIPTIONS.put("perf", "Collect performance events.");
        PARAM_DESCRIPTIONS.put("dialog", "Show the crash dialog in the app.");
        PARAM_DESCRIPTIONS.put("clear", "Also clear recorded debug events.");
        PARAM_DESCRIPTIONS.put("maxNodes", "Max view nodes in the snapshot (default 350, hard cap 1500); truncated flag says when cut.");
        PARAM_DESCRIPTIONS.put("maxDepth", "Max hierarchy depth (default 40, hard cap 64).");
        PARAM_DESCRIPTIONS.put("maxText", "Max characters per text/hint/contentDescription (default 240).");
        PARAM_DESCRIPTIONS.put("includeInvisible", "Include invisible/gone views (default true).");
        PARAM_DESCRIPTIONS.put("text", "Text contains (case-insensitive) in text/hint/contentDescription; for setText, the value to inject.");
        PARAM_DESCRIPTIONS.put("visibleOnly", "Only visible views.");
        PARAM_DESCRIPTIONS.put("clickableOnly", "Only clickable views.");
        PARAM_DESCRIPTIONS.put("enabledOnly", "Only enabled views.");
        PARAM_DESCRIPTIONS.put("limit", "Max matches returned (default 50, cap 200).");
        PARAM_DESCRIPTIONS.put("action", "click, longClick, tap, setText, focus, scroll, back, key or editorAction.");
        PARAM_DESCRIPTIONS.put("ref", "Node ref from preview_inspect/preview_find, e.g. w0:0.2.1.");
        PARAM_DESCRIPTIONS.put("index", "Which match of the text/type/id selector (0-based, default 0).");
        PARAM_DESCRIPTIONS.put("x", "Window X coordinate in pixels (tap).");
        PARAM_DESCRIPTIONS.put("y", "Window Y coordinate in pixels (tap).");
        PARAM_DESCRIPTIONS.put("dx", "Horizontal scroll amount in pixels.");
        PARAM_DESCRIPTIONS.put("dy", "Vertical scroll amount in pixels.");
        PARAM_DESCRIPTIONS.put("append", "Append to current text instead of replacing (setText).");
        PARAM_DESCRIPTIONS.put("focus", "Also request focus (setText; default false, never steals focus otherwise).");
        PARAM_DESCRIPTIONS.put("keyCode", "Android KeyEvent keyCode (key action).");
        PARAM_DESCRIPTIONS.put("imeAction", "EditorInfo IME action id (editorAction; default IME_ACTION_DONE=6).");
        PARAM_DESCRIPTIONS.put("command", "Shell command line to run in the Linux guest (bash).");
        PARAM_DESCRIPTIONS.put("cwd", "Guest working directory (absolute path inside the Debian guest, e.g. /root or the project path); empty = project folder or /root.");
        PARAM_DESCRIPTIONS.put("timeoutMs", "Timeout in milliseconds (1000..600000, default 120000).");
        PARAM_DESCRIPTIONS.put("async", "Run as an async task and return taskId (poll tasks_get). linux_install defaults to async; linux_exec defaults to async when timeoutMs > 30000.");
        PARAM_DESCRIPTIONS.put("session", "Persistent agent session name, e.g. agent (cd/env survive between calls; combined stdout+stderr). The user session human is refused. Empty = one-shot command with separate stdout/stderr and exit code.");
        PARAM_DESCRIPTIONS.put("measureSize", "Measure the installed rootfs size on disk (walks the tree; slower).");

        add("projects_list", "projects", "List IDE projects with name, path, package, kind, type, pinned/archived and config summary. Pinned projects come first, then name order; archived projects are left out unless includeArchived=true.",
                McpManager.ALLOW, false, "Read-only.",
                p("includeArchived", "boolean", false));
        add("projects_info", "projects", "Project details: language, package, versions, kind, Gradle/native settings and full config. Compatibility alias of the project config read.",
                McpManager.ALLOW, false, "Read-only.",
                p("project", "string", false));
        add("projects_structure", "projects", "Recursive directory structure of a project (build output folders skipped), optionally under path.",
                McpManager.ALLOW, false, "Read-only.",
                p("project", "string", false), p("path", "string", false), p("depth", "number", false), p("limit", "number", false));
        add("projects_current", "projects", "Project currently open in the IDE, or null.",
                McpManager.ALLOW, false, "Read-only.");
        add("projects_create", "projects", "Create an app project through the IDE assistant (visual confirmation). Library (jar/aar) creation was removed; legacy library projects still open and build.",
                McpManager.CONFIRM, true, "Creates a new project folder and opens it in the IDE.",
                p("name", "string", true), p("package", "string", true), p("type", "string", false, "java", "kotlin", "both"), p("useDx", "boolean", false), p("javaVersion", "string", false), p("minSdk", "number", false), p("targetSdk", "number", false), p("versionName", "string", false), p("versionCode", "number", false), p("deviceType", "string", false, "phone", "tv"), p("tvOnly", "boolean", false), p("gradle", "boolean", false), p("gradleRoot", "string", false), p("gradleModule", "string", false));
        add("projects_clone", "projects", "Clone a GitHub repository as a native project, exactly as-is, without conversion (async task; poll tasks_get).",
                McpManager.CONFIRM, true, "Downloads the repository archive and creates a new project folder; nothing is converted.",
                p("url", "string", true), p("branch", "string", false));
        add("icon_get", "projects", "Project icon/photo: options, current XML and available symbols. Reads from the effective build root (monorepo aware).",
                McpManager.ALLOW, false, "Read-only.",
                p("project", "string", false));
        add("icon_set", "projects", "Set the project icon/photo via XML options (shape, borders, symbol, colors, gradient, custom symbol or raw XML). Writes under the effective app dir (monorepo aware).",
                McpManager.CONFIRM, false, "Generates ic_launcher.xml and points the manifest at it.",
                p("project", "string", false), p("shape", "string", false, "rounded", "square", "circle"), p("cornerRadius", "number", false), p("borderWidth", "number", false), p("padding", "number", false), p("symbolSize", "number", false), p("symbol", "string", false), p("background", "string", false), p("background2", "string", false), p("gradient", "boolean", false), p("gradientAngle", "number", false), p("borderColor", "string", false), p("symbolColor", "string", false), p("customSymbolPath", "string", false), p("customSymbolName", "string", false), p("imageFit", "string", false, "crop", "fit", "stretch"), p("imageScale", "number", false), p("imageOffsetX", "number", false), p("imageOffsetY", "number", false), p("xml", "string", false));
        add("icon_delete", "projects", "Delete the project icon/photo and restore the template icon.",
                McpManager.CONFIRM, true, "Removes the icon/photo and restores the template icon.",
                p("project", "string", false));
        add("symbols_list", "projects", "Custom symbols saved in the IDE (XML library).",
                McpManager.ALLOW, false, "Read-only.");
        add("symbols_create", "projects", "Create and save a custom symbol from XML pathData.",
                McpManager.CONFIRM, false, "Saves the symbol in the IDE library.",
                p("name", "string", false), p("xml", "string", false), p("path", "string", false));
        add("symbols_delete", "projects", "Delete a saved custom symbol by name.",
                McpManager.CONFIRM, true, "Removes the symbol from the IDE library.",
                p("name", "string", true));
        add("theme_get", "projects", "App theme: mode, colors and generated XML. Reads from the effective app dir (monorepo aware).",
                McpManager.ALLOW, false, "Read-only.",
                p("project", "string", false));
        add("theme_set", "projects", "Set the app theme (follow IDE, dark, light or custom), generating colors/themes XML under the effective app dir (monorepo aware).",
                McpManager.CONFIRM, false, "Regenerates values/colors.xml and themes.xml and points the manifest at Theme.OpusApp.",
                p("project", "string", false), p("mode", "string", false, "ide", "dark", "light", "custom"), p("primary", "string", false), p("background", "string", false), p("surface", "string", false), p("text", "string", false), p("dark", "boolean", false));
        add("projects_update", "projects", "Edit project settings (config.json), Gradle and native settings, including pinned/archived list flags. kind is app only here: legacy jar/aar projects keep their kind and changing to jar/aar is rejected.",
                McpManager.CONFIRM, false, "Changes the project settings.",
                p("project", "string", false), p("name", "string", false), p("package", "string", false), p("type", "string", false, "java", "kotlin", "both"), pd("kind", "string", false, "Only app. Legacy jar/aar projects keep their kind (read via projects_info); changing to jar/aar is rejected.", "app"), p("pinned", "boolean", false), p("archived", "boolean", false), p("useDx", "boolean", false), p("javaVersion", "string", false), p("minSdk", "number", false), p("targetSdk", "number", false), p("versionName", "string", false), p("versionCode", "number", false), p("deviceType", "string", false, "phone", "tv"), p("tvOnly", "boolean", false), p("gradle", "boolean", false), p("gradleRoot", "string", false), p("gradleModule", "string", false), p("buildMode", "string", false, "debug", "release"), p("minify", "boolean", false), p("obfuscate", "boolean", false), p("transitiveDeps", "boolean", false), p("signMode", "string", false, "debug", "custom"), p("repositories", "array", false), p("gradleStacktrace", "boolean", false), p("gradleInfo", "boolean", false), p("gradleOffline", "boolean", false), p("gradleParallel", "boolean", false), p("gradleWorkers", "number", false), p("gradleHeapMb", "number", false), p("gradleFlags", "string", false), p("gradleAbis", "string", false), p("nativeEnabled", "boolean", false), p("nativeLanguage", "string", false), p("nativeLibraryName", "string", false), p("nativeAbi", "string", false), p("nativeAbis", "string", false), p("nativeApiLevel", "number", false), p("nativeBuildType", "string", false), p("nativeCStandard", "string", false), p("nativeCppStandard", "string", false), p("nativeOptimization", "string", false), p("nativeDebugSymbols", "boolean", false), p("nativePic", "boolean", false), p("nativeLto", "boolean", false), p("nativeWarnings", "string", false), p("nativeCompilerFlags", "string", false), p("nativeLinkerFlags", "string", false), p("nativeIncludeDirs", "string", false), p("nativeLibraryDirs", "string", false), p("nativeDependencies", "string", false), p("nativeUseCmake", "boolean", false), p("nativeParallelJobs", "number", false));
        add("projects_delete", "projects", "Delete a project: its source is moved to a backup zip in the restore folder, then the project folder and work directory are removed. Returns deleted (project path) and backup (zip path, or null if the zip failed).",
                McpManager.CONFIRM, true, "Removes the project folder and its work directory; a source backup zip is kept in the restore folder and its path is returned as backup (null if the zip failed).",
                p("project", "string", false));
        add("projects_open", "projects", "Open a project in the IDE UI.",
                McpManager.CONFIRM, false, "Switches the IDE screen to the requested project.",
                p("project", "string", false));
        add("files_list", "files", "List one directory level of a project (depth=1 default; depth=0 lists recursively). Returns truncated=true when the limit cuts the listing.",
                McpManager.ALLOW, false, "Read-only.",
                p("project", "string", false), p("path", "string", false), p("depth", "number", false), p("limit", "number", false));
        add("files_read", "files", "Read a whole text file or a line range.",
                McpManager.ALLOW, false, "Read-only.",
                p("project", "string", false), p("path", "string", true), p("startLine", "number", false), p("endLine", "number", false));
        add("files_search", "files", "Search code and file names across the project: text or regex, case, whole word, multiline, start folder, include/exclude (glob/extensions), context lines, per-file and total limits.",
                McpManager.ALLOW, false, "Read-only.",
                p("project", "string", false), p("query", "string", true), p("regex", "boolean", false), p("caseSensitive", "boolean", false), p("wholeWord", "boolean", false), p("multiline", "boolean", false), p("path", "string", false), p("include", "string", false), p("exclude", "string", false), p("context", "number", false), p("limit", "number", false), p("maxPerFile", "number", false), p("includeNames", "boolean", false));
        add("files_find_replace", "files", "Find and replace across project files (text or regex with $1 groups); dryRun=true returns a diff preview without writing.",
                McpManager.CONFIRM, false, "Changes every matching file (or preview only with dryRun=true).",
                p("project", "string", false), p("find", "string", true), p("replace", "string", false), p("regex", "boolean", false), p("caseSensitive", "boolean", false), p("wholeWord", "boolean", false), p("multiline", "boolean", false), p("path", "string", false), p("include", "string", false), p("exclude", "string", false), p("limit", "number", false), p("maxPerFile", "number", false), p("dryRun", "boolean", false));
        add("files_stat", "files", "File/folder info: size, line count, modified time.",
                McpManager.ALLOW, false, "Read-only.",
                p("project", "string", false), p("path", "string", true));
        add("files_write", "files", "Create or overwrite a text file, or many at once with files=[{path, content}] (validated before writing); returns a diff for the single form.",
                McpManager.CONFIRM, false, "Creates or replaces the file content.",
                p("project", "string", false), p("path", "string", false), p("content", "string", false), p("files", "array", false));
        add("files_edit", "files", "Replace text in a file: exact or regex, all occurrences or first only; returns a diff.",
                McpManager.CONFIRM, false, "Changes the given file.",
                p("project", "string", false), p("path", "string", true), p("find", "string", true), p("replace", "string", false), p("regex", "boolean", false), p("caseSensitive", "boolean", false), p("wholeWord", "boolean", false), p("multiline", "boolean", false), p("all", "boolean", false));
        add("files_insert", "files", "Insert content at a line of a file.",
                McpManager.CONFIRM, false, "Changes the given file.",
                p("project", "string", false), p("path", "string", true), p("line", "number", false), p("content", "string", true));
        add("files_delete", "files", "Delete project files/folders: one path or a paths[] list in a single call. Every item is validated inside the project before anything is deleted; the confirmation dialog lists all items.",
                McpManager.CONFIRM, true, "Permanently deletes every listed file or folder.",
                p("project", "string", false), p("path", "string", false), p("paths", "array", false));
        add("files_mkdir", "files", "Create project directories: one path or a paths[] list in a single call.",
                McpManager.CONFIRM, false, "Creates the listed folders in the project.",
                p("project", "string", false), p("path", "string", false), p("paths", "array", false));
        add("files_rename", "files", "Rename a file or folder.",
                McpManager.CONFIRM, false, "Renames the given item.",
                p("project", "string", false), p("path", "string", true), p("newName", "string", true));
        add("files_move", "files", "Move a file or folder inside the project.",
                McpManager.CONFIRM, false, "Moves the given item.",
                p("project", "string", false), p("path", "string", true), p("destination", "string", true));
        add("files_copy", "files", "Copy a file or folder inside the project.",
                McpManager.CONFIRM, false, "Copies the given item.",
                p("project", "string", false), p("path", "string", true), p("destination", "string", true));
        add("build_start", "build", "Start a project build (async task), shown live on the project Build tab with the same state/log build_status returns. One build at a time: if one is already running (any origin), returns status=already_running with runningBuild instead of starting another. variant=debug|release|preview|previewFull builds that variant without changing the saved config; omitted uses the configured build mode. Completion carries versionName/versionCode/sha256 and the source proof.",
                McpManager.CONFIRM, false, "Builds the project and produces an APK in the output folder (JAR/AAR for legacy library projects).",
                p("project", "string", false), p("variant", "string", false, "debug", "release", "preview", "previewFull"));
        add("build_status", "build", "Status, step, progress, origin, version and artifact proof of a build task; taskId omitted returns the build currently running (manual, MCP or preview) or the last finished one, with live log. includeLogs adds the project build log and crashes; includeIdeLogs also requests the IDE log (user confirmation required).",
                McpManager.ALLOW, false, "Read-only.",
                p("taskId", "string", false), p("project", "string", false), p("includeLogs", "boolean", false), p("includeIdeLogs", "boolean", false), p("logLimit", "number", false));
        add("build_logs", "build", "Project build log lines (build source only, never the IDE log), live from the running build session when one is running (live=true, same log as the Build tab), optionally filtered by query and minimum level.",
                McpManager.ALLOW, false, "Read-only.",
                p("project", "string", false), p("limit", "number", false), p("query", "string", false), p("level", "string", false, "V", "D", "I", "W", "E"));
        add("build_apk_info", "build", "Latest built artifact with proof it matches current source: APK versionName/versionCode, sha256, builtAt, freshness=current|stale|unknown and upToDate against the source fingerprint recorded at build time, config version, and any build currently running (artifact on disk is still the previous one until it finishes). JAR/AAR for legacy library projects.",
                McpManager.ALLOW, false, "Read-only.",
                p("project", "string", false));
        add("build_config_get", "build", "Project build settings (same payload as projects_info, kept for compatibility).",
                McpManager.ALLOW, false, "Read-only.",
                p("project", "string", false));
        add("build_config_set", "build", "Change build settings (mode, Java, minify, Gradle and native options). kind is app only: legacy jar/aar projects keep their kind.",
                McpManager.CONFIRM, false, "Changes how the next build is produced.",
                p("project", "string", false), p("type", "string", false, "java", "kotlin", "both"), pd("kind", "string", false, "Only app. Legacy jar/aar projects keep their kind (read via projects_info); changing to jar/aar is rejected.", "app"), p("useDx", "boolean", false), p("javaVersion", "string", false), p("minSdk", "number", false), p("targetSdk", "number", false), p("versionName", "string", false), p("versionCode", "number", false), p("deviceType", "string", false, "phone", "tv"), p("tvOnly", "boolean", false), p("gradle", "boolean", false), p("gradleRoot", "string", false), p("gradleModule", "string", false), p("buildMode", "string", false, "debug", "release"), p("minify", "boolean", false), p("obfuscate", "boolean", false), p("transitiveDeps", "boolean", false), p("signMode", "string", false, "debug", "custom"), p("repositories", "array", false), p("gradleStacktrace", "boolean", false), p("gradleInfo", "boolean", false), p("gradleOffline", "boolean", false), p("gradleParallel", "boolean", false), p("gradleWorkers", "number", false), p("gradleHeapMb", "number", false), p("gradleFlags", "string", false), p("gradleAbis", "string", false), p("nativeEnabled", "boolean", false), p("nativeLanguage", "string", false), p("nativeLibraryName", "string", false), p("nativeAbi", "string", false), p("nativeAbis", "string", false), p("nativeApiLevel", "number", false), p("nativeBuildType", "string", false), p("nativeCStandard", "string", false), p("nativeCppStandard", "string", false), p("nativeOptimization", "string", false), p("nativeDebugSymbols", "boolean", false), p("nativePic", "boolean", false), p("nativeLto", "boolean", false), p("nativeWarnings", "string", false), p("nativeCompilerFlags", "string", false), p("nativeLinkerFlags", "string", false), p("nativeIncludeDirs", "string", false), p("nativeLibraryDirs", "string", false), p("nativeDependencies", "string", false), p("nativeUseCmake", "boolean", false), p("nativeParallelJobs", "number", false));
        add("build_tools", "build", "Integrated build tools and their versions (same payload as ide_tools, kept for compatibility).",
                McpManager.ALLOW, false, "Read-only.");
        add("gradle_info", "build", "Gradle project facts read from the build files: wrapper version, AGP, compileSdk, build-tools, compatible Gradle/JDK range, daemon criteria and whether a Gradle build is running.",
                McpManager.ALLOW, false, "Read-only.",
                p("project", "string", false));
        add("libs_list", "libraries", "Configured and downloaded project libraries. Gradle projects: dependencies declared in the build files/catalog (declared only, not resolved).",
                McpManager.ALLOW, false, "Read-only.",
                p("project", "string", false));
        add("libs_search", "libraries", "Search libraries on Maven Central.",
                McpManager.ALLOW, false, "Public query to Maven Central.",
                p("query", "string", true), p("limit", "number", false));
        add("libs_add", "libraries", "Add a dependency and download it (async task). Native projects only; Gradle dependencies are declared in the build files.",
                McpManager.CONFIRM, false, "Edits libs.json and downloads the library and its transitives.",
                p("project", "string", false), p("coordinate", "string", true), p("scope", "string", false, "implementation", "compileOnly"));
        add("libs_remove", "libraries", "Remove a dependency from libs.json. Native projects only.",
                McpManager.CONFIRM, false, "Removes the dependency from the project configuration.",
                p("project", "string", false), p("coordinate", "string", true));
        add("libs_repositories", "libraries", "Project Maven repositories.",
                McpManager.ALLOW, false, "Read-only.",
                p("project", "string", false));
        add("libs_repositories_set", "libraries", "Set extra Maven repositories for the project.",
                McpManager.CONFIRM, false, "Changes the repositories used by the next build.",
                p("project", "string", false), p("repositories", "array", true));
        add("app_install", "execution", "Install the built APK through the IDE mechanisms. kind=app only.",
                McpManager.CONFIRM, true, "Installs the app on the device.",
                p("project", "string", false));
        add("app_open", "execution", "Open the installed app.",
                McpManager.CONFIRM, false, "Opens the app on the device.",
                p("package", "string", true));
        add("app_info", "execution", "Whether the app is installed, with version info.",
                McpManager.ALLOW, false, "Read-only.",
                p("package", "string", true));
        add("debug_start", "execution", "Start a debug session (Debug build + install) without changing the saved build mode.",
                McpManager.CONFIRM, true, "Builds in Debug mode, installs and prepares the logs.",
                p("project", "string", false));
        add("debug_status", "execution", "Debug channel status from the injected debug tool: running state, source (preview/installed), last crash and recent events. includeLogs adds the project build log and crashes; includeIdeLogs also requests the IDE log (user confirmation required).",
                McpManager.ALLOW, false, "Read-only.",
                p("project", "string", false), p("level", "string", false, "V", "D", "I", "W", "E"), p("query", "string", false), p("limit", "number", false), p("includeLogs", "boolean", false), p("includeIdeLogs", "boolean", false), p("logLimit", "number", false));
        add("debug_stop", "execution", "Stop the recorded debug session: disables collection on both channels and clears events and the last crash.",
                McpManager.CONFIRM, false, "Clears the debug events/crash and disables collection until debug_control re-enables it.",
                p("project", "string", false));
        add("debug_control", "execution", "Control the injected debug tool on preview + installed channels: enabled, paused, level, log/lifecycle/perf/dialog collection, clear events.",
                McpManager.CONFIRM, false, "Writes the debug control file on both channels; takes effect in the running app.",
                p("project", "string", false), p("enabled", "boolean", false), p("paused", "boolean", false), p("level", "string", false, "V", "D", "I", "W", "E"), p("log", "boolean", false), p("lifecycle", "boolean", false), p("perf", "boolean", false), p("dialog", "boolean", false), p("clear", "boolean", false));
        add("logs_get", "execution", "Filtered logs by category: build, app (injected debug events), mcp (call history) or ide (the IDE logger; requires user confirmation in the IDE, otherwise project logs only plus ideLogsConfirmationId for confirmations_get). Real minimum level filtering.",
                McpManager.ALLOW, false, "Read-only.",
                p("category", "string", false, "ide", "build", "app", "mcp"), p("project", "string", false), p("level", "string", false, "V", "D", "I", "W", "E"), p("query", "string", false), p("limit", "number", false));
        add("logs_clear", "execution", "Clear logs of a category: ide/build (project log files), app (debug events on both channels) or mcp (call history).",
                McpManager.CONFIRM, true, "Permanently clears the selected logs.",
                p("category", "string", false, "ide", "build", "app", "mcp"), p("project", "string", false));
        add("preview_run", "execution", "Run here: build Debug and run the app in the IDE sandbox preview without installing. mode=isolated|embedded|default (IDE setting). Returns the real launch task/state.",
                McpManager.CONFIRM, false, "Builds the project and opens the preview in the IDE.",
                p("project", "string", false), p("fullscreen", "boolean", false), p("mode", "string", false, "isolated", "embedded", "default"));
        add("preview_stop", "execution", "Stop the app running in the preview/sandbox.",
                McpManager.CONFIRM, false, "Stops the preview.");
        add("preview_status", "execution", "Structured preview status: state, isolated/embedded mode, pid, activity stack size, top activity and uptime. includeLogs adds the project build log and crashes (last crash + black box); includeIdeLogs also requests the IDE log (user confirmation required).",
                McpManager.ALLOW, false, "Read-only.",
                p("project", "string", false), p("includeLogs", "boolean", false), p("includeIdeLogs", "boolean", false), p("logLimit", "number", false));
        add("preview_inspect", "execution", "Raw JSON snapshot of the guest screen in the running preview (embedded or isolated): every window/view with ref, type, id/idName, bounds in window px, relative rect, padding, layout width/height/margin/weight, visibility, alpha, enabled/clickable/focused/checked, text/hint/contentDescription, scroll state and children. Bounded by maxNodes/maxDepth/maxText with honest truncated flag; lastGuestError included when present. Use preview_find to search without dumping everything.",
                McpManager.ALLOW, false, "Read-only snapshot of the preview app screen.",
                p("maxNodes", "number", false), p("maxDepth", "number", false), p("maxText", "number", false), p("includeInvisible", "boolean", false));
        add("preview_find", "execution", "Search the guest view hierarchy of the running preview by text (contains, case-insensitive), type (contains) and/or id (entry name or number), with visibleOnly/clickableOnly/enabledOnly filters. Returns only matches (shallow nodes with ref, bounds, text and ancestors), matchCount and truncated.",
                McpManager.ALLOW, false, "Read-only search over the preview app screen.",
                p("text", "string", false), pd("type", "string", false, "View class name contains, e.g. Button or EditText."), pd("id", "string", false, "View id entry name (e.g. btn_login) or numeric id."), p("visibleOnly", "boolean", false), p("clickableOnly", "boolean", false), p("enabledOnly", "boolean", false), p("limit", "number", false), p("maxNodes", "number", false), p("maxDepth", "number", false));
        add("preview_action", "execution", "Interact with the guest screen in the running preview in background (embedded or isolated): click/longClick/focus/scroll/setText/editorAction on a target by ref (from preview_inspect/preview_find) or text/type/id selector (+index), tap by window x/y, back, or key by keyCode. setText injects input values without stealing focus unless focus=true. Result reports performed/method, top activity and stack before/after, target after, and guest exceptions as named errors without killing the session.",
                McpManager.CONFIRM, false, "Drives the preview app: clicks, text input, scroll and navigation inside the sandbox only.",
                p("action", "string", true, "click", "longClick", "tap", "setText", "focus", "scroll", "back", "key", "editorAction"), p("ref", "string", false), p("text", "string", false), pd("type", "string", false, "View class name contains, e.g. Button or EditText."), pd("id", "string", false, "View id entry name (e.g. btn_login) or numeric id."), p("index", "number", false), p("x", "number", false), p("y", "number", false), p("dx", "number", false), p("dy", "number", false), p("append", "boolean", false), p("focus", "boolean", false), p("keyCode", "number", false), p("imeAction", "number", false));
        add("preview_fullscreen", "execution", "Open the running preview fullscreen.",
                McpManager.CONFIRM, false, "Changes the IDE screen.");
        add("preview_minimize", "execution", "Minimize or restore the preview keeping the app running.",
                McpManager.CONFIRM, false, "Changes the IDE screen.",
                p("minimize", "boolean", false));
        add("sandbox_info", "execution", "Project sandbox info: manifest permissions, created files, total size and preview status. Uses the real SHA-256 sandbox key.",
                McpManager.ALLOW, false, "Read-only.",
                p("project", "string", false));
        add("preview_simulate_crash", "execution", "Simulate a crash of the app running in the preview/sandbox.",
                McpManager.CONFIRM, false, "Crashes the preview app to test debugging.");
        add("sandbox_clear", "execution", "Clear the project sandbox (files, cache and preview data). Uses the real SHA-256 sandbox key.",
                McpManager.CONFIRM, true, "Deletes the data the app created in the sandbox.",
                p("project", "string", false));
        add("sandbox_files_list", "execution", "List sandbox files in an area (files, cache or external), one level by default (depth=0 recursive), with truncated flag.",
                McpManager.ALLOW, false, "Read-only.",
                p("project", "string", false), p("area", "string", false, "files", "cache", "external"), p("path", "string", false), p("depth", "number", false), p("limit", "number", false));
        add("sandbox_files_read", "execution", "Read a text file from a sandbox area (files, cache or external), optionally a line range.",
                McpManager.ALLOW, false, "Read-only.",
                p("project", "string", false), p("area", "string", false, "files", "cache", "external"), p("path", "string", true), p("startLine", "number", false), p("endLine", "number", false));
        add("sandbox_files_delete", "execution", "Delete files/folders from a sandbox area (files, cache or external): one path or a paths[] list, validated before deleting. The area root itself cannot be deleted.",
                McpManager.CONFIRM, true, "Permanently deletes every listed sandbox file or folder.",
                p("project", "string", false), p("area", "string", false, "files", "cache", "external"), p("path", "string", false), p("paths", "array", false));
        add("sandbox_permissions_get", "execution", "Virtual environment config for the project: declared manifest permissions, granted set, internet toggle, cache/RAM limits (MB, 0 = unlimited), environment toggles (sensors, sound, volume/volumeKeys, orientation default on; vibration, clipboard default off = contained local), resources {location,camera,microphone,bluetooth,notifications:{enabled,simulated,granted}} (defaults enabled+simulated, consent not granted; notifications real posting needs enabled+granted+not simulated) and current cache/sandbox sizes.",
                McpManager.ALLOW, false, "Read-only.",
                p("project", "string", false));
        add("sandbox_permissions_set", "execution", "Set virtual environment config: permission toggles, internet on/off, cacheLimitMb and ramLimitMb (0 = unlimited), environment toggles sensors/sound/volume/volumeKeys/orientation (default on) and vibration/clipboard (default off = contained local; on = real device vibration, shared clipboard), resources:{id:{enabled,simulated,granted}} and/or resource+enabled/simulated/granted for id in location/camera/microphone/bluetooth/notifications (enabled is not consent; disabling clears consent; simulated = contained/fake data, real needs the IDE system permission; legacy notifications boolean still works), or clearCache. Off contains the guest: no sensor events, no vibration, muted AudioManager, volume changes blocked, orientation requests ignored, session-local clipboard. Internet applies live to a running preview; permissions/RAM/toggles apply on the next preview launch; cache limit prunes and clearCache act immediately. ramLimitDeltaMb/cacheLimitDeltaMb adjust the current finite limit.",
                McpManager.CONFIRM, false, "Changes what the preview app gets on its next launch; cache pruning/clearing deletes cache files now.",
                p("project", "string", false), p("permission", "string", false), p("granted", "boolean", false), p("network", "boolean", false), p("internet", "boolean", false), p("cacheLimitMb", "number", false), p("ramLimitMb", "number", false), p("sensors", "boolean", false), p("vibration", "boolean", false), p("sound", "boolean", false), p("volume", "boolean", false), p("orientation", "boolean", false), p("volumeKeys", "boolean", false), p("clipboard", "boolean", false), p("notifications", "boolean", false), p("resources", "object", false), p("resource", "string", false, "location", "camera", "microphone", "bluetooth", "notifications"), p("enabled", "boolean", false), p("simulated", "boolean", false), p("clearCache", "boolean", false), p("permissions", "array", false), p("ramLimitDeltaMb", "number", false), p("cacheLimitDeltaMb", "number", false));
        add("blackbox_get", "execution", "Preview black box: last session end (reason, process died, recent lines) and the log tail.",
                McpManager.ALLOW, false, "Read-only.",
                p("project", "string", false), p("limit", "number", false));
        add("blackbox_delete", "execution", "Delete the preview black box logs of the project (current and rotated, principal and readable mirror).",
                McpManager.CONFIRM, true, "Permanently deletes the black box logs; a live session keeps recording from its next event.",
                p("project", "string", false));
        add("cache_info", "internal", "IDE caches with entry counts and bytes: lib-dex, Maven library cache and build cache. Optionally scope to one cache.",
                McpManager.ALLOW, false, "Read-only.",
                p("cache", "string", false, "all", "lib-dex", "maven", "build-cache"));
        add("cache_clear", "internal", "Clear IDE caches (lib-dex, Maven and/or build cache). Next build re-downloads/re-dexes what it needs.",
                McpManager.CONFIRM, true, "Permanently deletes the selected cache contents.",
                p("cache", "string", false, "all", "lib-dex", "maven", "build-cache"));
        add("signatures_list", "build", "Saved signing keys available in the IDE (metadata only, no passwords).",
                McpManager.ALLOW, false, "Read-only.");
        add("signatures_create", "build", "Create and save a new signing key (PKCS12 keystore).",
                McpManager.CONFIRM, true, "Creates a new keystore saved in the IDE.",
                p("name", "string", true), p("alias", "string", false), p("password", "string", true), p("owner", "string", false), p("years", "number", false));
        add("signatures_delete", "build", "Delete a saved signing key by id or name.",
                McpManager.CONFIRM, true, "Deletes the saved keystore from the IDE.",
                p("id", "string", false), p("name", "string", false));
        add("signatures_rename", "build", "Rename a saved signing key.",
                McpManager.CONFIRM, false, "Changes the displayed key name.",
                p("id", "string", false), p("name", "string", false), p("newName", "string", true));
        add("signatures_apply", "build", "Apply a saved signing key to a project.",
                McpManager.CONFIRM, false, "Changes the project signing configuration.",
                p("project", "string", false), p("id", "string", false), p("name", "string", false));
        add("mcp_history_clear", "internal", "Clear the MCP call history.",
                McpManager.CONFIRM, true, "Deletes every recorded call.");
        add("ide_tools", "internal", "Discover internal IDE tools and structures.",
                McpManager.ALLOW, false, "Read-only.",
                p("name", "string", false));
        add("ide_settings_get", "internal", "IDE settings: theme, accent, scale, keep-alive, isolated preview, nav style, glass, accent tones, language and current project.",
                McpManager.ALLOW, false, "Read-only.");
        add("ide_settings_set", "internal", "Change IDE settings: theme mode, accent, scale, keepAlive, isolatedPreview (next launch), navStyle floating|flat, glass opacity/blur, accent tones -40..40, language.",
                McpManager.CONFIRM, false, "Changes the IDE appearance/behavior immediately (isolatedPreview on next preview launch).",
                p("mode", "string", false), p("accent", "string", false), p("scale", "number", false), p("keepAlive", "boolean", false), p("isolatedPreview", "boolean", false), p("navStyle", "string", false, "floating", "flat"), p("glassOpacity", "number", false), p("glassBlur", "number", false), p("accentTonePrimary", "number", false), p("accentToneSecondary", "number", false), p("language", "string", false));
        add("ide_status", "internal", "IDE status: MCP server, clients, pending confirmations and current project. includeLogs adds the project build log and crashes; includeIdeLogs also requests the IDE log (user confirmation required).",
                McpManager.ALLOW, false, "Read-only.",
                p("project", "string", false), p("includeLogs", "boolean", false), p("includeIdeLogs", "boolean", false), p("logLimit", "number", false));
        add("tasks_get", "internal", "Get an async task by id. includeLogs adds the project build log and crashes; includeIdeLogs also requests the IDE log (user confirmation required).",
                McpManager.ALLOW, false, "Read-only.",
                p("taskId", "string", true), p("project", "string", false), p("includeLogs", "boolean", false), p("includeIdeLogs", "boolean", false), p("logLimit", "number", false));
        add("tasks_cancel", "internal", "Cancel an async task: requests build/Gradle/clone cancellation and marks the task cancelled.",
                McpManager.CONFIRM, false, "Cancels the running work behind the task.",
                p("taskId", "string", true));
        add("browser_status", "browser", "MCP browser status: instance counts (visible/headless), draw-over-apps overlay permission granted or not, max instances. The browser is a real WebView inside the IDE for research, scraping tests and JS scripts against live sites.",
                McpManager.ALLOW, false, "Read-only.");
        add("browser_overlay", "browser", "Draw-over-apps permission for the MCP browser: action=status reports it; action=request opens the system screen for the user to grant it (headless 1x1 overlay and visible fullscreen both need it).",
                McpManager.CONFIRM, false, "Opens the Android overlay permission screen; nothing is granted without the user.",
                pd("action", "string", false, "status or request.", "status", "request"));
        add("browser_open", "browser", "Open a URL in a new browser instance (max 4). mode=headless (default, invisible 1x1 overlay, JS/network/DOM still work) or visible (fullscreen overlay with the IDE browser bar, user can interact). layout=device|desktop (desktop user agent and wide viewport). waitMs waits for load (max 30000). Returns the instance snapshot with id.",
                McpManager.CONFIRM, false, "Loads the site in a WebView inside the IDE; visible mode takes over the screen until minimized or closed.",
                pd("url", "string", true, "http/https URL to open."), pd("mode", "string", false, "headless or visible.", "headless", "visible"), pd("layout", "string", false, "device or desktop.", "device", "desktop"), pd("sessionId", "string", false, "Optional label grouping instances/events."), pd("waitMs", "number", false, "Wait for page load, max 30000."));
        add("browser_list", "browser", "List browser instances with url (redacted), domain, title, mode, layout, state, progress and network/log counts.",
                McpManager.ALLOW, false, "Read-only.",
                pd("limit", "number", false, "Page size, default 50, max 200."), pd("offset", "number", false, "Page offset."));
        add("browser_get", "browser", "Snapshot of one browser instance by id.",
                McpManager.ALLOW, false, "Read-only.",
                pd("id", "string", true, "Instance id from browser_open/browser_list."));
        add("browser_navigate", "browser", "Navigate an instance to a new http/https URL. waitMs waits for load (max 30000).",
                McpManager.CONFIRM, false, "Changes the page loaded in the instance.",
                pd("id", "string", true, "Instance id."), pd("url", "string", true, "http/https URL."), pd("waitMs", "number", false, "Wait for page load, max 30000."));
        add("browser_control", "browser", "Control an instance: reload, back, forward, show (fullscreen), hide (minimize to bubble/headless), close, or layout with layout=device|desktop and optional reload.",
                McpManager.CONFIRM, false, "show takes over the screen; close destroys the instance.",
                pd("id", "string", true, "Instance id."), pd("action", "string", true, "reload, back, forward, show, hide, close or layout.", "reload", "back", "forward", "show", "hide", "close", "layout"), pd("layout", "string", false, "device or desktop, for action=layout.", "device", "desktop"), pd("reload", "boolean", false, "Reload after layout change."), pd("waitMs", "number", false, "Wait for load on reload, max 30000."));
        add("browser_js", "browser", "Run a JavaScript script in the page and return its value (expression or body with return; Promises are not awaited). For scraping and live site analysis: read DOM, call fetch, extract values. expectedDomain guards against running on the wrong origin unless allowOriginMismatch=true. Script max 262144 chars, timeout default 10000, max 30000.",
                McpManager.CONFIRM, false, "Arbitrary JS in the page: can read page data (including non-HttpOnly cookies/localStorage) and act as the logged-in user of that WebView.",
                pd("id", "string", true, "Instance id."), pd("script", "string", true, "JavaScript to run."), pd("expectedDomain", "string", false, "Expected host; mismatch is refused."), pd("allowOriginMismatch", "boolean", false, "Run even if the domain differs."), pd("timeoutMs", "number", false, "Timeout, max 30000."));
        add("browser_dom", "browser", "Query the DOM by CSS selector: total matches plus tag/id/class/text/attributes summary per element (no raw HTML). limit default 20, max 100.",
                McpManager.CONFIRM, false, "Reads page content.",
                pd("id", "string", true, "Instance id."), pd("selector", "string", true, "CSS selector."), pd("limit", "number", false, "Max elements, default 20, max 100."));
        add("browser_network", "browser", "Captured network records of an instance (fetch/XHR/document/script/etc, redacted URLs/headers/bodies; credentials and cookies never in clear). recordId returns one full record.",
                McpManager.CONFIRM, false, "Reads captured traffic metadata and text bodies, redacted.",
                pd("id", "string", true, "Instance id."), pd("recordId", "string", false, "Single record id."), pd("limit", "number", false, "Page size, default 50, max 200."), pd("offset", "number", false, "Page offset."));
        add("browser_logs", "browser", "Page logs of an instance: kind=javascript|console|error|dom|script, redacted.",
                McpManager.CONFIRM, false, "Reads page console/error logs, redacted.",
                pd("id", "string", true, "Instance id."), pd("kind", "string", false, "Log kind filter."), pd("limit", "number", false, "Page size, default 50, max 200."), pd("offset", "number", false, "Page offset."));
        add("browser_sse", "browser", "Server-Sent Events of an instance: action=list connections, messages (connectionId), or close a connection.",
                McpManager.CONFIRM, false, "close terminates the EventSource connection.",
                pd("id", "string", true, "Instance id."), pd("action", "string", false, "list, messages or close.", "list", "messages", "close"), pd("connectionId", "string", false, "Connection id for messages/close."), pd("limit", "number", false, "Page size, default 50, max 200."), pd("offset", "number", false, "Page offset."));
        add("browser_audit", "browser", "Passive audit of the loaded page: first/third-party requests, insecure requests, tracker domains, sensitive parameter names and findings. URL redacted.",
                McpManager.CONFIRM, false, "Reads captured traffic summary, redacted.",
                pd("id", "string", true, "Instance id."));
        add("browser_clear_storage", "browser", "Clear browser storage: scope=cookies|web_storage|cache|indexeddb|cache_storage|downloads|domain|all, optional domain. Always confirmed by the user in the IDE.",
                McpManager.CONFIRM, true, "Deletes cookies/storage/cache of the IDE browser; logins in it are lost.",
                pd("scope", "string", true, "What to clear.", "cookies", "web_storage", "cache", "indexeddb", "cache_storage", "downloads", "domain", "all"), pd("domain", "string", false, "Domain for domain-scoped clearing."));
        add("linux_status", "console", "Linux console (Debian arm64 via proot) status: install state, ready, proot/loader present, distro/arch, last error, missing piece, running sessions, download/rootfs/free bytes and required free space. ptySupported is false: pipes only, line-by-line commands, no fullscreen apps (vim/htop).",
                McpManager.ALLOW, false, "Read-only.",
                p("measureSize", "boolean", false));
        add("linux_install", "console", "Install the pinned Debian rootfs for the Linux console: resumable download with sha256 verification, extraction and configuration. Async by default (taskId, poll tasks_get, cancel with tasks_cancel/linux_stop); async=false blocks until done. Already installed/ready returns immediately.",
                McpManager.CONFIRM, false, "Downloads about 29 MB and installs about 180 MB of Debian inside the IDE; needs the free space reported by linux_status.",
                p("async", "boolean", false));
        add("linux_exec", "console", "Run a shell command in the Linux guest, independent from the user terminal session. One-shot by default (separate stdout/stderr, exitCode, timeout, truncation flags) in the project folder (project defaults to the open project; guest cwd overrides). Long commands run async via tasks (async=true or timeoutMs > 30000). With session=agent the command runs in a persistent agent bash (cd/env survive, combined output, exit code via marker); session=human is refused.",
                McpManager.CONFIRM, false, "Runs arbitrary shell commands inside the Debian guest with the project folder bound at its host path; can modify project and guest files and use the network.",
                p("command", "string", true), p("project", "string", false), p("cwd", "string", false), p("timeoutMs", "number", false), p("async", "boolean", false), p("session", "string", false));
        add("linux_sessions", "console", "Linux console sessions (user human session and agent sessions: id, state, running, exit code, size, owner) plus running linux_* async tasks.",
                McpManager.ALLOW, false, "Read-only.");
        add("linux_stop", "console", "Stop Linux console work: a session by name (session=agent, or session=human only when explicitly requested), an async linux task by taskId (exec process killed, install cancelled), or all=true for every session plus install cancellation. With no arguments it stops the agent session if one is running.",
                McpManager.CONFIRM, false, "Terminates the named session/task; running guest processes in it are killed.",
                p("session", "string", false), p("taskId", "string", false), pd("all", "boolean", false, "Stop every Linux session and cancel any install in progress."));
        add("version_status", "projects", "Local versioning status of the project: saved commits (newest first), files changed since the last commit and whether the tree is clean. Same store as the manual versioning screen.",
                McpManager.ALLOW, false, "Read-only.",
                p("project", "string", false), p("limit", "number", false));
        add("version_commit", "projects", "Save a version of the project (local snapshot commit, same store as the manual versioning screen). The confirmation dialog lists the changed files that enter the snapshot.",
                McpManager.CONFIRM, false, "Snapshots the current project files as a saved version; nothing is deleted or sent anywhere.",
                p("project", "string", false), p("message", "string", false), p("allowEmpty", "boolean", false));
        add("preview_control", "execution", "Control the running preview: action=internet with internet=true|false applies the network guard live without restarting; action=restart stops and relaunches the preview; action=mode with mode=isolated|embedded sets the preview process mode for the next launch. RAM/cache limits and permissions live in sandbox_permissions_set.",
                McpManager.CONFIRM, false, "Changes the running preview or its next launch mode.",
                p("project", "string", false), pd("action", "string", true, "internet, restart or mode.", "internet", "restart", "mode"), p("internet", "boolean", false), pd("mode", "string", false, "Preview process mode for the next launch.", "isolated", "embedded"));
        add("notify_user", "internal", "Optional: post a short Android notification to the user, e.g. when a long task finishes. Coalesced: the same notice within 30s is not reposted and at most one notice every 5s. Returns status posted|coalesced|rate_limited|notifications_off.",
                McpManager.ALLOW, false, "Shows a notification to the user; nothing else changes.",
                p("title", "string", true), p("notificationMessage", "string", true));
        add("confirmations_get", "internal", "Status of a confirmation request. For an approved IDE-log request, result carries the full tool result including the IDE log.",
                McpManager.ALLOW, false, "Read-only.",
                p("confirmationId", "string", true));
    }

    private McpToolRegistry() {}

    public static Tool byName(String name) {
        for (Tool tool : TOOLS) {
            if (tool.name.equals(name)) return tool;
        }
        return null;
    }

    public static List<Tool> all() {
        return TOOLS;
    }

    public static JSONArray list(McpManager manager, JSONObject token)
            throws Exception {
        JSONArray out = new JSONArray();
        for (Tool tool : TOOLS) {
            if (McpManager.BLOCK.equals(
                    manager.permissionFor(token, tool))) {
                continue;
            }
            out.put(schema(tool));
        }
        return out;
    }

    public static JSONObject catalog(McpManager manager,
                                     JSONObject token)
            throws Exception {
        JSONObject out = new JSONObject();
        out.put("server", "opus-ide-mcp");
        out.put("address", manager.address());
        out.put("running", manager.isRunning());
        out.put("tools", list(manager, token));
        return out;
    }

    public static JSONObject schema(Tool tool) throws Exception {
        JSONObject properties = new JSONObject();
        JSONArray required = new JSONArray();
        for (Param param : tool.params) {
            JSONObject property = new JSONObject();
            property.put("type", param.type);
            property.put("description", param.description);
            if (param.enumValues != null
                    && param.enumValues.length > 0) {
                JSONArray values = new JSONArray();
                for (String value : param.enumValues) {
                    values.put(value);
                }
                property.put("enum", values);
            }
            if ("array".equals(param.type)) {
                property.put("items", new JSONObject().put("type",
                        "permissions".equals(param.name)
                                || "files".equals(param.name)
                                ? "object" : "string"));
            }
            properties.put(param.name, property);
            if (param.required) required.put(param.name);
        }
        JSONObject inputSchema = new JSONObject();
        inputSchema.put("type", "object");
        inputSchema.put("properties", properties);
        if (required.length() > 0) {
            inputSchema.put("required", required);
        }
        JSONObject out = new JSONObject();
        out.put("name", tool.name);
        out.put("description", tool.description
                + " [category: " + tool.category + "]");
        out.put("inputSchema", inputSchema);
        return out;
    }
}
