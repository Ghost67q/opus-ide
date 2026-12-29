package com.opus.engine.linux;

import com.opus.engine.EngineTexts;

import java.io.File;
import java.io.IOException;

/**
 * Pacotes do guest: listas do apt (presentes/velhas),
 * dpkg interrompido e os reparos dentro do guest
 * (dpkg --configure -a, apt-get update), cancelaveis
 * pelo mesmo cancel() da instalacao. Chamado sob o lock
 * do LinuxInstaller (repair/update sao synchronized la).
 */
final class LinuxPackages {

    private final LinuxInstaller owner;

    LinuxPackages(LinuxInstaller owner) {
        this.owner = owner;
    }

    /**
     * Listas de pacotes presentes pra todos os componentes
     * das fontes que gravamos. O rootfs slim so traz os
     * InRelease (nenhum Packages): sem update, "apt
     * install" responde "Unable to locate package" pra
     * qualquer pacote (provado no aparelho com tree).
     */
    boolean packageListsReady() {
        File lists = new File(owner.paths().rootfs,
                "var/lib/apt/lists");
        File[] files = lists.listFiles();
        if (files == null) return false;
        String[] components = {"main", "contrib", "non-free",
                "non-free-firmware"};
        for (int c = 0; c < components.length; c++) {
            boolean found = false;
            String needle = "_" + components[c] + "_binary-";
            for (int i = 0; i < files.length; i++) {
                String name = files[i].getName();
                if (name.contains(needle)
                        && name.contains("_Packages")
                        && files[i].length() > 0) {
                    found = true;
                    break;
                }
            }
            if (!found) return false;
        }
        return true;
    }

    /**
     * Listas prontas mas velhas: apt install com lista de
     * semanas atras baixa .deb que ja saiu do espelho e
     * falha 404. 14 dias e o ponto de atualizar ao iniciar;
     * sem rede, a lista velha continua valendo (ver
     * updatePackageLists).
     */
    boolean packageListsStale() {
        if (!packageListsReady()) return false;
        File lists = new File(owner.paths().rootfs,
                "var/lib/apt/lists");
        File[] files = lists.listFiles();
        if (files == null) return false;
        long oldest = Long.MAX_VALUE;
        for (int i = 0; i < files.length; i++) {
            String name = files[i].getName();
            if (name.contains("_Packages")
                    && files[i].length() > 0) {
                oldest = Math.min(oldest,
                        files[i].lastModified());
            }
        }
        return oldest != Long.MAX_VALUE
                && System.currentTimeMillis() - oldest
                        > 14L * 24L * 60L * 60L * 1000L;
    }

    /**
     * dpkg interrompido: arquivo em var/lib/dpkg/updates e
     * o marcador que o proprio dpkg usa; com ele, todo apt
     * responde "dpkg was interrupted, you must manually
     * run 'dpkg --configure -a'". Instalacao que quebrou
     * no meio (ex.: EPERM do link2symlink) deixa isso pra
     * tras e a instalacao existente precisa receber o
     * reparo sem reinstalar o Debian.
     */
    boolean dpkgInterrupted() {
        File updates = new File(owner.paths().rootfs,
                "var/lib/dpkg/updates");
        File[] files = updates.listFiles();
        if (files == null) return false;
        for (int i = 0; i < files.length; i++) {
            if (files[i].isFile()) return true;
        }
        return false;
    }

    /**
     * dpkg --configure -a dentro do guest, so quando o
     * dpkg esta interrompido. Cancelavel pelo mesmo
     * cancel() da instalacao; falha vira erro nomeado com
     * o fim da saida do dpkg.
     */
    public synchronized void repairDpkg(
            LinuxInstaller.Listener listener) throws Exception {
        if (!dpkgInterrupted()) return;
        owner.clearCancelIfIdle();
        LinuxInstaller.report(listener, LinuxInstaller.PHASE_PACKAGES, EngineTexts.t(
                "s_linux_repairing_packages",
                "Reparando pacotes\u2026"), -1, -1);
        LinuxExecutor executor = new LinuxExecutor(
                new LinuxRuntime(owner.paths()));
        LinuxExecutor.Execution execution =
                executor.execAsync(null, null,
                        "dpkg --configure -a", 300000L);
        while (!execution.isDone()) {
            if (owner.cancelRequested()) {
                execution.cancel();
                throw new IOException(EngineTexts.t(
                        "s_linux_install_cancelled",
                        "Instala\u00e7\u00e3o do Linux cancelada"));
            }
            Thread.sleep(200L);
        }
        LinuxExecutor.Result result = execution.await();
        if (result == null || result.exitCode != 0
                || dpkgInterrupted()) {
            String detail = result == null ? ""
                    : tailLines(result.stderr.isEmpty()
                            ? result.stdout : result.stderr, 3);
            throw new IOException(EngineTexts.t(
                    "s_linux_dpkg_repair_failed",
                    "N\u00e3o consegui reparar os pacotes: {0}",
                    detail.isEmpty()
                            ? "dpkg --configure -a" : detail));
        }
    }

    /**
     * apt-get update dentro do guest, so quando as listas
     * faltam (instalacao nova ou existente de antes desta
     * correcao) ou estao velhas. Cancelavel pelo mesmo
     * cancel() da instalacao; falha sem lista nenhuma vira
     * erro nomeado com o fim da saida do apt, falha com
     * lista velha mantem a lista velha. Tentar de novo
     * retoma daqui sem rebaixar nem reextrair nada.
     */
    public synchronized void updatePackageLists(
            LinuxInstaller.Listener listener) throws Exception {
        boolean hadLists = packageListsReady();
        if (hadLists && !packageListsStale()) return;
        // Fora da instalacao, cancelamento antigo nao pode
        // matar este update na largada.
        owner.clearCancelIfIdle();
        LinuxInstaller.report(listener, LinuxInstaller.PHASE_PACKAGES, EngineTexts.t(
                "s_linux_updating_packages",
                "Atualizando pacotes…"), -1, -1);
        LinuxExecutor executor = new LinuxExecutor(
                new LinuxRuntime(owner.paths()));
        LinuxExecutor.Execution execution =
                executor.execAsync(null, null,
                        "apt-get update", 300000L);
        while (!execution.isDone()) {
            if (owner.cancelRequested()) {
                execution.cancel();
                throw new IOException(EngineTexts.t(
                        "s_linux_install_cancelled",
                        "Instalação do Linux cancelada"));
            }
            Thread.sleep(200L);
        }
        LinuxExecutor.Result result = execution.await();
        if (result == null || result.exitCode != 0
                || !packageListsReady()) {
            // Lista velha ainda instala o que nao mudou:
            // refresh que falhou (sem rede) nao derruba
            // instalacao nem inicio de sessao.
            if (hadLists) return;
            String detail = result == null ? ""
                    : tailLines(result.stderr.isEmpty()
                            ? result.stdout : result.stderr, 3);
            throw new IOException(EngineTexts.t(
                    "s_linux_apt_update_failed",
                    "Não consegui atualizar os pacotes: {0}",
                    detail.isEmpty()
                            ? "apt-get update" : detail));
        }
    }

    private static String tailLines(String text, int max) {
        if (text == null) return "";
        String[] lines = text.trim().split("\n");
        StringBuilder out = new StringBuilder();
        int from = Math.max(0, lines.length - max);
        for (int i = from; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) continue;
            if (out.length() > 0) out.append(" ");
            out.append(line);
        }
        return out.toString();
    }

}
