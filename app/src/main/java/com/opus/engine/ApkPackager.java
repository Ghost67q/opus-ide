package com.opus.engine;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Empacota o APK final em Java: base.apk (aapt2) + classes*.dex +
 * libs nativas do projeto, ja com zipalign.
 *
 * Streaming de ponta a ponta: nenhuma entrada nem o APK inteiro
 * ficam na memoria (projeto enorme estourava o heap com as tres
 * copias: dados, comprimido e buffer final). Cada entrada e lida
 * duas vezes da fonte: CRC/tamanhos, depois escrita.
 *
 * Entradas sem compressao (resources.arsc, .so) sao alinhadas:
 * 4 bytes no geral e 4096 bytes para .so, como o zipalign -p faz.
 */
public final class ApkPackager {

    static List<File> nativeLibs(File dir) {
        List<File> out = new ArrayList<File>();
        for (File f : Files.listRecursive(dir, "")) {
            if (f.getName().matches(".*\\.so(\\.\\d+)*$")) out.add(f);
        }
        return out;
    }

    private static final class Entry {
        String name;
        File file;          // fonte em arquivo
        File zipSource;     // fonte dentro de um zip/jar
        String zipEntry;
        byte[] data;        // fonte em memoria (services)
        boolean stored;
        int alignment;
        long crc;
        long size;
        long compressedSize;
        long localOffset;

        InputStream open() throws IOException {
            if (data != null) {
                return new java.io.ByteArrayInputStream(data);
            }
            if (file != null) return new FileInputStream(file);
            ZipFile zip = new ZipFile(zipSource);
            ZipEntry ze = zip.getEntry(zipEntry);
            InputStream in = zip.getInputStream(ze);
            return new java.io.FilterInputStream(in) {
                @Override public void close() throws IOException {
                    try { super.close(); } finally { zip.close(); }
                }
            };
        }
    }

    private ApkPackager() {}

    public static void pack(File baseApk, List<File> dexFiles, File jniLibsDir,
                            File output) throws IOException {
        pack(baseApk, dexFiles, jniLibsDir, null, null, output);
    }

    public static void pack(File baseApk, List<File> dexFiles, File jniLibsDir,
                            List<File> resourceJars, File javaResDir,
                            File output) throws IOException {
        pack(baseApk, dexFiles, jniLibsDir, resourceJars, javaResDir, null, output);
    }

    /** Preview: empacota sem zipalign (sandbox nao precisa). */
    public static void packFast(File baseApk, List<File> dexFiles,
                                File jniLibsDir, List<File> resourceJars,
                                File javaResDir, List<File> extraJniDirs,
                                File output) throws IOException {
        packInternal(baseApk, dexFiles, jniLibsDir, resourceJars,
                javaResDir, extraJniDirs, output, false);
    }

    public static void pack(File baseApk, List<File> dexFiles, File jniLibsDir,
                            List<File> resourceJars, File javaResDir,
                            List<File> extraJniDirs,
                            File output) throws IOException {
        packInternal(baseApk, dexFiles, jniLibsDir, resourceJars,
                javaResDir, extraJniDirs, output, true);
    }

