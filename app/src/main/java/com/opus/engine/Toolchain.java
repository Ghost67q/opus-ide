package com.opus.engine;

import android.content.Context;
import android.content.pm.ApplicationInfo;

import com.opus.engine.process.ExecEnvironment;
import com.opus.engine.process.ExternalProcess;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Ferramentas integradas dentro do próprio app da IDE.
 *
 * Nada de motor em JavaScript e nada de servidor no Termux:
 *   - ECJ (compilador Java) ......... download Maven + dex no setup
 *   - D8 (dex) ...................... classes dexadas no APK
 *   - apksigner/apksig .............. download Google Maven + dex
 *   - Rikka Shizuku API ............. classes dexadas no APK
 *   - clang/lld/aapt2 + runtime ..... download Termux (native-bin)
 *   - android.jar ................... download oficial (dl.google.com)
 *   - kotlin-stdlib.jar ............. download oficial (Maven Central)
 *   - debug.keystore ................ asset, extraído na 1ª abertura
 *
 * O build.js confirma a presença de cada biblioteca no APK e a tela
 * Configurações > Especiais > Verificar bibliotecas confirma de novo
 * dentro do app, já instalado.
 */
public final class Toolchain {

    public static final String ECJ_VERSION = "3.40.0";
    public static final String D8_VERSION = "8.6.2";
    public static final String SHIZUKU_API_VERSION = "13.1.5";
    public static final String KOTLIN_STDLIB_VERSION = "2.1.0";
    public static final String ANDROID_PLATFORM_URL =
            "https://dl.google.com/android/repository/platform-35_r02.zip";
    public static final String KOTLIN_STDLIB_URL =
            "https://repo1.maven.org/maven2/org/jetbrains/kotlin/"
            + "kotlin-stdlib/" + KOTLIN_STDLIB_VERSION
            + "/kotlin-stdlib-" + KOTLIN_STDLIB_VERSION + ".jar";
    public static final String CLANG_VERSION = "21.1.8";

    public interface Progress {
        void onProgress(String message, float fraction);
    }

    public static final class LibraryCheck {
        public final String name;
        public final String detail;
        public final boolean ok;

        public LibraryCheck(String name, String detail, boolean ok) {
            this.name = name;
            this.detail = detail;
            this.ok = ok;
        }
    }

    private Toolchain() {}

    public static File toolchainDir(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "toolchain");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static File androidJar(Context ctx) {
        return new File(toolchainDir(ctx), "android.jar");
    }

    public static File kotlinStdlib(Context ctx) {
        return new File(toolchainDir(ctx), "kotlin-stdlib.jar");
    }

    public static File debugKeystore(Context ctx) {
        return new File(toolchainDir(ctx), "debug.keystore");
    }

    /**
     * aapt2/clang/lld baixados do Termux pra native-bin;
     * fallback pro jniLibs de APK antigo, se existir.
     */
    public static File aapt2(Context ctx) {
        File downloaded = NativeBin.aapt2(ctx);
        if (downloaded.isFile()) return downloaded;
        ApplicationInfo info = ctx.getApplicationInfo();
        return new File(info.nativeLibraryDir, "libaapt2.so");
    }

    public static File clang(Context ctx) {
        File downloaded = NativeBin.clang(ctx);
        if (downloaded.isFile()) return downloaded;
        ApplicationInfo info = ctx.getApplicationInfo();
        return new File(info.nativeLibraryDir, "libclang.so");
    }

    public static File lld(Context ctx) {
        File downloaded = NativeBin.lld(ctx);
        if (downloaded.isFile()) return downloaded;
        ApplicationInfo info = ctx.getApplicationInfo();
        return new File(info.nativeLibraryDir, "liblld.so");
    }

    // Um extrator por vez: applyEnv chama execShim de cada job
    // nativo em paralelo (10 ao mesmo tempo); sem trava, todos
    // extraíam pro mesmo .tmp e apagavam o destino um do outro
    // — job já lançado morria no linker com "exec-shim-<hash>.so
    // not found" e só recompilar (shim já pronto) resolvia.
    private static final Object SHIM_LOCK = new Object();

