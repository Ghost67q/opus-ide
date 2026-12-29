package com.opus.engine.linux;

import android.content.Context;

import com.opus.engine.EngineTexts;
import com.opus.engine.Files;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Fachada do Console Linux pra UI e pro MCP consumirem sem
 * conhecer instalador/runtime/sessao por dentro.
 *
 *   LinuxConsole console = LinuxConsole.get(ctx);
 *   console.status();                       // snapshot
 *   console.installAsync(listener);         // baixar+extrair
 *   LinuxSession s = console.startSession("human",
 *           projectDir, listener);          // bash persistente
 *   s.sendLine("apt update");
 *   console.exec(projectDir, "uname -a");   // comando agente
 *   console.stopSession("human");
 *   console.uninstall(true);                // mantem /root
 *
 * Sem PTY (pipes): ver LinuxSession. status().ptySupported
 * e sempre false nesta etapa, pra UI nao prometer terminal
 * fullscreen que nao existe.
 */
public final class LinuxConsole {

    /** Snapshot de estado pra UI/MCP (campos simples). */
    public static final class Status {
        public LinuxInstaller.State state;
        public boolean installed;
        public boolean ready;
        public boolean prootPresent;
        public boolean loaderPresent;
        public boolean ptySupported;
        public boolean packageListsReady;
        public boolean packageListsStale;
        public boolean dpkgInterrupted;
        public String distroId;
        public String distroName;
        public String arch;
        public String installedId;
        public String lastError;
        public String missingPiece;
        public int runningSessions;
        public long downloadBytes;
        public long rootfsBytes;
        public long freeBytes;
        public long requiredFreeBytes;
    }

    private static LinuxConsole instance;

    private final LinuxPaths paths;
    private final LinuxInstaller installer;
    private final LinuxRuntime runtime;
    private final LinuxExecutor executor;
    private final Map<String, LinuxSession> sessions =
            new LinkedHashMap<String, LinuxSession>();
    private Thread installThread;
    private volatile long lastListsAttemptMs;
    private volatile long lastRepairAttemptMs;
    private volatile Exception installError;

    public LinuxConsole(Context ctx) {
        this(new LinuxPaths(ctx));
    }

    public LinuxConsole(LinuxPaths paths) {
        this.paths = paths;
        this.installer = new LinuxInstaller(paths);
        this.runtime = new LinuxRuntime(paths);
        this.executor = new LinuxExecutor(runtime);
    }

    public static synchronized LinuxConsole get(Context ctx) {
        if (instance == null) {
            instance = new LinuxConsole(
                    ctx.getApplicationContext());
        }
        return instance;
    }

    public LinuxPaths paths() { return paths; }
    public LinuxInstaller installer() { return installer; }
    public LinuxRuntime runtime() { return runtime; }
    public LinuxExecutor executor() { return executor; }

    public Status status() {
        return status(false);
    }

    /** measureSize varre o rootfs (caro): so sob pedido. */
    public Status status(boolean measureSize) {
        Status status = new Status();
        status.state = installer.state();
        status.installed = installer.isInstalled();
        status.ready = runtime.isReady();
        status.prootPresent = paths.prootPresent();
        status.loaderPresent = paths.loaderPresent();
        status.ptySupported = LinuxSession.isPtySupported();
        status.packageListsReady =
                installer.packageListsReady();
        status.packageListsStale =
                installer.packageListsStale();
        status.dpkgInterrupted =
                installer.dpkgInterrupted();
        status.distroId = LinuxDistro.ID;
        status.distroName = LinuxDistro.NAME;
        status.arch = LinuxDistro.ARCH;
        status.installedId = installer.installedId();
        status.lastError = installer.lastError();
        status.missingPiece = runtime.missingPiece();
        synchronized (sessions) {
            int running = 0;
            for (LinuxSession session : sessions.values()) {
                if (session.isRunning()) running++;
            }
            status.runningSessions = running;
        }
        status.downloadBytes = paths.tarballPart.isFile()
                ? paths.tarballPart.length()
                : (paths.tarball.isFile()
                        ? paths.tarball.length() : 0);
        status.rootfsBytes = measureSize
                ? Files.sizeRecursive(paths.rootfs) : -1;
        status.freeBytes = paths.base.getUsableSpace();
        status.requiredFreeBytes = LinuxDistro.REQUIRED_FREE_BYTES;
        return status;
    }

