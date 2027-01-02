package com.opus.engine.sandbox;

import com.opus.engine.EngineTexts;

import com.opus.engine.Files;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Filtra e extrai o APK de preview para a estrutura padronizada
 * do ambiente, em vez de executar o APK direto:
 *
 *   package/
 *     dex/classes.dex, classes2.dex...   (só os dexes)
 *     assets/...                          (assets do projeto)
 *     res/...                             (XMLs compilados)
 *     resources.arsc
 *     AndroidManifest.xml                 (XML binário)
 *     lib/<abi>/*.so                      (nativas, se houver)
 *     classpath/...                       (META-INF/services,
 *       *.version, kotlin builtins e demais recursos de
 *       classpath da raiz do APK, p/ ServiceLoader etc.)
 *
 * O runner carrega os dexes extraídos, os recursos da estrutura
 * e a classe inicial vem do manifest — execução padronizada e
 * inspecionável, sem depender do APK como um todo.
 */
public final class SandboxPackage {

    final SandboxPackageNative nativeOps = new SandboxPackageNative(this);
    final SandboxPackageResources resourceOps = new SandboxPackageResources(this);

    public final File root;
    public final File dexDir;
    public final File assetsDir;
    public final File resDir;
    public final File libDir;
    public final File classpathDir;
    public final List<String> classpathEntries =
            new ArrayList<String>();
    public final List<File> dexFiles = new ArrayList<File>();
    public final List<String> assetEntries = new ArrayList<String>();
    public final List<String> xmlEntries = new ArrayList<String>();
    public File manifestFile;
    public File arscFile;
    public String fingerprint = "";
    public boolean fromCache;

    private SandboxPackage(File root) {
        this.root = root;
        dexDir = new File(root, "dex");
        assetsDir = new File(root, "assets");
        resDir = new File(root, "res");
        libDir = new File(root, "lib");
        classpathDir = new File(root, "classpath");
    }

    /**
     * Extrai com cache: a impressão digital usa CRC/tamanho das
     * entradas relevantes do APK. Se nada mudou, reaproveita a
     * estrutura e o dex otimizado — sem reextrair nem reotimizar
     * classes/libs já compiladas.
     */
    /** Teto da extração: pacote maior que isso é erro honesto,
     *  não enchimento silencioso do aparelho. */
    static final long MAX_EXTRACT_BYTES =
            4L * 1024 * 1024 * 1024;

    public static SandboxPackage extract(File apk, File sandboxRoot)
            throws Exception {
        return extract(apk, sandboxRoot, PreviewSwap.SLOT_MAIN);
    }

