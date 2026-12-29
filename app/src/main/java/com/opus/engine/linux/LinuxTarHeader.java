package com.opus.engine.linux;

import com.opus.engine.EngineTexts;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Cabecalho tar: pax (path/linkpath/size), checksum,
 * numero octal e base-256, leitura/pulo/copia dos dados
 * de cada entrada com padding de 512.
 */
final class LinuxTarHeader {

    private LinuxTarHeader() {}

    static String[] parsePax(String text) {
        String[] out = new String[3];
        int i = 0;
        while (i < text.length()) {
            int space = text.indexOf(' ', i);
            if (space < 0) break;
            int length;
            try {
                length = Integer.parseInt(
                        text.substring(i, space));
            } catch (NumberFormatException e) {
                break;
            }
            if (length <= 0 || i + length > text.length()) break;
            String record = text.substring(space + 1, i + length);
            int eq = record.indexOf('=');
            if (eq > 0) {
                String key = record.substring(0, eq);
                String value = record.substring(eq + 1)
                        .replace("\n", "");
                if ("path".equals(key)) out[0] = value;
                else if ("linkpath".equals(key)) out[1] = value;
                else if ("size".equals(key)) out[2] = value;
            }
            i += length;
        }
        return out;
    }

    static String stripNul(String text) {
        int nul = text.indexOf('\0');
        return (nul >= 0 ? text.substring(0, nul) : text).trim();
    }

    static void verifyChecksum(byte[] header)
            throws IOException {
        long stored = tarNumber(header, 148, 8);
        long unsigned = 0;
        long signed = 0;
        for (int i = 0; i < 512; i++) {
            int b = (i >= 148 && i < 156) ? ' ' : header[i] & 0xff;
            unsigned += b;
            signed += (byte) b;
        }
        if (stored != unsigned && stored != signed) {
            throw new IOException(EngineTexts.t(
                    "s_linux_extract_failed",
                    "Não consegui extrair o Linux: {0}",
                    "checksum do tar"));
        }
    }

    static long tarNumber(byte[] data, int offset, int length) {
        if ((data[offset] & 0x80) != 0) {
            // Base-256 (GNU) pra valores grandes.
            long value = data[offset] & 0x7f;
            for (int i = offset + 1; i < offset + length; i++) {
                value = (value << 8) | (data[i] & 0xffL);
            }
            return value;
        }
        long value = 0;
        for (int i = offset; i < offset + length; i++) {
            if (data[i] >= '0' && data[i] <= '7') {
                value = value * 8 + (data[i] - '0');
            }
        }
        return value;
    }

    static String tarString(byte[] data, int offset,
            int length) throws IOException {
        int end = offset;
        while (end < offset + length && data[end] != 0) end++;
        return new String(data, offset, end - offset, "UTF-8");
    }

    static byte[] readEntryData(InputStream in, long size)
            throws IOException {
        if (size > 16L * 1024 * 1024) {
            throw new IOException(EngineTexts.t(
                    "s_linux_extract_failed",
                    "Não consegui extrair o Linux: {0}",
                    "cabecalho longo demais"));
        }
        byte[] data = new byte[(int) size];
        int offset = 0;
        while (offset < data.length) {
            int read = in.read(data, offset, data.length - offset);
            if (read < 0) break;
            offset += read;
        }
        skipFully(in, padded(size) - size);
        return data;
    }

    static long padded(long size) {
        return (size + 511) / 512 * 512;
    }

    static boolean readFully(InputStream in, byte[] data)
            throws IOException {
        int offset = 0;
        while (offset < data.length) {
            int read = in.read(data, offset, data.length - offset);
            if (read < 0) return offset > 0;
            offset += read;
        }
        return true;
    }

    static void skipFully(InputStream in, long count)
            throws IOException {
        long remaining = count;
        byte[] buffer = new byte[8192];
        while (remaining > 0) {
            int read = in.read(buffer, 0,
                    (int) Math.min(buffer.length, remaining));
            if (read < 0) return;
            remaining -= read;
        }
    }

    static void copyBytes(InputStream in, OutputStream out,
            long count) throws IOException {
        long remaining = count;
        byte[] buffer = new byte[65536];
        while (remaining > 0) {
            int read = in.read(buffer, 0,
                    (int) Math.min(buffer.length, remaining));
            if (read < 0) {
                throw new IOException(EngineTexts.t(
                        "s_linux_extract_failed",
                        "Não consegui extrair o Linux: {0}",
                        "tar truncado"));
            }
            out.write(buffer, 0, read);
            remaining -= read;
        }
    }
}
