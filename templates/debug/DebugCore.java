package opus.debug;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Bundle;
import android.os.Debug;
import android.os.Handler;
import android.os.Looper;
import android.view.Choreographer;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.OutputStream;
import java.io.PrintStream;
import java.util.Properties;

/**
 * Nucleo da ferramenta de debug injetada pela Opus IDE.
 *
 * Canal local por arquivos na pasta opus-debug do app:
 * events.log (eventos), state.txt (estado/metricas, heartbeat)
 * e control.txt (comandos escritos pela IDE). Funciona igual no
 * APK instalado (Android/data/<pacote>/files/opus-debug) e no
 * preview sandbox (external/opus-debug do sandbox), sem logcat
 * e sem Shizuku. Log do app = stdout/stderr capturados aqui.
 */
public final class DebugCore {

    public static final boolean LOG = {{debugLog}};
    public static final boolean LIFECYCLE = {{debugLifecycle}};
    public static final boolean PERF = {{debugPerf}};
    public static final boolean CRASH_DIALOG = {{debugDialog}};
    public static final String PACKAGE = "{{packageName}}";
    public static final String VERSION = "{{versionName}} ({{versionCode}})";

    private static Context app;
    private static File dir;
    private static File events;
    private static File stateFile;
    private static File controlFile;
    private static boolean running;
    private static long startedAt;
    private static long lastClearSeq = -1;
    private static volatile boolean enabled = true;
    private static volatile boolean paused;
    private static volatile String level = "D";
    private static volatile boolean logEnabled = LOG;
    private static volatile boolean lifecycleEnabled = LIFECYCLE;
    private static volatile boolean perfEnabled = PERF;
    private static volatile boolean dialogEnabled = CRASH_DIALOG;
    private static PrintStream originalOut;
    private static PrintStream originalErr;
    private static PrintStream capturedOut;
    private static PrintStream capturedErr;
    /** Fila de eventos com teto: produtor nunca bloqueia nem
     *  escreve arquivo na thread do app; worker drena. */
    private static final java.util.concurrent.ArrayBlockingQueue<String[]>
            EVENT_QUEUE =
            new java.util.concurrent.ArrayBlockingQueue<String[]>(512);
    private static final java.util.concurrent.atomic.AtomicLong
            DROPPED_EVENTS =
            new java.util.concurrent.atomic.AtomicLong();
    private static final java.util.concurrent.atomic.AtomicBoolean
            PING_PENDING =
            new java.util.concurrent.atomic.AtomicBoolean();
    private static Application.ActivityLifecycleCallbacks lifecycleCb;
    private static Thread worker;
    private static Choreographer.FrameCallback frameCb;
    private static volatile int frames;
    private static volatile int fps;
    private static volatile long lastFrameAt;
    private static volatile long mainLagMs;

    private DebugCore() {}

    public static boolean dialogEnabled() { return dialogEnabled; }

    private static int rank(String value) {
        if ("E".equals(value)) return 3;
        if ("W".equals(value)) return 2;
        if ("I".equals(value)) return 1;
        return 0;
    }

    private static String kindLevel(String kind) {
        if (kind.startsWith("crash") || kind.startsWith("anr")
                || kind.endsWith("-e")) return "E";
        if (kind.endsWith("-w")) return "W";
        if (kind.equals("lifecycle") || kind.equals("perf")) return "D";
        return "I";
    }

    private static String lastLogText;
    private static long lastLogAt;
    private static int repeatedLog;

    public static synchronized void event(String kind, String text) {
        if (!running || !enabled || paused) return;
        if (rank(kindLevel(kind)) < rank(level)) return;
        if (kind.startsWith("log") && text != null) {
            long now = System.currentTimeMillis();
            if (text.equals(lastLogText) && now - lastLogAt < 3000) {
                repeatedLog++;
                lastLogAt = now;
                return;
            }
            if (repeatedLog > 0) {
                enqueue(kind, "linha repetida x" + (repeatedLog + 1)
                        + ": " + lastLogText);
                repeatedLog = 0;
            }
            lastLogText = text;
            lastLogAt = now;
        }
        enqueue(kind, text);
    }