    // Nome do shim por hash do conteúdo do asset, cacheado
    // por versão+tamanho: dentro do processo a versão não
    // muda, então o hash (~40 KB) é lido uma vez; após
    // atualizar a IDE o processo novo recalcula e, se o
    // shim não mudou, o nome é o mesmo de antes.
    private static volatile String shimName;
    private static volatile String shimNameKey;

    /**
     * exec-shim.so extraído do asset (intercepta execve).
     * Nome por hash do conteúdo, não por versão da IDE:
     * nome por versão trocava o caminho (e o LD_PRELOAD)
     * a cada atualização, e daemon Gradle reaproveitado
     * morria pelo marcador de ambiente mesmo com shim
     * idêntico. Shim novo de verdade tem hash novo, nome
     * novo, e o marcador reinicia o daemon uma vez.
     * Arquivo antigo não é apagado: daemon/processo vivo
     * com o LD_PRELOAD antigo ainda spawna filhos pelo
     * caminho antigo.
     */
    public static File execShim(Context ctx) throws Exception {
        long expected = assetLength(ctx, "toolchain/exec-shim.so");
        String key = stamp(ctx) + ":" + expected;
        String name = shimName;
        if (name == null || !key.equals(shimNameKey)) {
            synchronized (SHIM_LOCK) {
                name = shimName;
                if (name == null || !key.equals(shimNameKey)) {
                    name = "exec-shim-" + assetHash(ctx,
                            "toolchain/exec-shim.so") + ".so";
                    shimName = name;
                    shimNameKey = key;
                }
            }
        }
        File shim = new File(toolchainDir(ctx), name);
        if (shim.isFile() && (expected <= 0
                || shim.length() == expected)) {
            return shim;
        }
        synchronized (SHIM_LOCK) {
            // Reconfere dentro da trava: outro job pode ter
            // extraído enquanto este esperava.
            if (!shim.isFile() || (expected > 0
                    && shim.length() != expected)) {
                extractAsset(ctx, "toolchain/exec-shim.so", shim);
            }
            if (!shim.isFile() || (expected > 0
                    && shim.length() != expected)) {
                throw new IllegalStateException(
                        "exec-shim não extraiu íntegro em "
                        + shim.getAbsolutePath());
            }
        }
        return shim;
    }

    public static boolean clangAvailable(Context ctx) {
        return clang(ctx).isFile() && lld(ctx).isFile();
    }

    /** Sysroot C/C++ extraído do native.zip da toolchain. */
    public static File nativeDir(Context ctx) {
        return new File(toolchainDir(ctx), "native");
    }

    /**
     * Extrai o sysroot nativo (headers, crt, libc++) do
     * native.zip que acompanha a toolchain. Idempotente por
     * versão da IDE; cria o link ld.lld que o driver exige.
     */
    public static void ensureNativeExtracted(Context ctx) throws Exception {
        ensureExtracted(ctx, null);
        File dir = nativeDir(ctx);
        File marker = new File(dir, ".extracted");
        String stamp = stamp(ctx);
        File jniHeader = new File(dir, "usr/include/jni.h");
        if (!jniHeader.isFile() || !marker.isFile()
                || !stamp.equals(Files.readText(marker).trim())) {
            Files.deleteRecursive(dir);
            dir.mkdirs();
            File zip = new File(toolchainDir(ctx), "native.zip");
            try (java.util.zip.ZipInputStream in =
                         new java.util.zip.ZipInputStream(
                                 new java.io.FileInputStream(zip))) {
                java.util.zip.ZipEntry entry;
                byte[] buffer = new byte[65536];
                while ((entry = in.getNextEntry()) != null) {
                    File target = new File(dir, entry.getName());
                    if (!target.getCanonicalPath().startsWith(
                            dir.getCanonicalPath())) continue;
                    if (entry.isDirectory()) { target.mkdirs(); continue; }
                    target.getParentFile().mkdirs();
                    try (OutputStream out = new FileOutputStream(target)) {
                        int read;
                        while ((read = in.read(buffer)) > 0) {
                            out.write(buffer, 0, read);
                        }
                    }
                }
            }
            Files.writeText(marker, stamp);
        }
        linkLinker(ctx, dir);
    }

