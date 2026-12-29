package com.opus.engine.buildgradler;

import com.opus.engine.BuildEngine;
import com.opus.engine.EngineTexts;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;


/**
 * Download de peca oficial com nome real, progresso na
 * mesma linha e verificacao: status HTTP, total
 * confere com Content-Length e arquivo parcial nunca
 * vira o destino (escreve em .part).
 */
final class ArchiveDownload {

    private ArchiveDownload() {}

    static void download(String url, File target,
            String label, BuildEngine.Listener log)
            throws Exception {
        log.onLog("  baixando " + label + "...");
        log.onStep("Baixando " + label, -1f);
        HttpURLConnection connection = (HttpURLConnection)
                new URL(url).openConnection();
        connection.setInstanceFollowRedirects(true);
        connection.setConnectTimeout(30000);
        connection.setReadTimeout(120000);
        int status = connection.getResponseCode();
        if (status < 200 || status >= 300) {
            throw new IllegalStateException("download de "
                    + label + " falhou (HTTP " + status + ")");
        }
        long length = connection.getContentLengthLong();
        ArchiveIo.mkdirsParent(target);
        File part = new File(target.getAbsolutePath()
                + ".part");
        long total = 0;
        try {
            InputStream in = new BufferedInputStream(
                    connection.getInputStream());
            try {
                FileOutputStream out =
                        new FileOutputStream(part);
                try {
                    byte[] buffer = new byte[65536];
                    int lastPercent = -1;
                    int read;
                    while ((read = in.read(buffer)) > 0) {
                        out.write(buffer, 0, read);
                        total += read;
                        if (length > 0) {
                            int percent = (int) (total * 100
                                    / length);
                            if (percent != lastPercent) {
                                lastPercent = percent;
                                log.onLog(EngineTexts.t(
                                        "s_tx_eng_73",
                                        "\r  baixando {0} {1}%",
                                        label, percent));
                                // Percentual real do download
                                // na barra (Content-Length
                                // conhecido).
                                log.onStep(EngineTexts.t(
                                        "s_tx_eng_74",
                                        "Baixando {0} {1}%",
                                        label, percent),
                                        percent / 100f);
                            }
                        }
                    }
                } finally {
                    out.close();
                }
            } finally {
                in.close();
            }
        } catch (Exception e) {
            part.delete();
            throw e;
        }
        if (total == 0 || (length > 0 && total != length)) {
            part.delete();
            throw new IllegalStateException(EngineTexts.t(
                    "s_tx_eng_75",
                    "download de {0} incompleto ({1}{2})",
                    label, ArchiveIo.humanSize(total),
                    length > 0 ? " de "
                            + ArchiveIo.humanSize(length)
                            : ""));
        }
        target.delete();
        if (!part.renameTo(target)) {
            part.delete();
            throw new IllegalStateException(EngineTexts.t(
                    "s_tx_eng_76",
                    "download de {0} nao gravou", label));
        }
        log.onLog("\r  \u2713 " + label + " \u00b7 "
                + ArchiveIo.humanSize(total));
    }
}