    private static void enqueue(String kind, String text) {
        if (!EVENT_QUEUE.offer(new String[]{kind, text})) {
            DROPPED_EVENTS.incrementAndGet();
        }
    }

    /** Drena a fila para o arquivo (worker e stop/crash). */
    private static void drainEvents() {
        String[] item;
        while ((item = EVENT_QUEUE.poll()) != null) {
            writeLine(item[0], item[1]);
        }
        long dropped = DROPPED_EVENTS.getAndSet(0);
        if (dropped > 0) {
            writeLine("core", dropped
                    + " evento(s) descartado(s): fila cheia");
        }
    }

    private static synchronized void writeLine(String kind, String text) {
        String clean = text == null ? "" : text.replace('\n', ' ')
                .replace('\r', ' ');
        if (clean.length() > 4000) clean = clean.substring(0, 4000);
        String line = System.currentTimeMillis() + " " + kind + " " + clean;
        try {
            if (events != null) {
                if (events.length() > 512 * 1024) events.delete();
                FileWriter w = new FileWriter(events, true);
                w.write(line + "\n");
                w.close();
            }
        } catch (Throwable ignored) {}
    }

    /** Crash Java/nativo registrado mesmo com coleta pausada. */
    public static synchronized void crash(String report) {
        boolean wasPaused = paused;
        boolean wasEnabled = enabled;
        paused = false;
        enabled = true;
        drainEvents();
        writeLine("crash", report == null ? "crash" : report);
        paused = wasPaused;
        enabled = wasEnabled;
        writeState(true);
    }

    private static native void nativeInstall(String eventsPath);
    public static native void nativeLog(String msg);

    public static synchronized void start(Context context) {
        if (context == null) return;
        if (running) {
            // Já rodando: não reatribui canal/streams por baixo
            // da sessão viva; só relê controle e estado.
            readControl();
            writeState(true);
            return;
        }
        app = context.getApplicationContext();
        if (app == null) app = context;
        try {
            File external = app.getExternalFilesDir(null);
            if (external == null) external = app.getFilesDir();
            dir = new File(external, "opus-debug");
            dir.mkdirs();
            events = new File(dir, "events.log");
            stateFile = new File(dir, "state.txt");
            controlFile = new File(dir, "control.txt");
        } catch (Throwable ignored) {}
        running = true;
        startedAt = System.currentTimeMillis();
        readControl();
        captureStreams();
        lifecycle();
        frames();
        try {
            System.loadLibrary("opusdebug");
            nativeInstall(events.getAbsolutePath());
            event("core", "debug nativo ativo");
        } catch (Throwable ignored) {}
        event("core", "debug ativo pid=" + android.os.Process.myPid()
                + " pacote=" + PACKAGE + " versao=" + VERSION);
        writeState(true);
        worker = new Thread(new Runnable() {
            @Override public void run() {
                long lastPerf = 0;
                long lastFpsAt = System.currentTimeMillis();
                int tick = 0;
                while (running) {
                    try {
                        Thread.sleep(100);
                        drainEvents();
                        if (++tick % 5 != 0) continue;
                        readControl();
                        long now = System.currentTimeMillis();
                        if (now - lastFpsAt >= 1000) {
                            fps = frames;
                            frames = 0;
                            lastFpsAt = now;
                            pingMain();
                            writeState(true);
                        }
                        if (perfEnabled && now - lastPerf >= 15000) {
                            lastPerf = now;
                            event("perf", metricsText());
                        }
                    } catch (InterruptedException e) {
                        return;
                    } catch (Throwable ignored) {}
                }
            }
        }, "opus-debug");
        worker.setDaemon(true);
        worker.start();
    }

