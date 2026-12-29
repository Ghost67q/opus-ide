package com.opus.engine.linux;

import com.opus.engine.EngineTexts;
import com.opus.engine.Files;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Extracao do rootfs em staging com troca atomica e
 * configuracao pos-extracao idempotente (DNS, apt sem
 * sandbox, fontes trixie, policy-rc.d, home/tmp, hosts).
 * Interrupcao na extracao mantem o tarball integro e so
 * refaz a extracao (staging descartado).
 */
final class LinuxRootfsSetup {

    private final LinuxInstaller owner;

    LinuxRootfsSetup(LinuxInstaller owner) {
        this.owner = owner;
    }

    void extractIfNeeded(final LinuxInstaller.Listener listener)
            throws Exception {
        if (owner.paths().rootfsLooksInstalled()
                && LinuxDistro.ID.equals(owner.installedId())) {
            return;
        }
        if (owner.paths().rootfsLooksInstalled()
                && !owner.paths().marker.isFile()) {
            // Extracao anterior trocou o staging mas morreu
            // antes do marcador: rootfs inteiro, so configurar.
            return;
        }
        Files.deleteRecursive(owner.paths().rootfsStaging);
        owner.paths().rootfsStaging.mkdirs();
        LinuxInstaller.report(listener, LinuxInstaller.PHASE_EXTRACT, EngineTexts.t(
                "s_linux_extracting", "Extraindo o Linux…"),
                0, -1);
        final long[] lastReport = new long[] {0};
        InputStream in = new FileInputStream(owner.paths().tarball);
        LinuxTar.Stats stats;
        try {
            stats = LinuxTar.extractGzip(in, owner.paths().rootfsStaging,
                    new LinuxTar.Progress() {
                        @Override
                        public boolean onEntry(String name,
                                long entries, long bytes) {
                            if (entries - lastReport[0] >= 200) {
                                lastReport[0] = entries;
                                LinuxInstaller.report(listener, LinuxInstaller.PHASE_EXTRACT,
                                        EngineTexts.t(
                                                "s_linux_extracting",
                                                "Extraindo o Linux…"),
                                        entries, -1);
                            }
                            return !owner.cancelRequested();
                        }
                    });
        } catch (Exception e) {
            Files.deleteRecursive(owner.paths().rootfsStaging);
            throw e;
        } finally {
            try { in.close(); } catch (IOException ignored) {}
        }
        if (stats.files == 0) {
            Files.deleteRecursive(owner.paths().rootfsStaging);
            throw new IOException(EngineTexts.t(
                    "s_linux_extract_failed",
                    "Não consegui extrair o Linux: {0}",
                    "rootfs vazio"));
        }
        Files.deleteRecursive(owner.paths().rootfs);
        if (!owner.paths().rootfsStaging.renameTo(owner.paths().rootfs)) {
            throw new IOException(EngineTexts.t(
                    "s_linux_extract_failed",
                    "Não consegui extrair o Linux: {0}",
                    "trocar staging"));
        }
    }

    /**
     * Configuracao pos-extracao, idempotente (roda tambem
     * num rootfs ja instalado, pra consertar config apagada):
     * DNS, apt sem sandbox, fontes trixie, policy-rc.d,
     * home/tmp e hosts.
     */
    void configure() throws IOException {
        owner.paths().ensureDirs();
        Files.writeText(owner.paths().resolvConf,
                "nameserver 1.1.1.1\n"
                + "nameserver 8.8.8.8\n");
        File etc = new File(owner.paths().rootfs, "etc");
        if (!etc.isDirectory()) return;
        // Copia no rootfs quando e arquivo comum; o bind do
        // runtime (config/resolv.conf) e quem manda.
        File guestResolv = new File(etc, "resolv.conf");
        if (!Files.isSymlink(guestResolv)) {
            Files.writeText(guestResolv,
                    Files.readText(owner.paths().resolvConf));
        }
        File aptConfDir = new File(etc, "apt/apt.conf.d");
        aptConfDir.mkdirs();
        Files.writeText(new File(aptConfDir, "99-opus"),
                "// Opus IDE: proot sem root real, sandbox do\n"
                + "// apt nao tem usuario pra dropar.\n"
                + "APT::Sandbox::User \"root\";\n"
                + "Acquire::Retries \"3\";\n"
                + "Acquire::http::Timeout \"30\";\n"
                + "Acquire::https::Timeout \"30\";\n"
                + "DPkg::Lock::Timeout \"120\";\n");
        File sourcesDir = new File(etc, "apt/sources.list.d");
        sourcesDir.mkdirs();
        Files.writeText(new File(sourcesDir, "debian.sources"),
                "Types: deb\n"
                + "URIs: http://deb.debian.org/debian\n"
                + "Suites: " + LinuxDistro.RELEASE + " "
                + LinuxDistro.RELEASE + "-updates\n"
                + "Components: main contrib non-free"
                + " non-free-firmware\n"
                + "Signed-By: /usr/share/keyrings/"
                + "debian-archive-keyring.pgp\n"
                + "\n"
                + "Types: deb\n"
                + "URIs: http://deb.debian.org/debian-security\n"
                + "Suites: " + LinuxDistro.RELEASE + "-security\n"
                + "Components: main contrib non-free"
                + " non-free-firmware\n"
                + "Signed-By: /usr/share/keyrings/"
                + "debian-archive-keyring.pgp\n");
        // docker-clean do slim apaga o cache do apt a cada
        // invoke; aqui o cache e bind persistente, fica.
        new File(aptConfDir, "docker-clean").delete();
        File policy = new File(owner.paths().rootfs, "usr/sbin/policy-rc.d");
        if (policy.getParentFile() != null
                && policy.getParentFile().isDirectory()) {
            Files.writeText(policy, "#!/bin/sh\nexit 101\n");
            LinuxTar.applyMode(policy, 0755);
        }
        File hosts = new File(etc, "hosts");
        if (!hosts.isFile() || hosts.length() == 0) {
            Files.writeText(hosts,
                    "127.0.0.1 localhost\n"
                    + "::1 localhost ip6-localhost\n");
        }
        File guestTmp = new File(owner.paths().rootfs, "tmp");
        guestTmp.mkdirs();
        LinuxTar.applyMode(guestTmp, 01777);
        LinuxTar.applyMode(owner.paths().tmp, 01777);
        LinuxTar.applyMode(owner.paths().home, 0700);
    }

}
