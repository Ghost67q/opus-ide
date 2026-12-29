package com.opus.ide.screens.project.explorer;

import com.opus.engine.Models;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Nó da árvore do Explorer, carregado sob demanda.
 *
 * Cada pasta só lê o próprio nível do disco quando é
 * expandida (loadChildren, fora da thread da tela): abrir o
 * projeto lê a raiz e as pastas já expandidas, não o projeto
 * inteiro. A ordenação é diretórios primeiro, depois
 * arquivos, em ordem alfabética dentro de cada grupo — a
 * mesma de sempre. build() continua montando a árvore
 * inteira a partir de uma lista pronta (Expandir tudo e
 * compatibilidade), com todos os níveis marcados carregados.
 */
public final class FileNode {

    public final Models.FileEntry entry;
    public final File file;
    public final String name;
    public final String relativePath;
    public final boolean directory;
    public final boolean placeholder;
    /** Linha de aviso "carregando" de pasta ainda não lida. */
    public final boolean loadingPlaceholder;
    public int depth;
    public FileNode parent;
    /** Tamanho capturado na leitura do nível (fundo); -1 = ? */
    public long size = -1;
    public volatile boolean childrenLoaded;
    public volatile boolean loading;
    public volatile List<FileNode> children =
            Collections.emptyList();

    private FileNode(Models.FileEntry entry, File file, String name,
                     String relativePath, boolean directory,
                     boolean placeholder, boolean loadingPlaceholder) {
        this.entry = entry;
        this.file = file;
        this.name = name;
        this.relativePath = relativePath;
        this.directory = directory;
        this.placeholder = placeholder;
        this.loadingPlaceholder = loadingPlaceholder;
        if (entry != null) size = entry.size;
        if (!directory) childrenLoaded = true;
    }

    public boolean isRoot() {
        return relativePath.isEmpty();
    }

    /** Raiz ainda sem filhos: a primeira tela não espera scan. */
    public static FileNode root(File rootDir, String rootName) {
        FileNode root = new FileNode(null, rootDir, rootName, "",
                true, false, false);
        root.depth = 0;
        return root;
    }

    /**
     * Filtro único do Explorer, o mesmo que a lista recursiva
     * sempre usou: ocultos conforme a preferência e build/ da
     * raiz e de app/ fora. Nada além disso é escondido.
     */
    public static boolean skipped(String relativePath, String name,
                                  boolean showHidden) {
        if (!showHidden && name.startsWith(".")) return true;
        return relativePath.equals("build")
                || relativePath.equals("app/build");
    }

    static final Comparator<FileNode> ORDER =
            new Comparator<FileNode>() {
                @Override public int compare(FileNode a, FileNode b) {
                    if (a.directory != b.directory) {
                        return a.directory ? -1 : 1;
                    }
                    return a.name.compareToIgnoreCase(b.name);
                }
            };

    /**
     * Lê só este nível do disco. Chamar fora da thread da
     * tela; o resultado troca a lista de filhos de uma vez,
     * então a tela nunca vê nível pela metade. O tamanho de
     * cada arquivo é capturado aqui, no fundo — a linha na
     * tela não faz stat ao desenhar.
     */
    public void loadChildren(boolean showHidden) {
        if (!directory || childrenLoaded) return;
        List<FileNode> loaded = new ArrayList<FileNode>();
        File[] kids = file.listFiles();
        if (kids != null) {
            for (File kid : kids) {
                String kidName = kid.getName();
                String rel = relativePath.isEmpty()
                        ? kidName : relativePath + "/" + kidName;
                if (skipped(rel, kidName, showHidden)) continue;
                boolean dir = kid.isDirectory();
                FileNode node = new FileNode(null, kid, kidName,
                        rel, dir, false, false);
                node.depth = depth + 1;
                node.parent = this;
                node.size = dir ? 0 : kid.length();
                loaded.add(node);
            }
        }
        Collections.sort(loaded, ORDER);
        children = loaded;
        childrenLoaded = true;
        loading = false;
    }

