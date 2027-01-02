package com.opus.engine.sandbox;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Acha o campo estatico onde o Chromium guarda o
 * contexto de aplicacao do processo — o que
 * AndroidProtocolHandler usa pra resolver
 * file:///android_asset/ nos assets.
 *
 * O nome nao e estavel: no provider Google instalado
 * a classe vem ofuscada (provado na 18.227: procurar
 * org.chromium.base.ContextUtils pelo classloader do
 * provider deu ClassNotFoundException e o
 * reapontamento nem executou). O que e estavel e
 * AndroidProtocolHandler (nome preso ao JNI, nao
 * ofuscado) lendo esse campo com sget-object. Entao a
 * descoberta le o dex do provider, acha essa classe e
 * o campo Context que ela le — qualquer que seja o
 * nome ofuscado da versao instalada. Provider sem
 * ofuscacao (AOSP) cai no caminho direto
 * ContextUtils.sApplicationContext.
 */
final class SandboxChromiumContext {

    private static ClassLoader cachedLoader;
    private static Field cachedField;
    private static String cachedDetail;

    private SandboxChromiumContext() {}

    static synchronized Field applicationContextField(
            ClassLoader providerLoader,
            StringBuilder detail,
            List<File> fallbackPaths) {
        if (cachedField != null
                && cachedLoader == providerLoader) {
            detail.append(cachedDetail);
            return cachedField;
        }
        Field field = directField(providerLoader, detail);
        if (field == null) {
            field = discoverInProviderDex(
                    providerLoader, detail, fallbackPaths);
        }
        if (field != null) {
            cachedLoader = providerLoader;
            cachedField = field;
            cachedDetail = detail.toString();
        }
        return field;
    }

    private static Field directField(
            ClassLoader loader, StringBuilder detail) {
        try {
            Class<?> utils = Class.forName(
                    "org.chromium.base.ContextUtils",
                    false, loader);
            Field field = utils.getDeclaredField(
                    "sApplicationContext");
            field.setAccessible(true);
            if (isStaticContext(field)) {
                detail.append("campo direto ")
                        .append(utils.getName())
                        .append(".sApplicationContext");
                return field;
            }
            detail.append("ContextUtils sem campo "
                    + "Context estatico; ");
        } catch (Throwable e) {
            detail.append("sem ContextUtils (")
                    .append(e.getClass().getSimpleName())
                    .append("), descobrindo no dex; ");
        }
        return null;
    }

    private static boolean isStaticContext(Field field) {
        return Modifier.isStatic(field.getModifiers())
                && Context.class.isAssignableFrom(
                        field.getType());
    }

    private static Field discoverInProviderDex(
            ClassLoader loader, StringBuilder detail,
            List<File> fallbackPaths) {
        List<File> paths = providerPaths(
                loader, detail, fallbackPaths);
        boolean foundInDex = false;
        for (File path : paths) {
            try {
                String[] found = scanPath(path);
                if (found == null) continue;
                foundInDex = true;
                Class<?> holder = Class.forName(
                        found[0], false, loader);
                Field field = holder.getDeclaredField(
                        found[1]);
                field.setAccessible(true);
                if (!isStaticContext(field)) {
                    detail.append("campo descoberto nao "
                            + "e Context estatico: ")
                            .append(found[0]).append('.')
                            .append(found[1]).append("; ");
                    continue;
                }
                detail.append("campo descoberto no dex ")
                        .append(path.getName())
                        .append(": ").append(found[0])
                        .append('.').append(found[1]);
                return field;
            } catch (Throwable e) {
                detail.append("scan ").append(path.getName())
                        .append(": ").append(e)
                        .append("; ");
            }
        }
        detail.append(foundInDex
                ? "campo achado no dex mas a classe "
                        + "nao carregou pelo classloader "
                        + "do provider"
                : "AndroidProtocolHandler nao "
                        + "encontrado no dex do provider");
        return null;
    }

