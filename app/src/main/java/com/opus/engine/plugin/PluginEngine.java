package com.opus.engine.plugin;

import com.opus.engine.linux.LinuxExecutor;
import com.opus.engine.linux.LinuxPaths;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Motor JS no guest: presenca/instalacao do qjs via apt,
 * bootstrap gravado na home do guest e utilidades de
 * texto/propriedade do runtime.
 */
final class PluginEngine {

    private final PluginRuntime runtime;

    PluginEngine(PluginRuntime runtime) {
        this.runtime = runtime;
    }

    /** So checa presenca: Linux pronto + qjs no rootfs. */
    boolean engineReady() {
        if (runtime.linux == null || !runtime.linux.runtime().isReady()) {
            return false;
        }
        return qjsFile().isFile();
    }

    /**
     * Instala o motor JS via apt se faltar. Bloqueante
     * (rede): chamar de thread de fundo, nunca da UI.
     */
    boolean ensureEngine() throws Exception {
        if (runtime.linux == null || !runtime.linux.runtime().isReady()) {
            throw new Exception("Linux não instalado");
        }
        if (engineReady()) return true;
        runtime.linux.ensureGuestReady();
        LinuxExecutor.Result result = runtime.linux.exec(null, null,
                "apt-get install -y --no-install-recommends "
                        + PluginRuntime.ENGINE_PACKAGE,
                300000L);
        if (engineReady()) return true;
        String tail = lastLine(result.stderr + "\n"
                + result.stdout);
        throw new Exception("Não foi possível instalar o motor "
                + "JS (" + PluginRuntime.ENGINE_PACKAGE + ")"
                + (tail.length() > 0 ? ": " + tail : ""));
    }


    private File qjsFile() {
        LinuxPaths paths = runtime.linux.paths();
        return new File(paths.rootfs, "usr/bin/qjs");
    }

    void writeBootstrap() throws IOException {
        File home = runtime.linux.paths().home;
        home.mkdirs();
        File file = new File(home, ".opus-plugin-bootstrap.js");
        String source = PluginBootstrap.source();
        if (file.isFile() && file.length()
                == source.getBytes(PluginRuntime.UTF8).length) {
            String existing = readTextCapped(file,
                    source.length() + 1024);
            if (source.equals(existing)) return;
        }
        OutputStream out = new FileOutputStream(file);
        try {
            out.write(source.getBytes(PluginRuntime.UTF8));
        } finally {
            out.close();
        }
    }

    static String readTextCapped(File file, int cap) {
        try {
            InputStream in = new java.io.FileInputStream(file);
            try {
                ByteArrayOutputStream out =
                        new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    out.write(buffer, 0, n);
                    if (out.size() > cap) return null;
                }
                return new String(out.toByteArray(), PluginRuntime.UTF8);
            } finally {
                in.close();
            }
        } catch (Exception e) {
            return null;
        }
    }

    static String lastLine(String text) {
        if (text == null) return "";
        String[] lines = text.split("\n");
        for (int i = lines.length - 1; i >= 0; i--) {
            String line = lines[i].trim();
            if (line.length() > 0) {
                return line.length() > 160
                        ? line.substring(0, 160) : line;
            }
        }
        return "";
    }

    static long longProperty(String name, long fallback) {
        try {
            String value = System.getProperty(name);
            if (value != null) return Long.parseLong(value.trim());
        } catch (Exception ignored) {}
        return fallback;
    }

}
