package com.opus.engine.buildgradler;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;

/**
 * Scan de dex coletado (crc + referencias/definicoes
 * j$) e extracao de synthetics em jar/zip.
 */
final class GradleDexScan {

    private GradleDexScan() {}

    /**
     * Le o dex uma vez: crc pro dedupe, descritores j$
     * referenciados (string pool, verbatim) e classes j$
     * definidas (class_defs). A cobertura entre os dois
     * e a prova de que o pacote nao esta incompleto,
     * sem depender de caminho nem de deteccao textual.
     */
    static GradleEngine.DexScan scanDex(File file) throws Exception {
        byte[] data = java.nio.file.Files
                .readAllBytes(file.toPath());
        GradleEngine.DexScan scan = new GradleEngine.DexScan();
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        crc.update(data);
        scan.crc = crc.getValue();
        scan.jRefs.addAll(GradleDexScan.jDollarRefs(data));
        scan.jDefined.addAll(GradleDexScan.jDollarDefined(data));
        return scan;
    }

    /** Descritores Lj$/...; presentes nos bytes do dex. */
    static java.util.Set<String> jDollarRefs(byte[] data) {
        java.util.Set<String> refs =
                new java.util.HashSet<String>();
        for (int i = 0; i + 3 < data.length; i++) {
            if (data[i] != 'L' || data[i + 1] != 'j'
                    || data[i + 2] != '$'
                    || data[i + 3] != '/') {
                continue;
            }
            int end = i + 4;
            while (end < data.length && end - i < 512) {
                byte b = data[end];
                boolean ok = b >= 'a' && b <= 'z'
                        || b >= 'A' && b <= 'Z'
                        || b >= '0' && b <= '9'
                        || b == '/' || b == '_' || b == '$';
                if (!ok) break;
                end++;
            }
            if (end < data.length && data[end] == ';'
                    && end > i + 4) {
                refs.add(new String(data, i, end - i + 1,
                        java.nio.charset.StandardCharsets
                                .US_ASCII));
                i = end;
            }
        }
        return refs;
    }

    /**
     * Classes j$ definidas no dex (class_defs -> type_ids
     * -> string_ids). Parse defensivo: qualquer desvio
     * do formato devolve o que ja achou, nunca excecao;
     * dex ilegivel conta como sem definicao e a
     * cobertura cai pro assembleDebug (seguro).
     */
    static java.util.Set<String> jDollarDefined(
            byte[] data) {
        java.util.Set<String> defined =
                new java.util.HashSet<String>();
        try {
            if (data.length < 112 || data[0] != 'd'
                    || data[1] != 'e' || data[2] != 'x') {
                return defined;
            }
            int stringIdsSize = GradleDexScan.u32le(data, 0x38);
            int stringIdsOff = GradleDexScan.u32le(data, 0x3c);
            int typeIdsSize = GradleDexScan.u32le(data, 0x40);
            int typeIdsOff = GradleDexScan.u32le(data, 0x44);
            int classDefsSize = GradleDexScan.u32le(data, 0x60);
            int classDefsOff = GradleDexScan.u32le(data, 0x64);
            if (stringIdsSize < 0 || typeIdsSize < 0
                    || classDefsSize < 0
                    || stringIdsOff < 0 || typeIdsOff < 0
                    || classDefsOff < 0) {
                return defined;
            }
            for (int c = 0; c < classDefsSize; c++) {
                int at = classDefsOff + c * 32;
                if (at < 0 || at + 4 > data.length) break;
                int typeIdx = GradleDexScan.u32le(data, at);
                if (typeIdx < 0 || typeIdx >= typeIdsSize) {
                    continue;
                }
                int typeAt = typeIdsOff + typeIdx * 4;
                if (typeAt < 0 || typeAt + 4 > data.length) {
                    continue;
                }
                int stringIdx = GradleDexScan.u32le(data, typeAt);
                if (stringIdx < 0
                        || stringIdx >= stringIdsSize) {
                    continue;
                }
                int stringAt = stringIdsOff + stringIdx * 4;
                if (stringAt < 0
                        || stringAt + 4 > data.length) {
                    continue;
                }
                String descriptor = GradleDexScan.dexString(data,
                        GradleDexScan.u32le(data, stringAt));
                if (descriptor != null
                        && descriptor.startsWith("Lj$/")) {
                    defined.add(descriptor);
                }
            }
        } catch (Throwable ignored) {}
        return defined;
    }

    static int u32le(byte[] data, int at) {
        if (at < 0 || at + 4 > data.length) return -1;
        return (data[at] & 0xff)
                | (data[at + 1] & 0xff) << 8
                | (data[at + 2] & 0xff) << 16
                | (data[at + 3] & 0xff) << 24;
    }

    /** String do string_data (uleb128 + MUTF-8 + NUL). */
    static String dexString(byte[] data, int off) {
        if (off < 0 || off >= data.length) return null;
        int at = off;
        // Tamanho UTF-16 em uleb128: pular os bytes.
        for (int i = 0; i < 5 && at < data.length; i++) {
            if ((data[at++] & 0x80) == 0) break;
        }
        int start = at;
        while (at < data.length && data[at] != 0
                && at - start < 1024) {
            at++;
        }
        if (at >= data.length || data[at] != 0) return null;
        return new String(data, start, at - start,
                java.nio.charset.StandardCharsets.UTF_8);
    }

    /** j$ referenciado sem definicao nos dex coletados. */
    static java.util.Set<String> missingJDollar(
            List<GradleEngine.DexScan> scans) {
        java.util.Set<String> missing =
                new java.util.HashSet<String>();
        java.util.Set<String> defined =
                new java.util.HashSet<String>();
        for (GradleEngine.DexScan scan : scans) {
            missing.addAll(scan.jRefs);
            defined.addAll(scan.jDefined);
        }
        missing.removeAll(defined);
        return missing;
    }

    /**
     * Extrai os .dex de um jar/zip de synthetics pra
     * arquivos temporarios nomeados synthetics-*.dex na
     * saida (o nome mantem a marca pra coleta/log).
     */
    static List<File> extractSyntheticsArchive(
            File archive, File outDir, int index)
            throws Exception {
        List<File> extracted = new ArrayList<File>();
        File dir = new File(outDir, "preview-synthetics-tmp");
        dir.mkdirs();
        java.util.zip.ZipFile zip =
                new java.util.zip.ZipFile(archive);
        try {
            java.util.Enumeration<? extends ZipEntry> e =
                    zip.entries();
            int n = 0;
            while (e.hasMoreElements()) {
                ZipEntry entry = e.nextElement();
                if (entry.isDirectory()
                        || !entry.getName().toLowerCase(
                                java.util.Locale.ROOT)
                                .endsWith(".dex")) {
                    continue;
                }
                File target = new File(dir,
                        "synthetics-" + index + "-" + (n++)
                                + ".dex");
                InputStream in = zip.getInputStream(entry);
                try {
                    FileOutputStream fos =
                            new FileOutputStream(target);
                    try {
                        byte[] buffer = new byte[16384];
                        int read;
                        while ((read = in.read(buffer)) > 0) {
                            fos.write(buffer, 0, read);
                        }
                    } finally {
                        fos.close();
                    }
                } finally {
                    in.close();
                }
                extracted.add(target);
            }
        } finally {
            zip.close();
        }
        return extracted;
    }
}