    /** Monta a árvore inteira com a raiz do projeto no topo. */
    public static FileNode build(File rootDir, String rootName,
                                 List<Models.FileEntry> entries) {
        FileNode root = root(rootDir, rootName);
        Map<String, FileNode> byPath = new HashMap<String, FileNode>();
        byPath.put("", root);
        Map<String, List<FileNode>> kidsByPath =
                new HashMap<String, List<FileNode>>();
        if (entries != null) {
            for (Models.FileEntry entry : entries) {
                FileNode node = new FileNode(entry, entry.file,
                        entry.name(), entry.relativePath,
                        entry.directory, false, false);
                byPath.put(entry.relativePath, node);
            }
            for (Models.FileEntry entry : entries) {
                FileNode node = byPath.get(entry.relativePath);
                FileNode parent = byPath.get(
                        parentPath(entry.relativePath));
                if (parent == null) parent = root;
                node.parent = parent;
                List<FileNode> kids = kidsByPath.get(
                        parent.relativePath);
                if (kids == null) {
                    kids = new ArrayList<FileNode>();
                    kidsByPath.put(parent.relativePath, kids);
                }
                kids.add(node);
            }
        }
        for (Map.Entry<String, List<FileNode>> e
                : kidsByPath.entrySet()) {
            FileNode parent = byPath.get(e.getKey());
            if (parent != null) parent.children = e.getValue();
        }
        sortRecursively(root, 0);
        return root;
    }

    private static void sortRecursively(FileNode node, int depth) {
        node.depth = depth;
        node.childrenLoaded = true;
        node.loading = false;
        if (!node.children.isEmpty()) {
            List<FileNode> sorted =
                    new ArrayList<FileNode>(node.children);
            Collections.sort(sorted, ORDER);
            node.children = sorted;
        }
        for (FileNode child : node.children) {
            sortRecursively(child, depth + 1);
        }
    }

    /**
     * Linhas visíveis da árvore: a raiz, e os filhos de cada
     * pasta expandida. Pasta expandida ainda não lida ganha
     * linha de carregando; expandida e vazia, linha de aviso.
     */
    public void flatten(Set<String> expanded, List<FileNode> out) {
        out.add(this);
        if (!directory) return;
        if (!isRoot() && !expanded.contains(relativePath)) return;
        if (!childrenLoaded) {
            out.add(placeholderNode(true));
            return;
        }
        if (children.isEmpty()) {
            if (!isRoot()) out.add(placeholderNode(false));
            return;
        }
        for (FileNode child : children) {
            child.flatten(expanded, out);
        }
    }

    private FileNode placeholderNode(boolean loadingRow) {
        FileNode node = new FileNode(null, file, "",
                relativePath + (loadingRow ? "\n#loading" : "\n#empty"),
                false, true, loadingRow);
        node.depth = depth + 1;
        node.parent = this;
        return node;
    }

    /** Nó solto para resultado de pesquisa (sem árvore). */
    public static FileNode searchNode(Models.FileEntry entry) {
        FileNode node = new FileNode(entry, entry.file, entry.name(),
                entry.relativePath, entry.directory, false, false);
        int depth = 1;
        for (int i = 0; i < entry.relativePath.length(); i++) {
            if (entry.relativePath.charAt(i) == '/') depth++;
        }
        node.depth = depth;
        return node;
    }

    public FileNode find(String relativePath) {
        if (this.relativePath.equals(relativePath)) return this;
        for (FileNode child : children) {
            FileNode found = child.find(relativePath);
            if (found != null) return found;
        }
        return null;
    }

    /** Caminhos das pastas ancestrais de um caminho relativo. */
    public static List<String> ancestorsOf(String relativePath) {
        List<String> out = new ArrayList<String>();
        int slash = relativePath.indexOf('/');
        while (slash >= 0) {
            out.add(relativePath.substring(0, slash));
            slash = relativePath.indexOf('/', slash + 1);
        }
        return out;
    }

    public static String parentPath(String relativePath) {
        int slash = relativePath.lastIndexOf('/');
        return slash < 0 ? "" : relativePath.substring(0, slash);
    }

    /** Só conta o já carregado; total exato vem do índice. */
    public int countFiles() {
        int total = directory ? 0 : 1;
        for (FileNode child : children) total += child.countFiles();
        return total;
    }

    public int countDirs() {
        int total = directory && !isRoot() ? 1 : 0;
        for (FileNode child : children) total += child.countDirs();
        return total;
    }
}
