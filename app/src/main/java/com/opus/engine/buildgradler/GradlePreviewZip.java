package com.opus.engine.buildgradler;

import com.opus.engine.EngineTexts;
import com.opus.engine.BuildEngine;
import com.opus.engine.Files;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.List;
import java.util.zip.ZipEntry;

/**
 * Escrita do pacote do preview: prioridade manifest
 * > .ap_ > dex > assets > .so, sem entrada duplicada,
 * resources.arsc STORED.
 */
final class GradlePreviewZip {

    private GradlePreviewZip() {}

    /** Escreve o preview.apk (tmp + rename). */
    static File writePackage(File manifest, File ap,
            List<File> dexes, List<File> assets,
            List<File> natives, File out,
            BuildEngine.Listener log) throws Exception {
        java.util.Collections.sort(dexes);
        File tmp = new File(out.getParentFile(),
                "preview.apk.part");
        java.util.zip.ZipOutputStream zip =
                new java.util.zip.ZipOutputStream(
                        new FileOutputStream(tmp));
        // Nenhuma entrada duplicada: prioridade
        // declarada manifest mesclado > .ap_ > dex >
        // assets > .so. O .ap_ ja traz AndroidManifest
        // .xml proprio; colisao pula, nunca excecao.
        java.util.Set<String> added =
                new java.util.HashSet<String>();
        try {
            GradlePreviewZip.addFile(zip, added, manifest,
                    "AndroidManifest.xml");
            // Manifest mesclado em texto como entrada
            // extra: o binario nao e legivel sem
            // PackageInfo (preview sem assinatura) e
            // provider de biblioteca/inicializacao so
            // existe no mesclado. O sandbox le daqui
            // providers/meta-data p/ subir na ordem
            // real, como no app instalado.
            GradlePreviewZip.addFile(zip, added, manifest,
                    "opus-merged-manifest.xml");
            // .ap_ traz resources.arsc + res/ compilados
            // (e o manifest dele, que perde pro mesclado).
            java.util.zip.ZipFile apZip =
                    new java.util.zip.ZipFile(ap);
            try {
                java.util.Enumeration<? extends ZipEntry> e =
                        apZip.entries();
                while (e.hasMoreElements()) {
                    ZipEntry entry = e.nextElement();
                    if (entry.isDirectory()) continue;
                    if (!added.add(entry.getName())) {
                        continue;
                    }
                    InputStream in =
                            apZip.getInputStream(entry);
                    try {
                        if ("resources.arsc".equals(
                                entry.getName())) {
                            GradlePreviewZip.addStored(zip, entry.getName(),
                                    in, entry.getSize());
                        } else {
                            GradlePreviewZip.addEntry(zip, entry.getName(),
                                    in);
                        }
                    } finally {
                        in.close();
                    }
                }
            } finally {
                apZip.close();
            }
            int dexIndex = 1;
            for (File dex : dexes) {
                GradlePreviewZip.addFile(zip, added, dex, dexIndex == 1
                        ? "classes.dex"
                        : "classes" + dexIndex + ".dex");
                dexIndex++;
            }
            // Ordem deterministica por rel; dedupe
            // pelo mesmo added das outras pecas
            // (manifest > .ap_ > dex > assets > .so).
            java.util.Collections.sort(assets,
                    new java.util.Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    String ra = GradlePreviewPaths.previewAssetRel(
                            a.getAbsolutePath());
                    String rb = GradlePreviewPaths.previewAssetRel(
                            b.getAbsolutePath());
                    return (ra == null ? "" : ra)
                            .compareTo(rb == null
                                    ? "" : rb);
                }
            });
            int assetCount = 0;
            for (File asset : assets) {
                String rel = GradlePreviewPaths.previewAssetRel(
                        asset.getAbsolutePath());
                if (rel != null) {
                    String name = "assets/" + rel;
                    boolean fresh = !added.contains(name);
                    GradlePreviewZip.addFile(zip, added, asset, name);
                    if (fresh) assetCount++;
                }
            }
            if (log != null) {
                log.onLog(EngineTexts.t("s_tx_eng_198", "  assets no preview: {0}", assetCount));
            }
            java.util.Set<String> nativeSeen =
                    new java.util.HashSet<String>();
            for (File lib : natives) {
                String rel = GradlePreviewZip.afterSegment(lib, "lib");
                if (rel == null) {
                    rel = GradlePreviewZip.abiRel(lib);
                }
                if (rel != null
                        && nativeSeen.add(rel)) {
                    GradlePreviewZip.addFile(zip, added, lib,
                            "lib/" + rel);
                }
            }
        } finally {
            zip.close();
        }
        if (out.isFile()) out.delete();
        if (!tmp.renameTo(out)) {
            Files.copy(tmp, out);
            tmp.delete();
        }
        return out;
    }

    static void addFile(java.util.zip.ZipOutputStream zip,
            java.util.Set<String> added, File file, String name)
            throws Exception {
        if (!added.add(name)) return;
        InputStream in = new FileInputStream(file);
        try {
            GradlePreviewZip.addEntry(zip, name, in);
        } finally {
            in.close();
        }
    }

    static void addEntry(
            java.util.zip.ZipOutputStream zip, String name,
            InputStream in) throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        byte[] buffer = new byte[16384];
        int read;
        while ((read = in.read(buffer)) > 0) {
            zip.write(buffer, 0, read);
        }
        zip.closeEntry();
    }

    /** resources.arsc STORED: AssetManager mapeia a tabela. */
    static void addStored(
            java.util.zip.ZipOutputStream zip, String name,
            InputStream in, long size) throws Exception {
        java.io.ByteArrayOutputStream data =
                new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[16384];
        int read;
        while ((read = in.read(buffer)) > 0) {
            data.write(buffer, 0, read);
        }
        byte[] bytes = data.toByteArray();
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        crc.update(bytes);
        ZipEntry entry = new ZipEntry(name);
        entry.setMethod(ZipEntry.STORED);
        entry.setSize(bytes.length);
        entry.setCompressedSize(bytes.length);
        entry.setCrc(crc.getValue());
        zip.putNextEntry(entry);
        zip.write(bytes);
        zip.closeEntry();
    }


    /** Caminho relativo depois do ultimo segmento dado. */
    static String afterSegment(File file, String segment) {
        String path = file.getAbsolutePath().replace('\\', '/');
        String marker = "/" + segment + "/";
        int at = path.lastIndexOf(marker);
        return at < 0 ? null
                : path.substring(at + marker.length());
    }

    /** <abi>/<nome>.so a partir do caminho do intermediario. */
    static String abiRel(File file) {
        String path = file.getAbsolutePath().replace('\\', '/');
        String[] abis = {"arm64-v8a", "armeabi-v7a", "x86_64",
                "x86", "armeabi"};
        for (String abi : abis) {
            String marker = "/" + abi + "/";
            int at = path.lastIndexOf(marker);
            if (at >= 0) {
                return abi + "/" + path.substring(
                        at + marker.length());
            }
        }
        return null;
    }
}
