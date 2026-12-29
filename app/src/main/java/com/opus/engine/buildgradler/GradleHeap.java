package com.opus.engine.buildgradler;

import android.content.Context;
import java.io.File;
import com.opus.engine.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Heap/workers do daemon pela RAM e pelo projeto
 * (config, -Xmx do gradle.properties, aprendido de OOM).
 */
final class GradleHeap {

    private GradleHeap() {}

    /** Teto do heap: 55% da RAM (IDE/sistema respiram). */
    static int heapCapMb(int ramMb) {
        if (ramMb <= 0) return 4096;
        return Math.max(512, (int) (ramMb * 0.55f));
    }

    /**
     * Heap efetivo em bucket estavel de 512 MB,
     * arredondando pra cima (nunca abaixo do pedido;
     * o teto de RAM continua valendo). O heap entra
     * nos opts do daemon: valor exato por projeto
     * (1024 da config, 3000 de um projeto, 2500 de
     * outro) trocava o daemon a cada troca de
     * projeto/build. Em bucket, projetos com heap
     * parecido compartilham o mesmo daemon.
     */
    static int bucketHeapMb(int heapMb) {
        int wanted = Math.max(512, heapMb);
        return ((wanted + 511) / 512) * 512;
    }

    /** Maior entre config, projeto e aprendido, em bucket, no teto. */
    static int chooseHeapMb(int configMb, int projectMb,
            int learnedMb, int ramMb) {
        int wanted = Math.max(256, Math.max(configMb,
                Math.max(projectMb, learnedMb)));
        return Math.min(GradleHeap.bucketHeapMb(wanted),
                GradleHeap.heapCapMb(ramMb));
    }

    /**
     * Proximo heap apos OOM: dobra (minimo +512), em
     * bucket, sem passar do teto. O aprendido gravado
     * ja e o bucket, entao o proximo build nasce no
     * mesmo daemon que funcionou.
     */
    static int nextHeapMb(int heapMb, int capMb) {
        return Math.min(capMb, GradleHeap.bucketHeapMb(
                Math.max(heapMb * 2, heapMb + 512)));
    }

    /** Teto de workers pela RAM (dexing paralelo). */
    static int workersCap(int ramMb) {
        if (ramMb >= 6144) return 4;
        if (ramMb >= 4096) return 3;
        if (ramMb >= 3072) return 2;
        return 1;
    }

    /**
     * -Xmx de um jvmargs, em MB; 0 se nao declara. So
     * token solto conta: -Xmx dentro de valor citado
     * (ex.: -Dkotlin.daemon.jvm.options="-Xmx4096M")
     * e de outro processo, nao do daemon.
     */
    static int parseXmxMb(String jvmArgs) {
        if (jvmArgs == null) return 0;
        int result = 0;
        for (String token : GradleProperties.tokens(jvmArgs)) {
            Matcher m = Pattern.compile(
                    "-Xmx([0-9]+)([gGmMkK]?)").matcher(
                            GradleProperties
                                    .sanitizeJvmArgs(token));
            if (!m.matches()) continue;
            long value = Long.parseLong(m.group(1));
            String unit = m.group(2).toLowerCase(
                    java.util.Locale.ROOT);
            if ("g".equals(unit)) value *= 1024;
            else if ("k".equals(unit)) value /= 1024;
            result = (int) Math.min(value, 65536);
        }
        return result;
    }

    /**
     * jvmargs sem o -Xmx solto (o resto e preservado,
     * inclusive -Xmx dentro de valor citado) e sem
     * barra invertida solta: continuacao de linha que
     * vazou ou config do usuario nao vira argumento
     * do daemon.
     */
    static String stripXmx(String jvmArgs) {
        if (jvmArgs == null) return "";
        StringBuilder out = new StringBuilder();
        for (String token : GradleProperties.tokens(jvmArgs)) {
            String clean = GradleProperties
                    .sanitizeJvmArgs(token);
            if (clean.isEmpty()
                    || clean.matches(
                            "-Xmx[0-9]+[gGmMkK]?")) {
                continue;
            }
            if (out.length() > 0) out.append(' ');
            out.append(clean);
        }
        return out.toString();
    }

    /**
     * org.gradle.jvmargs do gradle.properties da fonte,
     * lido como linha logica: valor multilinha com
     * barra de continuacao entra inteiro, sem a barra.
     */
    static String projectJvmArgs(File sourceRoot) {
        File props = new File(sourceRoot,
                "gradle.properties");
        if (!props.isFile()) return null;
        try {
            return GradleProperties.value(
                    Files.readText(props),
                    "org.gradle.jvmargs");
        } catch (Exception ignored) {}
        return null;
    }

    static int totalRamMb(Context ctx) {
        try {
            android.app.ActivityManager am =
                    (android.app.ActivityManager) ctx
                    .getSystemService(
                            Context.ACTIVITY_SERVICE);
            android.app.ActivityManager.MemoryInfo info =
                    new android.app.ActivityManager
                            .MemoryInfo();
            am.getMemoryInfo(info);
            return (int) (info.totalMem / (1024 * 1024));
        } catch (Throwable ignored) {
            return 0;
        }
    }

    static int readLearnedHeap(File file) {
        try {
            if (file != null && file.isFile()) {
                return Integer.parseInt(
                        Files.readText(file).trim());
            }
        } catch (Exception ignored) {}
        return 0;
    }

}
