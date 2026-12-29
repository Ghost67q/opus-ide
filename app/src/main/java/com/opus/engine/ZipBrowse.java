package com.opus.engine;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/**
 * Zip somente leitura para navegar sem extrair.
 *
 * Indexa só os metadados das entradas (nome, tamanho),
 * com teto: zip com entrada demais lista até o teto e
 * avisa truncado, nunca trava nem estoura memória. Pasta
 * implícita (só existe como prefixo de arquivo) navega
 * igual à declarada. Prévia lê a entrada com teto de
 * bytes descomprimidos imposto na leitura — tamanho
 * declarado mentiroso e zip bomb param no teto, nada é
 * extraído para o disco. Caminho de entrada é só nome
 * para exibição/leitura: "../" é neutralizado na árvore
 * e nada aqui escreve arquivo.
 *
 * Zip aninhado abre dos bytes em memória (teto de quem
 * chama); indexar varre o fluxo com teto de bytes
 * descomprimidos varridos.
 */
public final class ZipBrowse implements Closeable {

    /** Teto de entradas indexadas/listadas. */
    public static final int MAX_ENTRIES = 20000;
    /** Teto da varredura ao indexar zip em memória. */
    public static final long MAX_SCAN_BYTES = 128L * 1024 * 1024;

    public static final class Entry {
        /** Caminho interno normalizado, sem "/" no fim. */
        public final String path;
        public final String name;
        public final boolean directory;
        /** Tamanho descomprimido, -1 se desconhecido. */
        public final long size;

        Entry(String path, boolean directory, long size) {
            this.path = path;
            int slash = path.lastIndexOf('/');
            this.name = slash < 0 ? path : path.substring(slash + 1);
            this.directory = directory;
            this.size = size;
        }
    }

    /** Leitura com teto: truncated = passou do teto. */
    public static final class Capped {
        public final byte[] bytes;
        public final boolean truncated;

        Capped(byte[] bytes, boolean truncated) {
            this.bytes = bytes;
            this.truncated = truncated;
        }
    }

    private final ZipFile zipFile;      // fonte arquivo
    private final byte[] memory;        // fonte memória
    private final Map<String, Entry> byPath =
            new HashMap<String, Entry>();
    private final Map<String, String> rawName =
            new HashMap<String, String>();
    private final Set<String> dirs = new HashSet<String>();
    private boolean truncated;

    private ZipBrowse(ZipFile zipFile, byte[] memory) {
        this.zipFile = zipFile;
        this.memory = memory;
    }