    /**
     * Instala em thread propria. Retorna false se ja tem
     * instalacao rodando. Erro final em installError() e no
     * status; progresso pelo listener (thread de instalacao,
     * UI posta pra main).
     */
    public synchronized boolean installAsync(
            final LinuxInstaller.Listener listener) {
        if (installer.isInstalling()) return false;
        installError = null;
        installThread = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    installer.install(listener);
                } catch (Exception e) {
                    installError = e;
                }
            }
        }, "linux-install");
        installThread.setDaemon(true);
        installThread.start();
        return true;
    }

    public void installSync(LinuxInstaller.Listener listener)
            throws Exception {
        installer.install(listener);
    }

    public void cancelInstall() {
        installer.cancel();
    }

    public Exception installError() {
        return installError;
    }

    /**
     * Garante as listas de pacotes do apt (update so se
     * faltarem). Instalacao existente de antes da
     * correcao recebe o update no primeiro uso, sem
     * reinstalar. Bloqueante: chame fora da thread de UI.
     * Retorna false se o update falhou (sem rede, por
     * exemplo): quem chama decide se segue sem listas.
     */
    public boolean ensurePackageLists() {
        if (!installer.isInstalled()) return false;
        if (installer.packageListsReady()
                && !installer.packageListsStale()) {
            return true;
        }
        // Falha recente nao repete na hora: a aba ja tentou
        // em segundo plano e o startSession seguinte nao
        // pode travar a thread de UI tentando de novo.
        long now = System.currentTimeMillis();
        if (now - lastListsAttemptMs < 60000L) return false;
        lastListsAttemptMs = now;
        try {
            installer.configure();
            installer.updatePackageLists(null);
            return installer.packageListsReady();
        } catch (Exception e) {
            return installer.packageListsReady();
        }
    }

    /**
     * Repara dpkg interrompido (instalacao que quebrou no
     * meio) antes de abrir sessao ou rodar comando de
     * agente, senao todo apt install falha pedindo
     * "dpkg --configure -a" manual. Com sessao rodando nao
     * mexe: o dpkg pode estar em uso nela. Bloqueante:
     * chame fora da thread de UI. Retorna false se o
     * reparo falhou ou foi adiado; o shell abre mesmo
     * assim.
     */
    public boolean ensureDpkgRepaired() {
        if (!installer.isInstalled()
                || !installer.dpkgInterrupted()) {
            return true;
        }
        synchronized (sessions) {
            for (LinuxSession session : sessions.values()) {
                if (session.isRunning()) return false;
            }
        }
        long now = System.currentTimeMillis();
        if (now - lastRepairAttemptMs < 60000L) return false;
        lastRepairAttemptMs = now;
        try {
            installer.configure();
            installer.repairDpkg(null);
            return !installer.dpkgInterrupted();
        } catch (Exception e) {
            return false;
        }
    }

    /** Reparo do dpkg + listas do apt, nessa ordem. */
    public boolean ensureGuestReady() {
        boolean repaired = ensureDpkgRepaired();
        boolean lists = ensurePackageLists();
        return repaired && lists;
    }

    /** Para sessoes e remove o Linux (home opcional). */
    public void uninstall(boolean keepHome) {
        stopAllSessions();
        installer.uninstall(!keepHome);
    }

    /**
     * Sessao persistente nomeada ("human", "agent", ...).
     * Nome ja rodando devolve a sessao existente; nome de
     * sessao encerrada cria outra no lugar.
     */
    public LinuxSession startSession(String id, File projectDir,
            LinuxSession.Listener listener) throws IOException {
        LinuxSession running = session(id);
        if (running != null && running.isRunning()) {
            return running;
        }
        // Listas faltando (instalacao antiga): update
        // antes de abrir, senao apt install nao acha
        // pacote nenhum. Fora do lock das sessoes (update
        // leva segundos) e falha de rede nao impede o
        // shell de abrir; tenta de novo no proximo inicio.
        ensureGuestReady();
        synchronized (sessions) {
            LinuxSession existing = sessions.get(id);
            if (existing != null && existing.isRunning()) {
                return existing;
            }
            LinuxSession session = new LinuxSession(
                    id, runtime, projectDir, null);
            sessions.put(id, session);
            session.start(listener);
            return session;
        }
    }

    /**
     * Colunas reais do terminal humano (largura/fonte):
     * grava pro prompt curto ler a cada prompt e registra
     * na sessao humana se ela ja estiver rodando.
     */
    public void setPromptColumns(int columns) {
        if (columns <= 0) return;
        try {
            paths.home.mkdirs();
            java.io.FileWriter writer = new java.io.FileWriter(
                    new File(paths.home, ".opus-prompt-cols"));
            try {
                writer.write(String.valueOf(columns));
            } finally {
                writer.close();
            }
        } catch (Exception ignored) {}
        LinuxSession human = session("human");
        if (human != null) human.resize(columns, 0);
    }

    public LinuxSession session(String id) {
        synchronized (sessions) {
            return sessions.get(id);
        }
    }

    public List<LinuxSession> sessions() {
        synchronized (sessions) {
            return new ArrayList<LinuxSession>(sessions.values());
        }
    }

    public void stopSession(String id) {
        LinuxSession session;
        synchronized (sessions) {
            session = sessions.remove(id);
        }
        if (session != null) session.close();
    }

    public void stopAllSessions() {
        List<LinuxSession> all = sessions();
        synchronized (sessions) {
            sessions.clear();
        }
        for (int i = 0; i < all.size(); i++) {
            all.get(i).close();
        }
    }

    /** Comando unico de agente, bloqueante com timeout. */
    public LinuxExecutor.Result exec(File projectDir,
            String guestCwd, String shellCommand, long timeoutMs)
            throws IOException, InterruptedException {
        ensureGuestReady();
        return executor.exec(projectDir, guestCwd, shellCommand,
                timeoutMs);
    }

    public LinuxExecutor.Execution execAsync(File projectDir,
            String guestCwd, String shellCommand, long timeoutMs)
            throws IOException {
        ensureGuestReady();
        return executor.execAsync(projectDir, guestCwd,
                shellCommand, timeoutMs);
    }

    /** Texto honesto do limite sem PTY, pra UI mostrar. */
    public static String ptyLimitText() {
        return EngineTexts.t("s_linux_no_pty",
                "Sem terminal completo (PTY): comandos linha a "
                        + "linha funcionam; vim/htop não");
    }
}