    /**
     * Arquivos (apk/dex) de onde o classloader do
     * provider carrega: BaseDexClassLoader.pathList
     * (nome real; mPathList nao existe — provado na
     * 18.228, a descoberta morria aqui e nenhum dex
     * era lido) -> dexElements[].path. Reflexao varre
     * a hierarquia e tenta os dois nomes. Fallback
     * confiavel: sourceDir/splitSourceDirs do pacote
     * do provider (PackageManager), passados pelo
     * chamador — nao depende de campo interno.
     */
    private static List<File> providerPaths(
            ClassLoader loader, StringBuilder detail,
            List<File> fallbackPaths) {
        List<File> out = new ArrayList<File>();
        try {
            Object pathList = readFieldAny(
                    loader, "pathList", "mPathList");
            Object elements = readField(
                    pathList, "dexElements");
            int count = java.lang.reflect.Array
                    .getLength(elements);
            for (int i = 0; i < count; i++) {
                Object element = java.lang.reflect.Array
                        .get(elements, i);
                File file = null;
                try {
                    Object path = readField(element, "path");
                    if (path instanceof File) {
                        file = (File) path;
                    }
                } catch (Throwable ignored) {}
                if (file == null) {
                    try {
                        Object dexFile = readField(
                                element, "dexFile");
                        if (dexFile != null) {
                            Object name = dexFile.getClass()
                                    .getMethod("getName")
                                    .invoke(dexFile);
                            if (name instanceof String) {
                                file = new File((String) name);
                            }
                        }
                    } catch (Throwable ignored) {}
                }
                if (file != null && file.isFile()
                        && !out.contains(file)) {
                    out.add(file);
                }
            }
        } catch (Throwable e) {
            detail.append("caminhos do provider: ")
                    .append(e).append("; ");
        }
        if (fallbackPaths != null) {
            for (File file : fallbackPaths) {
                if (file != null && file.isFile()
                        && !out.contains(file)) {
                    out.add(file);
                }
            }
        }
        detail.append("arquivos do provider pra ler: ");
        for (int i = 0; i < out.size(); i++) {
            if (i > 0) detail.append(", ");
            detail.append(out.get(i).getName());
        }
        if (out.isEmpty()) detail.append("nenhum");
        detail.append("; ");
        return out;
    }

    private static Object readFieldAny(
            Object target, String... names)
            throws Exception {
        Exception first = null;
        for (String name : names) {
            try {
                return readField(target, name);
            } catch (Exception e) {
                if (first == null) first = e;
            }
        }
        throw first;
    }