    /**
     * Recria bin/ld.lld apontando pro lld atual (baixado ou
     * jniLibs). Link antigo pode estar quebrado; remove e
     * recria sempre.
     */
    private static void linkLinker(Context ctx, File dir) throws Exception {
        File target = lld(ctx);
        if (!target.isFile()) {
            throw new IllegalStateException(
                    "lld não encontrado em " + target.getAbsolutePath());
        }
        File bin = new File(dir, "bin");
        bin.mkdirs();
        File link = new File(bin, "ld.lld");
        // Cópia real (não symlink): execv do driver sobre symlink
        // em filesDir falhava no link; ver NativeBin.ensureLdLld.
        boolean symlink = false;
        try {
            symlink = !link.getAbsolutePath().equals(
                    link.getCanonicalPath());
        } catch (Exception ignored) {}
        if (!link.isFile() || link.length() != target.length()
                || symlink) {
            // Cópia atômica (tmp único + rename por cima): nunca
            // apagar/truncar o ld.lld que um job pode estar
            // executando.
            File tmp = new File(bin, "ld.lld.tmp-"
                    + System.nanoTime());
            Files.copy(target, tmp);
            tmp.setExecutable(true);
            if (!tmp.renameTo(link)) {
                tmp.delete();
                throw new IllegalStateException(
                        "não consegui atualizar " + link);
            }
        }
        link.setExecutable(true);
        target.setExecutable(true);
        if (!link.canExecute() && !link.isFile()) {
            throw new IllegalStateException(
                    "bin/ld.lld não foi criado em " + link.getAbsolutePath());
        }
    }

