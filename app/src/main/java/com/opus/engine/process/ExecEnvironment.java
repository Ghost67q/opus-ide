package com.opus.engine.process;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * Ambiente de um processo externo, montado de forma
 * explicita: PATH, LD_LIBRARY_PATH e OPUS_EXEC_ROOTS com
 * dedupe e ordem estavel (ordem de insercao), variaveis
 * nomeadas e remocoes nomeadas.
 *
 * Origem do ambiente (nunca mistura herdado sem pedido):
 * - create(): limpo. applyTo apaga o destino e grava so o
 *   que foi declarado aqui.
 * - inherited(): parte de System.getenv() (foto no ato da
 *   chamada). applyTo mantem o destino, aplica remocoes e
 *   sobrescreve o declarado.
 * - from(Map): parte da foto do mapa dado (ex.: o
 *   environment() de um ProcessBuilder ja existente).
 *
 * PATH/LD_LIBRARY_PATH: os diretorios declarados entram na
 * frente do valor da origem, com dedupe. exactPath() /
 * exactLibraryPath() cortam a origem: o valor passa a ser
 * so os diretorios declarados (daemon reaproveitado nao
 * pode variar com o ambiente de quem subiu a IDE, e
 * LD_LIBRARY_PATH herdado e fonte de lib incompativel).
 * OPUS_EXEC_ROOTS e LD_PRELOAD (shim) sao sempre exatos:
 * raiz de execucao e preload herdados nao sao confiaveis.
 */
public final class ExecEnvironment {

    private final boolean clean;
    private final Map<String, String> base;
    private final Map<String, String> vars =
            new LinkedHashMap<String, String>();
    private final LinkedHashSet<String> removals =
            new LinkedHashSet<String>();
    private final List<File> pathDirs = new ArrayList<File>();
    private final List<File> libraryDirs = new ArrayList<File>();
    private final List<File> execRoots = new ArrayList<File>();
    private boolean exactPath;
    private boolean exactLibraryPath;
    private File shim;
    private File guestProot;
    private File guestLoader;
    private File guestRoot;
    private File guestTmp;
    private File guestHome;
    private File qemuX86;
    private File x86Sysroot;

    private ExecEnvironment(boolean clean,
            Map<String, String> base) {
        this.clean = clean;
        this.base = base == null
                ? new LinkedHashMap<String, String>()
                : new LinkedHashMap<String, String>(base);
    }

    /** Ambiente limpo: nada herdado entra sem declaracao. */
    public static ExecEnvironment create() {
        return new ExecEnvironment(true, null);
    }

    /** Parte do ambiente do processo atual (foto). */
    public static ExecEnvironment inherited() {
        return new ExecEnvironment(false, System.getenv());
    }

    /** Parte da foto do mapa dado, sem altera-lo. */
    public static ExecEnvironment from(Map<String, String> base) {
        return new ExecEnvironment(false, base);
    }

    public boolean isClean() {
        return clean;
    }

    /** Diretorio no PATH (frente, na ordem declarada). */
    public ExecEnvironment pathDir(File dir) {
        addDir(pathDirs, dir);
        return this;
    }

    /** Como pathDir, so se o diretorio existir agora. */
    public ExecEnvironment pathDirIfExists(File dir) {
        if (dir != null && dir.isDirectory()) pathDir(dir);
        return this;
    }

    /** PATH = so os diretorios declarados, sem a origem. */
    public ExecEnvironment exactPath() {
        exactPath = true;
        return this;
    }

    /** Diretorio no LD_LIBRARY_PATH (frente, em ordem). */
    public ExecEnvironment libraryPathDir(File dir) {
        addDir(libraryDirs, dir);
        return this;
    }

    /** LD_LIBRARY_PATH = so os declarados, sem a origem. */
    public ExecEnvironment exactLibraryPath() {
        exactLibraryPath = true;
        return this;
    }

    /**
     * Raiz de execucao (OPUS_EXEC_ROOTS): arvore onde mora
     * binario que o W^X nao deixa executar direto e que o
     * shim/linker64 resolve. Ordem declarada, sem dedupe
     * de pai/filho (raiz especifica antes da geral).
     */
    public ExecEnvironment execRoot(File dir) {
        addDir(execRoots, dir);
        return this;
    }