    /**
     * Extracao num slot (package/ ou package-b/): a troca
     * de sessao prepara a nova versao no slot alternado,
     * sem apagar a estrutura que o guest vivo ainda pode
     * abrir por caminho. Cache/fingerprint por slot.
     */
    public static SandboxPackage extract(File apk, File sandboxRoot,
                                         String slot)
            throws Exception {
        String slotName = PreviewSwap.validSlot(slot);
        File root = new File(sandboxRoot, slotName);
        String fingerprint = fingerprint(apk);
        File marker = new File(root, ".fingerprint");
        if (marker.isFile() && fingerprint.equals(readText(marker))
                && extractionComplete(apk, root)) {
            SandboxPackage cached = scan(root);
            if (!cached.dexFiles.isEmpty()) {
                cached.fingerprint = fingerprint;
                cached.fromCache = true;
                cached.makeDexReadOnly();
                return cached;
            }
        }
        // Teto/espaço antes de escrever qualquer byte: soma o
        // tamanho declarado das entradas que serão extraídas.
        long declared = declaredExtractSize(apk);
        if (declared > MAX_EXTRACT_BYTES) {
            throw new IllegalStateException(EngineTexts.t("s_tx_eng_120", "Preview grande demais: {0} (teto {1})",
                    Files.humanSize(declared),
                    Files.humanSize(MAX_EXTRACT_BYTES)));
        }
        long usable = sandboxRoot.getUsableSpace();
        if (usable > 0 && declared > usable) {
            throw new IllegalStateException(EngineTexts.t("s_tx_eng_121", "Sem espaco p/ o preview: precisa {0}, livre {1}",
                    Files.humanSize(declared),
                    Files.humanSize(usable)));
        }
        // Extração atômica: escreve em <slot>.tmp e só troca
        // pelo slot no fim. Falha no meio não destrói o
        // pacote anterior nem deixa estrutura pela metade com
        // marcador válido.
        File tmpRoot = new File(sandboxRoot, slotName + ".tmp");
        Files.deleteRecursive(tmpRoot);
        SandboxPackage pkg = new SandboxPackage(tmpRoot);
        pkg.dexDir.mkdirs();
        pkg.assetsDir.mkdirs();
        pkg.resDir.mkdirs();
        pkg.libDir.mkdirs();
        pkg.classpathDir.mkdirs();
        long[] written = new long[1];
        ZipFile zip = new ZipFile(apk);
        try {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory()) continue;
                if (isDex(name)) {
                    File out = new File(pkg.dexDir, new File(name).getName());
                    copy(zip, entry, out, written);
                    pkg.dexFiles.add(out);
                } else if (name.startsWith("assets/")) {
                    File out = safe(pkg.assetsDir, name.substring(7));
                    if (out != null) {
                        copy(zip, entry, out, written);
                        pkg.assetEntries.add(name);
                    }
                } else if (name.startsWith("res/")) {
                    File out = safe(pkg.resDir, name.substring(4));
                    if (out != null) {
                        copy(zip, entry, out, written);
                        if (name.endsWith(".xml")) pkg.xmlEntries.add(name);
                    }
                } else if ("AndroidManifest.xml".equals(name)) {
                    pkg.manifestFile = new File(tmpRoot, name);
                    copy(zip, entry, pkg.manifestFile, written);
                } else if ("resources.arsc".equals(name)) {
                    pkg.arscFile = new File(tmpRoot, name);
                    copy(zip, entry, pkg.arscFile, written);
                } else if (name.startsWith("lib/") && name.endsWith(".so")) {
                    File out = safe(pkg.libDir, name.substring(4));
                    if (out != null) copy(zip, entry, out, written);
                } else if (isClasspathResource(name)) {
                    // META-INF/services (ServiceLoader:
                    // Dispatchers.Main, etc.), META-INF/*.version,
                    // kotlin/*.kotlin_builtins, *.properties e
                    // qualquer recurso de raiz que biblioteca real
                    // le via getResourceAsStream. Assinatura
                    // (MANIFEST.MF/.SF/.RSA) fica de fora.
                    File out = safe(pkg.classpathDir, name);
                    if (out != null) {
                        copy(zip, entry, out, written);
                        pkg.classpathEntries.add(name);
                    }
                }
            }
        } catch (Throwable e) {
            Files.deleteRecursive(tmpRoot);
            if (e instanceof Exception) throw (Exception) e;
            throw new IllegalStateException(String.valueOf(e));
        } finally {
            zip.close();
        }
        sortDexFiles(pkg.dexFiles);
        if (pkg.dexFiles.isEmpty()) {
            Files.deleteRecursive(tmpRoot);
            throw new IllegalStateException(
                    EngineTexts.t("s_tx_eng_122", "Sem dex no APK de preview"));
        }
        writeText(new File(tmpRoot, ".fingerprint"), fingerprint);
        // Troca: apaga o antigo e renomeia o novo por cima.
        Files.deleteRecursive(root);
        if (!tmpRoot.renameTo(root)) {
            throw new IllegalStateException(
                    EngineTexts.t("s_tx_eng_123", "Extracao do preview falhou (rename)"));
        }
        SandboxPackage done = scan(root);
        done.fingerprint = fingerprint;
        done.fromCache = false;
        done.makeDexReadOnly();
        return done;
    }

    /**
     * Cache so vale com toda entrada extraivel presente
     * no tamanho declarado: marcador casando com dex ou
     * asset apagado/truncado reaproveitava pacote
     * faltando classe em silencio.
     */
    private static boolean extractionComplete(File apk,
            File root) {
        ZipFile zip = null;
        try {
            zip = new ZipFile(apk);
            Enumeration<? extends ZipEntry> entries =
                    zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory()) continue;
                File out = null;
                if (isDex(name)) {
                    out = new File(new File(root, "dex"),
                            new File(name).getName());
                } else if (name.startsWith("assets/")) {
                    out = safe(new File(root, "assets"),
                            name.substring(7));
                } else if (name.startsWith("res/")) {
                    out = safe(new File(root, "res"),
                            name.substring(4));
                } else if ("AndroidManifest.xml".equals(name)
                        || "resources.arsc".equals(name)) {
                    out = new File(root, name);
                } else if (name.startsWith("lib/")
                        && name.endsWith(".so")) {
                    out = safe(new File(root, "lib"),
                            name.substring(4));
                } else if (isClasspathResource(name)) {
                    out = safe(new File(root, "classpath"),
                            name);
                }
                if (out == null) continue;
                if (!out.isFile()
                        || (entry.getSize() >= 0
                                && out.length()
                                        != entry.getSize())) {
                    return false;
                }
            }
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            if (zip != null) {
                try { zip.close(); } catch (Exception ignored) {}
            }
        }
    }

    /** Soma dos tamanhos declarados das entradas extraíveis. */
    private static long declaredExtractSize(File apk) throws Exception {
        long total = 0;
        ZipFile zip = new ZipFile(apk);
        try {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory()) continue;
                if (isDex(name) || name.startsWith("assets/")
                        || name.startsWith("res/")
                        || "AndroidManifest.xml".equals(name)
                        || "resources.arsc".equals(name)
                        || (name.startsWith("lib/")
                                && name.endsWith(".so"))
                        || isClasspathResource(name)) {
                    long size = entry.getSize();
                    if (size > 0) total += size;
                }
            }
        } finally {
            zip.close();
        }
        return total;
    }

    /**
     * Android não carrega dex gravável (SecurityException:
     * "Writable dex file ... is not allowed"). Depois de extrair,
     * os dexes viram somente leitura.
     */
    public void makeDexReadOnly() {
        for (File dex : dexFiles) {
            dex.setReadOnly();
        }
    }

    private static SandboxPackage scan(File root) {
        SandboxPackage pkg = new SandboxPackage(root);
        File[] dexes = pkg.dexDir.listFiles();
        if (dexes != null) {
            for (File dex : dexes) {
                if (dex.isFile() && dex.getName().endsWith(".dex")) {
                    pkg.dexFiles.add(dex);
                }
            }
        }
        sortDexFiles(pkg.dexFiles);
        collectNames(pkg.assetsDir, "assets", pkg.assetEntries);
        collectClasspath(pkg.classpathDir, "", pkg.classpathEntries);
        collectNames(pkg.resDir, "res", pkg.xmlEntries);
        File manifest = new File(root, "AndroidManifest.xml");
        if (manifest.isFile()) pkg.manifestFile = manifest;
        File arsc = new File(root, "resources.arsc");
        if (arsc.isFile()) pkg.arscFile = arsc;
        return pkg;
    }

    private static void collectClasspath(File dir, String prefix,
                                         List<String> out) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (Files.isSymlink(child)) continue;
            String rel = prefix.isEmpty() ? child.getName()
                    : prefix + "/" + child.getName();
            if (child.isDirectory()) collectClasspath(child, rel, out);
            else out.add(rel);
        }
    }

    /**
     * Recurso de classpath: tudo que nao e dex/assets/res/lib/
     * manifest/arsc nem assinatura. E o que o classloader do
     * guest serve em findResource/findResources.
     */
    static boolean isClasspathResource(String name) {
        if (name == null || name.isEmpty() || name.endsWith("/")) {
            return false;
        }
        if (isDex(name) || name.startsWith("assets/")
                || name.startsWith("res/")
                || name.startsWith("lib/")
                || "AndroidManifest.xml".equals(name)
                || "resources.arsc".equals(name)) {
            return false;
        }
        String upper = name.toUpperCase(java.util.Locale.US);
        if (upper.equals("META-INF/MANIFEST.MF")
                || upper.endsWith(".SF") || upper.endsWith(".RSA")
                || upper.endsWith(".DSA") || upper.endsWith(".EC")) {
            return false;
        }
        return true;
    }

    private static void collectNames(File dir, String prefix,
                                     List<String> out) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            String rel = prefix + "/" + child.getName();
            if (Files.isSymlink(child)) continue;
            if (child.isDirectory()) collectNames(child, rel, out);
            else if (!"res".equals(prefix) || rel.endsWith(".xml")) out.add(rel);
        }
    }

    /**
     * Impressão digital forte (SHA-256) das entradas relevantes
     * do APK: nome + CRC + tamanhos, ordenadas. hashCode de 32
     * bits colidia e reaproveitava pacote/odex de outro build.
     */
    static String fingerprint(File apk) throws Exception {
        List<String> lines = new ArrayList<String>();
        ZipFile zip = new ZipFile(apk);
        try {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (isDex(name) || name.startsWith("assets/")
                        || name.startsWith("res/")
                        || "AndroidManifest.xml".equals(name)
                        || "resources.arsc".equals(name)
                        || name.startsWith("lib/")
                        || isClasspathResource(name)) {
                    lines.add(name + ':' + entry.getCrc() + ':'
                            + entry.getSize() + ':'
                            + entry.getCompressedSize());
                }
            }
        } finally {
            zip.close();
        }
        Collections.sort(lines);
        java.security.MessageDigest digest =
                java.security.MessageDigest.getInstance("SHA-256");
        for (String line : lines) {
            digest.update(line.getBytes("UTF-8"));
            digest.update((byte) '\n');
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : digest.digest()) {
            hex.append(String.format("%02x", b & 0xff));
        }
        return hex.substring(0, 32) + "-" + apk.length();
    }

    private static String readText(File file) {
        try {
            byte[] data = java.nio.file.Files.readAllBytes(file.toPath());
            return new String(data, "UTF-8").trim();
        } catch (Exception e) {
            return "";
        }
    }

    private static void writeText(File file, String text) {
        try {
            FileOutputStream out = new FileOutputStream(file);
            try {
                out.write(text.getBytes("UTF-8"));
            } finally {
                out.close();
            }
        } catch (Exception ignored) {}
    }

    /** Ordem numérica dos dexes: classes, classes2, ...,
     *  classes10, ..., classes33 (ordem alfabética punha
     *  classes10 antes de classes2 e mudava a resolução). */
    public static int dexOrder(String name) {
        String base = new File(name).getName();
        if ("classes.dex".equals(base)) return 1;
        if (base.startsWith("classes") && base.endsWith(".dex")) {
            try {
                return Integer.parseInt(base.substring(7,
                        base.length() - 4));
            } catch (NumberFormatException e) {
                return Integer.MAX_VALUE;
            }
        }
        return Integer.MAX_VALUE;
    }

    public static void sortDexFiles(List<File> dexes) {
        Collections.sort(dexes, new java.util.Comparator<File>() {
            @Override public int compare(File a, File b) {
                int byOrder = dexOrder(a.getName())
                        - dexOrder(b.getName());
                return byOrder != 0 ? byOrder
                        : a.getName().compareTo(b.getName());
            }
        });
    }

    private static boolean isDex(String name) {
        String base = new File(name).getName();
        return base.startsWith("classes") && base.endsWith(".dex")
                && !name.contains("/");
    }

    private static File safe(File dir, String rel) throws Exception {
        File out = new File(dir, rel);
        String dirPath = dir.getCanonicalPath();
        String outPath = out.getCanonicalPath();
        // Separador obrigatório: "/x/package-evil" não é filho
        // de "/x/package" só por compartilhar o prefixo.
        return outPath.equals(dirPath)
                || outPath.startsWith(dirPath + File.separator)
                ? out : null;
    }

    private static void copy(ZipFile zip, ZipEntry entry, File out,
                             long[] written) throws Exception {
        if (out.getParentFile() != null) out.getParentFile().mkdirs();
        InputStream in = zip.getInputStream(entry);
        FileOutputStream fos = new FileOutputStream(out);
        try {
            byte[] buffer = new byte[16384];
            int read;
            while ((read = in.read(buffer)) > 0) {
                written[0] += read;
                if (written[0] > MAX_EXTRACT_BYTES) {
                    throw new IllegalStateException(EngineTexts.t("s_tx_eng_124", "Preview passou do teto {0} em {1}",
                                    Files.humanSize(MAX_EXTRACT_BYTES),
                                    entry.getName()));
                }
                fos.write(buffer, 0, read);
            }
        } finally {
            fos.close();
            in.close();
        }
    }

    /** Caminho de dexes para o DexClassLoader (só os extraídos). */
    public String dexPath() {
        StringBuilder sb = new StringBuilder();
        for (File dex : dexFiles) {
            if (sb.length() > 0) sb.append(File.pathSeparator);
            sb.append(dex.getAbsolutePath());
        }
        return sb.toString();
    }

    public String nativeLibDir() {
        File abi = abiDir();
        return abi == null ? null : abi.getAbsolutePath();
    }

    File abiDir() { return nativeOps.abiDir(); }

    public List<File> nativeLibFiles() { return nativeOps.nativeLibFiles(); }

    public File prepareRunNativeLibDir(File runsRoot, String runId)
    throws Exception { return nativeOps.prepareRunNativeLibDir(runsRoot, runId); }

    public File resourcesZip() throws Exception { return resourceOps.resourcesZip(); }

    boolean arscStored(File zipFile) { return resourceOps.arscStored(zipFile); }

    void addStoredToZip(java.util.zip.ZipOutputStream out,
    SandboxPackageResources.SandboxCountingOutputStream counter, File file,
    String name) throws Exception { resourceOps.addStoredToZip(out, counter, file, name); }

    void addDirToZip(java.util.zip.ZipOutputStream out, File dir,
    String prefix) throws Exception { resourceOps.addDirToZip(out, dir, prefix); }

    void addToZip(java.util.zip.ZipOutputStream out, File file,
    String name) throws Exception { resourceOps.addToZip(out, file, name); }

    public String summary() {
        return dexFiles.size() + " dex · " + assetEntries.size()
                + " assets · " + xmlEntries.size() + " XMLs de res"
                + (arscFile != null ? " · resources.arsc" : "")
                + (manifestFile != null ? " · AndroidManifest.xml" : "")
                + (classpathEntries.isEmpty() ? ""
                        : " · " + classpathEntries.size()
                                + " recursos de classpath");
    }
}