    /** Extraído e na versão atual da IDE (sem precisar reextrair). */
    public static boolean isCurrent(Context ctx) {
        try {
            File marker = new File(toolchainDir(ctx), ".extracted");
            return isExtracted(ctx) && marker.isFile()
                    && stamp(ctx).equals(Files.readText(marker).trim());
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean isExtracted(Context ctx) {
        return androidJar(ctx).length() > 1000000
                && kotlinStdlib(ctx).length() > 100000
                && debugKeystore(ctx).length() > 0
                && ExternalModules.ready(ctx)
                && (NativeBin.ready(ctx) || clangAvailable(ctx));
    }

    /** Peças essenciais ainda ausentes (setup da 1ª abertura). */
    public static java.util.List<String> missingPieces(Context ctx) {
        java.util.List<String> missing = new ArrayList<String>();
        if (androidJar(ctx).length() <= 1000000) missing.add("android.jar (Android 35)");
        if (kotlinStdlib(ctx).length() <= 100000) missing.add("kotlin-stdlib " + KOTLIN_STDLIB_VERSION);
        if (debugKeystore(ctx).length() == 0) missing.add("debug.keystore");
        if (!hasKotlinCompiler(ctx)) missing.add("kotlin-compiler.zip");
        if (new File(toolchainDir(ctx), "native.zip").length() <= 1000000) missing.add("native.zip (sysroot C/C++)");
        if (!NativeBin.ready(ctx)) missing.add("clang/lld/aapt2 (Termux)");
        if (ExternalModules.ecjModule(ctx).length() <= 100000)
            missing.add("ECJ " + ECJ_VERSION + " (Maven Central)");
        if (ExternalModules.apksigModule(ctx).length() <= 50000)
            missing.add("apksig " + ExternalModules.APKSIG_VERSION
                    + " (Google Maven)");
        return missing;
    }

    private static final Object EXTRACT_LOCK = new Object();

    /** Extrai os assets da toolchain (só quando falta ou a IDE atualiza). */
    public static void ensureExtracted(Context ctx, Progress progress) throws Exception {
        synchronized (EXTRACT_LOCK) {
            ensureExtractedLocked(ctx, progress);
        }
    }

    private static void ensureExtractedLocked(Context ctx, Progress progress)
            throws Exception {
        // Assets só com o que não tem fonte oficial executável:
        // templates/debug vão em templates.zip; android.jar e
        // kotlin-stdlib baixam das fontes oficiais abaixo.
        String[][] assets = {
                {"toolchain/debug.keystore", "debug.keystore"},
                {"toolchain/kotlin-compiler.zip", "kotlin-compiler.zip"},
                {"toolchain/native.zip", "native.zip"},
        };
        File marker = new File(toolchainDir(ctx), ".extracted");
        String stamp = stamp(ctx);
        if (isExtracted(ctx) && marker.isFile()
                && stamp.equals(Files.readText(marker).trim())) {
            // Shim pronto antes de qualquer job: a 1ª compilação
            // após atualizar a IDE não extrai no meio dos jobs.
            execShim(ctx);
            if (progress != null) progress.onProgress(EngineTexts.t("s_tx_eng_149", "Ferramentas prontas"), 1f);
            return;
        }
        for (int i = 0; i < assets.length; i++) {
            File target = new File(toolchainDir(ctx), assets[i][1]);
            long expected = assetLength(ctx, assets[i][0]);
            if (expected > 0 && target.length() == expected) continue;
            // Módulo Kotlin fica somente-leitura após carregar;
            // libera a escrita antes de reextrair numa atualização.
            target.setWritable(true);
            if (progress != null) {
                progress.onProgress(EngineTexts.t("s_tx_eng_151", "Extraindo {0}…", assets[i][1]),
                        (float) i / assets.length);
            }
            extractAsset(ctx, assets[i][0], target);
        }
        NativeBin.ensure(ctx, progress, 0.05f, 0.5f);
        downloadOfficialPieces(ctx, progress);
        ExternalModules.ensure(ctx, progress);
        if (!missingPieces(ctx).isEmpty()) {
            throw new IllegalStateException(EngineTexts.t("s_tx_eng_152", "Ferramentas incompletas: {0}",
                    missingPieces(ctx)));
        }
        execShim(ctx);
        Files.writeText(marker, stamp);
        if (progress != null) progress.onProgress(EngineTexts.t("s_tx_eng_149", "Ferramentas prontas"), 1f);
    }


    /** Baixa android.jar + kotlin-stdlib das fontes oficiais. */
    private static void downloadOfficialPieces(Context ctx, Progress progress)
            throws Exception {
        File android = androidJar(ctx);
        if (android.length() <= 1000000) {
            if (progress != null) progress.onProgress(
                    EngineTexts.t("s_tx_eng_153", "Baixando android.jar…"), 0.55f);
            downloadZipEntry(ANDROID_PLATFORM_URL, "android-35/android.jar",
                    android, progress, 0.55f, 0.8f);
            verifyJar(android, "android.jar");
        }
        File stdlib = kotlinStdlib(ctx);
        if (stdlib.length() <= 100000) {
            if (progress != null) progress.onProgress(EngineTexts.t("s_tx_eng_154", "Baixando kotlin-stdlib {0}…",
                    KOTLIN_STDLIB_VERSION), 0.85f);
            downloadFile(KOTLIN_STDLIB_URL, stdlib, progress, 0.85f, 0.97f);
            verifySha1(KOTLIN_STDLIB_URL + ".sha1", stdlib);
            verifyJar(stdlib, "kotlin-stdlib.jar");
        }
    }

    private static java.net.HttpURLConnection open(String url) throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection)
                new java.net.URL(url).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(120000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "OpusIDE");
        if (c.getResponseCode() != 200) {
            throw new IllegalStateException("HTTP " + c.getResponseCode()
                    + " ao baixar " + url);
        }
        return c;
    }

