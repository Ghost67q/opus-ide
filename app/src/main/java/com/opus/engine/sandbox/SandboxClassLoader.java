package com.opus.engine.sandbox;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

import dalvik.system.DexClassLoader;

/**
 * Classloader do guest: DexClassLoader com parent = pai do
 * classloader do app da IDE (BootClassLoader do framework
 * Android: guest enxerga android.*, não alcança com.opus.*
 * nem Shizuku do APK da IDE; parent null/boot puro não tem
 * framework e nenhuma classe do guest carregava) que também
 * serve os recursos de classpath extraídos do APK
 * (META-INF/services, *.version, kotlin builtins...).
 *
 * É o loader definidor das classes do guest de propósito:
 * ServiceLoader (via TCCL) e Classe.class.getResourceAsStream
 * (via loader definidor) precisam enxergar o mesmo
 * findResource/findResources. Sem isso, META-INF/services/*
 * não era achado e biblioteca real quebrava em silêncio
 * (ex.: Dispatchers.Main do kotlinx-coroutines).
 */
public final class SandboxClassLoader extends DexClassLoader {

    final File classpathDir;

    public SandboxClassLoader(String dexPath, String optimizedDir,
                              String librarySearchPath,
                              File classpathDir,
                              ClassLoader parent) {
        super(dexPath, optimizedDir, librarySearchPath, parent);
        this.classpathDir = classpathDir;
    }

    /**
     * Parent certo do guest a partir do classloader do app
     * da IDE: o pai dele é o BootClassLoader do framework
     * (android.* com a mesma identidade de classe do host,
     * cast pra Application funciona), sem as classes do APK
     * da IDE (com.opus.*, Shizuku, Sora). Null só se o app
     * não tiver pai, o que não acontece no Android real.
     */
    public static ClassLoader frameworkParent(
            ClassLoader appLoader) {
        return appLoader == null ? null : appLoader.getParent();
    }

    private File resourceFile(String name) {
        if (classpathDir == null || name == null) return null;
        String clean = name.startsWith("/")
                ? name.substring(1) : name;
        File file = new File(classpathDir, clean);
        try {
            String root = classpathDir.getCanonicalPath();
            String path = file.getCanonicalPath();
            if (!path.equals(root)
                    && !path.startsWith(root + File.separator)) {
                return null;
            }
        } catch (IOException e) {
            return null;
        }
        return file.isFile() ? file : null;
    }

    @Override
    protected URL findResource(String name) {
        File file = resourceFile(name);
        if (file == null) return null;
        try {
            return file.toURI().toURL();
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    protected Enumeration<URL> findResources(String name) {
        List<URL> out = new ArrayList<URL>();
        URL url = findResource(name);
        if (url != null) out.add(url);
        return Collections.enumeration(out);
    }
}