    /** Shim de exec: LD_PRELOAD exato neste arquivo. */
    public ExecEnvironment shim(File file) {
        shim = file;
        return this;
    }

    public File shimFile() {
        return shim;
    }

    /**
     * Guest Linux (proot) pra ELF estrangeiro glibc/musl:
     * proot/loader do APK, rootfs (ou root vazio: estatico
     * roda so com binds) e tmp/home do guest. Vira
     * OPUS_GUEST_* no ambiente; o shim roteia o exec do
     * filho/neto e o ProcessCommand envelopa o direto.
     */
    public ExecEnvironment guest(File proot, File loader,
            File root, File tmp, File home) {
        guestProot = proot;
        guestLoader = loader;
        guestRoot = root;
        guestTmp = tmp;
        guestHome = home;
        return this;
    }

    public boolean guestConfigured() {
        return guestProot != null && guestProot.isFile()
                && guestRoot != null && guestRoot.isDirectory();
    }

    public File guestProot() { return guestProot; }
    public File guestLoader() { return guestLoader; }
    public File guestRoot() { return guestRoot; }
    public File guestTmp() { return guestTmp; }
    public File guestHome() { return guestHome; }

    /**
     * Emulador x86-64 (qemu-user) + sysroot amd64: ELF
     * EM_X86_64 que o SDK/NDK/plugin entrega (zip oficial
     * so traz host x86_64) executa emulado em vez de
     * morrer no linker. Vira OPUS_QEMU_X86_64 e
     * OPUS_X86_SYSROOT; shim e ProcessCommand roteiam.
     */
    public ExecEnvironment qemuX86(File qemu, File sysroot) {
        qemuX86 = qemu;
        x86Sysroot = sysroot;
        return this;
    }

    public boolean qemuX86Configured() {
        return qemuX86 != null && qemuX86.isFile()
                && x86Sysroot != null
                && x86Sysroot.isDirectory();
    }

    public File qemuX86() { return qemuX86; }
    public File x86Sysroot() { return x86Sysroot; }

    public ExecEnvironment env(String name, String value) {
        if (name == null || name.isEmpty()) return this;
        if (value == null) return remove(name);
        vars.put(name, value);
        removals.remove(name);
        return this;
    }

    /** Remove a variavel do destino (herdada inclusive). */
    public ExecEnvironment remove(String name) {
        if (name == null || name.isEmpty()) return this;
        vars.remove(name);
        removals.add(name);
        return this;
    }

    public ExecEnvironment home(File dir) {
        if (dir != null) env("HOME", dir.getAbsolutePath());
        return this;
    }

    public ExecEnvironment tmpDir(File dir) {
        if (dir != null) env("TMPDIR", dir.getAbsolutePath());
        return this;
    }

    /** Valor efetivo (declarado, senao origem, senao null). */
    public String get(String name) {
        if (removals.contains(name)) return null;
        if ("PATH".equals(name)) return pathValue();
        if ("LD_LIBRARY_PATH".equals(name)) {
            return libraryPathValue();
        }
        if ("OPUS_EXEC_ROOTS".equals(name)) {
            return execRootsValue();
        }
        if ("LD_PRELOAD".equals(name) && shim != null) {
            return shim.getAbsolutePath();
        }
        if (guestConfigured()) {
            if ("OPUS_GUEST_PROOT".equals(name)) {
                return guestProot.getAbsolutePath();
            }
            if ("OPUS_GUEST_ROOT".equals(name)) {
                return guestRoot.getAbsolutePath();
            }
            if ("OPUS_GUEST_LOADER".equals(name)
                    && guestLoader != null) {
                return guestLoader.getAbsolutePath();
            }
            if ("OPUS_GUEST_TMP".equals(name)
                    && guestTmp != null) {
                return guestTmp.getAbsolutePath();
            }
            if ("OPUS_GUEST_HOME".equals(name)
                    && guestHome != null) {
                return guestHome.getAbsolutePath();
            }
        }
        if (qemuX86Configured()) {
            if ("OPUS_QEMU_X86_64".equals(name)) {
                return qemuX86.getAbsolutePath();
            }
            if ("OPUS_X86_SYSROOT".equals(name)) {
                return x86Sysroot.getAbsolutePath();
            }
        }
        String value = vars.get(name);
        if (value != null) return value;
        return clean ? null : base.get(name);
    }

