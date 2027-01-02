package com.opus.engine;

import android.content.Context;

import java.io.File;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ferramenta de debug injetada no aplicativo em modo Debug.
 *
 * Gera, só na pasta de execução do build (nunca no código-fonte do
 * projeto), um ContentProvider que instala um capturador de crash
 * ao abrir o app e uma Activity que mostra o erro num dialog no
 * tema atual da IDE, com botão de copiar. O canal com a IDE é
 * local, por arquivos opus-debug (events.log, state.txt,
 * control.txt, crash-last.txt): no APK instalado em
 * Android/data/<pacote>/files/opus-debug e no preview sandbox em
 * external/opus-debug. Sem logcat, sem Shizuku.
 *
 * Em modo Release nada disso é injetado.
 */
public final class DebugInjector {

    private DebugInjector() {}

    public static final String CRASH_RELATIVE =
            "Android/data/%s/files/opus-debug/crash-last.txt";

    /** Arquivo onde a ferramenta grava o último crash do app. */
    public static File crashFileFor(String packageName) {
        return new File("/storage/emulated/0/"
                + String.format(CRASH_RELATIVE, packageName));
    }

    // Leitura do canal e so snapshot(): readEvents/
    // readLastCrash antigos (sem chamador, so canal do
    // APK instalado) sairam pra nao existirem duas
    // verdades sobre a fonte app.

    /** Pastas do canal: APK instalado e preview sandbox. */
    public static java.util.List<File> channelDirs(Context ctx,
            File projectDir, String packageName) {
        java.util.List<File> dirs = new java.util.ArrayList<File>();
        dirs.add(new File("/storage/emulated/0/Android/data/"
                + packageName + "/files/opus-debug"));
        if (ctx != null && projectDir != null) {
            String path = projectDir.getAbsolutePath();
            dirs.add(new File(ctx.getFilesDir(), "sandbox/"
                    + PreviewKeys.sandboxKey(path)
                    + "/external/opus-debug"));
            // Legacy hashCode folder: read until migrated.
            dirs.add(new File(ctx.getFilesDir(), "sandbox/"
                    + PreviewKeys.legacyKey(path)
                    + "/external/opus-debug"));
        }
        return dirs;
    }

    /**
     * Ultimas linhas de print do app (stdout/stderr
     * capturados pelo debug injetado, kinds log-i/log-e)
     * pro mini log do painel de diagnostico. Le so a
     * cauda do events.log (32 KB), nunca o arquivo
     * inteiro: o painel atualiza a cada 500 ms.
     * Prefere o canal do preview sandbox; sem ele, o do
     * APK instalado. Lista vazia = sem print ainda (ou
     * debug nao injetado, ex. release).
     */
    public static java.util.List<String> tailLogLines(
            Context ctx, File projectDir,
            String packageName, int maxLines) {
        java.util.List<String> out =
                new java.util.ArrayList<String>();
        if (maxLines <= 0) return out;
        java.util.List<File> dirs =
                channelDirs(ctx, projectDir, packageName);
        // Sandbox primeiro (ultimos da lista), instalado
        // por ultimo: preview e o que esta rodando.
        for (int d = dirs.size() - 1; d >= 0; d--) {
            File events = new File(dirs.get(d),
                    "events.log");
            if (!events.isFile() || events.length() == 0) {
                continue;
            }
            try {
                long len = events.length();
                long from = Math.max(0, len - 32768);
                java.io.RandomAccessFile raf =
                        new java.io.RandomAccessFile(
                                events, "r");
                try {
                    raf.seek(from);
                    byte[] buf = new byte[(int) (len - from)];
                    raf.readFully(buf);
                    String text = new String(buf, "UTF-8");
                    String[] lines = text.split("\n");
                    for (int i = from > 0 ? 1 : 0;
                            i < lines.length; i++) {
                        String line = lines[i].trim();
                        if (line.isEmpty()) continue;
                        String[] parts = line.split(" ", 3);
                        if (parts.length < 3) continue;
                        String kind = parts[1];
                        if (!"log-i".equals(kind)
                                && !"log-e".equals(kind)) {
                            continue;
                        }
                        if (noiseEvent(kind, parts[2])) {
                            continue;
                        }
                        out.add(parts[2]);
                    }
                } finally {
                    raf.close();
                }
            } catch (Throwable ignored) {}
            if (!out.isEmpty()) break;
        }
        while (out.size() > maxLines) out.remove(0);
        return out;
    }

