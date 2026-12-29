package com.opus.engine.buildgradler;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;


/** Pacote .deb (ar): extrai o data.tar de dentro. */
final class ArchiveDeb {

    private ArchiveDeb() {}

    static File extractDebData(File deb, File tools)
            throws Exception {
        tools.mkdirs();
        InputStream in = new BufferedInputStream(
                new FileInputStream(deb));
        try {
            byte[] magic = new byte[8];
            ArchiveIo.readFully(in, magic);
            byte[] header = new byte[60];
            while (ArchiveIo.readFully(in, header)) {
                String name = new String(header, 0, 16,
                        "UTF-8").trim();
                long size = Long.parseLong(new String(
                        header, 48, 10, "UTF-8").trim());
                if (name.startsWith("data.tar")) {
                    File out = new File(tools,
                            "jdk-data.tar.xz");
                    FileOutputStream output =
                            new FileOutputStream(out);
                    try {
                        ArchiveIo.copyBytes(in, output, size);
                    } finally {
                        output.close();
                    }
                    return out;
                }
                ArchiveIo.skipFully(in, size + (size % 2));
            }
        } finally {
            in.close();
        }
        throw new IllegalStateException(
                "data.tar nao achado no .deb");
    }
}
