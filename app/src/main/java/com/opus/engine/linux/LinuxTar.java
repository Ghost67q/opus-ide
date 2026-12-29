package com.opus.engine.linux;

import com.opus.engine.EngineTexts;
import com.opus.engine.Files;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;

/**
 * Extrator tar.gz proprio e seguro pro rootfs Debian.
 *
 * Suporta ustar (prefix), nome/link longo GNU (L/K), pax (x:
 * path/linkpath/size), numero octal e base-256, dir, arquivo,
 * symlink, hardlink (copia do alvo ja extraido, com fila de
 * pendentes se o alvo vier depois) e modos executaveis.
 * Device nodes e fifo sao pulados e contados (o guest usa os
 * binds /dev /proc /sys do host via proot; criar device node
 * sem root nem e possivel).
 *
 * Seguranca: nenhum caminho sai da raiz. A resolucao anda
 * componente a componente e, ao cruzar symlink, re-enraiza o
 * alvo dentro do rootfs (absoluto /usr/bin vira
 * <rootfs>/usr/bin, como o proot enxerga) em vez de seguir
 * pro host. ".." acima da raiz e recusado. O componente
 * final nunca e seguido: arquivo/symlink novo substitui o
 * link que estiver no lugar, nunca escreve atraves dele.
 * Mesma guarda canonica de ProjectManager.trashRestore,
 * estendida pros symlinks internos do rootfs (usr-merge).
 */
public final class LinuxTar {

    public interface Progress {
        /** false = cancelar a extracao. */
        boolean onEntry(String name, long entries, long bytes);
    }

    public static final class Stats {
        public long entries;
        public long files;
        public long dirs;
        public long symlinks;
        public long hardlinks;
        public long skippedSpecial;
        public long bytes;
    }

    private static final class Pending {
        File out;
        String linkName;
        int mode;
        long mtime;
    }

    private static final class DeferredMode {
        File file;
        int mode;
        long mtime;
    }

    private LinuxTar() {}

    public static Stats extractGzip(InputStream raw, File root,
            Progress progress) throws IOException {
        InputStream in = new BufferedInputStream(
                new GZIPInputStream(new BufferedInputStream(raw)));
        try {
            return extract(in, root, progress);
        } finally {
            try { in.close(); } catch (IOException ignored) {}
        }
    }