    public static synchronized void stop() {
        if (!running) return;
        event("core", "debug parado");
        drainEvents();
        running = false;
        writeState(false);
        if (worker != null) worker.interrupt();
        worker = null;
        try {
            // Só restaura se o stream atual ainda é o nosso:
            // guest que trocou System.out não é sobrescrito
            // nem sequestra o original da IDE.
            if (originalOut != null && System.out == capturedOut) {
                System.setOut(originalOut);
            }
            if (originalErr != null && System.err == capturedErr) {
                System.setErr(originalErr);
            }
        } catch (Throwable ignored) {}
        capturedOut = null;
        capturedErr = null;
        try {
            if (lifecycleCb != null && app instanceof Application) {
                ((Application) app)
                        .unregisterActivityLifecycleCallbacks(lifecycleCb);
            }
        } catch (Throwable ignored) {}
        lifecycleCb = null;
        frameCb = null;
    }

    private static void readControl() {
        if (controlFile == null || !controlFile.isFile()) return;
        Properties p = new Properties();
        try {
            BufferedReader reader = new BufferedReader(
                    new FileReader(controlFile));
            p.load(reader);
            reader.close();
        } catch (Throwable ignored) {
            return;
        }
        enabled = !"false".equals(p.getProperty("enabled", "true"));
        paused = "true".equals(p.getProperty("paused", "false"));
        String newLevel = p.getProperty("level", "D");
        if ("D".equals(newLevel) || "I".equals(newLevel)
                || "W".equals(newLevel) || "E".equals(newLevel)) {
            level = newLevel;
        }
        if (p.containsKey("log")) {
            logEnabled = "true".equals(p.getProperty("log"));
        }
        if (p.containsKey("lifecycle")) {
            lifecycleEnabled = "true".equals(p.getProperty("lifecycle"));
        }
        if (p.containsKey("perf")) {
            perfEnabled = "true".equals(p.getProperty("perf"));
        }
        if (p.containsKey("dialog")) {
            dialogEnabled = "true".equals(p.getProperty("dialog"));
        }
        long clearSeq = -1;
        try {
            clearSeq = Long.parseLong(p.getProperty("clearSeq", "-1"));
        } catch (Throwable ignored) {}
        if (lastClearSeq < 0) {
            lastClearSeq = clearSeq;
        } else if (clearSeq != lastClearSeq) {
            lastClearSeq = clearSeq;
            EVENT_QUEUE.clear();
            try {
                if (events != null) events.delete();
            } catch (Throwable ignored) {}
            writeLine("core", "eventos limpos pela IDE");
        }
    }

    private static String source() {
        String path = dir == null ? "" : dir.getAbsolutePath();
        return path.contains("/sandbox/") ? "preview" : "instalado";
    }

    private static String metricsText() {
        Runtime rt = Runtime.getRuntime();
        long used = (rt.totalMemory() - rt.freeMemory()) / 1048576;
        long max = rt.maxMemory() / 1048576;
        long nativeHeap = Debug.getNativeHeapAllocatedSize() / 1048576;
        return "memoria " + used + "/" + max + "MB nativa "
                + nativeHeap + "MB threads " + Thread.activeCount()
                + " fps " + fps;
    }

