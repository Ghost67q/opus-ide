package com.opus.engine.linux;

import com.opus.engine.EngineTexts;
import com.opus.engine.Files;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Resolucao contida de caminhos do tar dentro do rootfs
 * (symlink intermediario re-enraizado, ".." acima da
 * raiz recusado, componente final nunca seguido) e
 * aplicacao do modo do tar no arquivo.
 */
final class LinuxTarPaths {

    private LinuxTarPaths() {}

    /**
     * Resolve um caminho do tar dentro da raiz, seguindo
     * symlinks de componentes intermediarios re-enraizados
     * no rootfs. O componente final nao e seguido.
     */
    static File resolveEntry(File root, String name)
            throws IOException {
        String clean = normalizeEntryName(name);
        int slash = clean.lastIndexOf('/');
        String parentPart = slash < 0 ? "" : clean.substring(0, slash);
        String leaf = slash < 0 ? clean : clean.substring(slash + 1);
        File parent = resolveDir(root, parentPart);
        if (leaf.isEmpty() || ".".equals(leaf)) return parent;
        if ("..".equals(leaf)) {
            throw traversal(name);
        }
        return new File(parent, leaf);
    }

    private static File resolveDir(File root, String path)
            throws IOException {
        List<String> parts = splitPath(path);
        File current = root;
        int hops = 0;
        int i = 0;
        while (i < parts.size()) {
            String part = parts.get(i);
            if (part.isEmpty() || ".".equals(part)) { i++; continue; }
            if ("..".equals(part)) {
                if (sameFile(current, root)) throw traversal(path);
                current = current.getParentFile();
                i++;
                continue;
            }
            File candidate = new File(current, part);
            if (Files.isSymlink(candidate)) {
                if (++hops > 40) throw traversal(path);
                Path target = java.nio.file.Files.readSymbolicLink(
                        candidate.toPath());
                List<String> rest = new ArrayList<String>(
                        parts.subList(i + 1, parts.size()));
                List<String> spliced = splitPath(
                        target.toString().replace('\\', '/'));
                spliced.addAll(rest);
                parts = spliced;
                if (target.isAbsolute()) current = root;
                i = 0;
                continue;
            }
            current = candidate;
            i++;
        }
        // Guarda final de contencao (mesma ideia de
        // trashRestore): lexical sobre a raiz absoluta,
        // porque os componentes symlink ja foram
        // re-enraizados acima e o prefixo do filesDir pode
        // ele mesmo conter symlink do Android.
        String rootPath = root.getAbsolutePath();
        String currentPath = current.getAbsolutePath();
        if (!currentPath.equals(rootPath)
                && !currentPath.startsWith(
                        rootPath + File.separator)) {
            throw traversal(path);
        }
        return current;
    }

    private static IOException traversal(String name) {
        return new IOException(EngineTexts.t(
                "s_linux_extract_failed",
                "Não consegui extrair o Linux: {0}",
                "caminho fora do rootfs: " + name));
    }

    private static boolean sameFile(File a, File b) {
        try {
            return a.getCanonicalPath().equals(b.getCanonicalPath());
        } catch (IOException e) {
            return a.getAbsolutePath().equals(b.getAbsolutePath());
        }
    }

    static String normalizeEntryName(String name) {
        if (name == null) return "";
        String n = name.replace('\\', '/').trim();
        while (n.startsWith("./")) n = n.substring(2);
        while (n.startsWith("/")) n = n.substring(1);
        while (n.endsWith("/") && n.length() > 1) {
            n = n.substring(0, n.length() - 1);
        }
        return n;
    }

    private static List<String> splitPath(String path) {
        List<String> out = new ArrayList<String>();
        if (path == null) return out;
        String[] raw = path.split("/");
        for (int i = 0; i < raw.length; i++) out.add(raw[i]);
        return out;
    }

    /**
     * Modo do tar no arquivo. No Android tenta Os.chmod
     * (modo exato, via reflexao pra fixture desktop compilar
     * sem android.system); fora dele, mapeia rwx dono/outros
     * pela API de File. Bits setuid/setgid/sticky so valem
     * se o Os.chmod aceitar; dentro do proot -0 o guest ja
     * se ve root, entao nao sao requisito.
     */
    static void applyMode(File file, int mode) {
        if (mode <= 0) return;
        try {
            Class<?> os = Class.forName("android.system.Os");
            Method chmod = os.getMethod("chmod",
                    String.class, int.class);
            chmod.invoke(null, file.getAbsolutePath(), mode & 07777);
            return;
        } catch (Throwable ignored) {
            // Desktop ou chmod recusado: cai pro mapeamento.
        }
        boolean ownerRead = (mode & 0400) != 0;
        boolean ownerWrite = (mode & 0200) != 0;
        boolean ownerExec = (mode & 0100) != 0;
        boolean otherRead = (mode & 0004) != 0;
        boolean otherWrite = (mode & 0002) != 0;
        boolean otherExec = (mode & 0001) != 0;
        file.setReadable(ownerRead || otherRead, !otherRead);
        file.setWritable(ownerWrite || otherWrite, !otherWrite);
        file.setExecutable(ownerExec || otherExec, !otherExec);
    }

}