    private static void packInternal(File baseApk, List<File> dexFiles,
                                     File jniLibsDir,
                                     List<File> resourceJars,
                                     File javaResDir,
                                     List<File> extraJniDirs,
                                     File output, boolean align)
            throws IOException {
        List<Entry> entries = new ArrayList<Entry>();

        ZipFile zip = new ZipFile(baseApk);
        try {
            Enumeration<? extends ZipEntry> enumeration = zip.entries();
            while (enumeration.hasMoreElements()) {
                ZipEntry ze = enumeration.nextElement();
                String name = ze.getName();
                if (ze.isDirectory()) continue;
                if (name.startsWith("META-INF/")) continue;
                if (isDexEntry(name) || name.startsWith("lib/")) continue;
                Entry entry = new Entry();
                entry.name = name;
                entry.zipSource = baseApk;
                entry.zipEntry = name;
                entry.stored = ze.getMethod() == ZipEntry.STORED
                        || name.equals("resources.arsc");
                entry.alignment = align && entry.stored ? 4 : 1;
                entries.add(entry);
            }
        } finally {
            zip.close();
        }

        for (int i = 0; i < dexFiles.size(); i++) {
            Entry entry = new Entry();
            entry.name = i == 0 ? "classes.dex" : "classes" + (i + 1) + ".dex";
            entry.file = dexFiles.get(i);
            entry.stored = false;
            entry.alignment = 1;
            entries.add(entry);
        }

        addNative(entries, jniLibsDir, align);
        if (extraJniDirs != null) {
            for (File jniDir : extraJniDirs) {
                addNative(entries, jniDir, align);
            }
        }

        Set<String> seen = new HashSet<String>();
        for (Entry entry : entries) seen.add(entry.name);

        if (javaResDir != null && javaResDir.isDirectory()) {
            for (File file : Files.listRecursive(javaResDir, null)) {
                String relative = ProjectManager.relativePath(javaResDir, file);
                if (seen.contains(relative) || isDexEntry(relative)
                        || relative.startsWith("lib/")
                        || relative.equals("AndroidManifest.xml")
                        || relative.equals("resources.arsc")) {
                    continue;
                }
                seen.add(relative);
                Entry entry = new Entry();
                entry.name = relative;
                entry.file = file;
                entry.stored = false;
                entry.alignment = 1;
                entries.add(entry);
            }
        }
        java.util.Map<String, java.util.LinkedHashSet<String>>
                services = new java.util.LinkedHashMap<String,
                        java.util.LinkedHashSet<String>>();
        if (resourceJars != null) {
            for (File jar : resourceJars) {
                if (jar == null || !jar.isFile()) continue;
                ZipFile zipJar = null;
                try {
                    zipJar = new ZipFile(jar);
                    Enumeration<? extends ZipEntry> enumeration = zipJar.entries();
                    while (enumeration.hasMoreElements()) {
                        ZipEntry ze = enumeration.nextElement();
                        String name = ze.getName();
                        if (ze.isDirectory()) continue;
                        if (!isJavaResource(name)) continue;
                        if (name.startsWith("META-INF/services/")
                                && !seen.contains(name)) {
                            // ServiceLoader: providers de todos
                            // os jars, fundidos e sem duplicar.
                            java.util.LinkedHashSet<String> lines =
                                    services.get(name);
                            if (lines == null) {
                                lines = new java.util
                                        .LinkedHashSet<String>();
                                services.put(name, lines);
                            }
                            java.io.BufferedReader reader =
                                    new java.io.BufferedReader(
                                            new java.io
                                                    .InputStreamReader(
                                                    zipJar
                                                    .getInputStream(ze),
                                                    "UTF-8"));
                            String line;
                            while ((line = reader.readLine())
                                    != null) {
                                String clean = line.trim();
                                int comment = clean.indexOf('#');
                                if (comment >= 0) {
                                    clean = clean.substring(0,
                                            comment).trim();
                                }
                                if (!clean.isEmpty()) {
                                    lines.add(clean);
                                }
                            }
                            reader.close();
                            continue;
                        }
                        if (seen.contains(name) || isDexEntry(name)
                                || name.startsWith("lib/")
                                || name.equals("AndroidManifest.xml")
                                || name.equals("resources.arsc")) {
                            continue;
                        }
                        seen.add(name);
                        Entry entry = new Entry();
                        entry.name = name;
                        entry.zipSource = jar;
                        entry.zipEntry = name;
                        entry.stored = false;
                        entry.alignment = 1;
                        entries.add(entry);
                    }
                } catch (IOException ignored) {
                    // Jar sem recursos legiveis nao pode quebrar o build.
                } finally {
                    if (zipJar != null) {
                        try { zipJar.close(); } catch (IOException ignored) {}
                    }
                }
            }
        }

        for (java.util.Map.Entry<String,
                java.util.LinkedHashSet<String>> service
                : services.entrySet()) {
            if (service.getValue().isEmpty()) continue;
            Entry entry = new Entry();
            entry.name = service.getKey();
            StringBuilder text = new StringBuilder();
            for (String provider : service.getValue()) {
                text.append(provider).append('\n');
            }
            entry.data = text.toString().getBytes(Files.UTF8);
            entry.stored = false;
            entry.alignment = 1;
            entries.add(entry);
        }

        // Publicacao atomica: escreve em temporario e so
        // troca no fim. Pack interrompido nao deixa
        // preview.apk/app.apk parcial no lugar do bom,
        // pronto pra ser lancado/reaproveitado.
        File parent = output.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        File tmp = new File(parent, output.getName()
                + ".tmp-" + System.nanoTime());
        try {
            writeZip(entries, tmp);
            if (output.exists() && !output.delete()) {
                throw new IOException(
                        "nao substituiu " + output.getName());
            }
            if (!tmp.renameTo(output)) {
                throw new IOException(
                        "nao publicou " + output.getName());
            }
        } finally {
            if (tmp.exists()) tmp.delete();
        }
    }

