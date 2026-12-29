package com.opus.engine.process;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.RandomAccessFile;

/**
 * Resolve programa pra arquivo, sem shell: nome solto pelo
 * PATH do ambiente, absoluto direto, relativo contra o cwd.
 * Detecta ELF (magic + classe + e_machine) e script #!.
 * Binario de sistema (/system, /vendor, /apex, /product,
 * /odm, /bin, /usr) classifica SYSTEM: executa direto,
 * sem linker64. Nao depende de Context.
 */
public final class ExecutableResolver {

    private static final String[] SYSTEM_ROOTS = {
            "/system", "/vendor", "/apex", "/product",
            "/odm", "/bin", "/usr"};

    private ExecutableResolver() {}

    public static ResolvedExecutable resolve(String program,
            ExecEnvironment env, File cwd) {
        if (program == null || program.trim().isEmpty()) {
            return missing(program, null);
        }
        String name = program.trim();
        if (name.indexOf('/') >= 0) {
            File file = new File(name);
            if (!file.isAbsolute()) {
                file = new File(cwd != null ? cwd
                        : new File(System.getProperty("user.dir")),
                        name);
            }
            return classify(name, file);
        }
        String path = env != null ? env.pathValue()
                : System.getenv("PATH");
        File firstExisting = null;
        if (path != null) {
            for (String dir : path.split(":")) {
                File base = dir.isEmpty()
                        ? (cwd != null ? cwd : new File("."))
                        : new File(dir);
                File candidate = new File(base, name);
                if (candidate.isFile()) {
                    if (candidate.canExecute()
                            || firstExisting == null) {
                        firstExisting = candidate;
                    }
                    if (candidate.canExecute()) break;
                }
            }
        }
        if (firstExisting == null) return missing(name, null);
        return classify(name, firstExisting);
    }

    /** Classifica um arquivo ja conhecido (sem buscar PATH). */
    public static ResolvedExecutable classify(File file) {
        return classify(file == null ? null : file.getPath(),
                file);
    }

    static ResolvedExecutable classify(String program,
            File file) {
        if (file == null || !file.isFile()) {
            return missing(program, file);
        }
        byte[] head = readHead(file);
        boolean elf = head.length >= 20
                && head[0] == 0x7f && head[1] == 'E'
                && head[2] == 'L' && head[3] == 'F';
        boolean script = head.length >= 2
                && head[0] == '#' && head[1] == '!';
        ElfInfo info = elf ? elfInfo(file, head) : null;
        if (isSystemPath(file)) {
            return new ResolvedExecutable(program, file,
                    ResolvedExecutable.Kind.SYSTEM, true,
                    elf || script,
                    elf ? head[4] : -1,
                    elf ? machine(head) : -1,
                    script ? shebang(head)[0] : null,
                    script ? shebang(head)[1] : null,
                    info != null ? info.type : -1,
                    info != null ? info.interpreter : null,
                    false);
        }
        if (script) {
            String[] parts = shebang(head);
            return new ResolvedExecutable(program, file,
                    ResolvedExecutable.Kind.SCRIPT, true, true,
                    -1, -1, parts[0], parts[1]);
        }
        return new ResolvedExecutable(program, file,
                ResolvedExecutable.Kind.ELF, true, elf,
                elf ? head[4] : -1,
                elf ? machine(head) : -1, null, null,
                info != null ? info.type : -1,
                info != null ? info.interpreter : null,
                info != null && info.foreign);
    }

    public static boolean isSystemPath(File file) {
        if (file == null) return false;
        String path = ExecEnvironment.normalize(
                file.getAbsolutePath());
        for (String root : SYSTEM_ROOTS) {
            if (path.equals(root)
                    || path.startsWith(root + "/")) {
                return true;
            }
        }
        return false;
    }

    private static ResolvedExecutable missing(String program,
            File file) {
        return new ResolvedExecutable(program, file,
                ResolvedExecutable.Kind.MISSING, false, false,
                -1, -1, null, null);
    }

    private static int machine(byte[] head) {
        boolean bigEndian = head[5] == 2;
        int lo = head[18] & 0xff;
        int hi = head[19] & 0xff;
        return bigEndian ? (lo << 8) | hi : (hi << 8) | lo;
    }

