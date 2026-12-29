package com.opus.engine.buildgradler;

import com.opus.engine.BuildEngine;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.HashMap;
import java.util.Map;

/**
 * Pacotes do repositorio oficial do Termux resolvidos
 * pelo indice (Packages), nunca por URL com versao
 * pinada: o pool e rolante, a versao antiga sai do
 * repositorio e o download pinado morre em HTTP 404
 * (libngtcp2 1.27.0 -> 1.27.1, ncurses ganhou -1).
 * Quem chama pede pelo nome do pacote (git, openjdk-21,
 * libngtcp2...); versao, caminho, tamanho e SHA-256 vem
 * do indice aarch64, que ja lista tambem os pacotes
 * arch all (ca-certificates-java).
 *
 * Tolerancia a deriva: download que falha (404 da
 * versao que saiu, checksum que nao bate) re-resolve
 * pelo indice recem-baixado e tenta de novo uma vez,
 * com o fallback nomeado no log. Esgotou, erro curto
 * com o nome da peca. O .deb baixado fica em
 * deb-cache/<pacote>.deb validado por tamanho+SHA-256
 * do indice: preparacao que falhou no meio retoma sem
 * baixar de novo o que ja veio inteiro, e quem instala
 * limpa o cache do conjunto ao concluir.
 */
final class TermuxPackages {

    private TermuxPackages() {}

    private static final String BASE =
            "https://packages.termux.dev/apt/termux-main/";
    private static final String INDEX_URL = BASE
            + "dists/stable/main/binary-aarch64/Packages";
    private static final long INDEX_TTL_MS =
            24L * 60 * 60 * 1000;

    /** Entrada do indice: o que baixar e como conferir. */
    static final class Entry {
        String name;
        String version;
        String filename;
        long size;
        String sha256;
    }

    /** .deb pronto no cache + versao resolvida. */
    static final class Deb {
        File file;
        String version;
    }

    // Indice parseado em memoria: a preparacao resolve
    // dezenas de pacotes e nao reparseia 1,9 MB por peca.
    private static String parsedPath;
    private static long parsedStamp;
    private static long parsedLength;
    private static Map<String, Entry> parsedIndex;

    /**
     * Baixa (ou reusa do cache validado) o .deb do pacote.
     * display/role nomeiam a peca no progresso, com a
     * versao resolvida e o tamanho real do indice:
     * "libngtcp2 1.27.1 (biblioteca do git) - 175 KB".
     */
    static Deb downloadDeb(File tools, String name,
            String display, String role,
            BuildEngine.Listener log) throws Exception {
        Entry entry = resolve(tools, name, log, false);
        File deb = new File(tools,
                "deb-cache/" + name + ".deb");
        for (int attempt = 0; attempt < 2; attempt++) {
            if (validDeb(deb, entry)) {
                log.onLog("  \u2713 " + label(display, role, entry)
                        + " (cache)");
                Deb out = new Deb();
                out.file = deb;
                out.version = entry.version;
                return out;
            }
            try {
                deb.getParentFile().mkdirs();
                GradleArchive.download(
                        BASE + encodePath(entry.filename), deb,
                        label(display, role, entry), log);
                if (!validDeb(deb, entry)) {
                    deb.delete();
                    throw new IllegalStateException(name
                            + " baixou mas nao conferiu"
                            + " (tamanho/checksum do indice)");
                }
                Deb out = new Deb();
                out.file = deb;
                out.version = entry.version;
                return out;
            } catch (Exception e) {
                if (attempt == 1) {
                    throw new IllegalStateException(
                            "download de " + name + " falhou ("
                            + ToolchainFiles.shortReason(e)
                            + ") mesmo resolvendo pelo indice"
                            + " Termux; tente de novo, o que ja"
                            + " baixou fica em cache");
                }
                // Deriva de versao ou falha transitoria: o
                // indice em cache pode estar velho, entao o
                // fallback e resolver de novo pelo indice
                // recem-baixado antes de repetir.
                log.onLog("  " + name + ": "
                        + ToolchainFiles.shortReason(e)
                        + "; resolvendo de novo pelo indice"
                        + " Termux");
                entry = resolve(tools, name, log, true);
            }
        }
        throw new IllegalStateException(
                "download de " + name + " falhou");
    }

    /** Remove do cache os .deb do conjunto ja instalado. */
    static void clearDebCache(File tools, String... names) {
        for (String name : names) {
            new File(tools, "deb-cache/" + name + ".deb")
                    .delete();
        }
    }

    private static String label(String display, String role,
            Entry entry) {
        return display + " " + entry.version + " (" + role + ")"
                + (entry.size > 0
                        ? " \u00b7 " + GradleArchive.humanSize(
                                entry.size)
                        : "");
    }

    /** Presenca validada: tamanho e SHA-256 do indice. */
    private static boolean validDeb(File deb, Entry entry)
            throws Exception {
        if (!deb.isFile() || deb.length() == 0) return false;
        if (entry.size > 0 && deb.length() != entry.size) {
            return false;
        }
        if (entry.sha256 != null && !entry.sha256.isEmpty()) {
            return entry.sha256.equalsIgnoreCase(sha256Hex(deb));
        }
        return true;
    }