    private static void addNative(List<Entry> entries, File jniLibsDir,
                                  boolean align) {
        if (jniLibsDir == null || !jniLibsDir.isDirectory()) return;
        java.util.Set<String> seen =
                new java.util.HashSet<String>();
        for (Entry existing : entries) seen.add(existing.name);
        for (File so : nativeLibs(jniLibsDir)) {
            String relative = ProjectManager.relativePath(jniLibsDir, so)
                    .replace('\\', '/');
            // So lib/<abi>/<arquivo>.so carrega no Android;
            // caminho fora disso e ignorado pelo sistema.
            String[] parts = relative.split("/");
            if (parts.length != 2) continue;
            Entry entry = new Entry();
            entry.name = "lib/" + relative;
            // Projeto vence AAR: duplicada nao entra duas
            // vezes no zip.
            if (!seen.add(entry.name)) continue;
            entry.file = so;
            entry.stored = true;
            entry.alignment = align ? 4096 : 1;
            entries.add(entry);
        }
    }

    /** Recurso Java que precisa ir no APK no caminho original. */
    public static boolean isJavaResource(String name) {
        if (name == null || name.endsWith(".class")) return false;
        if (name.equals("META-INF/MANIFEST.MF")
                || name.endsWith(".SF") || name.endsWith(".RSA")
                || name.endsWith(".DSA")
                || name.endsWith("module-info.class")) {
            return false;
        }
        // Recurso de jar vai no caminho original: properties,
        // json, txt, xml, kotlin_module, modelo, fonte.
        // Filtrar por extensao quebrava getResource em
        // runtime com build verde.
        return true;
    }

    private static boolean isDexEntry(String name) {
        return name.matches("classes\\d*\\.dex");
    }

    /** CRC, tamanho e tamanho comprimido sem guardar os dados. */
    private static void measure(Entry entry) throws IOException {
        CRC32 crc = new CRC32();
        long size = 0;
        long compressed = 0;
        Deflater deflater = entry.stored ? null
                : new Deflater(Deflater.BEST_SPEED, true);
        byte[] buffer = new byte[32768];
        byte[] outBuffer = new byte[32768];
        InputStream in = entry.open();
        try {
            int read;
            while ((read = in.read(buffer)) > 0) {
                crc.update(buffer, 0, read);
                size += read;
                if (deflater != null) {
                    deflater.setInput(buffer, 0, read);
                    while (!deflater.needsInput()) {
                        compressed += deflater.deflate(outBuffer);
                    }
                }
            }
            if (deflater != null) {
                deflater.finish();
                while (!deflater.finished()) {
                    compressed += deflater.deflate(outBuffer);
                }
            }
        } finally {
            in.close();
            if (deflater != null) deflater.end();
        }
        entry.crc = crc.getValue();
        entry.size = size;
        entry.compressedSize = entry.stored ? size : compressed;
    }

