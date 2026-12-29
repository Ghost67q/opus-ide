package com.opus.engine;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * O que um arquivo é pelo conteúdo, não só pelo nome.
 *
 * A extensão sozinha escondia arquivo de texto de verdade
 * (.lua, sem extensão, gradlew) e deixava binário com nome
 * de texto abrir no editor. Aqui quem decide é o começo do
 * arquivo: magic conhecido (zip, imagem, ELF, dex, PDF...)
 * nunca vira texto; o resto só é texto se for UTF-8 válido
 * sem NUL nem controle em excesso. Nome só desempata o que
 * o conteúdo não prova: .zip/.png com binário desconhecido
 * tenta abrir como zip/imagem (e falha com aviso se estiver
 * corrompido), e texto dentro de .png abre como texto.
 *
 * Java puro, sem Android: quem chama lê fora da UI thread.
 */
public final class FileContent {

    public enum Kind { TEXT, IMAGE, SVG, ZIP, BINARY }

    /** Bytes do começo lidos para decidir. */
    public static final int HEAD_BYTES = 8192;
    /** Teto do editor (EditorScreen carrega até aqui). */
    public static final long MAX_TEXT_BYTES = 16L * 1024 * 1024;
    /** Teto para decodificar imagem (arquivo ou entrada). */
    public static final long MAX_IMAGE_BYTES = 12L * 1024 * 1024;
    /** Teto para renderizar SVG. */
    public static final long MAX_SVG_BYTES = 4L * 1024 * 1024;

    private FileContent() {}

    /** Classifica lendo só o começo do arquivo. */
    public static Kind kindOf(File file) {
        if (file == null || !file.isFile()) return Kind.BINARY;
        byte[] head = new byte[HEAD_BYTES];
        int read = 0;
        InputStream in = null;
        try {
            in = new FileInputStream(file);
            while (read < head.length) {
                int n = in.read(head, read, head.length - read);
                if (n < 0) break;
                read += n;
            }
        } catch (IOException e) {
            return Kind.BINARY;
        } finally {
            if (in != null) {
                try { in.close(); } catch (IOException ignored) {}
            }
        }
        return kindOfBytes(file.getName(), head, read, file.length());
    }

    /**
     * Classifica a partir do começo já lido (entrada de zip
     * usa o mesmo caminho). totalSize é o tamanho inteiro,
     * para o BMP conferir o campo de tamanho do cabeçalho.
     */
    public static Kind kindOfBytes(String name, byte[] head,
                                   int length, long totalSize) {
        if (head == null) length = 0;
        if (length > head.length) length = head.length;
        String lower = name == null ? ""
                : name.toLowerCase(Locale.US);
        if (length == 0) {
            // Vazio é texto editável, menos onde o nome promete
            // estrutura: zip/imagem vazios estão corrompidos.
            if (isZipName(lower)) return Kind.ZIP;
            if (isImageName(lower)) return Kind.IMAGE;
            return Kind.TEXT;
        }
        if (hasZipMagic(head, length)) return Kind.ZIP;
        if (hasImageMagic(head, length, totalSize)) return Kind.IMAGE;
        if (hasBinaryMagic(head, length)) return Kind.BINARY;
        if (looksLikeText(head, length)) {
            return isSvgText(head, length) ? Kind.SVG : Kind.TEXT;
        }
        // Binário sem magic conhecido: o nome desempata para
        // a tentativa certa falhar com aviso, não em silêncio.
        if (isZipName(lower)) return Kind.ZIP;
        if (isImageName(lower)) return Kind.IMAGE;
        return Kind.BINARY;
    }

    public static boolean isZipName(String lowerName) {
        return lowerName.endsWith(".zip")
                || lowerName.endsWith(".jar")
                || lowerName.endsWith(".aar");
    }

    public static boolean isImageName(String lowerName) {
        return lowerName.endsWith(".png")
                || lowerName.endsWith(".jpg")
                || lowerName.endsWith(".jpeg")
                || lowerName.endsWith(".gif")
                || lowerName.endsWith(".webp")
                || lowerName.endsWith(".bmp");
    }

    public static boolean hasZipMagic(byte[] b, int length) {
        // PK\x03\x04 entrada, PK\x05\x06 zip vazio,
        // PK\x07\x08 zip dividido.
        return length >= 4 && b[0] == 'P' && b[1] == 'K'
                && ((b[2] == 3 && b[3] == 4)
                        || (b[2] == 5 && b[3] == 6)
                        || (b[2] == 7 && b[3] == 8));
    }

    public static boolean hasImageMagic(byte[] b, int length,
                                        long totalSize) {
        if (startsWith(b, length,
                new int[]{0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A})) {
            return true;
        }
        if (length >= 3 && (b[0] & 0xFF) == 0xFF
                && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return true; // JPEG
        }
        if (startsWithAscii(b, length, "GIF87a")
                || startsWithAscii(b, length, "GIF89a")) {
            return true;
        }
        if (length >= 12 && startsWithAscii(b, length, "RIFF")
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B'
                && b[11] == 'P') {
            return true; // WebP
        }
        // BMP: "BM" sozinho é texto comum; exige o tamanho
        // do cabeçalho batendo com o arquivo e DIB plausível.
        if (length >= 18 && b[0] == 'B' && b[1] == 'M'
                && b[6] == 0 && b[7] == 0 && b[8] == 0 && b[9] == 0) {
            long declared = u32le(b, 2);
            long dib = u32le(b, 14);
            if ((declared == totalSize || declared == 0)
                    && dib >= 12 && dib <= 1024) {
                return true;
            }
        }
        return false;
    }