    private static Object readField(
            Object target, String name) throws Exception {
        Class<?> type = target.getClass();
        while (type != null) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException e) {
                type = type.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name);
    }

    /** [classe, campo] ou null se nao achou neste arquivo. */
    private static String[] scanPath(File path)
            throws Exception {
        if (path.getName().endsWith(".dex")) {
            return scanDex(readAll(
                    new FileInputStream(path)));
        }
        ZipFile zip = new ZipFile(path);
        try {
            java.util.Enumeration<? extends ZipEntry> entries =
                    zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!name.matches("classes[0-9]*\\.dex")) {
                    continue;
                }
                String[] found = scanDex(readAll(
                        zip.getInputStream(entry)));
                if (found != null) return found;
            }
        } finally {
            zip.close();
        }
        return null;
    }

    private static byte[] readAll(InputStream in)
            throws Exception {
        try {
            ByteArrayOutputStream out =
                    new ByteArrayOutputStream();
            byte[] buffer = new byte[65536];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
                if (out.size() > 64 * 1024 * 1024) {
                    throw new IllegalStateException(
                            "dex grande demais");
                }
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    /**
     * Dex minimo: acha AndroidProtocolHandler e o
     * campo Context que os metodos dela leem com
     * sget-object (0x62). E esse campo que guarda o
     * contexto de aplicacao usado em android_asset.
     */
    private static String[] scanDex(byte[] dex) {
        if (dex.length < 112) return null;
        DexReader r = new DexReader(dex);
        int stringIdsSize = r.u32(56);
        int stringIdsOff = r.u32(60);
        int typeIdsOff = r.u32(68);
        int fieldIdsOff = r.u32(84);
        int classDefsSize = r.u32(96);
        int classDefsOff = r.u32(100);
        if (stringIdsSize <= 0) return null;
        for (int i = 0; i < classDefsSize; i++) {
            int def = classDefsOff + 32 * i;
            int classIdx = r.u32(def);
            String descriptor = r.type(
                    typeIdsOff, stringIdsOff, classIdx);
            if (!"Lorg/chromium/android_webview/"
                    .concat("AndroidProtocolHandler;")
                    .equals(descriptor)) {
                continue;
            }
            int classDataOff = r.u32(def + 24);
            if (classDataOff == 0) return null;
            return scanClassData(r, classDataOff,
                    typeIdsOff, stringIdsOff, fieldIdsOff);
        }
        return null;
    }

    private static String[] scanClassData(
            DexReader r, int off, int typeIdsOff,
            int stringIdsOff, int fieldIdsOff) {
        int[] cursor = new int[] {off};
        int staticFields = r.uleb(cursor);
        int instanceFields = r.uleb(cursor);
        int directMethods = r.uleb(cursor);
        int virtualMethods = r.uleb(cursor);
        for (int i = 0; i < staticFields + instanceFields;
                i++) {
            r.uleb(cursor);
            r.uleb(cursor);
        }
        String[] found = null;
        for (int group = 0; group < 2; group++) {
            int count = group == 0
                    ? directMethods : virtualMethods;
            int methodIdx = 0;
            for (int i = 0; i < count; i++) {
                methodIdx += r.uleb(cursor);
                r.uleb(cursor);
                int codeOff = r.uleb(cursor);
                if (codeOff == 0 || found != null) continue;
                found = scanCode(r, codeOff, typeIdsOff,
                        stringIdsOff, fieldIdsOff);
            }
            if (found != null) return found;
        }
        return found;
    }

    private static String[] scanCode(
            DexReader r, int codeOff, int typeIdsOff,
            int stringIdsOff, int fieldIdsOff) {
        int insnsSize = r.u32(codeOff + 12);
        int insns = codeOff + 16;
        for (int i = 0; i + 1 < insnsSize; i++) {
            int unit = r.u16(insns + 2 * i);
            if ((unit & 0xff) != 0x62) continue;
            int fieldIdx = r.u16(insns + 2 * (i + 1));
            int field = fieldIdsOff + 8 * fieldIdx;
            int ownerIdx = r.u16(field);
            int typeIdx = r.u16(field + 2);
            int nameIdx = r.u32(field + 4);
            String type = r.type(
                    typeIdsOff, stringIdsOff, typeIdx);
            if (!"Landroid/content/Context;".equals(type)) {
                continue;
            }
            String owner = r.type(
                    typeIdsOff, stringIdsOff, ownerIdx);
            String name = r.string(stringIdsOff, nameIdx);
            if (owner.length() > 2
                    && owner.startsWith("L")
                    && owner.endsWith(";")) {
                return new String[] {
                    owner.substring(1, owner.length() - 1)
                            .replace('/', '.'),
                    name
                };
            }
        }
        return null;
    }

    private static final class DexReader {
        private final byte[] dex;

        DexReader(byte[] dex) {
            this.dex = dex;
        }

        int u16(int off) {
            return (dex[off] & 0xff)
                    | ((dex[off + 1] & 0xff) << 8);
        }

        int u32(int off) {
            return (dex[off] & 0xff)
                    | ((dex[off + 1] & 0xff) << 8)
                    | ((dex[off + 2] & 0xff) << 16)
                    | ((dex[off + 3] & 0xff) << 24);
        }

        int uleb(int[] cursor) {
            int result = 0;
            int shift = 0;
            int pos = cursor[0];
            while (true) {
                int b = dex[pos++] & 0xff;
                result |= (b & 0x7f) << shift;
                if ((b & 0x80) == 0) break;
                shift += 7;
            }
            cursor[0] = pos;
            return result;
        }

        String string(int stringIdsOff, int idx) {
            int off = u32(stringIdsOff + 4 * idx);
            int[] cursor = new int[] {off};
            uleb(cursor);
            int start = cursor[0];
            int end = start;
            while (end < dex.length && dex[end] != 0) end++;
            try {
                return new String(dex, start, end - start,
                        "UTF-8");
            } catch (Exception e) {
                return "";
            }
        }

        String type(int typeIdsOff, int stringIdsOff,
                int typeIdx) {
            int descriptorIdx = u32(typeIdsOff + 4 * typeIdx);
            return string(stringIdsOff, descriptorIdx);
        }
    }
}