    private static void writeZip(List<Entry> entries, File output)
            throws IOException {
        File parent = output.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        CountingOutputStream counting = new CountingOutputStream(
                new BufferedOutputStream(new FileOutputStream(output),
                        65536));
        try {
            for (Entry entry : entries) {
                measure(entry);
                byte[] nameBytes = entry.name.getBytes(Files.UTF8);
                entry.localOffset = counting.count;
                int headerSize = 30 + nameBytes.length;
                int extraLength = 0;
                if (entry.alignment > 1) {
                    long dataOffset = entry.localOffset + headerSize;
                    long remainder = dataOffset % entry.alignment;
                    if (remainder != 0) {
                        extraLength = (int) (entry.alignment - remainder);
                    }
                }
                writeInt(counting, 0x04034b50);
                writeShort(counting, entry.stored ? 10 : 20);
                writeShort(counting, 0x0800);
                writeShort(counting, entry.stored ? 0 : 8);
                writeShort(counting, 0);
                writeShort(counting, 0x21);
                writeInt(counting, (int) entry.crc);
                writeInt(counting, (int) entry.compressedSize);
                writeInt(counting, (int) entry.size);
                writeShort(counting, nameBytes.length);
                writeShort(counting, extraLength);
                counting.write(nameBytes);
                for (int i = 0; i < extraLength; i++) counting.write(0);
                copyEntry(entry, counting);
            }

            long centralStart = counting.count;
            for (Entry entry : entries) {
                byte[] nameBytes = entry.name.getBytes(Files.UTF8);
                writeInt(counting, 0x02014b50);
                writeShort(counting, 20);
                writeShort(counting, entry.stored ? 10 : 20);
                writeShort(counting, 0x0800);
                writeShort(counting, entry.stored ? 0 : 8);
                writeShort(counting, 0);
                writeShort(counting, 0x21);
                writeInt(counting, (int) entry.crc);
                writeInt(counting, (int) entry.compressedSize);
                writeInt(counting, (int) entry.size);
                writeShort(counting, nameBytes.length);
                writeShort(counting, 0);
                writeShort(counting, 0);
                writeShort(counting, 0);
                writeShort(counting, 0);
                writeInt(counting, 0);
                writeInt(counting, (int) entry.localOffset);
                counting.write(nameBytes);
            }
            long centralSize = counting.count - centralStart;

            writeInt(counting, 0x06054b50);
            writeShort(counting, 0);
            writeShort(counting, 0);
            writeShort(counting, entries.size());
            writeShort(counting, entries.size());
            writeInt(counting, (int) centralSize);
            writeInt(counting, (int) centralStart);
            writeShort(counting, 0);
        } finally {
            counting.close();
        }
    }

    private static void copyEntry(Entry entry, OutputStream out)
            throws IOException {
        byte[] buffer = new byte[32768];
        InputStream in = entry.open();
        try {
            if (entry.stored) {
                int read;
                while ((read = in.read(buffer)) > 0) {
                    out.write(buffer, 0, read);
                }
                return;
            }
            Deflater deflater = new Deflater(
                    Deflater.BEST_SPEED, true);
            byte[] outBuffer = new byte[32768];
            try {
                int read;
                while ((read = in.read(buffer)) > 0) {
                    deflater.setInput(buffer, 0, read);
                    while (!deflater.needsInput()) {
                        int n = deflater.deflate(outBuffer);
                        if (n > 0) out.write(outBuffer, 0, n);
                    }
                }
                deflater.finish();
                while (!deflater.finished()) {
                    int n = deflater.deflate(outBuffer);
                    if (n > 0) out.write(outBuffer, 0, n);
                }
            } finally {
                deflater.end();
            }
        } finally {
            in.close();
        }
    }

    private static final class CountingOutputStream
            extends java.io.FilterOutputStream {
        long count;

        CountingOutputStream(OutputStream out) { super(out); }

        @Override public void write(int b) throws IOException {
            out.write(b);
            count++;
        }

        @Override public void write(byte[] b, int off, int len)
                throws IOException {
            out.write(b, off, len);
            count += len;
        }
    }

    private static void writeShort(OutputStream out, int value)
            throws IOException {
        out.write(value & 0xff);
        out.write((value >> 8) & 0xff);
    }

    private static void writeInt(OutputStream out, int value)
            throws IOException {
        out.write(value & 0xff);
        out.write((value >> 8) & 0xff);
        out.write((value >> 16) & 0xff);
        out.write((value >> 24) & 0xff);
    }
}