    /** Magic binário conhecido: nunca abre como texto. */
    public static boolean hasBinaryMagic(byte[] b, int length) {
        if (startsWith(b, length, new int[]{0x7F, 'E', 'L', 'F'})) {
            return true;
        }
        if (startsWithAscii(b, length, "dex\n")
                || startsWithAscii(b, length, "dey\n")) {
            return true;
        }
        if (startsWithAscii(b, length, "%PDF-")) return true;
        if (startsWith(b, length,
                new int[]{0xCA, 0xFE, 0xBA, 0xBE})) {
            return true; // .class / Mach-O universal
        }
        if (startsWith(b, length, new int[]{0x1F, 0x8B})) {
            return true; // gzip
        }
        if (startsWith(b, length,
                new int[]{0xFD, '7', 'z', 'X', 'Z', 0x00})) {
            return true; // xz
        }
        if (startsWith(b, length,
                new int[]{'7', 'z', 0xBC, 0xAF, 0x27, 0x1C})) {
            return true; // 7z
        }
        if (startsWithAscii(b, length, "Rar!")) return true;
        if (startsWith(b, length, new int[]{0x00, 'a', 's', 'm'})) {
            return true; // wasm
        }
        if (startsWithAscii(b, length, "SQLite format 3")) {
            return true;
        }
        if (startsWith(b, length,
                new int[]{0xFE, 0xED, 0xFA, 0xCE})
                || startsWith(b, length,
                        new int[]{0xFE, 0xED, 0xFA, 0xCF})
                || startsWith(b, length,
                        new int[]{0xCE, 0xFA, 0xED, 0xFE})
                || startsWith(b, length,
                        new int[]{0xCF, 0xFA, 0xED, 0xFE})) {
            return true; // Mach-O
        }
        if (startsWithAscii(b, length, "!<arch>")) return true;
        return false;
    }

    /**
     * Texto de verdade: sem NUL, controle só o de texto
     * (pouco escape de log passa), UTF-8 válido. Era o
     * critério do SandboxFilesBrowser, agora compartilhado.
     */
    public static boolean looksLikeText(byte[] bytes, int length) {
        if (length == 0) return true;
        int controls = 0;
        for (int i = 0; i < length; i++) {
            int b = bytes[i] & 0xFF;
            if (b == 0) return false;
            if ((b < 0x20 && b != '\n' && b != '\r' && b != '\t'
                    && b != '\f') || b == 0x7F) {
                controls++;
            }
        }
        if (controls > Math.max(4, length / 50)) return false;
        // A leitura pode cortar um caractere no fim do
        // bloco: tenta aparando até 3 bytes.
        for (int trim = 0; trim <= 3 && length - trim > 0; trim++) {
            if (validUtf8(bytes, length - trim)) return true;
        }
        return false;
    }

    public static boolean validUtf8(byte[] bytes, int length) {
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            decoder.decode(ByteBuffer.wrap(bytes, 0, length));
            return true;
        } catch (CharacterCodingException e) {
            return false;
        }
    }

    /**
     * SVG é texto com <svg de verdade depois de BOM,
     * declaração XML, doctype e comentários. HTML com svg
     * inline no meio não vira imagem: abre no editor.
     */
    public static boolean isSvgText(byte[] bytes, int length) {
        String head = new String(bytes, 0, length,
                StandardCharsets.UTF_8);
        int i = 0;
        if (head.startsWith("\uFEFF")) i = 1;
        while (true) {
            while (i < head.length()
                    && Character.isWhitespace(head.charAt(i))) i++;
            if (head.startsWith("<?", i)) {
                int end = head.indexOf("?>", i);
                if (end < 0) return false;
                i = end + 2;
            } else if (head.startsWith("<!--", i)) {
                int end = head.indexOf("-->", i);
                if (end < 0) return false;
                i = end + 3;
            } else if (head.regionMatches(true, i, "<!DOCTYPE", 0, 9)) {
                int end = head.indexOf('>', i);
                if (end < 0) return false;
                i = end + 1;
            } else {
                break;
            }
        }
        if (!head.regionMatches(true, i, "<svg", 0, 4)) return false;
        int after = i + 4;
        return after >= head.length()
                || Character.isWhitespace(head.charAt(after))
                || head.charAt(after) == '>'
                || head.charAt(after) == '/';
    }

    private static boolean startsWith(byte[] b, int length,
                                      int[] magic) {
        if (length < magic.length) return false;
        for (int i = 0; i < magic.length; i++) {
            if ((b[i] & 0xFF) != magic[i]) return false;
        }
        return true;
    }

    private static boolean startsWithAscii(byte[] b, int length,
                                           String magic) {
        if (length < magic.length()) return false;
        for (int i = 0; i < magic.length(); i++) {
            if (b[i] != (byte) magic.charAt(i)) return false;
        }
        return true;
    }

    private static long u32le(byte[] b, int offset) {
        return (b[offset] & 0xFFL)
                | ((b[offset + 1] & 0xFFL) << 8)
                | ((b[offset + 2] & 0xFFL) << 16)
                | ((b[offset + 3] & 0xFFL) << 24);
    }
}
