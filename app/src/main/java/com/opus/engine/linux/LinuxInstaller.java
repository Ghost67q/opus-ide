package com.opus.engine.linux;

import com.opus.engine.EngineTexts;
import com.opus.engine.Files;

import java.io.File;
import java.io.IOException;

/**
 * Instalacao do Debian do Console Linux: download com
 * retomada Range real, sha256 conferido antes de extrair,
 * extracao em staging com troca atomica, configuracao
 * pos-extracao e marcador de versao.
 *
 * Retomavel de verdade: interrupcao no download mantem o
 * .part e a proxima tentativa pede Range a partir dele;
 * interrupcao na extracao mantem o tarball integro e so
 * refaz a extracao (staging descartado). Tarball integro
 * (tamanho + sha256) nunca e rebaixado.
 *
 * Nao usa GradleArchive.download: ele apaga o .part em
 * qualquer erro e nao manda Range, o que mataria a retomada.
 * O formato de progresso segue o mesmo padrao dele.
 */
public final class LinuxInstaller {

    public enum State {
        NOT_INSTALLED, INSTALLING, INSTALLED, ERROR
    }

    public static final String PHASE_DOWNLOAD = "download";
    public static final String PHASE_VERIFY = "verify";
    public static final String PHASE_EXTRACT = "extract";
    public static final String PHASE_CONFIGURE = "configure";
    public static final String PHASE_PACKAGES = "packages";
    public static final String PHASE_DONE = "done";

    public interface Listener {
        /**
         * done/total na unidade da fase (bytes no download,
         * entradas na extracao); total -1 = indeterminado.
         */
        void onProgress(String phase, String message,
                long done, long total);
    }

    private final LinuxPaths paths;
    private final LinuxDownload download;
    private final LinuxRootfsSetup setup;
    private final LinuxPackages packages;
    private volatile boolean installing;
    private volatile boolean cancelRequested;
    private volatile String lastError;

    public LinuxInstaller(LinuxPaths paths) {
        this.paths = paths;
        this.download = new LinuxDownload(this);
        this.setup = new LinuxRootfsSetup(this);
        this.packages = new LinuxPackages(this);
    }

    boolean cancelRequested() {
        return cancelRequested;
    }

    /** Fora da instalacao, cancelamento antigo nao vale. */
    void clearCancelIfIdle() {
        if (!installing) cancelRequested = false;
    }

    public LinuxPaths paths() {
        return paths;
    }

    public State state() {
        if (installing) return State.INSTALLING;
        if (isInstalled()) return State.INSTALLED;
        if (lastError != null || paths.errorFile.isFile()) {
            return State.ERROR;
        }
        return State.NOT_INSTALLED;
    }

    public boolean isInstalled() {
        return paths.marker.isFile()
                && paths.rootfsLooksInstalled();
    }

    public boolean isInstalling() {
        return installing;
    }

    public String lastError() {
        if (lastError != null) return lastError;
        try {
            if (paths.errorFile.isFile()) {
                return Files.readText(paths.errorFile).trim();
            }
        } catch (IOException ignored) {}
        return null;
    }

    /** Versao pinada gravada no marcador, ou null. */
    public String installedId() {
        try {
            if (!paths.marker.isFile()) return null;
            String text = Files.readText(paths.marker);
            String[] lines = text.split("\n");
            for (int i = 0; i < lines.length; i++) {
                if (lines[i].startsWith("id=")) {
                    return lines[i].substring(3).trim();
                }
            }
        } catch (IOException ignored) {}
        return null;
    }

    public void cancel() {
        cancelRequested = true;
    }

    /**
     * Instala (bloqueante; chame fora da thread de UI, ou
     * use LinuxConsole.installAsync). Idempotente: ja
     * instalado com o marcador da distro pinada = retorno
     * imediato sem baixar nada.
     */
    public synchronized void install(final Listener listener)
            throws Exception {
        if (installing) {
            throw new IllegalStateException(EngineTexts.t(
                    "s_linux_installing",
                    "Instalando o Linux…"));
        }
        installing = true;
        cancelRequested = false;
        try {
            paths.ensureDirs();
            if (isInstalled()
                    && LinuxDistro.ID.equals(installedId())) {
                configure();
                // dpkg interrompido por instalacao que quebrou
                // no meio: repara antes de qualquer apt, sem
                // reinstalar o Debian.
                repairDpkg(listener);
                // Instalacao existente sem listas de pacotes
                // (rootfs slim so traz InRelease): atualiza
                // aqui, sem reinstalar o Debian.
                updatePackageLists(listener);
                report(listener, PHASE_DONE, EngineTexts.t(
                        "s_linux_installed", "Linux instalado"),
                        1, 1);
                return;
            }
            download.checkSpace();
            download.downloadIfNeeded(listener);
            download.verifyTarball(listener);
            setup.extractIfNeeded(listener);
            report(listener, PHASE_CONFIGURE, EngineTexts.t(
                    "s_linux_configuring", "Configurando o Linux…"),
                    -1, -1);
            configure();
            // APT pronto pra instalar: o rootfs slim nao
            // traz listas de pacotes, sem update todo
            // "apt install" falha com "Unable to locate".
            updatePackageLists(listener);
            Files.writeText(paths.marker, LinuxDistro
                    .markerContent(System.currentTimeMillis()));
            paths.errorFile.delete();
            lastError = null;
            report(listener, PHASE_DONE, EngineTexts.t(
                    "s_linux_installed", "Linux instalado"), 1, 1);
        } catch (Exception e) {
            lastError = e.getMessage();
            try {
                paths.runtime.mkdirs();
                Files.writeText(paths.errorFile,
                        String.valueOf(e.getMessage()));
            } catch (Throwable ignored) {}
            throw e;
        } finally {
            installing = false;
        }
    }

    /**
     * Remove rootfs, tarball, cache e marcador. A home do
     * guest (/root) so sai com removeHome=true; config fica.
     * Quem chama deve parar as sessoes antes (a fachada
     * LinuxConsole.uninstall faz isso).
     */
    public synchronized void uninstall(boolean removeHome) {
        Files.deleteRecursive(paths.rootfs);
        Files.deleteRecursive(paths.rootfsStaging);
        paths.tarball.delete();
        paths.tarballPart.delete();
        clearDir(paths.cache);
        paths.marker.delete();
        paths.errorFile.delete();
        lastError = null;
        if (removeHome) clearDir(paths.home);
        clearDir(paths.tmp);
    }

    private static void clearDir(File dir) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (int i = 0; i < children.length; i++) {
            Files.deleteRecursive(children[i]);
        }
    }

    void downloadWithResume(final Listener listener,
            String url, long expectedSize)
            throws Exception {
        download.downloadWithResume(listener, url,
                expectedSize);
    }

    public void configure() throws IOException {
        setup.configure();
    }

    public boolean packageListsReady() {
        return packages.packageListsReady();
    }

    public boolean packageListsStale() {
        return packages.packageListsStale();
    }

    public boolean dpkgInterrupted() {
        return packages.dpkgInterrupted();
    }

    public synchronized void repairDpkg(
            Listener listener) throws Exception {
        packages.repairDpkg(listener);
    }

    public synchronized void updatePackageLists(
            Listener listener) throws Exception {
        packages.updatePackageLists(listener);
    }

    static void report(Listener listener, String phase,
            String message, long done, long total) {
        if (listener == null) return;
        try {
            listener.onProgress(phase, message, done, total);
        } catch (Throwable ignored) {}
    }
}
