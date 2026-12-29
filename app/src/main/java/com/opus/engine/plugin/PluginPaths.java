package com.opus.engine.plugin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Caminho seguro dentro de uma pasta base (projeto, plugin).
 * Canonico dos dois lados: "..", absoluto e symlink que
 * aponta pra fora da base sao recusados. O host de
 * files.* (app) deve usar isto em vez de montar caminho
 * na mao; a engine usa pra main/ui/icon e terminal cwd.
 */
public final class PluginPaths {

    private PluginPaths() {}

    /**
     * Caminho relativo limpo (sem ".", sem barra inicial,
     * sem ".."), ou null se inseguro/vazio. Nao toca disco.
     */
    public static String safeRelative(String path) {
        if (path == null) return null;
        String p = path.trim().replace('\\', '/');
        if (p.length() == 0 || p.startsWith("/")
                || p.contains(":")) {
            return null;
        }
        String[] parts = p.split("/");
        List<String> clean = new ArrayList<String>();
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (part.length() == 0 || ".".equals(part)) continue;
            if ("..".equals(part)) return null;
            clean.add(part);
        }
        if (clean.isEmpty()) return null;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < clean.size(); i++) {
            if (i > 0) sb.append('/');
            sb.append(clean.get(i));
        }
        return sb.toString();
    }

    /**
     * Arquivo canonico de base/rel se ele fica dentro da
     * base canonica (symlink resolvido), senao null.
     * rel vazio/"." devolve a propria base. Arquivo nao
     * precisa existir: o ancestral existente mais proximo
     * e canonicalizado (symlink no meio do caminho conta)
     * e o resto e anexado sem ".." (ja barrado).
     */
    public static File canonicalInside(File base, String rel) {
        if (base == null) return null;
        try {
            File baseCanon = base.getCanonicalFile();
            if (rel == null || rel.trim().length() == 0
                    || ".".equals(rel.trim())) {
                return baseCanon;
            }
            String clean = safeRelative(rel);
            if (clean == null) return null;
            File target = new File(baseCanon, clean);
            // Ancestral existente: resolve symlink dele.
            File existing = target;
            List<String> tail = new ArrayList<String>();
            while (existing != null && !existsNoFollow(existing)) {
                tail.add(0, existing.getName());
                existing = existing.getParentFile();
            }
            if (existing == null) return null;
            File resolved = existing.getCanonicalFile();
            for (int i = 0; i < tail.size(); i++) {
                resolved = new File(resolved, tail.get(i));
            }
            String basePath = baseCanon.getPath();
            String path = resolved.getPath();
            if (!path.equals(basePath)
                    && !path.startsWith(basePath + File.separator)) {
                return null;
            }
            return resolved;
        } catch (IOException e) {
            return null;
        }
    }

    /** true se o caminho (ja resolvido) esta dentro da base. */
    public static boolean isInside(File base, File target) {
        if (base == null || target == null) return false;
        try {
            String basePath = base.getCanonicalFile().getPath();
            String path = target.getCanonicalFile().getPath();
            return path.equals(basePath)
                    || path.startsWith(basePath + File.separator);
        } catch (IOException e) {
            return false;
        }
    }

    private static boolean existsNoFollow(File file) {
        // File.exists segue symlink quebrado = false; o
        // ancestral de um symlink quebrado ainda precisa
        // ser o proprio link pra canonicalizar o destino.
        // getCanonicalFile resolve mesmo quebrado, entao
        // basta parar no primeiro que existe OU e link.
        if (file.exists()) return true;
        try {
            File parent = file.getParentFile();
            if (parent == null) return false;
            File canonParent = parent.getCanonicalFile();
            File asChild = new File(canonParent, file.getName());
            return !asChild.getCanonicalFile().getPath()
                    .equals(asChild.getAbsoluteFile().getPath())
                    && asChild.getCanonicalFile().getParentFile()
                            != null;
        } catch (Exception e) {
            return false;
        }
    }
}
