package com.opus.engine.sandbox;

import com.opus.engine.EngineTexts;
import com.opus.engine.Files;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Zip de recursos do guest (assets/res/arsc
 * armazenados) para o AssetManager da sessao.
 */
final class SandboxPackageResources {

    final SandboxPackage pkg;

    SandboxPackageResources(SandboxPackage pkg) {
        this.pkg = pkg;
    }

    /**
     * Pacote de recursos da estrutura extraída (resources.arsc +
     * res/ + assets/ + manifest) num zip legível pelo
     * AssetManager — o Android não lê recursos de uma pasta solta.
     */
    public File resourcesZip() throws Exception {
        File zipFile = new File(pkg.root, "resources.zip");
        // Cache antigo pode ter o arsc DEFLATED: só reaproveita
        // se ele já estiver STORED, senão regera o zip.
        if (zipFile.isFile() && pkg.fromCache && arscStored(zipFile)) {
            return zipFile;
        }
        SandboxCountingOutputStream counter = new SandboxCountingOutputStream(
                new FileOutputStream(zipFile));
        java.util.zip.ZipOutputStream out = new java.util.zip.ZipOutputStream(
                counter);
        try {
            if (pkg.arscFile != null) {
                addStoredToZip(out, counter, pkg.arscFile, "resources.arsc");
            }
            if (pkg.manifestFile != null) {
                addToZip(out, pkg.manifestFile, "AndroidManifest.xml");
            }
            addDirToZip(out, pkg.resDir, "res");
            addDirToZip(out, pkg.assetsDir, "assets");
        } finally {
            out.close();
        }
        return zipFile;
    }

    boolean arscStored(File zipFile) {
        if (pkg.arscFile == null) return true;
        ZipFile zip = null;
        try {
            zip = new ZipFile(zipFile);
            ZipEntry entry = zip.getEntry("resources.arsc");
            return entry != null
                    && entry.getMethod() == ZipEntry.STORED;
        } catch (Exception e) {
            return false;
        } finally {
            if (zip != null) {
                try { zip.close(); } catch (Exception ignored) {}
            }
        }
    }

    /**
     * resources.arsc entra STORED e alinhado a 4 bytes, como no
     * APK: o AssetManager mapeia a tabela de recursos (mmap) e
     * entrada comprimida não é mapeável — risco real de a tabela
     * não abrir ou cair em caminho lento. O resto (res/, assets/,
     * manifest) é lido por stream e continua DEFLATED.
     */
    void addStoredToZip(java.util.zip.ZipOutputStream out,
                                SandboxCountingOutputStream counter, File file,
                                String name) throws Exception {
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        java.io.FileInputStream in = new java.io.FileInputStream(file);
        try {
            byte[] buffer = new byte[16384];
            int read;
            while ((read = in.read(buffer)) > 0) {
                crc.update(buffer, 0, read);
            }
        } finally {
            in.close();
        }
        java.util.zip.ZipEntry entry = new java.util.zip.ZipEntry(name);
        entry.setMethod(java.util.zip.ZipEntry.STORED);
        entry.setSize(file.length());
        entry.setCompressedSize(file.length());
        entry.setCrc(crc.getValue());
        // Alinha o início dos dados a 4 bytes com padding no
        // campo extra do cabeçalho local (30 + nome + extra).
        long header = counter.count + 30
                + name.getBytes("UTF-8").length;
        int pad = (int) ((4 - (header % 4)) % 4);
        if (pad > 0) {
            int extraLen = pad + 4;
            byte[] extra = new byte[extraLen];
            extra[0] = (byte) 0xFF;
            extra[1] = (byte) 0xFF;
            extra[2] = (byte) (extraLen - 4);
            entry.setExtra(extra);
        }
        out.putNextEntry(entry);
        in = new java.io.FileInputStream(file);
        try {
            byte[] buffer = new byte[16384];
            int read;
            while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
        } finally {
            in.close();
        }
        out.closeEntry();
    }

/** Conta os bytes escritos para alinhar a entrada STORED. */
final class SandboxCountingOutputStream
        extends java.io.FilterOutputStream {
    long count;

    SandboxCountingOutputStream(java.io.OutputStream out) { super(out); }

    @Override public void write(int b) throws java.io.IOException {
        out.write(b);
        count++;
    }

    @Override public void write(byte[] b, int off, int len)
            throws java.io.IOException {
        out.write(b, off, len);
        count += len;
    }
}

    void addDirToZip(java.util.zip.ZipOutputStream out, File dir,
                             String prefix) throws Exception {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            String name = prefix + "/" + child.getName();
            if (child.isDirectory()) addDirToZip(out, child, name);
            else addToZip(out, child, name);
        }
    }

    void addToZip(java.util.zip.ZipOutputStream out, File file,
                          String name) throws Exception {
        out.putNextEntry(new java.util.zip.ZipEntry(name));
        java.io.FileInputStream in = new java.io.FileInputStream(file);
        try {
            byte[] buffer = new byte[16384];
            int read;
            while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
        } finally {
            in.close();
        }
        out.closeEntry();
    }
}
