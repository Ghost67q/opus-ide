package com.opus.engine.sandbox;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Checagem ELF das .so do guest: DT_NEEDED,
 * simbolos de classe referenciados e libs do sistema.
 */
final class SandboxElfCheck {

    private SandboxElfCheck() {}

    // ---------- .so ----------

    static void checkNativeLib(File lib,
            Set<String> guestLibNames,
            Map<String, String> defined,
            Map<String, String> unlinkable,
            ClassLoader guestLoader, SandboxNativePreflight.Result result) {
        byte[] data;
        try {
            data = readAll(lib);
        } catch (Throwable e) {
            SandboxNativePreflight.addProblem(result, "preflight: .so ilegivel "
                    + lib.getName() + " (" + e + ")");
            return;
        }
        List<String> needed = elfNeeded(data);
        if (needed == null) {
            SandboxNativePreflight.addProblem(result, "preflight: " + lib.getName()
                    + " nao e ELF valido (carga nativa falha)");
            return;
        }
        for (String dep : needed) {
            if (guestLibNames.contains(dep)) continue;
            if (systemLibExists(dep)) continue;
            SandboxNativePreflight.addProblem(result, "preflight: " + lib.getName()
                    + " depende de " + dep
                    + " (DT_NEEDED fora das libs do guest"
                    + " e das publicas do sistema)");
        }
        // Classes definidas referenciadas por string na .so:
        // e assim que JNI_OnLoad acha a classe (FindClass com
        // nome interno). Se ela nao linka, o abort e
        // detectavel antes do launch.
        Set<String> referenced = referencedClasses(data, defined);
        for (String descriptor : referenced) {
            String missing = unlinkable.get(descriptor);
            if (missing != null) {
                String line = "carga nativa abortaria: "
                        + lib.getName() + " referencia "
                        + descriptor + " ("
                        + defined.get(descriptor)
                        + "), que nao linka: supertipo ausente "
                        + missing
                        + " — conjunto de dex incompleto"
                        + " (ex.: dex de global synthetics/"
                        + "desugar fora do pacote)";
                result.fatal.add(line);
                SandboxNativePreflight.addProblem(result, "preflight: " + line);
                continue;
            }
            if (guestLoader != null) {
                String binary = descriptor.substring(1,
                        descriptor.length() - 1)
                        .replace('/', '.');
                try {
                    guestLoader.loadClass(binary);
                } catch (Throwable e) {
                    String line = "carga nativa abortaria: "
                            + lib.getName() + " referencia "
                            + descriptor + ", que nao carrega"
                            + " no classloader do guest (" + e
                            + ")";
                    result.fatal.add(line);
                    SandboxNativePreflight.addProblem(result, "preflight: " + line);
                }
            }
        }
    }

    /** Strings imprimiveis da .so que sao nome interno de
     *  classe definida nos dex do guest. */
    static Set<String> referencedClasses(byte[] data,
            Map<String, String> defined) {
        Set<String> out = new LinkedHashSet<String>();
        int start = -1;
        for (int i = 0; i <= data.length; i++) {
            int b = i < data.length ? data[i] & 0xff : 0;
            boolean printable = b >= 0x20 && b < 0x7f;
            if (printable && start < 0) start = i;
            if (!printable && start >= 0) {
                int len = i - start;
                if (len >= 3 && len <= 256) {
                    String s = new String(data, start, len);
                    if (s.indexOf('/') > 0
                            && defined.containsKey(
                                    "L" + s + ";")) {
                        out.add("L" + s + ";");
                    }
                }
                start = -1;
            }
        }
        return out;
    }