    private static void downloadFile(String url, File target,
            Progress progress, float from, float to) throws Exception {
        java.net.HttpURLConnection c = open(url);
        long total = c.getContentLengthLong();
        File tmp = new File(target.getAbsolutePath() + ".tmp-"
                + System.nanoTime());
        try (InputStream in = c.getInputStream();
             OutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[65536];
            long done = 0; int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n); done += n;
                if (progress != null && total > 0) {
                    progress.onProgress(EngineTexts.t("s_tx_eng_155", "Baixando {0}… {1}%",
                            target.getName(), done * 100 / total),
                            from + (to - from) * done / total);
                }
            }
        } finally { c.disconnect(); }
        moveTmp(tmp, target);
    }

    private static void downloadZipEntry(String url, String entryName,
            File target, Progress progress, float from, float to)
            throws Exception {
        java.net.HttpURLConnection c = open(url);
        long total = c.getContentLengthLong();
        File tmp = new File(target.getAbsolutePath() + ".tmp-"
                + System.nanoTime());
        boolean found = false;
        try {
            CountingInputStream counting =
                    new CountingInputStream(c.getInputStream());
            java.util.zip.ZipInputStream zip =
                    new java.util.zip.ZipInputStream(counting);
            java.util.zip.ZipEntry entry;
            byte[] buf = new byte[65536];
            while ((entry = zip.getNextEntry()) != null) {
                if (!entryName.equals(entry.getName())) continue;
                try (OutputStream out = new FileOutputStream(tmp)) {
                    int n;
                    while ((n = zip.read(buf)) != -1) {
                        out.write(buf, 0, n);
                        if (progress != null && total > 0) {
                            progress.onProgress(EngineTexts.t("s_tx_eng_156", "Baixando android.jar… {0}%",
                                    counting.count * 100 / total),
                                    from + (to - from) * counting.count / total);
                        }
                    }
                }
                found = true;
                break;
            }
            zip.close();
        } finally { c.disconnect(); }
        if (!found) throw new IllegalStateException(
                entryName + " não encontrado em " + url);
        moveTmp(tmp, target);
    }

    private static final class CountingInputStream
            extends java.io.FilterInputStream {
        long count;
        CountingInputStream(InputStream in) { super(in); }
        @Override public int read(byte[] b, int off, int len)
                throws java.io.IOException {
            int n = super.read(b, off, len);
            if (n > 0) count += n;
            return n;
        }
    }

    private static void moveTmp(File tmp, File target) throws Exception {
        target.setWritable(true);
        // Rename por cima é atômico no mesmo diretório: quem lê
        // o destino vê o arquivo velho inteiro ou o novo inteiro.
        // Apagar antes abria janela de "not found" pra leitor
        // paralelo (foi o bug do exec-shim nos jobs nativos).
        if (!tmp.renameTo(target)) {
            tmp.delete();
            throw new java.io.IOException(
                    "não consegui mover " + tmp + " pra " + target);
        }
    }

    private static void verifyJar(File file, String label) throws Exception {
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(file)) {
            if (zip.size() == 0) throw new IllegalStateException(
                    label + " baixado está vazio/corrompido");
        }
    }

    private static void verifySha1(String sha1Url, File file) throws Exception {
        java.net.HttpURLConnection c = open(sha1Url);
        String expected;
        try (InputStream in = c.getInputStream()) {
            expected = new String(readAll(in), "UTF-8").trim()
                    .split("\\s+")[0].toLowerCase();
        } finally { c.disconnect(); }
        java.security.MessageDigest digest =
                java.security.MessageDigest.getInstance("SHA-1");
        try (InputStream in = new java.io.FileInputStream(file)) {
            byte[] buf = new byte[65536]; int n;
            while ((n = in.read(buf)) != -1) digest.update(buf, 0, n);
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : digest.digest()) hex.append(String.format("%02x", b));
        if (!expected.equals(hex.toString())) {
            file.delete();
            throw new IllegalStateException(
                    "sha1 não confere para " + file.getName());
        }
    }

    private static byte[] readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192]; int n;
        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        return out.toByteArray();
    }

    private static String stamp(Context ctx) {
        try {
            return String.valueOf(ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0).versionCode);
        } catch (Exception e) {
            return "0";
        }
    }

    public static void reextract(Context ctx, Progress progress) throws Exception {
        synchronized (EXTRACT_LOCK) {
            String[] names = {"android.jar", "kotlin-stdlib.jar", "debug.keystore"};
            for (String name : names) {
                File f = new File(toolchainDir(ctx), name);
                if (f.exists()) f.delete();
            }
            File marker = new File(toolchainDir(ctx), ".extracted");
            if (marker.exists()) marker.delete();
            ensureExtractedLocked(ctx, progress);
        }
    }

    /** SHA-256 (16 hex) do conteúdo de um asset pequeno. */
    private static String assetHash(Context ctx, String assetPath)
            throws Exception {
        java.security.MessageDigest digest =
                java.security.MessageDigest.getInstance("SHA-256");
        InputStream in = ctx.getAssets().open(assetPath);
        try {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                digest.update(buf, 0, n);
            }
        } finally {
            in.close();
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : digest.digest()) {
            hex.append(String.format("%02x", b));
        }
        return hex.substring(0, 16);
    }

    private static long assetLength(Context ctx, String assetPath) {
        try {
            android.content.res.AssetFileDescriptor fd = ctx.getAssets().openFd(assetPath);
            long length = fd.getLength();
            fd.close();
            return length;
        } catch (Exception e) {
            return -1;
        }
    }

    private static void extractAsset(Context ctx, String assetPath, File target)
            throws Exception {
        File parent = target.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        // Tmp único por extrator: nome fixo fazia extratores
        // paralelos truncarem o tmp um do outro.
        File tmp = new File(target.getAbsolutePath() + ".tmp-"
                + System.nanoTime() + "-"
                + Thread.currentThread().getId());
        InputStream in = ctx.getAssets().open(assetPath);
        OutputStream out = new FileOutputStream(tmp);
        byte[] buf = new byte[65536];
        int n;
        try {
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        } finally {
            in.close();
            out.close();
        }
        if (!tmp.renameTo(target)) {
            tmp.delete();
            throw new java.io.IOException(
                    "não consegui extrair " + assetPath
                    + " pra " + target);
        }
    }

    /** Executa o aapt2 integrado e devolve a saída (stdout + stderr). */
    public static String runAapt2(Context ctx, List<String> args) throws Exception {
        File bin = aapt2(ctx);
        if (!bin.isFile()) {
            throw new IllegalStateException(
                    "aapt2 integrado não encontrado em " + bin.getAbsolutePath());
        }
        // aapt2 baixado executa via linker64 + exec-shim;
        // ambiente controlado, sem depender de HOME/TMPDIR.
        // NativeBin monta o ambiente; a camada central
        // resolve/envelopa (raiz de execucao do mapa) e
        // lanca com diagnostico nomeado em falha.
        File tmp = new File(ctx.getCacheDir(), "aapt2-tmp");
        if (!tmp.exists()) tmp.mkdirs();
        java.util.Map<String, String> envMap =
                new java.util.HashMap<String, String>(
                        System.getenv());
        NativeBin.applyEnv(ctx, envMap, bin);
        envMap.put("HOME", ctx.getFilesDir().getAbsolutePath());
        envMap.put("TMPDIR", tmp.getAbsolutePath());
        final Process process;
        try {
            process = ExternalProcess.builder()
                    .program(bin.getAbsolutePath())
                    .args(args)
                    .environment(environmentOf(envMap))
                    .cwd(ctx.getFilesDir())
                    .redirectErrorStream(true)
                    .start();
        } catch (java.io.IOException e) {
            throw new IllegalStateException("aapt2 "
                    + (args.isEmpty() ? "" : args.get(0))
                    + " não iniciou: " + e.getMessage(), e);
        }
        try { process.getOutputStream().close(); } catch (Throwable ignored) {}
        // aapt2 travado não pode travar o build para sempre.
        Thread watchdog = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Thread.sleep(180000);
                    process.destroy();
                } catch (Throwable ignored) {}
            }
        }, "opus-aapt2-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
        StringBuilder out = new StringBuilder();
        BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), "UTF-8"));
        String line;
        while ((line = reader.readLine()) != null) {
            if (out.length() < 200000) out.append(line).append('\n');
        }
        int exit = process.waitFor();
        watchdog.interrupt();
        if (exit != 0) {
            throw new IllegalStateException("aapt2 " + args.get(0)
                    + " falhou (código " + exit + "):\n" + out.toString().trim());
        }
        return out.toString();
    }

    /**
     * ExecEnvironment com o mapa exato que o NativeBin
     * montou (herdado + declarados), declarando tambem as
     * raizes/shim que o mapa ja traz pra resolucao, wrap e
     * diagnostico enxergarem o mesmo ambiente aplicado.
     */
    private static ExecEnvironment environmentOf(
            java.util.Map<String, String> envMap) {
        ExecEnvironment env = ExecEnvironment.inherited();
        for (java.util.Map.Entry<String, String> e
                : envMap.entrySet()) {
            env.env(e.getKey(), e.getValue());
        }
        String roots = envMap.get("OPUS_EXEC_ROOTS");
        if (roots != null) {
            for (String root : roots.split(":")) {
                if (!root.isEmpty()) {
                    env.execRoot(new File(root));
                }
            }
        }
        String shim = envMap.get("LD_PRELOAD");
        if (shim != null && !shim.isEmpty()) {
            env.shim(new File(shim));
        }
        return env;
    }

    public static String aapt2Version(Context ctx) {
        try {
            List<String> args = new ArrayList<String>();
            args.add("version");
            return runAapt2(ctx, args).trim();
        } catch (Exception e) {
            return "";
        }
    }

    public static boolean hasClass(String className) {
        try {
            Class.forName(className, false, Toolchain.class.getClassLoader());
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean moduleHasEntry(File module, String entry) {
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(module)) {
            return zip.getEntry(entry) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static File kotlinCompilerZip(Context ctx) {
        return new File(toolchainDir(ctx), "kotlin-compiler.zip");
    }

    public static boolean hasKotlinCompiler(Context ctx) {
        File zip = kotlinCompilerZip(ctx);
        return zip.isFile() && zip.length() > 1024 * 1024;
    }

    public static boolean hasKotlinCompiler() {
        return hasClass("org.jetbrains.kotlin.cli.jvm.K2JVMCompiler");
    }

    /**
     * Confirma, dentro do app instalado, que cada biblioteca/ferramenta
     * integrada está presente e utilizável.
     */
    public static List<LibraryCheck> verifyLibraries(Context ctx) {
        List<LibraryCheck> checks = new ArrayList<LibraryCheck>();

        checks.add(new LibraryCheck("Rikka Shizuku API " + SHIZUKU_API_VERSION,
                "rikka.shizuku.Shizuku + Provider + aidl + shared",
                hasClass("rikka.shizuku.Shizuku")
                        && hasClass("rikka.shizuku.ShizukuProvider")
                        && hasClass("moe.shizuku.server.IShizukuService")
                        && hasClass("rikka.shizuku.ShizukuApiConstants")));
        checks.add(new LibraryCheck("ECJ — compilador Java " + ECJ_VERSION,
                "módulo externo (Maven Central, dex no setup)",
                ExternalModules.ecjModule(ctx).length() > 100000));
        boolean ecjBundle = moduleHasEntry(
                ExternalModules.ecjModule(ctx),
                "org/eclipse/jdt/internal/compiler/batch/messages.properties");
        checks.add(new LibraryCheck("ECJ — bundle de mensagens",
                "org/eclipse/jdt/internal/compiler/batch/messages.properties",
                ecjBundle));
        boolean parserRsc = moduleHasEntry(
                ExternalModules.ecjModule(ctx),
                "org/eclipse/jdt/internal/compiler/parser/parser1.rsc");
        checks.add(new LibraryCheck("ECJ — tabelas do parser (.rsc)",
                "org/eclipse/jdt/internal/compiler/parser/parser1.rsc",
                parserRsc));
        boolean javaxOk = false;
        try {
            // Relocado para opusx.*: no pacote javax.* a resolução
            // cai na API oculta do bootclasspath e falha.
            Class<?> sourceVersion = Class.forName("opusx.lang.model.SourceVersion");
            Object latest = sourceVersion.getMethod("latest").invoke(null);
            javaxOk = latest != null
                    && Class.forName("opusx.tools.JavaFileObject") != null
                    && Class.forName("opusx.annotation.processing.Processor") != null;
        } catch (Throwable ignored) {}
        checks.add(new LibraryCheck("javax.lang.model/tools (ECJ no Android)",
                "opusx.lang.model.SourceVersion (relocado)", javaxOk));
        boolean runtimeVersionOk = false;
        try {
            // Runtime.Version/Runtime.version() não existem no
            // Android: exercita os substitutos opusx.* que o ECJ
            // relocado chama (parse, compareTo, feature).
            Object parsed = Class.forName("opusx.lang.RuntimeVersion")
                    .getMethod("parse", String.class).invoke(null, "17");
            Object current = Class.forName("opusx.jdk.Runtime")
                    .getMethod("version").invoke(null);
            int feature = (Integer) current.getClass()
                    .getMethod("feature").invoke(current);
            int cmp = (Integer) parsed.getClass()
                    .getMethod("compareTo", parsed.getClass())
                    .invoke(parsed, current);
            runtimeVersionOk = feature >= 8 && cmp == 0;
        } catch (Throwable ignored) {}
        checks.add(new LibraryCheck("Runtime.Version (substituto Android)",
                "opusx.lang.RuntimeVersion + opusx.jdk.Runtime",
                runtimeVersionOk));
        checks.add(new LibraryCheck("R8 — minify/ProGuard (release)",
                "com.android.tools.r8.R8 (shrink + ofuscação)",
                hasClass("com.android.tools.r8.R8")
                        && hasClass("com.android.tools.r8.R8Command")));
        checks.add(new LibraryCheck("D8 — dex " + D8_VERSION,
                "com.android.tools.r8.D8",
                hasClass("com.android.tools.r8.D8")));
        checks.add(new LibraryCheck("apksigner (apksig "
                + ExternalModules.APKSIG_VERSION + ")",
                "módulo externo (Google Maven, dex no setup)",
                ExternalModules.apksigModule(ctx).length() > 50000));
        checks.add(new LibraryCheck("ui-lib do Opus",
                "com.opus.ui.theme.Theme / Ui",
                hasClass("com.opus.ui.theme.Theme")));
        checks.add(new LibraryCheck("Clang " + CLANG_VERSION + " (C/C++)",
                clangAvailable(ctx)
                        ? (NativeBin.ready(ctx)
                                ? "baixado do Termux (native-bin)"
                                : "jniLibs do APK")
                                + " · sysroot no native.zip"
                        : "clang não encontrado",
                clangAvailable(ctx)));
        checks.add(new LibraryCheck("Sora Editor 0.24.6",
                "io.github.rosemoe.sora.widget.CodeEditor",
                hasClass("io.github.rosemoe.sora.widget.CodeEditor")
                        && hasClass("io.github.rosemoe.sora.langs.java.JavaLanguage")));
        checks.add(new LibraryCheck("engine-lib do Opus",
                "com.opus.engine.BuildEngine",
                hasClass("com.opus.engine.BuildEngine")));

        File aapt2 = aapt2(ctx);
        String version = aapt2.isFile() ? aapt2Version(ctx) : "";
        checks.add(new LibraryCheck("aapt2 nativo (Termux)",
                aapt2.isFile()
                        ? Files.humanSize(aapt2.length()) + " · " + version
                        : "aapt2 não encontrado",
                aapt2.isFile() && version.toLowerCase().contains("aapt")));

        File androidJar = androidJar(ctx);
        checks.add(new LibraryCheck("android.jar integrado",
                androidJar.isFile() ? Files.humanSize(androidJar.length())
                        : "não extraído ainda",
                androidJar.length() > 1000000));

        File stdlib = kotlinStdlib(ctx);
        checks.add(new LibraryCheck("Kotlin stdlib " + KOTLIN_STDLIB_VERSION,
                stdlib.isFile() ? Files.humanSize(stdlib.length())
                        : "não extraída ainda",
                stdlib.length() > 100000));

        checks.add(new LibraryCheck("Compilador Kotlin (kotlinc)",
                hasKotlinCompiler(ctx)
                        ? "módulo dexificado presente ("
                                + Files.humanSize(
                                        kotlinCompilerZip(ctx).length()) + ")"
                        : "módulo não encontrado",
                hasKotlinCompiler(ctx)));

        File keystore = debugKeystore(ctx);
        checks.add(new LibraryCheck("debug.keystore",
                keystore.isFile() ? Files.humanSize(keystore.length())
                        : "não extraída ainda",
                keystore.length() > 0));

        return checks;
    }
}
