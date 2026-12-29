package com.opus.engine.linux;

import com.opus.engine.EngineTexts;
import com.opus.engine.Files;

import java.io.BufferedInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Download do rootfs: espaco, retomada Range real,
 * sha256 conferido antes de extrair. Tarball integro
 * (tamanho + sha256) nunca e rebaixado; erro de rede
 * mantem o .part pra proxima tentativa retomar dele.
 */
final class LinuxDownload {

    private final LinuxInstaller owner;

    LinuxDownload(LinuxInstaller owner) {
        this.owner = owner;
    }

    void checkSpace() throws IOException {
        long needed = 0;
        if (!tarballIntact()) {
            long have = owner.paths().tarballPart.isFile()
                    ? owner.paths().tarballPart.length() : 0;
            needed += Math.max(0, LinuxDistro.ROOTFS_SIZE - have);
        }
        if (!owner.paths().rootfsLooksInstalled()) {
            needed += LinuxDistro.ESTIMATED_INSTALLED_BYTES;
        }
        if (needed <= 0) return;
        long free = owner.paths().base.getUsableSpace();
        if (free > 0 && free < needed) {
            throw new IOException(EngineTexts.t(
                    "s_linux_no_space",
                    "Espaço insuficiente pro Linux: precisa de "
                            + "{0} livres, tem {1}",
                    Files.humanSize(needed),
                    Files.humanSize(free)));
        }
    }

    boolean tarballIntact() {
        return owner.paths().tarball.isFile()
                && owner.paths().tarball.length() == LinuxDistro.ROOTFS_SIZE
                && LinuxDistro.ROOTFS_SHA256.equals(
                        Files.sha256Hex(owner.paths().tarball));
    }

    void downloadIfNeeded(LinuxInstaller.Listener listener)
            throws Exception {
        if (owner.paths().tarball.isFile()
                && owner.paths().tarball.length()
                        == LinuxDistro.ROOTFS_SIZE) {
            return; // sha confere na verificacao seguinte
        }
        if (owner.paths().tarball.isFile()) owner.paths().tarball.delete();
        downloadWithResume(listener, LinuxDistro.ROOTFS_URL,
                    LinuxDistro.ROOTFS_SIZE);
    }

    /**
     * Download retomavel: .part existente vira Range
     * bytes=N-; 206 continua dele, 200 (servidor ignorou o
     * Range) recomeca do zero, 416 com tamanho completo
     * fecha o arquivo. Erro de rede mantem o .part.
     */
    void downloadWithResume(final LinuxInstaller.Listener listener,
            String url, long expectedSize)
            throws Exception {
        long have = owner.paths().tarballPart.isFile()
                ? owner.paths().tarballPart.length() : 0;
        if (have > expectedSize) {
            owner.paths().tarballPart.delete();
            have = 0;
        }
        if (have == expectedSize) {
            promotePart();
            return;
        }
        HttpURLConnection connection = (HttpURLConnection)
                new URL(url).openConnection();
        connection.setInstanceFollowRedirects(true);
        connection.setConnectTimeout(30000);
        connection.setReadTimeout(120000);
        if (have > 0) {
            connection.setRequestProperty("Range",
                    "bytes=" + have + "-");
        }
        int status = connection.getResponseCode();
        boolean append = false;
        if (status == 206 && have > 0) {
            String range = connection.getHeaderField(
                    "Content-Range");
            append = range != null && range.startsWith(
                    "bytes " + have + "-");
            if (!append) {
                connection.disconnect();
                owner.paths().tarballPart.delete();
                downloadWithResume(listener, url, expectedSize);
                return;
            }
        } else if (status == 416 && have > 0) {
            connection.disconnect();
            owner.paths().tarballPart.delete();
            downloadWithResume(listener, url, expectedSize);
            return;
        } else if (status < 200 || status >= 300) {
            connection.disconnect();
            throw new IOException(EngineTexts.t(
                    "s_linux_download_failed",
                    "Download do Linux falhou (HTTP {0})",
                    status));
        } else {
            have = 0; // 200: servidor mandou tudo de novo
        }
        long total = have;
        InputStream in = new BufferedInputStream(
                connection.getInputStream());
        OutputStream out = new FileOutputStream(
                owner.paths().tarballPart, append);
        try {
            byte[] buffer = new byte[65536];
            int read;
            long lastReport = -1;
            while ((read = in.read(buffer)) > 0) {
                if (owner.cancelRequested()) {
                    throw new IOException(EngineTexts.t(
                            "s_linux_install_cancelled",
                            "Instalação do Linux cancelada"));
                }
                out.write(buffer, 0, read);
                total += read;
                if (total - lastReport >= 262144
                        || total == expectedSize) {
                    lastReport = total;
                    LinuxInstaller.report(listener, LinuxInstaller.PHASE_DOWNLOAD,
                            EngineTexts.t("s_linux_downloading",
                                    "Baixando o Linux {0}%",
                                    percent(total, expectedSize)),
                            total, expectedSize);
                }
            }
        } finally {
            try { out.close(); } catch (IOException ignored) {}
            try { in.close(); } catch (IOException ignored) {}
            connection.disconnect();
        }
        if (total != expectedSize) {
            // .part fica: proxima tentativa retoma daqui.
            throw new IOException(EngineTexts.t(
                    "s_linux_download_incomplete",
                    "Download do Linux incompleto ({0} de {1}); "
                            + "tentar de novo retoma daí",
                    Files.humanSize(total),
                    Files.humanSize(expectedSize)));
        }
        promotePart();
    }

    private void promotePart() throws IOException {
        owner.paths().tarball.delete();
        if (!owner.paths().tarballPart.renameTo(owner.paths().tarball)) {
            throw new IOException(EngineTexts.t(
                    "s_linux_download_failed",
                    "Download do Linux falhou (HTTP {0})",
                    "gravar"));
        }
    }

    private static int percent(long done, long total) {
        return total <= 0 ? 0 : (int) (done * 100 / total);
    }

    void verifyTarball(LinuxInstaller.Listener listener)
            throws IOException {
        LinuxInstaller.report(listener, LinuxInstaller.PHASE_VERIFY, EngineTexts.t(
                "s_linux_verifying", "Conferindo o download…"),
                -1, -1);
        String sha = Files.sha256Hex(owner.paths().tarball);
        if (!LinuxDistro.ROOTFS_SHA256.equals(sha)) {
            // Corrompido nao vira rootfs nem fica pra retomada
            // envenenada: apaga e a proxima tentativa rebaixa.
            owner.paths().tarball.delete();
            owner.paths().tarballPart.delete();
            throw new IOException(EngineTexts.t(
                    "s_linux_checksum_failed",
                    "O download do Linux não conferiu (sha256); "
                            + "tentar de novo baixa outra vez"));
        }
    }

}