    public List<File> pathDirs() {
        return Collections.unmodifiableList(pathDirs);
    }

    public List<File> libraryPathDirs() {
        return Collections.unmodifiableList(libraryDirs);
    }

    public List<File> execRoots() {
        return Collections.unmodifiableList(execRoots);
    }

    public String pathValue() {
        return joinDirs(pathDirs,
                exactPath || clean ? null : base.get("PATH"));
    }

    public String libraryPathValue() {
        return joinDirs(libraryDirs, exactLibraryPath || clean
                ? null : base.get("LD_LIBRARY_PATH"));
    }

    public String execRootsValue() {
        return joinDirs(execRoots, null);
    }

    /**
     * Aplica no mapa destino. Limpo: apaga o destino antes.
     * Herdado/from: mantem o destino e aplica remocoes +
     * declarados. PATH/LD_LIBRARY_PATH/OPUS_EXEC_ROOTS/
     * LD_PRELOAD declarados vencem vars de mesmo nome.
     */
    public void applyTo(Map<String, String> target) {
        if (target == null) return;
        if (clean) target.clear();
        for (String name : removals) target.remove(name);
        for (Map.Entry<String, String> e : vars.entrySet()) {
            target.put(e.getKey(), e.getValue());
        }
        applyJoined(target, "PATH", pathValue(),
                !pathDirs.isEmpty() || exactPath);
        applyJoined(target, "LD_LIBRARY_PATH",
                libraryPathValue(),
                !libraryDirs.isEmpty() || exactLibraryPath);
        applyJoined(target, "OPUS_EXEC_ROOTS",
                execRootsValue(), !execRoots.isEmpty());
        if (shim != null) {
            target.put("LD_PRELOAD", shim.getAbsolutePath());
        }
        if (guestConfigured()) {
            target.put("OPUS_GUEST_PROOT",
                    guestProot.getAbsolutePath());
            target.put("OPUS_GUEST_ROOT",
                    guestRoot.getAbsolutePath());
            if (guestLoader != null) {
                target.put("OPUS_GUEST_LOADER",
                        guestLoader.getAbsolutePath());
            }
            if (guestTmp != null) {
                target.put("OPUS_GUEST_TMP",
                        guestTmp.getAbsolutePath());
            }
            if (guestHome != null) {
                target.put("OPUS_GUEST_HOME",
                        guestHome.getAbsolutePath());
            }
        }
        if (qemuX86Configured()) {
            target.put("OPUS_QEMU_X86_64",
                    qemuX86.getAbsolutePath());
            target.put("OPUS_X86_SYSROOT",
                    x86Sysroot.getAbsolutePath());
        }
    }

    public void applyTo(ProcessBuilder builder) {
        if (builder != null) applyTo(builder.environment());
    }

    private void applyJoined(Map<String, String> target,
            String name, String value, boolean declared) {
        if (removals.contains(name)) {
            target.remove(name);
        } else if (declared) {
            if (value == null || value.isEmpty()) {
                target.remove(name);
            } else {
                target.put(name, value);
            }
        }
    }

    private static void addDir(List<File> dirs, File dir) {
        if (dir == null) return;
        String path = normalize(dir.getAbsolutePath());
        for (File existing : dirs) {
            if (normalize(existing.getAbsolutePath())
                    .equals(path)) {
                return;
            }
        }
        dirs.add(new File(path));
    }

    private static String joinDirs(List<File> dirs,
            String tail) {
        LinkedHashSet<String> seen =
                new LinkedHashSet<String>();
        StringBuilder out = new StringBuilder();
        for (File dir : dirs) {
            append(out, seen, normalize(dir.getAbsolutePath()));
        }
        if (tail != null) {
            for (String part : tail.split(":")) {
                if (!part.isEmpty()) {
                    append(out, seen, normalize(part));
                }
            }
        }
        return out.toString();
    }

    private static void append(StringBuilder out,
            LinkedHashSet<String> seen, String path) {
        if (!seen.add(path)) return;
        if (out.length() > 0) out.append(':');
        out.append(path);
    }

    /** Sem barra final (exceto raiz), pra dedupe estavel. */
    static String normalize(String path) {
        if (path == null) return "";
        int end = path.length();
        while (end > 1 && path.charAt(end - 1) == '/') end--;
        return path.substring(0, end);
    }
}