    static boolean noise(String text) { return DebugEventFilter.noise(text); }

    static String logTag(String text) { return DebugEventFilter.logTag(text); }

    static boolean noiseEvent(String kind, String text) { return DebugEventFilter.noiseEvent(kind, text); }

    static String cleanEvents(String text) { return DebugEventFilter.cleanEvents(text); }

    public static final class Snapshot {
        public String events = "";
        public java.util.Properties state;
        public String crash;
        public boolean running;
        public String source = "";
        /** Id da execucao do app (app-<pid>-<inicio>),
         *  derivado do state.txt; o pid casa com o INICIO
         *  da caixa-preta no preview isolado. */
        public String sessionId;
    }

    public static Snapshot snapshot(Context ctx, File projectDir,
                                    String packageName) {
        Snapshot snap = new Snapshot();
        java.util.List<String[]> lines =
                new java.util.ArrayList<String[]>();
        long bestStateAt = -1;
        long bestCrashAt = -1;
        for (File dir : channelDirs(ctx, projectDir, packageName)) {
            try {
                File events = new File(dir, "events.log");
                if (events.isFile()) {
                    String text = Files.readText(events);
                    if (text.length() > 200000) {
                        text = text.substring(text.length() - 200000);
                    }
                    for (String line : text.split("\n")) {
                        if (line.trim().isEmpty()) continue;
                        String[] parts = line.split(" ", 3);
                        String kind = parts.length > 1 ? parts[1] : "";
                        String body = parts.length > 2 ? parts[2] : line;
                        if (noiseEvent(kind, body)) continue;
                        long at = 0;
                        try { at = Long.parseLong(parts[0]); }
                        catch (Throwable ignored) {}
                        lines.add(new String[]{
                                String.valueOf(at), line});
                    }
                }
            } catch (Throwable ignored) {}
            try {
                File state = new File(dir, "state.txt");
                if (state.isFile() && state.lastModified() > bestStateAt) {
                    java.util.Properties props =
                            new java.util.Properties();
                    java.io.FileInputStream in =
                            new java.io.FileInputStream(state);
                    props.load(in);
                    in.close();
                    bestStateAt = state.lastModified();
                    snap.state = props;
                    snap.source = props.getProperty("source", "");
                    long updated = 0;
                    try {
                        updated = Long.parseLong(
                                props.getProperty("updatedAt", "0"));
                    } catch (Throwable ignored) {}
                    snap.running = "true".equals(
                            props.getProperty("running", "false"))
                            && System.currentTimeMillis() - updated < 3500;
                }
            } catch (Throwable ignored) {}
            try {
                File crash = new File(dir, "crash-last.txt");
                if (crash.isFile() && crash.length() > 0
                        && crash.lastModified() > bestCrashAt) {
                    bestCrashAt = crash.lastModified();
                    snap.crash = Files.readText(crash).trim();
                }
            } catch (Throwable ignored) {}
        }
        if (snap.state != null) {
            String pid = snap.state.getProperty("pid", "");
            String started = snap.state.getProperty(
                    "startedAt", "");
            if (!pid.isEmpty() && !started.isEmpty()) {
                snap.sessionId = "app-" + pid + "-" + started;
            }
        }
        java.util.Collections.sort(lines,
                new java.util.Comparator<String[]>() {
                    @Override public int compare(String[] a, String[] b) {
                        long x = Long.parseLong(a[0]);
                        long y = Long.parseLong(b[0]);
                        return x < y ? -1 : (x == y ? 0 : 1);
                    }
                });
        StringBuilder sb = new StringBuilder();
        for (String[] line : lines) sb.append(line[1]).append('\n');
        snap.events = cleanEvents(sb.toString());
        if (snap.crash != null && snap.crash.isEmpty()) snap.crash = null;
        return snap;
    }