    private static synchronized void writeState(boolean alive) {
        if (stateFile == null) return;
        Runtime rt = Runtime.getRuntime();
        long now = System.currentTimeMillis();
        StringBuilder sb = new StringBuilder();
        sb.append("running=").append(alive && running).append('\n');
        sb.append("package=").append(PACKAGE).append('\n');
        sb.append("version=").append(VERSION).append('\n');
        sb.append("mode=Debug\n");
        sb.append("source=").append(source()).append('\n');
        sb.append("pid=").append(android.os.Process.myPid()).append('\n');
        sb.append("startedAt=").append(startedAt).append('\n');
        sb.append("updatedAt=").append(now).append('\n');
        sb.append("uptimeMs=").append(Math.max(0, now - startedAt)).append('\n');
        sb.append("enabled=").append(enabled).append('\n');
        sb.append("paused=").append(paused).append('\n');
        sb.append("level=").append(level).append('\n');
        sb.append("log=").append(logEnabled).append('\n');
        sb.append("lifecycle=").append(lifecycleEnabled).append('\n');
        sb.append("perf=").append(perfEnabled).append('\n');
        sb.append("dialog=").append(dialogEnabled).append('\n');
        sb.append("memUsedMb=")
                .append((rt.totalMemory() - rt.freeMemory()) / 1048576)
                .append('\n');
        sb.append("memMaxMb=").append(rt.maxMemory() / 1048576).append('\n');
        sb.append("nativeHeapMb=")
                .append(Debug.getNativeHeapAllocatedSize() / 1048576)
                .append('\n');
        sb.append("threads=").append(Thread.activeCount()).append('\n');
        sb.append("fps=").append(fps).append('\n');
        sb.append("mainLagMs=").append(mainLagMs).append('\n');
        sb.append("lastFrameAt=").append(lastFrameAt).append('\n');
        try {
            File tmp = new File(dir, "state.tmp");
            FileWriter w = new FileWriter(tmp);
            w.write(sb.toString());
            w.close();
            if (!tmp.renameTo(stateFile)) {
                FileWriter direct = new FileWriter(stateFile);
                direct.write(sb.toString());
                direct.close();
                tmp.delete();
            }
        } catch (Throwable ignored) {}
    }

    private static void pingMain() {
        // Coalescido: um ping pendente por vez, sem enfileirar
        // na main thread travada.
        if (!PING_PENDING.compareAndSet(false, true)) return;
        final long sent = System.currentTimeMillis();
        try {
            new Handler(Looper.getMainLooper()).post(new Runnable() {
                @Override public void run() {
                    PING_PENDING.set(false);
                    mainLagMs = Math.max(0,
                            System.currentTimeMillis() - sent);
                    if (mainLagMs > 5000 && perfEnabled) {
                        event("anr", "main thread sem responder "
                                + mainLagMs + "ms");
                    }
                }
            });
        } catch (Throwable ignored) {
            PING_PENDING.set(false);
        }
    }

    private static void frames() {
        try {
            new Handler(Looper.getMainLooper()).post(new Runnable() {
                @Override public void run() {
                    frameCb = new Choreographer.FrameCallback() {
                        @Override public void doFrame(long frameTimeNanos) {
                            if (!running) return;
                            frames++;
                            lastFrameAt = System.currentTimeMillis();
                            try {
                                Choreographer.getInstance()
                                        .postFrameCallback(this);
                            } catch (Throwable ignored) {}
                        }
                    };
                    Choreographer.getInstance().postFrameCallback(frameCb);
                }
            });
        } catch (Throwable ignored) {}
    }

    private static void lifecycle() {
        try {
            if (!(app instanceof Application)) return;
            lifecycleCb = new Application.ActivityLifecycleCallbacks() {
                private void log(Activity a, String what) {
                    if (a.getClass().getName()
                            .startsWith("com.opus.ide")) return;
                    if (lifecycleEnabled) {
                        event("lifecycle", a.getClass().getSimpleName()
                                + " " + what);
                    }
                }
                @Override public void onActivityCreated(Activity a, Bundle b) {
                    log(a, "created");
                }
                @Override public void onActivityStarted(Activity a) {
                    log(a, "started");
                }
                @Override public void onActivityResumed(Activity a) {
                    log(a, "resumed");
                }
                @Override public void onActivityPaused(Activity a) {
                    log(a, "paused");
                }
                @Override public void onActivityStopped(Activity a) {
                    log(a, "stopped");
                }
                @Override public void onActivitySaveInstanceState(
                        Activity a, Bundle b) {}
                @Override public void onActivityDestroyed(Activity a) {
                    log(a, "destroyed");
                }
            };
            ((Application) app)
                    .registerActivityLifecycleCallbacks(lifecycleCb);
        } catch (Throwable ignored) {}
    }

    /** Log do app: stdout/stderr do processo, sem logcat. */
    private static void captureStreams() {
        try {
            originalOut = System.out;
            originalErr = System.err;
            capturedOut = new PrintStream(
                    new Tee(originalOut, "log-i"), true, "UTF-8");
            capturedErr = new PrintStream(
                    new Tee(originalErr, "log-e"), true, "UTF-8");
            System.setOut(capturedOut);
            System.setErr(capturedErr);
        } catch (Throwable ignored) {}
    }

