package com.opus.ide.screens.project.explorer;

import com.opus.ui.core.I18n;

import com.opus.engine.Files;

import java.io.File;
import java.io.IOException;

/**
 * Operações de arquivo do Explorer, sem interface.
 *
 * Copiar, mover, duplicar, validar nomes e impedir operação
 * inválida (mover uma pasta para dentro dela mesma ou de um
 * descendente). Quem chama roda isto fora da thread da tela
 * e trata o erro para o usuário.
 */
public final class FileOperations {

    private FileOperations() {}

    /** Nome de um segmento só: sem barra nem caractere proibido. */
    public static boolean isValidName(String name) {
        if (name == null) return false;
        String trimmed = name.trim();
        if (trimmed.isEmpty() || trimmed.equals(".")
                || trimmed.equals("..")) return false;
        String forbidden = "/\\:*?\"<>|";
        for (int i = 0; i < trimmed.length(); i++) {
            if (forbidden.indexOf(trimmed.charAt(i)) >= 0) return false;
        }
        return true;
    }

    /** Caminho relativo de criação: cada trecho válido. */
    public static boolean isValidRelativePath(String path) {
        if (path == null || path.trim().isEmpty()) return false;
        String[] parts = path.trim().split("/");
        for (String part : parts) {
            if (!isValidName(part)) return false;
        }
        return true;
    }

    /** true se child é o próprio parent ou está dentro dele. */
    public static boolean isInsideOrSame(File parent, File child) {
        try {
            String parentPath = parent.getCanonicalPath();
            String childPath = child.getCanonicalPath();
            return childPath.equals(parentPath)
                    || childPath.startsWith(parentPath + File.separator);
        } catch (IOException e) {
            return false;
        }
    }

    /** Copia arquivo ou pasta inteira para um destino novo. */
    public static void copyRecursive(File source, File target)
            throws IOException {
        if (source.isDirectory()) {
            if (!target.exists() && !target.mkdirs()) {
                throw new IOException(I18n.t("s_ui_couldn_t_create") + target.getName());
            }
            File[] children = source.listFiles();
            if (children == null) {
                throw new IOException(I18n.t("s_ui_no_access_to") + source.getName());
            }
            for (File child : children) {
                copyRecursive(child, new File(target, child.getName()));
            }
        } else {
            File parent = target.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                throw new IOException(I18n.t("s_ui_couldn_t_create_the_destination_folder"));
            }
            Files.copy(source, target);
        }
    }

    /** Move; se o rename falhar (outro volume), copia e apaga. */
    public static void move(File source, File target) throws IOException {
        File parent = target.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException(I18n.t("s_ui_couldn_t_create_the_destination_folder"));
        }
        if (source.renameTo(target)) return;
        copyRecursive(source, target);
        Files.deleteRecursive(source);
        if (source.exists()) {
            throw new IOException(I18n.t("s_ui_copied_but_couldn_t_delete_the_source"));
        }
    }

    public static void delete(File target) throws IOException {
        Files.deleteRecursive(target);
        if (target.exists()) {
            throw new IOException(I18n.t("s_ui_couldn_t_delete") + target.getName());
        }
    }

    /**
     * Nome livre para duplicar/manter os dois:
     * "Main.java" -> "Main (cópia).java" -> "Main (cópia 2).java".
     */
    public static File uniqueTarget(File dir, String name, String copyWord) {
        File first = new File(dir, name);
        if (!first.exists()) return first;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        File candidate = new File(dir, base + " (" + copyWord + ")" + ext);
        int number = 2;
        while (candidate.exists()) {
            candidate = new File(dir,
                    base + " (" + copyWord + " " + number + ")" + ext);
            number++;
        }
        return candidate;
    }
}