    public static Stats extract(InputStream in, File root,
            Progress progress) throws IOException {
        if (!root.isDirectory() && !root.mkdirs()) {
            throw new IOException(EngineTexts.t("s_linux_extract_failed",
                    "Não consegui extrair o Linux: {0}",
                    "pasta destino"));
        }
        Stats stats = new Stats();
        List<Pending> pendingHardlinks = new ArrayList<Pending>();
        List<DeferredMode> deferredDirs =
                new ArrayList<DeferredMode>();
        byte[] header = new byte[512];
        String longName = null;
        String longLink = null;
        String paxPath = null;
        String paxLink = null;
        long paxSize = -1;
        while (LinuxTarHeader.readFully(in, header)) {
            if (header[0] == 0) break;
            LinuxTarHeader.verifyChecksum(header);
            String name = LinuxTarHeader.tarString(header, 0, 100);
            String prefix = LinuxTarHeader.tarString(header, 345, 155);
            if (!prefix.isEmpty()) name = prefix + "/" + name;
            long size = LinuxTarHeader.tarNumber(header, 124, 12);
            int mode = (int) LinuxTarHeader.tarNumber(header, 100, 8);
            long mtime = LinuxTarHeader.tarNumber(header, 136, 12);
            char type = (char) header[156];
            String linkName = LinuxTarHeader.tarString(header, 157, 100);

            if (type == 'L' || type == 'K' || type == 'x'
                    || type == 'g') {
                byte[] data = LinuxTarHeader.readEntryData(in, size);
                String text = new String(data, "UTF-8");
                if (type == 'L') {
                    longName = LinuxTarHeader.stripNul(text);
                } else if (type == 'K') {
                    longLink = LinuxTarHeader.stripNul(text);
                } else if (type == 'x') {
                    String[] pax = LinuxTarHeader.parsePax(text);
                    if (pax[0] != null) paxPath = pax[0];
                    if (pax[1] != null) paxLink = pax[1];
                    if (pax[2] != null) {
                        try {
                            paxSize = Long.parseLong(pax[2]);
                        } catch (NumberFormatException ignored) {}
                    }
                }
                continue;
            }
            if (longName != null) { name = longName; longName = null; }
            if (paxPath != null) { name = paxPath; paxPath = null; }
            if (longLink != null) { linkName = longLink; longLink = null; }
            if (paxLink != null) { linkName = paxLink; paxLink = null; }
            if (paxSize >= 0) { size = paxSize; paxSize = -1; }

            name = LinuxTarPaths.normalizeEntryName(name);
            if (name.isEmpty() || ".".equals(name)) {
                LinuxTarHeader.skipFully(in, LinuxTarHeader.padded(size));
                continue;
            }
            stats.entries++;
            if (progress != null && !progress.onEntry(
                    name, stats.entries, stats.bytes)) {
                throw new IOException(EngineTexts.t(
                        "s_linux_install_cancelled",
                        "Instalação do Linux cancelada"));
            }

            File out = LinuxTarPaths.resolveEntry(root, name);
            if (type == '5') {
                LinuxTarHeader.skipFully(in, LinuxTarHeader.padded(size));
                if (Files.isSymlink(out) || out.isFile()) {
                    Files.deleteRecursive(out);
                }
                out.mkdirs();
                stats.dirs++;
                DeferredMode d = new DeferredMode();
                d.file = out; d.mode = mode; d.mtime = mtime;
                deferredDirs.add(d);
            } else if (type == '2') {
                LinuxTarHeader.skipFully(in, LinuxTarHeader.padded(size));
                replaceWithSymlink(out, linkName);
                stats.symlinks++;
            } else if (type == '1') {
                LinuxTarHeader.skipFully(in, LinuxTarHeader.padded(size));
                Pending p = new Pending();
                p.out = out; p.linkName = linkName;
                p.mode = mode; p.mtime = mtime;
                if (materializeHardlink(root, p)) {
                    stats.hardlinks++;
                } else {
                    pendingHardlinks.add(p);
                }
            } else if (type == '0' || type == 0 || type == '7') {
                if (Files.isSymlink(out) || out.isDirectory()) {
                    Files.deleteRecursive(out);
                }
                File parent = out.getParentFile();
                if (parent != null) parent.mkdirs();
                OutputStream output = new FileOutputStream(out);
                try {
                    LinuxTarHeader.copyBytes(in, output, size);
                } finally {
                    output.close();
                }
                LinuxTarHeader.skipFully(in, LinuxTarHeader.padded(size) - size);
                LinuxTarPaths.applyMode(out, mode);
                if (mtime > 0) out.setLastModified(mtime * 1000L);
                stats.files++;
                stats.bytes += size;
            } else {
                // 3/4 device, 6 fifo, outros: pula e registra.
                LinuxTarHeader.skipFully(in, LinuxTarHeader.padded(size));
                stats.skippedSpecial++;
            }
        }
        for (int i = 0; i < pendingHardlinks.size(); i++) {
            if (materializeHardlink(root, pendingHardlinks.get(i))) {
                stats.hardlinks++;
            } else {
                stats.skippedSpecial++;
            }
        }
        // Modos de pasta por ultimo (pasta somente-leitura no
        // meio da extracao bloquearia os filhos), de tras
        // pra frente pra filha nao travar a mae.
        for (int i = deferredDirs.size() - 1; i >= 0; i--) {
            DeferredMode d = deferredDirs.get(i);
            LinuxTarPaths.applyMode(d.file, d.mode);
            if (d.mtime > 0) {
                d.file.setLastModified(d.mtime * 1000L);
            }
        }
        return stats;
    }

    private static boolean materializeHardlink(File root, Pending p)
            throws IOException {
        File target = LinuxTarPaths.resolveEntry(root,
                LinuxTarPaths.normalizeEntryName(p.linkName));
        if (!target.isFile() || Files.isSymlink(target)) {
            return false;
        }
        if (Files.isSymlink(p.out) || p.out.exists()) {
            Files.deleteRecursive(p.out);
        }
        File parent = p.out.getParentFile();
        if (parent != null) parent.mkdirs();
        try {
            java.nio.file.Files.createLink(
                    p.out.toPath(), target.toPath());
        } catch (Throwable e) {
            // Sem hardlink (fs/SELinux): copia o conteudo.
            Files.copy(target, p.out);
        }
        LinuxTarPaths.applyMode(p.out, p.mode);
        if (p.mtime > 0) p.out.setLastModified(p.mtime * 1000L);
        return true;
    }

    private static void replaceWithSymlink(File out, String target)
            throws IOException {
        if (target == null || target.isEmpty()) return;
        if (out.exists() || Files.isSymlink(out)) {
            Files.deleteRecursive(out);
        }
        File parent = out.getParentFile();
        if (parent != null) parent.mkdirs();
        // Alvo gravado como veio (absoluto e correto dentro
        // do guest/proot). Quem impede fuga pro host e a
        // resolucao contida de cada escrita posterior.
        java.nio.file.Files.createSymbolicLink(
                out.toPath(), Paths.get(target));
    }

    public static File resolveEntry(File root, String name)
            throws IOException {
        return LinuxTarPaths.resolveEntry(root, name);
    }

    static String normalizeEntryName(String name) {
        return LinuxTarPaths.normalizeEntryName(name);
    }

    public static void applyMode(File file, int mode) {
        LinuxTarPaths.applyMode(file, mode);
    }

    static long tarNumber(byte[] data, int offset,
            int length) {
        return LinuxTarHeader.tarNumber(data, offset, length);
    }
}
