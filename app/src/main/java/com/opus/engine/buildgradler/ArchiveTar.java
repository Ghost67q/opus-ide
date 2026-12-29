package com.opus.engine.buildgradler;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;


/**
 * Tar (ustar + nome longo GNU/pax): extrai so o que o
 * mapper aceitar, no destino dele. O caminho padrao
 * (untar) nao deixa entrada escapar da pasta alvo.
 */
final class ArchiveTar {

    private ArchiveTar() {}

    static void untar(InputStream in, final File target)
            throws Exception {
        target.mkdirs();
        untarMapped(in, new GradleArchive.TarMapper() {
            @Override
            public File map(String name) {
                return ArchiveIo.inside(target, name);
            }
        });
    }

    static void untarMapped(InputStream in,
            GradleArchive.TarMapper mapper) throws Exception {
        byte[] header = new byte[512];
        String longName = null;
        try {
            while (ArchiveIo.readFully(in, header)) {
                if (header[0] == 0) break;
                String name = tarString(header, 0, 100);
                String prefix = tarString(header, 345, 155);
                if (!prefix.isEmpty()) {
                    name = prefix + "/" + name;
                }
                long size = tarOctal(header, 124, 12);
                char type = (char) header[156];
                // Nome longo GNU (L) ou pax (x): vale pra
                // proxima entrada.
                if (type == 'L' || type == 'x') {
                    byte[] data = new byte[(int) size];
                    ArchiveIo.readFully(in, data);
                    ArchiveIo.skipFully(in,
                            padded(size) - size);
                    String text = new String(data, "UTF-8");
                    if (type == 'L') {
                        longName = text.replace("\0", "");
                    } else {
                        int at = text.indexOf("path=");
                        if (at >= 0) {
                            int end = text.indexOf('\n', at);
                            longName = text.substring(at + 5,
                                    end > at ? end
                                            : text.length());
                        }
                    }
                    continue;
                }
                if (longName != null) {
                    name = longName;
                    longName = null;
                }
                File out = mapper.map(name);
                if (out == null) {
                    ArchiveIo.skipFully(in, padded(size));
                } else if (type == '5') {
                    out.mkdirs();
                    ArchiveIo.skipFully(in, padded(size));
                } else if (type == '2') {
                    String link = tarString(header, 157, 100);
                    ArchiveIo.mkdirsParent(out);
                    try {
                        android.system.Os.symlink(link,
                                out.getAbsolutePath());
                    } catch (Exception ignored) {
                    }
                    ArchiveIo.skipFully(in, padded(size));
                } else if (type == '0' || type == 0) {
                    ArchiveIo.mkdirsParent(out);
                    FileOutputStream output =
                            new FileOutputStream(out);
                    try {
                        ArchiveIo.copyBytes(in, output, size);
                    } finally {
                        output.close();
                    }
                    ArchiveIo.skipFully(in,
                            padded(size) - size);
                } else {
                    ArchiveIo.skipFully(in, padded(size));
                }
            }
        } finally {
            in.close();
        }
    }

    static long padded(long size) {
        return (size + 511) / 512 * 512;
    }

    static String tarString(byte[] data, int offset,
            int length) throws Exception {
        int end = offset;
        while (end < offset + length && data[end] != 0) {
            end++;
        }
        return new String(data, offset, end - offset,
                "UTF-8");
    }

    static long tarOctal(byte[] data, int offset,
            int length) {
        long value = 0;
        for (int i = offset; i < offset + length; i++) {
            if (data[i] >= '0' && data[i] <= '7') {
                value = value * 8 + (data[i] - '0');
            }
        }
        return value;
    }
}
