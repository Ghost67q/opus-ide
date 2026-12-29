package com.opus.engine.linux;

import com.opus.engine.EngineTexts;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Monta o comando proot e o ambiente limpo do guest.
 *
 *   libproot.so -0 --link2symlink --kill-on-exit
 *     -r <rootfs>
 *     -b /dev -b /proc -b /sys
 *     -b <config/resolv.conf>:/etc/resolv.conf
 *     -b <tmp>:/tmp -b <home>:/root
 *     -b <cache>:/var/cache/apt/archives
 *     -b <projeto>:<projeto>   (mesmo caminho logico)
 *     -w <cwd guest> <argv guest>
 *
 * -0 finge root (uid 0) pro apt/dpkg; --link2symlink
 * transforma hardlink em symlink onde o fs nao aceita;
 * --kill-on-exit mata a arvore guest quando o proot morre
 * (encerrar sessao nao deixa processo orfao).
 */
public final class LinuxRuntime {

    public static final String GUEST_HOME = "/root";
    public static final String GUEST_SHELL = "/bin/bash";
    public static final String GUEST_PATH =
            "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin"
            + ":/sbin:/bin";

    private final LinuxPaths paths;

    public LinuxRuntime(LinuxPaths paths) {
        this.paths = paths;
    }

    public LinuxPaths paths() {
        return paths;
    }

    /** Rootfs extraido + proot + loader presentes. */
    public boolean isReady() {
        return paths.rootfsLooksInstalled()
                && paths.prootPresent()
                && paths.loaderPresent();
    }

    /** Erro nomeado do que falta, ou null se pronto. */
    public String missingPiece() {
        if (!paths.rootfsLooksInstalled()) {
            return EngineTexts.t("s_linux_not_installed",
                    "Linux não instalado");
        }
        if (!paths.prootPresent() || !paths.loaderPresent()) {
            return EngineTexts.t("s_linux_proot_missing",
                    "O motor Linux (proot) não veio neste APK");
        }
        return null;
    }

    public void requireReady() {
        String missing = missingPiece();
        if (missing != null) {
            throw new IllegalStateException(missing);
        }
    }

    /** Caminho do projeto dentro do guest: o mesmo do host. */
    public static String guestProjectPath(File projectDir) {
        if (projectDir == null) return null;
        return projectDir.getAbsolutePath();
    }

    public String defaultGuestCwd(File projectDir) {
        String project = guestProjectPath(projectDir);
        return project != null ? project : GUEST_HOME;
    }

    public List<String> buildCommand(File projectDir,
            String guestCwd, List<String> guestArgv) {
        List<String> cmd = new ArrayList<String>();
        cmd.add(paths.proot.getAbsolutePath());
        cmd.add("-0");
        cmd.add("--link2symlink");
        cmd.add("--kill-on-exit");
        cmd.add("-r");
        cmd.add(paths.rootfs.getAbsolutePath());
        addBindIfExists(cmd, "/dev", null);
        addBindIfExists(cmd, "/proc", null);
        addBindIfExists(cmd, "/sys", null);
        if (paths.resolvConf.isFile()) {
            cmd.add("-b");
            cmd.add(paths.resolvConf.getAbsolutePath()
                    + ":/etc/resolv.conf");
        }
        paths.ensureDirs();
        cmd.add("-b");
        cmd.add(paths.tmp.getAbsolutePath() + ":/tmp");
        cmd.add("-b");
        cmd.add(paths.home.getAbsolutePath() + ":" + GUEST_HOME);
        cmd.add("-b");
        cmd.add(paths.cache.getAbsolutePath()
                + ":/var/cache/apt/archives");
        String project = guestProjectPath(projectDir);
        if (project != null && projectDir.isDirectory()
                && !isInside(project, paths.rootfs)
                && !isInside(project, paths.home)) {
            cmd.add("-b");
            cmd.add(project + ":" + project);
        }
        cmd.add("-w");
        cmd.add(guestCwd != null && !guestCwd.isEmpty()
                ? guestCwd : defaultGuestCwd(projectDir));
        cmd.addAll(guestArgv);
        return cmd;
    }

