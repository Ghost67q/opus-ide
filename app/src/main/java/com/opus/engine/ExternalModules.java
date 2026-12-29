package com.opus.engine;

import android.content.Context;

import com.android.tools.r8.CompilationMode;
import com.android.tools.r8.D8;
import com.android.tools.r8.D8Command;
import com.android.tools.r8.OutputMode;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * ECJ + apksig fora do APK: baixados das fontes oficiais na
 * tela de setup, preparados no aparelho e carregados em runtime.
 *
 * - ECJ 3.40.0 (Maven Central): relocado javax->opusx em Java
 *   (mesma troca de bytes do scripts/relocate-javax.py, incluindo
 *   o patch JRTUtil), dexificado com o D8 que fica no APK.
 * - apksig 8.5.2 (Google Maven): dexificado com o D8.
 *
 * Os módulos (dex + recursos) ficam em filesDir/toolchain/
 * ecj-module.zip e apksig-module.zip, carregados com
 * DexClassLoader (pai = classloader da engine, que enxerga
 * opusx.*). No processo filho de annotation processing o
 * ecj-module.zip entra no CLASSPATH do app_process.
 */
public final class ExternalModules {

    public static final String APKSIG_VERSION = "8.5.2";
    private static final String ECJ_URL =
            "https://repo1.maven.org/maven2/org/eclipse/jdt/ecj/"
            + Toolchain.ECJ_VERSION + "/ecj-" + Toolchain.ECJ_VERSION + ".jar";
    private static final String APKSIG_URL =
            "https://dl.google.com/dl/android/maven2/com/android/tools/build/apksig/"
            + APKSIG_VERSION + "/apksig-" + APKSIG_VERSION + ".jar";

    private static volatile File toolchainDir;
    private static volatile File codeCacheDir;
    private static volatile ClassLoader ecjLoader;
    private static volatile ClassLoader apksigLoader;

    private ExternalModules() {}

    public static void init(Context ctx) {
        toolchainDir = Toolchain.toolchainDir(ctx);
        codeCacheDir = ctx.getCodeCacheDir();
    }

    public static File ecjModule(Context ctx) {
        init(ctx);
        return new File(toolchainDir, "ecj-module.zip");
    }

    public static File apksigModule(Context ctx) {
        init(ctx);
        return new File(toolchainDir, "apksig-module.zip");
    }

    public static boolean ready(Context ctx) {
        return ecjModule(ctx).length() > 100000
                && apksigModule(ctx).length() > 50000;
    }

    /** Baixa e prepara os módulos que faltam (setup). */
    public static void ensure(Context ctx, Toolchain.Progress progress)
            throws Exception {
        init(ctx);
        File ecj = ecjModule(ctx);
        if (ecj.length() <= 100000) {
            if (progress != null) progress.onProgress(EngineTexts.t("s_tx_eng_160", "Baixando ECJ {0}…",
                    Toolchain.ECJ_VERSION), 0.86f);
            File jar = new File(toolchainDir, "ecj-download.jar");
            download(ECJ_URL, jar);
            verifySha1(ECJ_URL + ".sha1", jar);
            if (progress != null) progress.onProgress(
                    EngineTexts.t("s_tx_eng_161", "Preparando ECJ…"), 0.90f);
            File relocated = new File(toolchainDir, "ecj-relocated.jar");
            relocateEcj(jar, relocated);
            buildModule(ctx, relocated, ecj);
            jar.delete();
            relocated.delete();
            ecjLoader = null;
        }
        File apksig = apksigModule(ctx);
        if (apksig.length() <= 50000) {
            if (progress != null) progress.onProgress(EngineTexts.t("s_tx_eng_162", "Baixando apksig {0}…",
                    APKSIG_VERSION), 0.94f);
            File jar = new File(toolchainDir, "apksig-download.jar");
            try {
                download(APKSIG_URL, jar);
                verifySha1(APKSIG_URL + ".sha1", jar);
                if (progress != null) progress.onProgress(
                        EngineTexts.t("s_tx_eng_163", "Preparando apksig…"), 0.96f);
                buildModule(ctx, jar, apksig);
            } catch (Exception e) {
                throw new IllegalStateException(
                        "apksig: " + rootCause(e), e);
            }
            jar.delete();
            apksigLoader = null;
        }
    }