    /** Escreve o controle nos dois canais; devolve quantos gravou. */
    public static int writeControl(Context ctx, File projectDir,
            String packageName, boolean enabled, boolean paused,
            String level, boolean log, boolean lifecycle,
            boolean perf, boolean dialog, long clearSeq) {
        String text = "enabled=" + enabled + "\n"
                + "paused=" + paused + "\n"
                + "level=" + level + "\n"
                + "log=" + log + "\n"
                + "lifecycle=" + lifecycle + "\n"
                + "perf=" + perf + "\n"
                + "dialog=" + dialog + "\n"
                + "clearSeq=" + clearSeq + "\n";
        int written = 0;
        for (File dir : channelDirs(ctx, projectDir, packageName)) {
            try {
                dir.mkdirs();
                Files.writeText(new File(dir, "control.txt"), text);
                written++;
            } catch (Throwable ignored) {}
        }
        return written;
    }

    /** Limpa eventos dos dois canais (crash fica). */
    public static void clearEvents(Context ctx, File projectDir,
                                   String packageName) {
        for (File dir : channelDirs(ctx, projectDir, packageName)) {
            try {
                File events = new File(dir, "events.log");
                if (events.exists()) events.delete();
            } catch (Throwable ignored) {}
        }
    }

    static int levelRank(String level) { return DebugEventFilter.levelRank(level); }

    public static String filterEvents(String raw, String level,
    String query, int maxLines) { return DebugEventFilter.filterEvents(raw, level, query, maxLines); }

    /**
     * Prepara o manifesto do build: debuggable conforme o modo e,
     * em Debug, provider + activity da ferramenta. Devolve o
     * manifesto a usar no aapt2 (cópia na pasta de execução).
     */
    public static File prepareManifest(Context ctx, File sourceManifest,
                                       File cacheDir, ProjectConfig config,
                                       boolean debug) throws Exception {
        String xml = Files.readText(sourceManifest);
        xml = setDebuggable(xml, debug);
        if (debug) {
            // Projeto so nativo declara hasCode=false, mas
            // o APK debug leva dex (R + ferramenta de
            // debug): com hasCode=false o sistema ignora
            // o dex e o provider nunca sobe. No debug o
            // manifesto preparado declara o codigo que
            // existe; release mantem o hasCode do projeto.
            xml = xml.replaceAll(
                    "android:hasCode\\s*=\\s*[\"']false[\"']",
                    "android:hasCode=\"true\"");
        }
        if (debug && !xml.contains("opus.debug.OpusDebugProvider")) {
            String components =
                    "\n        <provider\n"
                    + "            android:name=\"opus.debug.OpusDebugProvider\"\n"
                    + "            android:authorities=\""
                    + config.packageName + ".opusdebug\"\n"
                    + "            android:exported=\"false\"\n"
                    + "            android:initOrder=\"100\" />\n"
                    + "        <activity\n"
                    + "            android:name=\"opus.debug.OpusDebugActivity\"\n"
                    + "            android:exported=\"false\"\n"
                    + "            android:excludeFromRecents=\"true\"\n"
                    + "            android:process=\":opusdebug\"\n"
                    + "            android:theme=\"@android:style/Theme.Translucent.NoTitleBar\" />\n    ";
            int close = xml.lastIndexOf("</application>");
            if (close >= 0) {
                xml = xml.substring(0, close) + components
                        + xml.substring(close);
            } else {
                // <application ... /> self-closing (projeto
                // so nativo): abre a tag e injeta dentro.
                java.util.regex.Matcher selfClosing =
                        java.util.regex.Pattern.compile(
                                "(<application\\b[^>]*?)/>")
                                .matcher(xml);
                if (!selfClosing.find()) {
                    throw new IllegalStateException(
                            "AndroidManifest.xml sem "
                            + "</application>");
                }
                xml = xml.substring(0, selfClosing.start())
                        + selfClosing.group(1) + ">"
                        + components + "</application>"
                        + xml.substring(selfClosing.end());
            }
        }
        File prepared = new File(cacheDir, "AndroidManifest.xml");
        Files.writeText(prepared, xml);
        return prepared;
    }