    /** Tags de sistema/MIUI/framework: ruido do processo, nao do app.
     *  Tag desconhecida (do app) sempre passa. */
    private static final String[] NOISE_TAGS = {
            "libc", "nativeloader", "MessageMonitor",
            "CompatChangeReporter", "ActivityThread", "Perf",
            "GraphicsEnvironment", "HWUI", "libMiGL", "libEGL",
            "EGL_emulation", "libprocessgroup", "ImeTracker",
            "SecurityManager", "FramePredict", "RenderInspector",
            "MirrorManager", "MiInputConsumer", "SurfaceView",
            "Choreographer", "InteractionJankMonitor",
            "EpFrameworkFactory", "Editor", "LB",
            "AudioRepeatStartCheck", "IS_CTS_MODE",
            "MULTI_WINDOW_SWITCH_ENABLED", "InputMethodManager",
            "ScrollerOptimizationManager", "SplineOverScroller",
            "CodeEditor", "com.opus.ide"
    };
    private static final String[] NOISE_PREFIX = {
            "Miui", "MIUI", "Adreno", "AudioTrack", "VRI",
            "ViewRootImpl", "ForceDark", "AppScout", "Spline",
            "Scroller", "libMi"
    };

    /** Ruido da IDE/sistema nunca vira evento do app: no preview o
     *  guest roda no processo da IDE e a captura enxerga os dois.
     *  So o log do guest interessa; crash sempre passa. */
    private static boolean noise(String text) {
        if (text.contains("FATAL EXCEPTION")) return false;
        if (text.contains("com.opus.ide")
                || text.contains("CodeEditor")
                || text.contains("OpusSandbox")
                || text.contains("OpusDebug")
                || text.contains("DEBUG_EVENT")
                || text.contains("contido no ambiente")
                || text.startsWith("--------- beginning of")) {
            return true;
        }
        if (text.contains("MainActivity")
                && (text.contains("VRI") || text.contains("windowName"))) {
            return true;
        }
        String tag = logTag(text);
        if (tag == null) return false;
        if (tag.endsWith("StubImpl")) return true;
        for (String t : NOISE_TAGS) if (t.equals(tag)) return true;
        for (String p : NOISE_PREFIX) if (tag.startsWith(p)) return true;
        return false;
    }

    /** Tag de linha logcat brief "I/tag (pid): msg", ou null. */
    private static String logTag(String text) {
        if (text.length() < 4 || text.charAt(1) != '/'
                || "VDIWEF".indexOf(text.charAt(0)) < 0) {
            return null;
        }
        int paren = text.indexOf('(');
        if (paren < 3) return null;
        return text.substring(2, paren).trim();
    }

    private static final class Tee extends OutputStream {
        private final OutputStream target;
        private final String kind;
        private final StringBuilder line = new StringBuilder();

        Tee(OutputStream target, String kind) {
            this.target = target;
            this.kind = kind;
        }

        @Override public synchronized void write(int b) {
            try { target.write(b); } catch (Throwable ignored) {}
            append((char) b);
        }

        @Override public synchronized void write(byte[] data, int off,
                                                 int len) {
            try { target.write(data, off, len); } catch (Throwable ignored) {}
            try {
                String text = new String(data, off, len, "UTF-8");
                for (int i = 0; i < text.length(); i++) {
                    append(text.charAt(i));
                }
            } catch (Throwable ignored) {}
        }

        private void append(char c) {
            if (c == '\n') {
                String text = line.toString().trim();
                line.setLength(0);
                if (!text.isEmpty() && logEnabled && !noise(text)) {
                    event(kind, text);
                }
            } else if (c != '\r') {
                if (line.length() < 4000) line.append(c);
            }
        }

        @Override public void flush() {
            try { target.flush(); } catch (Throwable ignored) {}
        }
    }
}