    /** Abre do disco. Zip corrompido lança IOException. */
    public static ZipBrowse open(File file) throws IOException {
        ZipFile zip = new ZipFile(file);
        ZipBrowse browse = new ZipBrowse(zip, null);
        try {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (!browse.index(entry.getName(),
                        entry.isDirectory(), entry.getSize())) {
                    break;
                }
            }
        } catch (RuntimeException e) {
            browse.close();
            throw new IOException(e.getMessage(), e);
        }
        return browse;
    }

    /**
     * Abre de bytes em memória (zip aninhado). Sem nenhuma
     * entrada legível, é corrompido: lança IOException.
     */
    public static ZipBrowse openBytes(byte[] bytes) throws IOException {
        if (bytes == null || bytes.length == 0) {
            throw new IOException("zip vazio");
        }
        ZipBrowse browse = new ZipBrowse(null, bytes);
        ZipInputStream in = new ZipInputStream(
                new ByteArrayInputStream(bytes));
        long scanned = 0;
        boolean any = false;
        try {
            ZipEntry entry;
            byte[] buffer = new byte[16384];
            while ((entry = in.getNextEntry()) != null) {
                any = true;
                boolean keep = browse.index(entry.getName(),
                        entry.isDirectory(), entry.getSize());
                // Varre o conteúdo para chegar na próxima
                // entrada, com teto: bomb para aqui.
                int n;
                while ((n = in.read(buffer)) != -1) {
                    scanned += n;
                    if (scanned > MAX_SCAN_BYTES) {
                        throw new IOException("zip grande demais");
                    }
                }
                if (!keep) break;
            }
        } finally {
            try { in.close(); } catch (IOException ignored) {}
        }
        // Zip vazio válido (só o registro final) lista vazio;
        // sem entrada e sem magic é corrompido.
        if (!any && !FileContent.hasZipMagic(bytes,
                Math.min(bytes.length, FileContent.HEAD_BYTES))) {
            throw new IOException("zip não reconhecido");
        }
        return browse;
    }

    /**
     * Registra uma entrada. Devolve false quando o teto
     * de entradas bateu (para de indexar, marca truncado).
     */
    private boolean index(String raw, boolean directory, long size) {
        String path = normalize(raw);
        if (path.isEmpty()) return true;
        if (byPath.size() >= MAX_ENTRIES) {
            truncated = true;
            return false;
        }
        // Ancestrais viram pastas navegáveis mesmo sem
        // entrada própria no zip.
        String parent = parentOf(path);
        while (!parent.isEmpty()) {
            dirs.add(parent);
            parent = parentOf(parent);
        }
        if (directory) {
            dirs.add(path);
            if (!byPath.containsKey(path)) {
                byPath.put(path, new Entry(path, true, -1));
            }
        } else if (!byPath.containsKey(path)) {
            byPath.put(path, new Entry(path, false, size));
            rawName.put(path, raw);
        }
        return true;
    }

    /** Filhos diretos de prefix ("" = raiz), pastas antes. */
    public List<Entry> children(String prefix) {
        Map<String, Entry> out = new HashMap<String, Entry>();
        String base = prefix == null ? "" : prefix;
        for (String dir : dirs) {
            if (parentOf(dir).equals(base)) {
                Entry known = byPath.get(dir);
                out.put(dir, known != null ? known
                        : new Entry(dir, true, -1));
            }
        }
        for (Entry entry : byPath.values()) {
            if (!entry.directory && parentOf(entry.path).equals(base)) {
                out.put(entry.path, entry);
            }
        }
        List<Entry> list = new ArrayList<Entry>(out.values());
        Collections.sort(list, new Comparator<Entry>() {
            @Override public int compare(Entry a, Entry b) {
                if (a.directory != b.directory) {
                    return a.directory ? -1 : 1;
                }
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return list;
    }

    public boolean truncated() { return truncated; }

    public int entryCount() { return byPath.size(); }

    /**
     * Lê uma entrada até maxBytes descomprimidos. Passou
     * do teto, devolve truncated sem carregar o resto.
     */
    public Capped readCapped(String path, long maxBytes)
            throws IOException {
        String raw = rawName.get(path);
        if (raw == null) throw new IOException("entrada sumiu");
        InputStream in = openEntry(raw);
        if (in == null) throw new IOException("entrada sumiu");
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[16384];
            long total = 0;
            int n;
            while ((n = in.read(buffer)) != -1) {
                if (total + n > maxBytes) {
                    // Devolve até o teto (serve de começo para
                    // classificar) e marca que passou dele.
                    int allowed = (int) (maxBytes - total);
                    if (allowed > 0) out.write(buffer, 0, allowed);
                    return new Capped(out.toByteArray(), true);
                }
                total += n;
                out.write(buffer, 0, n);
            }
            return new Capped(out.toByteArray(), false);
        } finally {
            try { in.close(); } catch (IOException ignored) {}
        }
    }

    private InputStream openEntry(String raw) throws IOException {
        if (zipFile != null) {
            ZipEntry entry = zipFile.getEntry(raw);
            return entry == null ? null
                    : zipFile.getInputStream(entry);
        }
        // Memória: revarre o fluxo até a entrada. O teto de
        // leitura de quem chama limita o que sai daqui; a
        // varredura até ela já foi limitada ao indexar.
        ZipInputStream in = new ZipInputStream(
                new ByteArrayInputStream(memory));
        ZipEntry entry;
        byte[] buffer = new byte[16384];
        long scanned = 0;
        while ((entry = in.getNextEntry()) != null) {
            if (raw.equals(entry.getName())) return in;
            int n;
            while ((n = in.read(buffer)) != -1) {
                scanned += n;
                if (scanned > MAX_SCAN_BYTES) {
                    try { in.close(); } catch (IOException ignored) {}
                    throw new IOException("zip grande demais");
                }
            }
        }
        try { in.close(); } catch (IOException ignored) {}
        return null;
    }

    @Override public void close() {
        if (zipFile != null) {
            try { zipFile.close(); } catch (IOException ignored) {}
        }
    }

    /**
     * Nome interno seguro para a árvore: barra invertida
     * vira "/", segmentos vazios, "." e ".." somem. É só
     * exibição — a leitura usa o nome original exato.
     */
    static String normalize(String raw) {
        if (raw == null) return "";
        String[] parts = raw.replace('\\', '/').split("/");
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty() || part.equals(".")
                    || part.equals("..")) {
                continue;
            }
            if (out.length() > 0) out.append('/');
            out.append(part);
        }
        return out.toString();
    }

    static String parentOf(String path) {
        int slash = path.lastIndexOf('/');
        return slash < 0 ? "" : path.substring(0, slash);
    }
}
