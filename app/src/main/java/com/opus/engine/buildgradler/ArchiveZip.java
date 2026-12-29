package com.opus.engine.buildgradler;

import android.system.Os;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;


/**
 * Zip de distribuicao (Gradle, SDK, NDK): extrai na
 * pasta alvo sem deixar entrada escapar dela, marca
 * executavel em bin/ e aapt2, materializa symlink do
 * pacote (bin/clang -> clang-17 do NDK virava arquivo
 * de texto com o nome do alvo) e confere no fim que
 * NENHUMA entrada sumiu: o diretorio central do zip e
 * a lista oficial, e arquivo faltando/divergindo vira
 * erro nomeado aqui, nao header ausente no meio do
 * build (NDK instalado incompleto morria no
 * __type_traits/is_trivially_constructible.h).
 */
final class ArchiveZip {

    private ArchiveZip() {}

    /** Entrada do diretorio central: tamanho e modo unix. */
    private static final class Central {
        long size;
        int mode;
    }

    static void unzip(File zip, File target)
            throws Exception {
        target.mkdirs();
        Map<String, List<Central>> central =
                centralDirectory(zip);
        List<String> problems = new ArrayList<String>();
        // Symlink cujo Os.symlink falhou: copia o alvo
        // depois que o resto extraiu (alvo pode vir
        // depois no zip).
        List<String[]> deferredLinks =
                new ArrayList<String[]>();
        ZipInputStream in = new ZipInputStream(
                new BufferedInputStream(
                        new FileInputStream(zip)));
        try {
            ZipEntry entry;
            byte[] buffer = new byte[65536];
            while ((entry = in.getNextEntry()) != null) {
                String name = entry.getName();
                File out = ArchiveIo.inside(target, name);
                if (out == null) {
                    problems.add(name
                            + " (escapa do destino)");
                    continue;
                }
                Central meta = takeCentral(central, name);
                if (entry.isDirectory()) {
                    out.mkdirs();
                    continue;
                }
                ArchiveIo.mkdirsParent(out);
                if (meta != null
                        && (meta.mode & 0170000) == 0120000) {
                    String linkTarget = readEntryText(in,
                            buffer);
                    if (!makeSymlink(linkTarget, out)) {
                        deferredLinks.add(new String[] {
                                name, linkTarget});
                    }
                    continue;
                }
                FileOutputStream output =
                        new FileOutputStream(out);
                try {
                    int read;
                    while ((read = in.read(buffer)) > 0) {
                        output.write(buffer, 0, read);
                    }
                } finally {
                    output.close();
                }
                if (name.contains("/bin/")
                        || name.endsWith("/aapt2")
                        || meta != null
                                && (meta.mode & 0111) != 0) {
                    out.setExecutable(true);
                }
            }
        } finally {
            in.close();
        }
        // Symlink pra symlink (liblldb.so ->
        // liblldb.so.17, _lldb...so -> liblldb.so):
        // passadas ate nao progredir mais.
        List<String[]> pending = deferredLinks;
        while (!pending.isEmpty()) {
            List<String[]> rest =
                    new ArrayList<String[]>();
            for (String[] link : pending) {
                File out = ArchiveIo.inside(target,
                        link[0]);
                File dest = out == null ? null
                        : new File(out.getParentFile(),
                                link[1]);
                if (out != null && dest != null
                        && dest.isFile()) {
                    copyFile(dest, out);
                    out.setExecutable(true);
                } else {
                    rest.add(link);
                }
            }
            if (rest.size() == pending.size()) {
                for (String[] link : rest) {
                    problems.add(link[0]
                            + " (symlink sem alvo "
                            + link[1] + ")");
                }
                break;
            }
            pending = rest;
        }
        verifyExtracted(zip, target, problems);
        if (!problems.isEmpty()) {
            throw new IllegalStateException(
                    "extracao incompleta de "
                            + zip.getName() + ": "
                            + joinProblems(problems));
        }
    }

    private static String joinProblems(
            List<String> problems) {
        StringBuilder out = new StringBuilder();
        int shown = Math.min(problems.size(), 5);
        for (int i = 0; i < shown; i++) {
            if (i > 0) out.append(", ");
            out.append(problems.get(i));
        }
        if (problems.size() > shown) {
            out.append(" e mais ")
                    .append(problems.size() - shown);
        }
        return out.toString();
    }

