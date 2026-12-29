package com.opus.ide.screens.project.explorer;

import com.opus.engine.Models;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Índice completo de arquivos do Explorer, para a pesquisa.
 *
 * Não havia equivalente no projeto: a lista de projetos tem
 * o padrão de carga (geração, lote, cache com TTL), mas
 * nenhum índice de arquivos — a pesquisa varria a lista
 * recursiva inteira e fazia busca na árvore por resultado.
 * Aqui fica só a varredura e o cache; quem agenda no fundo
 * e desenha é o FileExplorer, reusando aquele padrão.
 *
 * Sem teto: todo arquivo do filtro entra (build/ da raiz e
 * de app/ e ocultos seguem a regra de sempre, em
 * FileNode.skipped). Sem canonicalPath por arquivo — só
 * por pasta, contra laço de symlink.
 */
final class FileIndex {

    private FileIndex() {}

    /** Entrada do índice: caminho minúsculo pronto p/ busca. */
    static final class Entry {
        final Models.FileEntry entry;
        final String lowerPath;
        private FileNode node;

        Entry(Models.FileEntry entry) {
            this.entry = entry;
            this.lowerPath =
                    entry.relativePath.toLowerCase(Locale.US);
        }

        FileNode node() {
            if (node == null) node = FileNode.searchNode(entry);
            return node;
        }
    }

    /** Portão da varredura: geração viva + progresso. */
    interface Gate {
        boolean alive();
        void progress(List<Entry> partial);
    }

    static void scan(File dir, String parentRel, List<Entry> out,
                     boolean showHidden, Gate gate) {
        scan(dir, parentRel, out, 0, new HashSet<String>(),
                showHidden, gate);
    }

    private static void scan(File dir, String parentRel,
                             List<Entry> out, int depth,
                             Set<String> visited,
                             boolean showHidden, Gate gate) {
        if (depth > 64 || !gate.alive()) return;
        try {
            if (!visited.add(dir.getCanonicalPath())) return;
        } catch (Throwable ignored) {
            return;
        }
        File[] kids = dir.listFiles();
        if (kids == null) return;
        for (File kid : kids) {
            if (!gate.alive()) return;
            String name = kid.getName();
            String rel = parentRel.isEmpty()
                    ? name : parentRel + "/" + name;
            if (FileNode.skipped(rel, name, showHidden)) continue;
            Models.FileEntry entry =
                    new Models.FileEntry(kid, rel);
            out.add(new Entry(entry));
            if (out.size() % 256 == 0) gate.progress(out);
            if (entry.directory) {
                scan(kid, rel, out, depth + 1, visited,
                        showHidden, gate);
            }
        }
    }

    /** Ordem da pesquisa: pastas primeiro, caminho alfabético. */
    static void sort(List<Entry> entries) {
        Collections.sort(entries, new Comparator<Entry>() {
            @Override public int compare(Entry a, Entry b) {
                if (a.entry.directory != b.entry.directory) {
                    return a.entry.directory ? -1 : 1;
                }
                return a.entry.relativePath.compareToIgnoreCase(
                        b.entry.relativePath);
            }
        });
    }

    // Cache do último índice completo (60s, o TTL que a aba
    // de arquivos já tinha): reabrir projeto/sheet não
    // varre tudo de novo. Operação/refresh forçado limpa.
    private static String cachedKey;
    private static List<Entry> cached;
    private static long cachedAt;

    static synchronized List<Entry> cached(String key) {
        if (key.equals(cachedKey) && cached != null
                && System.currentTimeMillis() - cachedAt < 60000) {
            return new ArrayList<Entry>(cached);
        }
        return null;
    }

    static synchronized void store(String key, List<Entry> entries) {
        cachedKey = key;
        cached = new ArrayList<Entry>(entries);
        cachedAt = System.currentTimeMillis();
    }

    static synchronized void clear(String keyPrefix) {
        if (cachedKey != null && cachedKey.startsWith(keyPrefix)) {
            cachedKey = null;
            cached = null;
        }
    }
}
