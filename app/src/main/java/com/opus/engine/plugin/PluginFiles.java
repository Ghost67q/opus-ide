package com.opus.engine.plugin;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** IO de texto e remocao recursiva dos plugins. */
final class PluginFiles {

    private PluginFiles() {}

    static String readText(File file) throws IOException {
        InputStream in = new FileInputStream(file);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) != -1) {
                out.write(buffer, 0, n);
            }
            return new String(out.toByteArray(), PluginStore.UTF8);
        } finally {
            in.close();
        }
    }

    static void writeText(File file, String text)
            throws IOException {
        OutputStream out = new FileOutputStream(file);
        try {
            out.write(text.getBytes(PluginStore.UTF8));
        } finally {
            out.close();
        }
    }

    static void deleteRecursive(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (int i = 0; i < children.length; i++) {
                    deleteRecursive(children[i]);
                }
            }
        }
        file.delete();
    }

    static String shortMessage(Exception e) {
        String message = e.getMessage();
        if (message == null || message.length() == 0) {
            return e.getClass().getSimpleName();
        }
        return message.length() > 120
                ? message.substring(0, 120) : message;
    }
}