    /** Comando guest via bash -c (ou -lc com login=true). */
    public List<String> buildShellCommand(File projectDir,
            String guestCwd, String shellCommand, boolean login) {
        List<String> argv = new ArrayList<String>();
        argv.add(GUEST_SHELL);
        argv.add(login ? "-lc" : "-c");
        argv.add(shellCommand);
        return buildCommand(projectDir, guestCwd, argv);
    }

    /** Bash interativo da sessao persistente (pipes, sem PTY). */
    public List<String> buildInteractiveCommand(File projectDir,
            String guestCwd) {
        List<String> argv = new ArrayList<String>();
        argv.add(GUEST_SHELL);
        // Sem readline: quem edita a linha e a UI, e o
        // readline em pipe ecoava cada comando de volta
        // (comando duplicado na saida, provado no
        // aparelho). A linha confirmada pela UI e o
        // registro unico do comando.
        argv.add("--noediting");
        if (ensurePromptRc()) {
            argv.add("--rcfile");
            argv.add(GUEST_RCFILE);
        }
        // Sem PTY nao ha job control; +m declara isso.
        argv.add("+m");
        argv.add("-i");
        return buildCommand(projectDir, guestCwd, argv);
    }


    /** Rc proprio da sessao interativa (guest). */
    public static final String GUEST_RCFILE =
            LinuxPrompt.GUEST_RCFILE;

    /** Prompt curto (ver LinuxPrompt). */
    public static final String PROMPT_PS1 =
            LinuxPrompt.PROMPT_PS1;

    static String promptRcContent() {
        return LinuxPrompt.promptRcContent();
    }

    public boolean ensurePromptRc() {
        return LinuxPrompt.ensurePromptRc(paths);
    }

    /**
     * Ambiente limpo do guest: nada herdado do processo da
     * IDE alem do que esta aqui. PROOT_LOADER aponta o
     * loader empacotado; PROOT_TMP_DIR fica na pasta do app
     * (o /tmp do Android nao e gravavel pelo app).
     */
    public Map<String, String> environment(int columns, int rows) {
        Map<String, String> env = new LinkedHashMap<String, String>();
        env.put("HOME", GUEST_HOME);
        env.put("PATH", GUEST_PATH);
        env.put("LANG", "C.UTF-8");
        env.put("TERM", "xterm-256color");
        env.put("USER", "root");
        env.put("LOGNAME", "root");
        env.put("SHELL", GUEST_SHELL);
        env.put("TMPDIR", "/tmp");
        // debconf nao abre dialogo que ninguem ve: sem
        // PTY ele travaria a instalacao esperando tecla.
        // O [Y/n] do apt continua perguntando normal.
        env.put("DEBIAN_FRONTEND", "noninteractive");
        // Sem PTY o stdout de programa interativo e pipe e
        // o Python bufferiza em bloco: a saida so aparecia
        // toda junta no fim. Unbuffered mostra linha a
        // linha, como num terminal.
        env.put("PYTHONUNBUFFERED", "1");
        env.put("HISTFILE", GUEST_HOME + "/.bash_history");
        env.put("PS1", PROMPT_PS1);
        env.put("PROOT_LOADER", paths.loader.getAbsolutePath());
        env.put("PROOT_TMP_DIR", paths.tmp.getAbsolutePath());
        // Sem isso o PRoot cria placeholder de bind dentro
        // do rootfs compartilhado e a sessao que termina
        // remove o placeholder que outra sessao/guest
        // paralelo ainda usa: arquivo some no meio.
        env.put("PROOT_DONT_POLLUTE_ROOTFS", "1");
        if (columns > 0) env.put("COLUMNS", String.valueOf(columns));
        if (rows > 0) env.put("LINES", String.valueOf(rows));
        return env;
    }

    private static void addBindIfExists(List<String> cmd,
            String hostPath, String guestPath) {
        if (!new File(hostPath).exists()) return;
        cmd.add("-b");
        cmd.add(guestPath == null
                ? hostPath : hostPath + ":" + guestPath);
    }

    private static boolean isInside(String path, File dir) {
        String base = dir.getAbsolutePath();
        return path.equals(base)
                || path.startsWith(base + File.separator);
    }
}
