package com.opus.engine.process;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Envelopa o comando pra executar sem shell:
 * - ELF sob raiz de execucao: /system/bin/linker64 + bin
 *   (W^X bloqueia exec direto da pasta do app; ELF 32 bits
 *   usa /system/bin/linker quando existe).
 * - Script: interpretador resolvido (+ argumento do #!) +
 *   script. Interpretador ausente no caminho escrito cai
 *   pro nome no PATH do ambiente e depois /system/bin
 *   (#!/bin/sh nao existe no Android; vale o sh do sistema).
 *   #!/usr/bin/env <programa> resolve o programa no PATH.
 * - Sistema e ELF fora de raiz: direto.
 * Argumentos vao separados, nunca concatenados.
 */
public final class ProcessCommand {

    public static final String LINKER64 = "/system/bin/linker64";
    public static final String LINKER32 = "/system/bin/linker";

    private static final int MAX_INTERPRETER_DEPTH = 4;

    private ProcessCommand() {}

    public static List<String> wrap(File bin,
            List<String> args, ExecEnvironment env) {
        return wrap(bin, args, env, null);
    }

    public static List<String> wrap(File bin,
            List<String> args, ExecEnvironment env,
            File cwd) {
        List<String> tail = new ArrayList<String>();
        if (args != null) tail.addAll(args);
        return wrap(bin, tail, env, cwd, 0);
    }

    /** Arquivo dentro de alguma raiz de execucao do ambiente. */
    public static boolean isUnderExecRoot(File file,
            ExecEnvironment env) {
        if (file == null || env == null) return false;
        String path = ExecEnvironment.normalize(
                file.getAbsolutePath());
        for (File root : env.execRoots()) {
            String base = ExecEnvironment.normalize(
                    root.getAbsolutePath());
            if (path.equals(base)
                    || path.startsWith(base + "/")) {
                return true;
            }
        }
        return false;
    }

    private static List<String> wrap(File bin,
            List<String> tail, ExecEnvironment env, File cwd,
            int depth) {
        List<String> command = new ArrayList<String>();
        if (bin == null) return command;
        ResolvedExecutable resolved =
                ExecutableResolver.classify(bin);
        if (resolved.kind() == ResolvedExecutable.Kind.SCRIPT
                && depth < MAX_INTERPRETER_DEPTH) {
            List<String> scriptTail = new ArrayList<String>();
            scriptTail.add(bin.getAbsolutePath());
            scriptTail.addAll(tail);
            List<String> viaInterpreter = viaInterpreter(
                    resolved, scriptTail, env, cwd, depth);
            if (viaInterpreter != null) return viaInterpreter;
        }
        // x86-64 (host do SDK/NDK/plugin) com qemu
        // configurado: emula, igual ao shim pro filho/neto.
        if (resolved.kind() == ResolvedExecutable.Kind.ELF
                && resolved.elfMachine() == 62
                && env != null && env.qemuX86Configured()) {
            return qemuCommand(bin, tail, env, cwd);
        }
        // Estrangeiro (glibc/musl) com guest configurado:
        // proot, igual ao shim faz pro filho/neto. Sistema
        // continua direto.
        if (resolved.kind() == ResolvedExecutable.Kind.ELF
                && resolved.foreignElf()
                && env != null && env.guestConfigured()) {
            return guestCommand(bin, tail, env, cwd);
        }
        if (resolved.kind() == ResolvedExecutable.Kind.ELF
                && isUnderExecRoot(bin, env)) {
            command.add(resolved.elfClass() == 1
                    && new File(LINKER32).isFile()
                    ? LINKER32 : LINKER64);
        }
        command.add(bin.getAbsolutePath());
        command.addAll(tail);
        return command;
    }

    private static List<String> viaInterpreter(
            ResolvedExecutable script, List<String> scriptTail,
            ExecEnvironment env, File cwd, int depth) {
        String interpreter = script.interpreter();
        if (interpreter == null || interpreter.isEmpty()) {
            return null;
        }
        String arg = script.interpreterArg();
        String base = new File(interpreter).getName();
        // env <programa>: quem executa e o programa, achado
        // no PATH do ambiente (o env do sistema procuraria
        // sozinho e cairia no W^X sem o envelopamento).
        if ("env".equals(base) && arg != null
                && !arg.startsWith("-")
                && arg.indexOf(' ') < 0
                && arg.indexOf('\t') < 0) {
            ResolvedExecutable program =
                    ExecutableResolver.resolve(arg, env, null);
            if (program.exists()) {
                return wrap(program.file(), scriptTail, env,
                        cwd, depth + 1);
            }
        }
        File file = resolveInterpreterFile(interpreter, env);
        if (file == null) return null;
        List<String> tail = new ArrayList<String>();
        if (arg != null) tail.add(arg);
        tail.addAll(scriptTail);
        return wrap(file, tail, env, cwd, depth + 1);
    }

    /**
     * Comando qemu pro ELF x86-64, mesmo plano do shim:
     * com guest configurado, o qemu roda dentro do proot
     * com o sysroot amd64 como raiz (/bin/sh, /usr/bin/env
     * e /tmp gravavel existem; preload x86 do guest
     * re-roteia filho x86, make -> clang -> ld.lld).
     * Sem guest, qemu direto com o mesmo preload (limite:
     * /tmp e o do host). Ambiente do guest vai por -E;
     * OPUS_HOST_* guarda preload/libs do host pra filho
     * ARM restaurar.
     */
    static List<String> qemuCommand(File bin,
            List<String> tail, ExecEnvironment env,
            File cwd) {
        boolean inProot = env.guestConfigured();
        List<String> command = new ArrayList<String>();
        if (inProot) {
            command.add(env.guestProot().getAbsolutePath());
            command.add("-0");
            command.add("--link2symlink");
            command.add("--kill-on-exit");
            command.add("-r");
            command.add(env.x86Sysroot().getAbsolutePath());
            Set<String> bound = new LinkedHashSet<String>();
            bindStandard(command, bound, env, bin, cwd,
                    env.x86Sysroot());
            // Qemu, sysroot e preload/libs do host nos
            // mesmos caminhos: o shim do guest re-executa
            // linker64 + qemu e filho ARM restaura
            // OPUS_HOST_* daqui.
            bindSame(command, bound, env.qemuX86());
            bindSame(command, bound, env.x86Sysroot());
            if (env.shimFile() != null) {
                bindSame(command, bound, env.shimFile()
                        .getAbsoluteFile().getParentFile());
            }
            for (File dir : env.libraryPathDirs()) {
                bindSame(command, bound, dir);
            }
            File work = cwd != null ? cwd : new File(
                    System.getProperty("user.dir", "/"));
            command.add("-w");
            command.add(work.getAbsolutePath());
        }
        command.add(LINKER64);
        command.add(env.qemuX86().getAbsolutePath());
        command.add("-L");
        command.add(inProot ? "/"
                : env.x86Sysroot().getAbsolutePath());
        String libs = qemuLibs(bin, env, inProot);
        String guestPath = inProot
                ? "/usr/local/sbin:/usr/local/bin:/usr/sbin:"
                        + "/usr/bin:/sbin:/bin:"
                        + nullToEmpty(env.get("PATH"))
                : env.x86Sysroot().getAbsolutePath() + "/bin:"
                        + env.x86Sysroot().getAbsolutePath()
                        + "/usr/bin:"
                        + nullToEmpty(env.get("PATH"));
        String preload = inProot
                ? "/usr/lib/x86_64-linux-gnu/opus-x86-exec.so"
                : env.x86Sysroot().getAbsolutePath()
                        + "/usr/lib/x86_64-linux-gnu/"
                        + "opus-x86-exec.so";
        String[][] guestEnv = {
            {"LD_LIBRARY_PATH", libs},
            {"LD_PRELOAD", preload},
            {"PATH", guestPath},
            {"OPUS_QEMU_X86_64",
                    env.qemuX86().getAbsolutePath()},
            {"OPUS_X86_SYSROOT",
                    env.x86Sysroot().getAbsolutePath()},
            {"OPUS_X86_IN_PROOT", inProot ? "1" : ""},
            {"OPUS_HOST_LD_PRELOAD",
                    nullToEmpty(env.get("LD_PRELOAD"))},
            {"OPUS_HOST_LD_LIBRARY_PATH",
                    nullToEmpty(env.get("LD_LIBRARY_PATH"))},
        };
        for (String[] entry : guestEnv) {
            command.add("-E");
            command.add(entry[0] + "=" + entry[1]);
        }
        command.add(bin.getAbsolutePath());
        command.addAll(tail);
        return command;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    /** Libs x86 do guest: vizinhas do alvo + sysroot. */
    private static String qemuLibs(File bin,
            ExecEnvironment env, boolean inProot) {
        StringBuilder libs = new StringBuilder();
        File parent = bin.getAbsoluteFile().getParentFile();
        if (parent != null) {
            appendLib(libs, new File(parent, "lib64"));
            if (parent.getParentFile() != null) {
                appendLib(libs, new File(
                        parent.getParentFile(), "lib64"));
            }
            appendLib(libs, parent);
        }
        if (inProot) {
            appendLib(libs,
                    new File("/usr/lib/x86_64-linux-gnu"));
            appendLib(libs,
                    new File("/lib/x86_64-linux-gnu"));
        } else {
            appendLib(libs, new File(env.x86Sysroot(),
                    "usr/lib/x86_64-linux-gnu"));
            appendLib(libs, new File(env.x86Sysroot(),
                    "lib/x86_64-linux-gnu"));
        }
        return libs.toString();
    }

    private static void appendLib(StringBuilder libs,
            File dir) {
        if (dir == null) return;
        // Dentro do proot o caminho e do guest; a pasta
        // real e a do sysroot, conferida pelo chamador
        // via inProot. Fora, so entra se existir.
        boolean guestPath = dir.getAbsolutePath()
                .startsWith("/usr/lib/x86_64")
                || dir.getAbsolutePath()
                        .startsWith("/lib/x86_64");
        if (!guestPath && !dir.isDirectory()) return;
        if (libs.length() > 0) libs.append(':');
        libs.append(dir.getAbsolutePath());
    }

    /**
     * Comando proot pro ELF estrangeiro, mesmos binds do
     * shim: /dev/proc/sys/system/apex/linkerconfig, tmp e
     * home do guest, resolv.conf, raizes de execucao, cwd,
     * pasta do alvo, HOME/TMPDIR e storage — tudo no mesmo
     * caminho do host, pra argumento absoluto valer igual.
     */
    static List<String> guestCommand(File bin,
            List<String> tail, ExecEnvironment env, File cwd) {
        List<String> command = new ArrayList<String>();
        command.add(env.guestProot().getAbsolutePath());
        command.add("-0");
        command.add("--link2symlink");
        command.add("--kill-on-exit");
        command.add("-r");
        command.add(env.guestRoot().getAbsolutePath());
        Set<String> bound = new LinkedHashSet<String>();
        bindStandard(command, bound, env, bin, cwd,
                env.guestRoot());
        File work = cwd != null ? cwd
                : new File(System.getProperty("user.dir", "/"));
        command.add("-w");
        command.add(work.getAbsolutePath());
        command.add(bin.getAbsolutePath());
        command.addAll(tail);
        return command;
    }

    /**
     * Binds padrao do guest, mesmos do shim: /dev/proc/
     * sys/system/apex/linkerconfig, tmp e home do guest,
     * resolv.conf, raizes de execucao, cwd, pasta do
     * alvo, HOME/TMPDIR e storage — tudo no mesmo caminho
     * do host, pra argumento absoluto valer igual.
     */
    private static void bindStandard(List<String> command,
            Set<String> bound, ExecEnvironment env, File bin,
            File cwd, File root) {
        String[] system = {"/dev", "/proc", "/sys", "/system",
                "/apex", "/linkerconfig/ld.config.txt"};
        for (String path : system) {
            bind(command, bound, new File(path), path);
        }
        if (env.guestTmp() != null) {
            bind(command, bound, env.guestTmp(), "/tmp");
        }
        if (env.guestHome() != null) {
            bind(command, bound, env.guestHome(), "/root");
        }
        String resolv = env.get("OPUS_RESOLV");
        if (resolv != null
                && new File(root, "etc").isDirectory()) {
            bind(command, bound, new File(resolv),
                    "/etc/resolv.conf");
        }
        for (File execRoot : env.execRoots()) {
            bindSame(command, bound, execRoot);
        }
        File work = cwd != null ? cwd
                : new File(System.getProperty("user.dir", "/"));
        bindSame(command, bound, work);
        bindSame(command, bound, bin.getAbsoluteFile()
                .getParentFile());
        String home = env.get("HOME");
        if (home != null) bindSame(command, bound, new File(home));
        String tmp = env.get("TMPDIR");
        if (tmp != null) bindSame(command, bound, new File(tmp));
        bindSame(command, bound,
                new File("/storage/emulated/0"));
    }

    /**
     * Ajusta o ambiente ja aplicado pro filho guest: shim e
     * libs do host saem, PROOT_* entram, PATH ganha os
     * diretorios padrao do guest na frente. Mesmo ajuste
     * que o shim faz no exec interceptado.
     */
    public static void applyGuestEnvironment(
            ExecEnvironment env, Map<String, String> target) {
        if (env == null || target == null
                || !env.guestConfigured()) {
            return;
        }
        target.remove("LD_PRELOAD");
        target.remove("LD_LIBRARY_PATH");
        if (env.guestLoader() != null) {
            target.put("PROOT_LOADER",
                    env.guestLoader().getAbsolutePath());
        }
        if (env.guestTmp() != null) {
            target.put("PROOT_TMP_DIR",
                    env.guestTmp().getAbsolutePath());
        }
        // Sem isso o PRoot cria placeholder de bind dentro
        // do rootfs compartilhado e a instancia que termina
        // remove o placeholder que outra paralela ainda
        // usa: arquivo some da visao do guest no build.
        target.put("PROOT_DONT_POLLUTE_ROOTFS", "1");
        String old = target.get("PATH");
        target.put("PATH",
                "/usr/local/sbin:/usr/local/bin:/usr/sbin:"
                + "/usr/bin:/sbin:/bin"
                + (old != null && !old.isEmpty()
                        ? ":" + old : ""));
    }

    /**
     * Ambiente do processo proot+qemu (host): preload sai
     * (shim bionic nao carrega no qemu), LD_LIBRARY_PATH
     * do host FICA (o qemu precisa das .so dele; quem
     * limpa pro guest x86 e o -E), PROOT_* entram e o
     * PATH ganha os diretorios do guest na frente.
     */
    public static void applyQemuGuestEnvironment(
            ExecEnvironment env, Map<String, String> target) {
        if (env == null || target == null
                || !env.guestConfigured()
                || !env.qemuX86Configured()) {
            return;
        }
        target.remove("LD_PRELOAD");
        if (env.guestLoader() != null) {
            target.put("PROOT_LOADER",
                    env.guestLoader().getAbsolutePath());
        }
        if (env.guestTmp() != null) {
            target.put("PROOT_TMP_DIR",
                    env.guestTmp().getAbsolutePath());
        }
        // Mesmo motivo do applyGuestEnvironment: placeholder
        // no rootfs compartilhado derruba instancia paralela.
        target.put("PROOT_DONT_POLLUTE_ROOTFS", "1");
        String old = target.get("PATH");
        target.put("PATH",
                "/usr/local/sbin:/usr/local/bin:/usr/sbin:"
                + "/usr/bin:/sbin:/bin"
                + (old != null && !old.isEmpty()
                        ? ":" + old : ""));
    }

    // Formas alias do mesmo diretorio no Android:
    // getFilesDir devolve /data/user/0/<pkg>/..., o Gradle
    // canonicaliza e passa argumento /data/data/<pkg>/...
    // (mesmo inode, bind numa forma nao cobre a outra no
    // guest). Storage idem. Bind nas duas formas, igual ao
    // shim: argumento absoluto vale na forma que vier.
    private static final String[][] PATH_ALIASES = {
        {"/data/data", "/data/user/0"},
        {"/data/user/0", "/data/data"},
        {"/storage/emulated/0", "/storage/self/primary"},
        {"/storage/self/primary", "/storage/emulated/0"},
        {"/storage/emulated/0", "/sdcard"},
        {"/sdcard", "/storage/emulated/0"},
    };

    private static void bindSame(List<String> command,
            Set<String> bound, File dir) {
        if (dir == null) return;
        String path = ExecEnvironment.normalize(
                dir.getAbsolutePath());
        bind(command, bound, new File(path), path);
        for (String[] alias : PATH_ALIASES) {
            String from = alias[0];
            if (path.equals(from)
                    || path.startsWith(from + "/")) {
                bind(command, bound, new File(path),
                        alias[1] + path.substring(
                                from.length()));
            }
        }
    }

    private static void bind(List<String> command,
            Set<String> bound, File host, String guest) {
        if (host == null || !host.exists()) return;
        String normalized = ExecEnvironment.normalize(guest);
        for (String already : bound) {
            if (normalized.equals(already)
                    || normalized.startsWith(already + "/")) {
                return;
            }
        }
        bound.add(normalized);
        command.add("-b");
        command.add(normalized.equals(ExecEnvironment
                .normalize(host.getAbsolutePath()))
                ? normalized
                : host.getAbsolutePath() + ":" + normalized);
    }

    private static File resolveInterpreterFile(
            String interpreter, ExecEnvironment env) {
        File direct = new File(interpreter);
        if (direct.isFile()) return direct;
        String base = direct.getName();
        ResolvedExecutable byPath =
                ExecutableResolver.resolve(base, env, null);
        if (byPath.exists()) return byPath.file();
        File system = new File("/system/bin", base);
        return system.isFile() ? system : null;
    }
}