    /** Dexifica o jar com o D8 do APK e empacota dex + recursos. */
    private static void buildModule(Context ctx, File jar, File module)
            throws Exception {
        File dexDir = new File(toolchainDir,
                "module-dex-" + module.getName());
        Files.deleteRecursive(dexDir);
        dexDir.mkdirs();
        dexifyInChunks(ctx, jar, dexDir);
        File tmp = new File(module.getAbsolutePath() + ".tmp");
        ZipOutputStream out = new ZipOutputStream(
                new FileOutputStream(tmp));
        try {
            File[] dexes = dexDir.listFiles();
            if (dexes == null || dexes.length == 0) {
                throw new IllegalStateException(
                        "D8 não gerou dex para " + jar.getName());
            }
            java.util.Arrays.sort(dexes);
            for (File dex : dexes) {
                if (!dex.getName().endsWith(".dex")) continue;
                out.putNextEntry(new ZipEntry(dex.getName()));
                copy(new FileInputStream(dex), out);
                out.closeEntry();
            }
            // Recursos do jar (.properties/.rsc/.props/services):
            // o ECJ quebra sem o bundle e sem parser1.rsc.
            ZipFile zip = new ZipFile(jar);
            try {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    String name = entry.getName();
                    if (entry.isDirectory() || name.endsWith(".class")) {
                        continue;
                    }
                    if (!(name.endsWith(".properties")
                            || name.endsWith(".rsc")
                            || name.endsWith(".props")
                            || name.endsWith(".kotlin_builtins")
                            || name.startsWith("META-INF/services/"))) {
                        continue;
                    }
                    out.putNextEntry(new ZipEntry(name));
                    copy(zip.getInputStream(entry), out);
                    out.closeEntry();
                }
            } finally {
                zip.close();
            }
        } finally {
            out.close();
        }
        Files.deleteRecursive(dexDir);
        module.setWritable(true);
        // Rename por cima (atômico): apagar antes abria janela
        // de módulo ausente pra quem carrega em paralelo.
        if (!tmp.renameTo(module)) {
            tmp.delete();
            throw new java.io.IOException(
                    "não consegui mover módulo pra " + module);
        }
        module.setReadOnly();
    }


    /**
     * Dexifica no processo isolado (app_process -Xmx1024m, DEBUG),
     * mesmo caminho do dex de bibliotecas: D8 RELEASE dentro do
     * processo da IDE estourava o heap no ECJ (3,2 MB) e a falha
     * vinha como "Compilation failed to complete" sem causa.
     * Fallback em processo DEBUG se o filho não subir.
     */
    /**
     * Dexifica em partes de ~512 KB de classes (precedente do
     * kotlinc): o jar inteiro do ECJ (801 classes Java 17)
     * derruba o D8 no ART, embora passe na JVM. Cada parte vai
     * como programa e as outras como classpath (nest mates
     * separados entre partes precisam estar no classpath).
     */
    private static void dexifyInChunks(Context ctx, File jar,
            File dexDir) throws Exception {
        List<File> chunks = splitClasses(jar);
        try {
            for (int i = 0; i < chunks.size(); i++) {
                List<File> classpath = new ArrayList<File>(chunks);
                classpath.remove(i);
                File partDir = new File(dexDir, "part" + i);
                partDir.mkdirs();
                dexify(ctx, chunks.get(i), classpath, partDir);
                File dex = new File(partDir, "classes.dex");
                if (!dex.isFile()) {
                    throw new IllegalStateException(
                            "D8 não gerou dex da parte " + i
                            + " de " + jar.getName());
                }
                String name = i == 0 ? "classes.dex"
                        : "classes" + (i + 1) + ".dex";
                Files.copy(dex, new File(dexDir, name));
                Files.deleteRecursive(partDir);
            }
        } finally {
            // Jar pequeno entra inteiro como único chunk: não apagar
            // o original, buildModule ainda lê os recursos dele.
            for (File chunk : chunks) {
                if (!chunk.equals(jar)) chunk.delete();
            }
        }
    }

    private static List<File> splitClasses(File jar)
            throws Exception {
        List<File> chunks = new ArrayList<File>();
        if (jar.length() <= 1024 * 1024) {
            chunks.add(jar);
            return chunks;
        }
        ZipFile zip = new ZipFile(jar);
        ZipOutputStream out = null;
        long size = 0;
        try {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()
                        || !entry.getName().endsWith(".class")) {
                    continue;
                }
                byte[] data = readAll(zip.getInputStream(entry));
                if (out == null || size > 512 * 1024) {
                    if (out != null) out.close();
                    File chunk = new File(toolchainDir,
                            "module-chunk-" + chunks.size() + "-"
                            + jar.getName());
                    chunks.add(chunk);
                    out = new ZipOutputStream(
                            new FileOutputStream(chunk));
                    size = 0;
                }
                out.putNextEntry(new ZipEntry(entry.getName()));
                out.write(data);
                out.closeEntry();
                size += data.length;
            }
        } finally {
            if (out != null) out.close();
            zip.close();
        }
        if (chunks.isEmpty()) chunks.add(jar);
        return chunks;
    }

    private static void dexify(Context ctx, File jar,
            List<File> classpath, File dexDir) throws Exception {
        ProjectConfig config = new ProjectConfig();
        config.minSdk = 26;
        config.buildMode = ProjectConfig.MODE_DEBUG;
        List<java.nio.file.Path> program =
                new ArrayList<java.nio.file.Path>();
        program.add(jar.toPath());
        List<java.nio.file.Path> classpathPaths =
                new ArrayList<java.nio.file.Path>();
        for (File entry : classpath) {
            classpathPaths.add(entry.toPath());
        }
        try {
            com.opus.engine.build.dex.DexIsolated.runDexIsolated(
                    ctx, "d8", program, classpathPaths, config,
                    dexDir, null, null, null, null);
            return;
        } catch (Exception isolated) {
            Files.deleteRecursive(dexDir);
            dexDir.mkdirs();
            try {
                D8.run(D8Command.builder()
                        .addProgramFiles(jar.toPath())
                        .addClasspathFiles(classpathPaths)
                        .addLibraryFiles(
                                Toolchain.androidJar(ctx).toPath())
                        .setMinApiLevel(26)
                        .setMode(CompilationMode.DEBUG)
                        .setOutput(dexDir.toPath(),
                                OutputMode.DexIndexed)
                        .build());
            } catch (Throwable inProcess) {
                throw new IllegalStateException(
                        "dexificar " + jar.getName()
                        + " falhou. Isolado: " + rootCause(isolated)
                        + " | No processo: " + rootCause(inProcess),
                        inProcess);
            }
        }
    }

    private static String rootCause(Throwable t) {
        Throwable cause = t;
        StringBuilder sb = new StringBuilder();
        while (cause != null) {
            if (sb.length() > 0) sb.append(" <- ");
            sb.append(cause.getClass().getSimpleName());
            if (cause.getMessage() != null) {
                sb.append(": ").append(cause.getMessage());
            }
            cause = cause.getCause();
        }
        return sb.toString();
    }

    private static ClassLoader loader(File module, String tag)
            throws Exception {
        if (!module.isFile()) {
            throw new IllegalStateException(EngineTexts.t("s_tx_eng_164", "Modulo externo ausente: {0} (abra a IDE p/ baixar)",
                    module.getAbsolutePath()));
        }
        module.setReadOnly();
        File oat = new File(codeCacheDir != null
                ? codeCacheDir : module.getParentFile(),
                tag + "-odex-" + module.length());
        oat.mkdirs();
        return new dalvik.system.DexClassLoader(
                module.getAbsolutePath(), oat.getAbsolutePath(), null,
                ExternalModules.class.getClassLoader());
    }

    private static synchronized ClassLoader ecjLoader() throws Exception {
        if (ecjLoader == null) {
            ecjLoader = loader(new File(toolchainDir, "ecj-module.zip"),
                    "ecj");
        }
        return ecjLoader;
    }

    private static synchronized ClassLoader apksigLoader()
            throws Exception {
        if (apksigLoader == null) {
            apksigLoader = loader(
                    new File(toolchainDir, "apksig-module.zip"), "apksig");
        }
        return apksigLoader;
    }

    /** Classe do ECJ: processo filho resolve pelo CLASSPATH. */
    public static Class<?> ecjClass(String name) throws Exception {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException missing) {
            return Class.forName(name, true, ecjLoader());
        }
    }

    /** Main.compile(args, out, err, null) do ECJ externo. */
    public static boolean ecjCompileStatic(String[] args,
            PrintWriter out, PrintWriter err) throws Exception {
        Class<?> main = ecjClass(
                "org.eclipse.jdt.internal.compiler.batch.Main");
        Class<?> progress = ecjClass(
                "org.eclipse.jdt.core.compiler.CompilationProgress");
        Object ok = main.getMethod("compile", String[].class,
                PrintWriter.class, PrintWriter.class, progress)
                .invoke(null, args, out, err, null);
        return Boolean.TRUE.equals(ok);
    }

    /** new Main(out, err, false).compile(args) do ECJ externo. */
    public static boolean ecjCompile(String[] args,
            PrintWriter out, PrintWriter err) throws Exception {
        Class<?> main = ecjClass(
                "org.eclipse.jdt.internal.compiler.batch.Main");
        Object compiler = main.getConstructor(PrintWriter.class,
                PrintWriter.class, boolean.class)
                .newInstance(out, err, false);
        Object ok = main.getMethod("compile", String[].class)
                .invoke(compiler, (Object) args);
        return Boolean.TRUE.equals(ok);
    }

    /** Assina com o apksig externo (mesma API do SignStage). */
    public static void sign(String alias, PrivateKey key,
            List<X509Certificate> certs, File unsigned, File output,
            int minSdk) throws Exception {
        ClassLoader cl = apksigLoader();
        Class<?> signerConfig = Class.forName(
                "com.android.apksig.ApkSigner$SignerConfig", true, cl);
        Class<?> signerBuilder = Class.forName(
                "com.android.apksig.ApkSigner$SignerConfig$Builder",
                true, cl);
        Object signer = signerBuilder.getConstructor(String.class,
                PrivateKey.class, List.class)
                .newInstance(alias, key, certs);
        signer = signerBuilder.getMethod("build").invoke(signer);
        Class<?> builderType = Class.forName(
                "com.android.apksig.ApkSigner$Builder", true, cl);
        Object builder = builderType.getConstructor(List.class)
                .newInstance(Collections.singletonList(signer));
        builderType.getMethod("setInputApk", File.class)
                .invoke(builder, unsigned);
        builderType.getMethod("setOutputApk", File.class)
                .invoke(builder, output);
        builderType.getMethod("setMinSdkVersion", int.class)
                .invoke(builder, minSdk);
        builderType.getMethod("setV1SigningEnabled", boolean.class)
                .invoke(builder, minSdk < 24);
        builderType.getMethod("setV2SigningEnabled", boolean.class)
                .invoke(builder, true);
        builderType.getMethod("setV3SigningEnabled", boolean.class)
                .invoke(builder, true);
        builderType.getMethod("setCreatedBy", String.class)
                .invoke(builder, "Opus IDE");
        Object apkSigner = builderType.getMethod("build").invoke(builder);
        apkSigner.getClass().getMethod("sign").invoke(apkSigner);
        if (signerConfig == null) throw new IllegalStateException();
    }

    /** Verifica assinatura; devolve o esquema (1/2/3). */
    public static int verify(File apk) throws Exception {
        ClassLoader cl = apksigLoader();
        Class<?> builderType = Class.forName(
                "com.android.apksig.ApkVerifier$Builder", true, cl);
        Object builder = builderType.getConstructor(File.class)
                .newInstance(apk);
        Object verifier = builderType.getMethod("build").invoke(builder);
        Object result = verifier.getClass().getMethod("verify")
                .invoke(verifier);
        Class<?> resultType = result.getClass();
        if (!Boolean.TRUE.equals(
                resultType.getMethod("isVerified").invoke(result))) {
            StringBuilder sb = new StringBuilder("APK não verificou:");
            List<?> errors = (List<?>) resultType
                    .getMethod("getAllErrors").invoke(result);
            for (Object issue : errors) sb.append(' ').append(issue);
            throw new IllegalStateException(sb.toString());
        }
        if (Boolean.TRUE.equals(resultType
                .getMethod("isVerifiedUsingV3Scheme").invoke(result))) {
            return 3;
        }
        if (Boolean.TRUE.equals(resultType
                .getMethod("isVerifiedUsingV2Scheme").invoke(result))) {
            return 2;
        }
        return 1;
    }

    // ---------- relocação ECJ (porta do relocate-javax.py) ----------

    private static final String[][] REPLACEMENTS = {
        {"java/lang/Runtime$Version", "opusx/lang/RuntimeVersion"},
        {"java.lang.Runtime$Version", "opusx.lang.RuntimeVersion"},
        {"javax/lang/model", "opusx/lang/model"},
        {"javax/tools", "opusx/tools"},
        {"javax/annotation/processing", "opusx/annotation/processing"},
        {"javax.lang.model", "opusx.lang.model"},
        {"javax.tools", "opusx.tools"},
        {"javax.annotation.processing", "opusx.annotation.processing"},
    };

    private static void relocateEcj(File src, File dst) throws Exception {
        ZipFile zip = new ZipFile(src);
        ZipOutputStream out = new ZipOutputStream(
                new FileOutputStream(dst));
        try {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                // Assinatura do jar oficial: digest quebra após a
                // relocação; fora (o D8 ignora, o runtime não).
                if (name.startsWith("META-INF/")
                        && (name.endsWith(".SF") || name.endsWith(".RSA")
                        || name.endsWith(".DSA"))) {
                    continue;
                }
                byte[] data = readAll(zip.getInputStream(entry));
                if (name.endsWith(".class")) {
                    data = relocate(data, name);
                    if (name.endsWith("compiler/util/JRTUtil.class")) {
                        data = patchJrt(data);
                    }
                }
                out.putNextEntry(new ZipEntry(name));
                out.write(data);
                out.closeEntry();
            }
        } finally {
            out.close();
            zip.close();
        }
    }

    private static byte[] relocate(byte[] data, String entryName) {
        for (String[] pair : REPLACEMENTS) {
            data = replaceBytes(data, pair[0].getBytes(
                    java.nio.charset.StandardCharsets.US_ASCII),
                    pair[1].getBytes(
                    java.nio.charset.StandardCharsets.US_ASCII));
        }
        if (entryName.endsWith("lang/model/SourceVersion.class")) {
            data = replaceBytes(data,
                    "java/lang/Runtime".getBytes(
                    java.nio.charset.StandardCharsets.US_ASCII),
                    "opusx/jdk/Runtime".getBytes(
                    java.nio.charset.StandardCharsets.US_ASCII));
        }
        return data;
    }

    private static byte[] replaceBytes(byte[] data, byte[] oldBytes,
            byte[] newBytes) {
        // Mesmo tamanho: reescreve no lugar, sem mexer offsets.
        for (int i = 0; i + oldBytes.length <= data.length; i++) {
            boolean match = true;
            for (int j = 0; j < oldBytes.length; j++) {
                if (data[i + j] != oldBytes[j]) { match = false; break; }
            }
            if (match) {
                System.arraycopy(newBytes, 0, data, i, newBytes.length);
                i += oldBytes.length - 1;
            }
        }
        return data;
    }

    /** JRTUtil.getJrtFileSystem -> opusx.nio.JrtFileSystemProvider. */
    private static byte[] patchJrt(byte[] data) throws Exception {
        java.io.DataInputStream in = new java.io.DataInputStream(
                new java.io.ByteArrayInputStream(data));
        if (in.readInt() != 0xCAFEBABE) {
            throw new IllegalStateException("JRTUtil.class inválido");
        }
        in.readUnsignedShort();
        in.readUnsignedShort();
        int cpCount = in.readUnsignedShort();
        java.util.Map<Integer, String> utf8 =
                new java.util.HashMap<Integer, String>();
        int i = 1;
        while (i < cpCount) {
            int tag = in.readUnsignedByte();
            switch (tag) {
                case 1: {
                    int len = in.readUnsignedShort();
                    byte[] raw = new byte[len];
                    in.readFully(raw);
                    utf8.put(i, new String(raw, "UTF-8"));
                    break;
                }
                case 7: case 8: case 16: case 19: case 20:
                    in.skipBytes(2); break;
                case 9: case 10: case 11: case 12: case 17: case 18:
                    in.skipBytes(4); break;
                case 3: case 4:
                    in.skipBytes(4); break;
                case 5: case 6:
                    in.skipBytes(8); i++; break;
                case 15:
                    in.skipBytes(3); break;
                default:
                    throw new IllegalStateException(
                            "tag CP desconhecida: " + tag);
            }
            i++;
        }
        int cpEnd = data.length - in.available();
        ByteArrayOutputStream extra = new ByteArrayOutputStream();
        java.io.DataOutputStream e = new java.io.DataOutputStream(extra);
        writeUtf8(e, "opusx/nio/JrtFileSystemProvider");
        e.writeByte(7); e.writeShort(cpCount);
        writeUtf8(e, "emptyFileSystem");
        writeUtf8(e, "()Ljava/nio/file/FileSystem;");
        e.writeByte(12); e.writeShort(cpCount + 2); e.writeShort(cpCount + 3);
        e.writeByte(10); e.writeShort(cpCount + 1); e.writeShort(cpCount + 4);
        e.flush();
        int methodref = cpCount + 5;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(data, 0, 8);
        out.write((cpCount + 6) >> 8);
        out.write((cpCount + 6) & 0xff);
        out.write(data, 10, cpEnd - 10);
        out.write(extra.toByteArray());
        // Resto: access/this/super/interfaces/fields/methods.
        java.io.DataInputStream rest = new java.io.DataInputStream(
                new java.io.ByteArrayInputStream(data, cpEnd,
                        data.length - cpEnd));
        int headerStart = cpEnd;
        rest.skipBytes(6);
        int interfaces = rest.readUnsignedShort();
        rest.skipBytes(2 * interfaces);
        int fields = rest.readUnsignedShort();
        for (int f = 0; f < fields; f++) {
            rest.skipBytes(6);
            int attrs = rest.readUnsignedShort();
            for (int a = 0; a < attrs; a++) {
                rest.skipBytes(2);
                rest.skipBytes(rest.readInt());
            }
        }
        int methods = rest.readUnsignedShort();
        int methodsHeaderEnd = data.length - rest.available();
        out.write(data, headerStart, methodsHeaderEnd - headerStart);
        int patched = 0;
        for (int m = 0; m < methods; m++) {
            int start = data.length - rest.available();
            int access = rest.readUnsignedShort();
            String name = utf8.get(rest.readUnsignedShort());
            String desc = utf8.get(rest.readUnsignedShort());
            int attrs = rest.readUnsignedShort();
            List<byte[]> blobs = new ArrayList<byte[]>();
            List<String> blobNames = new ArrayList<String>();
            for (int a = 0; a < attrs; a++) {
                int blobStart = data.length - rest.available();
                String attrName = utf8.get(rest.readUnsignedShort());
                int len = rest.readInt();
                rest.skipBytes(len);
                int blobEnd = data.length - rest.available();
                byte[] blob = new byte[blobEnd - blobStart];
                System.arraycopy(data, blobStart, blob, 0, blob.length);
                blobs.add(blob);
                blobNames.add(attrName);
            }
            int end = data.length - rest.available();
            if ("getJrtFileSystem".equals(name)
                    && "(Ljava/nio/file/Path;)Ljava/nio/file/FileSystem;"
                            .equals(desc)) {
                java.io.DataOutputStream w =
                        new java.io.DataOutputStream(out);
                w.writeShort(access);
                // name/desc índices originais: relê do bloco.
                w.write(data, start + 2, 4);
                w.writeShort(attrs);
                for (int a = 0; a < attrs; a++) {
                    if ("Code".equals(blobNames.get(a))) {
                        byte[] code = {(byte) 0xb8,
                                (byte) (methodref >> 8),
                                (byte) (methodref & 0xff), (byte) 0xb0};
                        ByteArrayOutputStream body =
                                new ByteArrayOutputStream();
                        java.io.DataOutputStream b =
                                new java.io.DataOutputStream(body);
                        b.writeShort(1);
                        b.writeShort(1);
                        b.writeInt(code.length);
                        b.write(code);
                        b.writeShort(0);
                        b.writeShort(0);
                        b.flush();
                        w.write(blobs.get(a), 0, 2);
                        w.writeInt(body.size());
                        w.write(body.toByteArray());
                    } else {
                        w.write(blobs.get(a));
                    }
                }
                w.flush();
                patched++;
            } else {
                out.write(data, start, end - start);
            }
        }
        out.write(data, data.length - rest.available(), rest.available());
        if (patched != 1) {
            throw new IllegalStateException(
                    "patch JRTUtil não aplicou: " + patched);
        }
        return out.toByteArray();
    }

    private static void writeUtf8(java.io.DataOutputStream out,
            String text) throws Exception {
        byte[] raw = text.getBytes("UTF-8");
        out.writeByte(1);
        out.writeShort(raw.length);
        out.write(raw);
    }

    // ---------- download ----------

    private static void download(String url, File target) throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection)
                new java.net.URL(url).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(120000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "OpusIDE");
        if (c.getResponseCode() != 200) {
            throw new IllegalStateException(
                    "HTTP " + c.getResponseCode() + " ao baixar " + url);
        }
        File tmp = new File(target.getAbsolutePath() + ".tmp");
        try {
            OutputStream out = new FileOutputStream(tmp);
            try { copy(c.getInputStream(), out); } finally { out.close(); }
        } finally {
            c.disconnect();
        }
        if (!tmp.renameTo(target)) {
            tmp.delete();
            throw new java.io.IOException(
                    "não consegui mover download pra " + target);
        }
    }

    private static void verifySha1(String sha1Url, File file)
            throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection)
                new java.net.URL(sha1Url).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(60000);
        c.setRequestProperty("User-Agent", "OpusIDE");
        String expected;
        try {
            expected = new String(readAll(c.getInputStream()), "UTF-8")
                    .trim().split("\\s+")[0].toLowerCase();
        } finally {
            c.disconnect();
        }
        java.security.MessageDigest digest =
                java.security.MessageDigest.getInstance("SHA-1");
        InputStream in = new FileInputStream(file);
        try {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) != -1) digest.update(buf, 0, n);
        } finally {
            in.close();
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : digest.digest()) {
            hex.append(String.format("%02x", b));
        }
        if (!expected.equals(hex.toString())) {
            file.delete();
            throw new IllegalStateException(
                    "sha1 não confere para " + file.getName());
        }
    }

    private static void copy(InputStream in, OutputStream out)
            throws Exception {
        try {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        } finally {
            in.close();
        }
    }

    private static byte[] readAll(InputStream in) throws Exception {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }
}