    /** DT_NEEDED do ELF (32/64 bits, little endian). Null se
     *  nao for ELF. */
    static List<String> elfNeeded(byte[] data) {
        if (data.length < 64 || data[0] != 0x7f
                || data[1] != 'E' || data[2] != 'L'
                || data[3] != 'F') {
            return null;
        }
        boolean is64 = data[4] == 2;
        ByteBuffer buf = ByteBuffer.wrap(data);
        buf.order(ByteOrder.LITTLE_ENDIAN);
        long phOff = is64 ? buf.getLong(32) : buf.getInt(28);
        int phEntSize = buf.getShort(is64 ? 54 : 42) & 0xffff;
        int phNum = buf.getShort(is64 ? 56 : 44) & 0xffff;
        long dynOff = -1;
        long dynSize = 0;
        List<long[]> loads = new ArrayList<long[]>();
        for (int i = 0; i < phNum; i++) {
            int off = (int) (phOff + (long) i * phEntSize);
            if (off + phEntSize > data.length) break;
            int type = buf.getInt(off);
            long pOffset;
            long pVaddr;
            long pFilesz;
            if (is64) {
                pOffset = buf.getLong(off + 8);
                pVaddr = buf.getLong(off + 16);
                pFilesz = buf.getLong(off + 32);
            } else {
                pOffset = buf.getInt(off + 4) & 0xffffffffL;
                pVaddr = buf.getInt(off + 8) & 0xffffffffL;
                pFilesz = buf.getInt(off + 16) & 0xffffffffL;
            }
            if (type == 1) { // PT_LOAD
                loads.add(new long[]{pVaddr, pOffset, pFilesz});
            } else if (type == 2) { // PT_DYNAMIC
                dynOff = pOffset;
                dynSize = pFilesz;
            }
        }
        List<String> needed = new ArrayList<String>();
        if (dynOff < 0) return needed;
        long strTabVaddr = -1;
        List<Long> neededOffsets = new ArrayList<Long>();
        int entSize = is64 ? 16 : 8;
        for (long pos = dynOff; pos + entSize <= dynOff + dynSize
                && pos + entSize <= data.length; pos += entSize) {
            long tag = is64 ? buf.getLong((int) pos)
                    : buf.getInt((int) pos);
            long val = is64 ? buf.getLong((int) pos + 8)
                    : buf.getInt((int) pos + 4) & 0xffffffffL;
            if (tag == 0) break; // DT_NULL
            if (tag == 1) neededOffsets.add(Long.valueOf(val));
            if (tag == 5) strTabVaddr = val; // DT_STRTAB
        }
        long strTabOff = vaddrToOffset(loads, strTabVaddr);
        if (strTabOff < 0) return needed;
        for (Long rel : neededOffsets) {
            long at = strTabOff + rel.longValue();
            if (at < 0 || at >= data.length) continue;
            int end = (int) at;
            while (end < data.length && data[end] != 0) end++;
            needed.add(new String(data, (int) at,
                    end - (int) at));
        }
        return needed;
    }

    static long vaddrToOffset(List<long[]> loads,
                                      long vaddr) {
        if (vaddr < 0) return -1;
        for (long[] load : loads) {
            if (vaddr >= load[0]
                    && vaddr < load[0] + load[2]) {
                return load[1] + (vaddr - load[0]);
            }
        }
        return vaddr; // identidade comum em .so Android
    }

    /** Lib publica do sistema: diretorios de
     *  java.library.path do processo + APEX/lib do sistema
     *  (derivados do aparelho, sem lista de nomes). */
    static boolean systemLibExists(String name) {
        String path = System.getProperty("java.library.path");
        if (path != null) {
            for (String dir : path.split(File.pathSeparator)) {
                if (!dir.isEmpty()
                        && new File(dir, name).isFile()) {
                    return true;
                }
            }
        }
        String[] roots = {"/system/lib64", "/system/lib",
                "/vendor/lib64", "/vendor/lib"};
        for (String root : roots) {
            if (new File(root, name).isFile()) return true;
        }
        File apex = new File("/apex");
        File[] modules = apex.listFiles();
        if (modules != null) {
            for (File module : modules) {
                if (new File(module, "lib64/" + name).isFile()
                        || new File(module,
                                "lib/" + name).isFile()) {
                    return true;
                }
            }
        }
        return false;
    }

    static byte[] readAll(File file) throws Exception {
        InputStream in = new FileInputStream(file);
        try {
            java.io.ByteArrayOutputStream out =
                    new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[65536];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }
}