    private static String sha256Hex(File file) throws Exception {
        java.security.MessageDigest digest =
                java.security.MessageDigest.getInstance("SHA-256");
        InputStream in = new BufferedInputStream(
                new FileInputStream(file));
        byte[] buffer = new byte[65536];
        int read;
        while ((read = in.read(buffer)) > 0) {
            digest.update(buffer, 0, read);
        }
        in.close();
        StringBuilder out = new StringBuilder();
        for (byte b : digest.digest()) {
            out.append(String.format("%02x", b & 0xff));
        }
        return out.toString();
    }

    /**
     * Entrada atual do pacote. Ausente no indice em cache
     * pode ser cache velho: atualiza uma vez antes de
     * declarar que o pacote nao existe.
     */
    private static Entry resolve(File tools, String name,
            BuildEngine.Listener log, boolean forceFresh)
            throws Exception {
        Entry entry = index(tools, log, forceFresh).get(name);
        if (entry == null && !forceFresh) {
            entry = index(tools, log, true).get(name);
        }
        if (entry == null) {
            throw new IllegalStateException("pacote " + name
                    + " nao esta no indice Termux");
        }
        return entry;
    }

    /**
     * Indice com cache de 24h nas ferramentas. Cache
     * vencido sem rede continua valendo (melhor que
     * falhar); sem cache e sem rede, erro nomeado.
     */
    private static Map<String, Entry> index(File tools,
            BuildEngine.Listener log, boolean forceFresh)
            throws Exception {
        File cache = new File(tools, "termux-Packages");
        long age = System.currentTimeMillis()
                - cache.lastModified();
        boolean usable = cache.isFile()
                && cache.length() > 10000;
        if (!forceFresh && usable && age >= 0
                && age < INDEX_TTL_MS) {
            return parseCached(cache);
        }
        try {
            File tmp = new File(tools, "termux-Packages.new");
            GradleArchive.download(INDEX_URL, tmp,
                    "indice de pacotes Termux", log);
            Map<String, Entry> parsed = parse(tmp);
            if (parsed.size() < 100) {
                tmp.delete();
                throw new IllegalStateException(
                        "indice Termux invalido");
            }
            cache.delete();
            if (!tmp.renameTo(cache)) tmp.delete();
            remember(cache, parsed);
            return parsed;
        } catch (Exception e) {
            if (usable) {
                log.onLog("  indice Termux: sem rede,"
                        + " usando cache");
                return parseCached(cache);
            }
            throw new IllegalStateException(
                    "indice de pacotes Termux nao baixou ("
                    + ToolchainFiles.shortReason(e)
                    + "); tente de novo");
        }
    }

    private static Map<String, Entry> parseCached(File cache)
            throws Exception {
        if (parsedIndex != null
                && cache.getAbsolutePath().equals(parsedPath)
                && cache.lastModified() == parsedStamp
                && cache.length() == parsedLength) {
            return parsedIndex;
        }
        Map<String, Entry> parsed = parse(cache);
        remember(cache, parsed);
        return parsed;
    }

    private static void remember(File cache,
            Map<String, Entry> parsed) {
        parsedPath = cache.getAbsolutePath();
        parsedStamp = cache.lastModified();
        parsedLength = cache.length();
        parsedIndex = parsed;
    }

    /** Stanzas do Packages: Package/Version/Filename/... */
    private static Map<String, Entry> parse(File file)
            throws Exception {
        Map<String, Entry> out = new HashMap<String, Entry>();
        BufferedReader reader = new BufferedReader(
                new InputStreamReader(
                        new FileInputStream(file), "UTF-8"));
        Entry current = null;
        String line;
        while ((line = reader.readLine()) != null) {
            if (line.isEmpty()) {
                if (current != null && current.name != null
                        && current.filename != null) {
                    out.put(current.name, current);
                }
                current = null;
                continue;
            }
            if (line.startsWith(" ")) continue;
            int cut = line.indexOf(": ");
            if (cut <= 0) continue;
            String key = line.substring(0, cut);
            String value = line.substring(cut + 2).trim();
            if (current == null) current = new Entry();
            if ("Package".equals(key)) current.name = value;
            else if ("Version".equals(key)) {
                current.version = value;
            } else if ("Filename".equals(key)) {
                current.filename = value;
            } else if ("Size".equals(key)) {
                try {
                    current.size = Long.parseLong(value);
                } catch (NumberFormatException ignored) {}
            } else if ("SHA256".equals(key)) {
                current.sha256 = value;
            }
        }
        reader.close();
        if (current != null && current.name != null
                && current.filename != null) {
            out.put(current.name, current);
        }
        return out;
    }

    /**
     * Caminho do indice pronto pra URL: o Filename traz a
     * versao crua com ':' de epoch (openssl_1:4.1.1), que
     * no pool so responde codificado (%3A); '+' de
     * libc++/ncurses e literal no caminho.
     */
    static String encodePath(String path) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            boolean keep = (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '/' || c == '.' || c == '-'
                    || c == '_' || c == '+' || c == '~';
            if (keep) {
                out.append(c);
            } else {
                out.append('%');
                out.append(String.format("%02X", (int) c));
            }
        }
        return out.toString();
    }
}
