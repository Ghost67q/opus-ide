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
 * Preflight do carregamento nativo do guest, antes do launch.
 *
 * Biblioteca nativa de verdade (JNI) registra as classes dela
 * no JNI_OnLoad com FindClass; se a classe definida no dex do
 * guest nao linka (supertipo ausente do conjunto de dex, por
 * exemplo o dex de global synthetics/desugar que nao entrou
 * no pacote), o FindClass devolve null e a biblioteca chama
 * abort(): o processo do preview morre sem excecao Java, sem
 * motivo nomeado. Foi o caso provado da libconscrypt_jni do
 * Sketchware_Pro: FindClass("org/conscrypt/
 * OpenSSLBIOInputStream") falhava porque a interface
 * Lj$/io/InputStreamRetargetInterface; mora no dex de
 * synthetics, e sem ele a classe nao linka; com o conjunto
 * completo a mesma .so carrega limpa.
 *
 * Este preflight detecta isso antes, de forma geral e sem
 * lista de nomes: (1) todo supertipo de classe definida nos
 * dex do guest precisa estar definido nos dex ou ser
 * carregavel pelo classloader pai (framework); (2) classe
 * definida referenciada por string numa .so do guest precisa
 * linkar no classloader do guest (loadClass, sem
 * inicializar); (3) DT_NEEDED de cada .so precisa resolver
 * nas libs do guest ou nas libs publicas do sistema. Falha
 * do item 2 e abort detectavel: vira motivo nomeado e o
 * launch para controlado, em vez de abort silencioso.
 */
public final class SandboxNativePreflight {

    public static final class Result {
        /** Problemas nomeados (log/caixa-preta). */
        public final List<String> problems =
                new ArrayList<String>();
        /** Abort detectavel: launch nao deve seguir. */
        public final List<String> fatal =
                new ArrayList<String>();
        public int dexCount;
        public int definedClasses;
        public int nativeLibs;
        public int missingSupertypes;

        public String summary() {
            return dexCount + " dex · " + definedClasses
                    + " classes definidas · " + nativeLibs
                    + " .so · " + missingSupertypes
                    + " supertipo(s) ausente(s) · "
                    + fatal.size() + " abort(s) detectavel(is)";
        }
    }

    static final int MAX_PROBLEMS = 24;

    private SandboxNativePreflight() {}

    /**
     * parent: classloader pai do guest (framework).
     * guestLoader: classloader do guest ja montado (pode ser
     * null em fixture; ai so a analise estatica roda).
     * nativeLibs: .so da ABI escolhida (copia da execucao).
     */
    public static Result check(List<File> dexFiles,
                               List<File> nativeLibs,
                               ClassLoader parent,
                               ClassLoader guestLoader) {
        Result result = new Result();
        result.dexCount = dexFiles == null ? 0 : dexFiles.size();
        result.nativeLibs =
                nativeLibs == null ? 0 : nativeLibs.size();
        // descriptor -> dex que define
        Map<String, String> defined =
                new HashMap<String, String>();
        // descriptor -> supertipos (descriptor)
        Map<String, List<String>> supertypes =
                new LinkedHashMap<String, List<String>>();
        if (dexFiles != null) {
            for (File dex : dexFiles) {
                try {
                    parseDex(dex, defined, supertypes);
                } catch (Throwable e) {
                    addProblem(result, "preflight: dex ilegivel "
                            + dex.getName() + " (" + e + ")");
                }
            }
        }
        result.definedClasses = defined.size();
        // Supertipo ausente: nao definido no guest e nao
        // carregavel pelo pai. Classe definida com supertipo
        // ausente nao linka (FindClass/loadClass falham).
        Map<String, Boolean> parentLoadable =
                new HashMap<String, Boolean>();
        // descriptor da classe -> supertipo ausente
        Map<String, String> unlinkable =
                new LinkedHashMap<String, String>();
        Set<String> missingNames = new LinkedHashSet<String>();
        for (Map.Entry<String, List<String>> entry
                : supertypes.entrySet()) {
            for (String supertype : entry.getValue()) {
                if (defined.containsKey(supertype)) continue;
                if (isParentLoadable(supertype, parent,
                        parentLoadable)) {
                    continue;
                }
                missingNames.add(supertype);
                if (!unlinkable.containsKey(entry.getKey())) {
                    unlinkable.put(entry.getKey(), supertype);
                }
            }
        }
        result.missingSupertypes = missingNames.size();
        for (Map.Entry<String, String> entry
                : unlinkable.entrySet()) {
            addProblem(result, "preflight: classe "
                    + entry.getKey() + " ("
                    + defined.get(entry.getKey())
                    + ") nao linka: supertipo ausente "
                    + entry.getValue()
                    + " (fora dos dex do guest e do framework)");
            if (result.problems.size() >= MAX_PROBLEMS) break;
        }
        if (nativeLibs == null) return result;
        Set<String> guestLibNames = new HashSet<String>();
        for (File lib : nativeLibs) {
            guestLibNames.add(lib.getName());
        }
        for (File lib : nativeLibs) {
            checkNativeLib(lib, guestLibNames, defined,
                    unlinkable, guestLoader, result);
        }
        return result;
    }

    static void addProblem(Result result, String line) {
        if (result.problems.size() < MAX_PROBLEMS) {
            result.problems.add(line);
        }
    }

    private static boolean isParentLoadable(String descriptor,
            ClassLoader parent,
            Map<String, Boolean> cache) {
        if (descriptor == null || descriptor.length() < 3
                || descriptor.charAt(0) != 'L'
                || !descriptor.endsWith(";")) {
            return true; // primitivo/array: nao e supertipo
        }
        Boolean cached = cache.get(descriptor);
        if (cached != null) return cached.booleanValue();
        String binary = descriptor.substring(1,
                descriptor.length() - 1).replace('/', '.');
        boolean ok;
        try {
            if (parent != null) {
                parent.loadClass(binary);
            } else {
                Class.forName(binary, false, null);
            }
            ok = true;
        } catch (Throwable e) {
            ok = false;
        }
        cache.put(descriptor, Boolean.valueOf(ok));
        return ok;
    }

    // ---------- dex ----------

    private static void parseDex(File dex,
            Map<String, String> defined,
            Map<String, List<String>> supertypes)
            throws Exception {
        RandomAccessFile raf = new RandomAccessFile(dex, "r");
        try {
            FileChannel channel = raf.getChannel();
            MappedByteBuffer buf = channel.map(
                    FileChannel.MapMode.READ_ONLY, 0,
                    channel.size());
            buf.order(ByteOrder.LITTLE_ENDIAN);
            if (buf.capacity() < 0x70
                    || buf.get(0) != 'd' || buf.get(1) != 'e'
                    || buf.get(2) != 'x' || buf.get(3) != '\n') {
                throw new IllegalArgumentException(
                        "sem magic dex");
            }
            int stringIdsOff = buf.getInt(0x3c);
            int typeIdsSize = buf.getInt(0x40);
            int typeIdsOff = buf.getInt(0x44);
            int classDefsSize = buf.getInt(0x60);
            int classDefsOff = buf.getInt(0x64);
            String[] typeNames = new String[typeIdsSize];
            for (int i = 0; i < classDefsSize; i++) {
                int off = classDefsOff + 32 * i;
                int classIdx = buf.getInt(off);
                int superclassIdx = buf.getInt(off + 8);
                int interfacesOff = buf.getInt(off + 12);
                String name = typeName(buf, stringIdsOff,
                        typeIdsOff, typeNames, classIdx);
                if (name == null) continue;
                if (!defined.containsKey(name)) {
                    defined.put(name, dex.getName());
                }
                List<String> supers = new ArrayList<String>();
                if (superclassIdx != -1) {
                    String sup = typeName(buf, stringIdsOff,
                            typeIdsOff, typeNames,
                            superclassIdx);
                    if (sup != null) supers.add(sup);
                }
                if (interfacesOff != 0) {
                    int count = buf.getInt(interfacesOff);
                    for (int k = 0; k < count; k++) {
                        int idx = buf.getShort(
                                interfacesOff + 4 + 2 * k)
                                & 0xffff;
                        String iface = typeName(buf,
                                stringIdsOff, typeIdsOff,
                                typeNames, idx);
                        if (iface != null) supers.add(iface);
                    }
                }
                if (!supers.isEmpty()
                        && !supertypes.containsKey(name)) {
                    supertypes.put(name, supers);
                }
            }
        } finally {
            raf.close();
        }
    }

    private static String typeName(ByteBuffer buf,
            int stringIdsOff, int typeIdsOff,
            String[] cache, int typeIdx) {
        if (typeIdx < 0 || typeIdx >= cache.length) return null;
        if (cache[typeIdx] != null) return cache[typeIdx];
        int stringIdx = buf.getInt(typeIdsOff + 4 * typeIdx);
        int stringOff = buf.getInt(
                stringIdsOff + 4 * stringIdx);
        int pos = stringOff;
        // uleb128: tamanho em UTF-16, ignorado
        while ((buf.get(pos) & 0x80) != 0) pos++;
        pos++;
        int end = pos;
        while (buf.get(end) != 0) end++;
        byte[] bytes = new byte[end - pos];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = buf.get(pos + i);
        }
        String name;
        try {
            name = new String(bytes, "UTF-8");
        } catch (Exception e) {
            name = new String(bytes);
        }
        cache[typeIdx] = name;
        return name;
    }

    static void checkNativeLib(File lib,
    Set<String> guestLibNames,
    Map<String, String> defined,
    Map<String, String> unlinkable,
    ClassLoader guestLoader, Result result) { SandboxElfCheck.checkNativeLib(lib, guestLibNames, defined, unlinkable, guestLoader, result); }

    static Set<String> referencedClasses(byte[] data,
    Map<String, String> defined) { return SandboxElfCheck.referencedClasses(data, defined); }

    static List<String> elfNeeded(byte[] data) { return SandboxElfCheck.elfNeeded(data); }

    static long vaddrToOffset(List<long[]> loads,
    long vaddr) { return SandboxElfCheck.vaddrToOffset(loads, vaddr); }

    static boolean systemLibExists(String name) { return SandboxElfCheck.systemLibExists(name); }

    static byte[] readAll(File file) throws Exception { return SandboxElfCheck.readAll(file); }
}