    /** {interpretador, argumento unico ou null} da linha #!. */
    private static String[] shebang(byte[] head) {
        StringBuilder line = new StringBuilder();
        for (int i = 2; i < head.length; i++) {
            char c = (char) (head[i] & 0xff);
            if (c == '\n' || c == '\r') break;
            line.append(c);
        }
        String text = line.toString().trim();
        if (text.isEmpty()) return new String[]{null, null};
        int split = -1;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == ' '
                    || text.charAt(i) == '\t') {
                split = i;
                break;
            }
        }
        if (split < 0) return new String[]{text, null};
        String arg = text.substring(split).trim();
        return new String[]{text.substring(0, split),
                arg.isEmpty() ? null : arg};
    }

    private static final class ElfInfo {
        int type = -1;
        String interpreter;
        boolean foreign;
    }

    /**
     * Tipo/interp/estrangeiro do ELF, mesma regra do shim:
     * ET_EXEC, PT_INTERP que nao e o linker bionic, ou PIE
     * estatico GNU (ET_DYN sem interp, OSABI 3). Maquina
     * diferente da do aparelho nao e estrangeiro executavel
     * (guest arm64 nao roda x86; erro do linker nomeia).
     */
    private static ElfInfo elfInfo(File file, byte[] head) {
        ElfInfo info = new ElfInfo();
        if (head.length < 52) return info;
        boolean elf64 = head[4] == 2;
        info.type = u16(head, 16);
        int machine = machine(head);
        if (machine != hostMachine()) return info;
        if (info.type == 2) {
            info.foreign = true;
            return info;
        }
        if (info.type != 3) return info;
        long phoff = elf64 ? u64(head, 32) : u32(head, 28);
        int phentsize = u16(head, elf64 ? 54 : 42);
        int phnum = u16(head, elf64 ? 56 : 44);
        if (phoff <= 0 || phentsize < (elf64 ? 56 : 32)
                || phnum <= 0 || phnum > 128) {
            info.foreign = head[7] == 3;
            return info;
        }
        RandomAccessFile raf = null;
        try {
            raf = new RandomAccessFile(file, "r");
            byte[] ph = new byte[elf64 ? 56 : 32];
            for (int i = 0; i < phnum; i++) {
                raf.seek(phoff + (long) i * phentsize);
                raf.readFully(ph);
                if (u32(ph, 0) != 3) continue; // PT_INTERP
                long off = elf64 ? u64(ph, 8) : u32(ph, 4);
                long filesz = elf64 ? u64(ph, 32) : u32(ph, 16);
                int want = (int) Math.min(
                        Math.max(filesz, 0), 255);
                if (want <= 0) break;
                byte[] raw = new byte[want];
                raf.seek(off);
                raf.readFully(raw);
                int len = 0;
                while (len < raw.length && raw[len] != 0) len++;
                info.interpreter = new String(raw, 0, len,
                        "UTF-8");
                break;
            }
        } catch (Exception ignored) {
        } finally {
            if (raf != null) {
                try { raf.close(); } catch (Exception ignored) {}
            }
        }
        if (info.interpreter != null) {
            String interp = info.interpreter;
            boolean bionic = interp.contains("linker")
                    && (interp.startsWith("/system/")
                    || interp.startsWith("/apex/")
                    || interp.startsWith("/vendor/"));
            info.foreign = !bionic;
        } else {
            info.foreign = head[7] == 3;
        }
        return info;
    }

    private static int hostMachine() {
        String arch = System.getProperty("os.arch", "");
        if (arch.contains("aarch64") || arch.contains("arm64")) {
            return 183;
        }
        if (arch.startsWith("arm")) return 40;
        if (arch.contains("x86_64") || arch.contains("amd64")) {
            return 62;
        }
        if (arch.contains("x86") || arch.contains("i686")) {
            return 3;
        }
        return -1;
    }

    private static int u16(byte[] b, int off) {
        return (b[off] & 0xff) | ((b[off + 1] & 0xff) << 8);
    }

    private static long u32(byte[] b, int off) {
        return (b[off] & 0xffL)
                | ((b[off + 1] & 0xffL) << 8)
                | ((b[off + 2] & 0xffL) << 16)
                | ((b[off + 3] & 0xffL) << 24);
    }

    private static long u64(byte[] b, int off) {
        return u32(b, off) | (u32(b, off + 4) << 32);
    }

    private static byte[] readHead(File file) {
        byte[] buf = new byte[512];
        InputStream in = null;
        try {
            in = new FileInputStream(file);
            int total = 0;
            int n;
            while (total < buf.length
                    && (n = in.read(buf, total,
                            buf.length - total)) > 0) {
                total += n;
            }
            byte[] head = new byte[total];
            System.arraycopy(buf, 0, head, 0, total);
            return head;
        } catch (Exception e) {
            return new byte[0];
        } finally {
            if (in != null) {
                try { in.close(); } catch (Exception ignored) {}
            }
        }
    }
}