    /**
     * Confere cada entrada do diretorio central contra
     * o disco: pasta existe, arquivo existe com o
     * tamanho do pacote, symlink resolve. Entrada que
     * o stream nao entregou (zip truncado, nome
     * repetido) aparece aqui pelo nome.
     */
    private static void verifyExtracted(File zip,
            File target, List<String> problems)
            throws Exception {
        Map<String, List<Central>> central =
                centralDirectory(zip);
        if (central.isEmpty()) return;
        for (Map.Entry<String, List<Central>> item
                : central.entrySet()) {
            String name = item.getKey();
            File out = ArchiveIo.inside(target, name);
            if (out == null) continue;
            for (Central meta : item.getValue()) {
                if (name.endsWith("/")) {
                    if (!out.isDirectory()) {
                        problems.add(name
                                + " (pasta ausente)");
                    }
                } else if ((meta.mode & 0170000)
                        == 0120000) {
                    if (!out.exists()) {
                        problems.add(name
                                + " (symlink ausente)");
                    }
                } else if (!out.isFile()
                        || out.length() != meta.size) {
                    problems.add(name + " ("
                            + (out.isFile()
                                    ? out.length()
                                            + " de "
                                            + meta.size
                                            + " bytes"
                                    : "ausente")
                            + ")");
                }
            }
        }
    }

    private static Central takeCentral(
            Map<String, List<Central>> central,
            String name) {
        List<Central> list = central.get(name);
        if (list == null || list.isEmpty()) return null;
        return list.remove(0);
    }

    private static String readEntryText(ZipInputStream in,
            byte[] buffer) throws Exception {
        StringBuilder out = new StringBuilder();
        int read;
        while ((read = in.read(buffer)) > 0) {
            out.append(new String(buffer, 0, read,
                    "UTF-8"));
        }
        return out.toString().trim();
    }

    private static boolean makeSymlink(String linkTarget,
            File out) {
        try {
            if (out.exists()) out.delete();
            Os.symlink(linkTarget, out.getAbsolutePath());
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static void copyFile(File from, File to)
            throws Exception {
        FileInputStream in = new FileInputStream(from);
        try {
            FileOutputStream output =
                    new FileOutputStream(to);
            try {
                byte[] buffer = new byte[65536];
                int read;
                while ((read = in.read(buffer)) > 0) {
                    output.write(buffer, 0, read);
                }
            } finally {
                output.close();
            }
        } finally {
            in.close();
        }
    }

    /**
     * Diretorio central do zip (nome -> tamanho/modo
     * unix de cada entrada). ZipInputStream nao expoe
     * atributo externo, e e ele que diz symlink e bit
     * executavel. Sem diretorio legivel devolve vazio e
     * a extracao segue como antes, sem verificacao.
     */
    private static Map<String, List<Central>>
            centralDirectory(File zip) {
        Map<String, List<Central>> out =
                new HashMap<String, List<Central>>();
        RandomAccessFile file = null;
        try {
            file = new RandomAccessFile(zip, "r");
            long length = file.length();
            int tailSize = (int) Math.min(length, 66000);
            byte[] tail = new byte[tailSize];
            file.seek(length - tailSize);
            file.readFully(tail);
            int eocd = -1;
            for (int i = tailSize - 22; i >= 0; i--) {
                if (tail[i] == 'P' && tail[i + 1] == 'K'
                        && tail[i + 2] == 5
                        && tail[i + 3] == 6) {
                    eocd = i;
                    break;
                }
            }
            if (eocd < 0) return out;
            long centralSize = u32(tail, eocd + 12);
            long centralOffset = u32(tail, eocd + 16);
            if (centralSize <= 0
                    || centralSize > 64 * 1024 * 1024
                    || centralOffset < 0
                    || centralOffset + centralSize
                            > length) {
                return out;
            }
            byte[] central = new byte[(int) centralSize];
            file.seek(centralOffset);
            file.readFully(central);
            int pos = 0;
            while (pos + 46 <= central.length
                    && central[pos] == 'P'
                    && central[pos + 1] == 'K'
                    && central[pos + 2] == 1
                    && central[pos + 3] == 2) {
                Central meta = new Central();
                meta.size = u32(central, pos + 24);
                meta.mode = (int) (u32(central, pos + 38)
                        >>> 16);
                int nameLen = u16(central, pos + 28);
                int extraLen = u16(central, pos + 30);
                int commentLen = u16(central, pos + 32);
                if (pos + 46 + nameLen > central.length) {
                    break;
                }
                String name = new String(central, pos + 46,
                        nameLen, "UTF-8");
                List<Central> list = out.get(name);
                if (list == null) {
                    list = new ArrayList<Central>();
                    out.put(name, list);
                }
                list.add(meta);
                pos += 46 + nameLen + extraLen + commentLen;
            }
        } catch (Exception e) {
            return new HashMap<String, List<Central>>();
        } finally {
            if (file != null) {
                try {
                    file.close();
                } catch (Exception ignored) {}
            }
        }
        return out;
    }

    private static int u16(byte[] data, int at) {
        return (data[at] & 0xff)
                | ((data[at + 1] & 0xff) << 8);
    }

    private static long u32(byte[] data, int at) {
        return (data[at] & 0xffL)
                | ((data[at + 1] & 0xffL) << 8)
                | ((data[at + 2] & 0xffL) << 16)
                | ((data[at + 3] & 0xffL) << 24);
    }
}