    private static String setDebuggable(String xml, boolean debug) {
        String value = debug ? "true" : "false";
        Pattern pattern = Pattern.compile(
                "android:debuggable\\s*=\\s*[\"'](true|false)[\"']");
        Matcher matcher = pattern.matcher(xml);
        if (matcher.find()) {
            return matcher.replaceFirst("android:debuggable=\"" + value + "\"");
        }
        int app = xml.indexOf("<application");
        if (app < 0) return xml;
        int end = xml.indexOf('>', app);
        if (end < 0) return xml;
        return xml.substring(0, end)
                + "\n        android:debuggable=\"" + value + "\""
                + xml.substring(end);
    }

    /**
     * Gera os fontes da ferramenta numa pasta própria do cache
     * (fora da pasta gen, que o aapt2 apaga); devolve a raiz deles.
     */
    public static File generateSources(Context ctx, File cacheDir,
                                       ProjectConfig config) throws Exception {
        File root = new File(cacheDir, "debug-src");
        Files.deleteRecursive(root);
        File dir = new File(root, "opus/debug");
        dir.mkdirs();
        int[] colors = themeColors(ctx);
        Files.writeText(new File(dir, "OpusDebugProvider.java"),
                TemplateAssets.read(ctx, "debug/OpusDebugProvider.java"));
        String core = TemplateAssets.read(ctx,
                "debug/DebugCore.java");
        core = core.replace("{{debugLog}}",
                String.valueOf(Prefs.debugLog(ctx)));
        core = core.replace("{{debugLifecycle}}",
                String.valueOf(Prefs.debugLifecycle(ctx)));
        core = core.replace("{{debugPerf}}",
                String.valueOf(Prefs.debugPerf(ctx)));
        core = core.replace("{{debugDialog}}",
                String.valueOf(Prefs.debugDialog(ctx)));
        core = core.replace("{{packageName}}", config.packageName);
        core = core.replace("{{versionName}}", config.versionName);
        core = core.replace("{{versionCode}}",
                String.valueOf(config.versionCode));
        Files.writeText(new File(dir, "DebugCore.java"), core);
        String activity = TemplateAssets.read(ctx,
                "debug/OpusDebugActivity.java");
        for (int i = 0; i < colors.length; i++) {
            activity = activity.replace("{{color" + i + "}}",
                    String.valueOf(colors[i]));
        }
        Files.writeText(new File(dir, "OpusDebugActivity.java"),
                activity);
        return root;
    }

    /** Cores do tema atual da IDE (modo + destaque das preferências). */
    private static int[] themeColors(Context ctx) {
        boolean dark = !"light".equals(Prefs.themeMode(ctx));
        int accent = accentColor(Prefs.accent(ctx), dark);
        if (dark) {
            return new int[]{0xFF1C1C1E, 0xFFF5F5F7, 0xFF98989F,
                    0xFF0A0A0C, accent, 0xFFFFFFFF};
        }
        return new int[]{0xFFFFFFFF, 0xFF1C1C1E, 0xFF6E6E73,
                0xFFF2F2F7, accent, 0xFFFFFFFF};
    }

    private static int accentColor(String accent, boolean dark) {
        if ("green".equals(accent)) return dark ? 0xFF30D158 : 0xFF248A3D;
        if ("purple".equals(accent)) return dark ? 0xFFBF5AF2 : 0xFF8944AB;
        if ("orange".equals(accent)) return dark ? 0xFFFF9F0A : 0xFFC93400;
        if ("pink".equals(accent)) return dark ? 0xFFFF375F : 0xFFD30F45;
        return dark ? 0xFF0A84FF : 0xFF007AFF;
    }
}
