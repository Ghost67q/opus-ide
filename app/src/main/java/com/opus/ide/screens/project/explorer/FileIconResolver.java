package com.opus.ide.screens.project.explorer;

import java.util.Locale;

/**
 * Nome do ícone (Iconify) de cada arquivo e pasta.
 *
 * Usa o Icon Manager que a IDE já tem: aqui só se decide qual
 * nome pedir. Marcas de linguagem vêm do simple-icons e os
 * genéricos do lucide, todos monocromáticos para tingir com
 * o papel de cor do tema (nada de cor fixa fora do tema).
 * Nomes conferidos no Iconify antes de entrar nesta tabela.
 */
public final class FileIconResolver {

    private FileIconResolver() {}

    public static String iconFor(FileNode node, boolean expanded) {
        if (node.directory) return folderIcon(node.name, expanded);
        return fileIcon(node.name);
    }

    public static String folderIcon(String name, boolean expanded) {
        String lower = name.toLowerCase(Locale.US);
        if (lower.equals(".git") || lower.equals(".github")) {
            return "folder-git-2";
        }
        if (lower.equals("src") || lower.equals("java")
                || lower.equals("kotlin")) {
            return "folder-code";
        }
        if (lower.equals("build") || lower.equals(".gradle")) {
            return "folder-cog";
        }
        return expanded ? "folder-open" : "folder";
    }

    public static String fileIcon(String name) {
        String lower = name.toLowerCase(Locale.US);

        // Arquivos especiais pelo nome, não só pela extensão.
        if (lower.equals("androidmanifest.xml")) return "simple-icons:android";
        if (lower.equals("package.json")
                || lower.equals("package-lock.json")) return "simple-icons:npm";
        if (lower.equals("build.gradle") || lower.equals("settings.gradle")
                || lower.equals("build.gradle.kts")
                || lower.equals("settings.gradle.kts")
                || lower.equals("gradle.properties")
                || lower.equals("gradlew")) return "simple-icons:gradle";
        if (lower.equals(".gitignore") || lower.equals(".gitattributes")
                || lower.equals(".gitmodules")) return "simple-icons:git";
        if (lower.equals("dockerfile")
                || lower.startsWith("docker-compose")) {
            return "simple-icons:docker";
        }
        if (lower.equals("makefile") || lower.equals("cmakelists.txt")) {
            return "terminal";
        }
        if (lower.equals("license") || lower.startsWith("license.")) {
            return "scale";
        }
        if (lower.equals("readme") || lower.startsWith("readme.")) {
            return "book-open";
        }
        if (lower.endsWith(".keystore") || lower.endsWith(".jks")) {
            return "file-key";
        }

        int dot = lower.lastIndexOf('.');
        String ext = dot > 0 ? lower.substring(dot + 1) : "";
        if (ext.equals("java")) return "simple-icons:openjdk";
        if (ext.equals("kt") || ext.equals("kts")) return "simple-icons:kotlin";
        if (ext.equals("js") || ext.equals("mjs") || ext.equals("cjs")) {
            return "simple-icons:javascript";
        }
        if (ext.equals("ts") || ext.equals("tsx")) {
            return "simple-icons:typescript";
        }
        if (ext.equals("html") || ext.equals("htm")) {
            return "simple-icons:html5";
        }
        if (ext.equals("css") || ext.equals("scss") || ext.equals("sass")) {
            return "simple-icons:css";
        }
        if (ext.equals("json")) return "simple-icons:json";
        if (ext.equals("md") || ext.equals("markdown")) {
            return "simple-icons:markdown";
        }
        if (ext.equals("py")) return "simple-icons:python";
        if (ext.equals("c") || ext.equals("h")) return "simple-icons:c";
        if (ext.equals("cpp") || ext.equals("cc") || ext.equals("cxx")
                || ext.equals("hpp")) return "simple-icons:cplusplus";
        if (ext.equals("rs")) return "simple-icons:rust";
        if (ext.equals("php")) return "simple-icons:php";
        if (ext.equals("dart")) return "simple-icons:dart";
        if (ext.equals("go")) return "simple-icons:go";
        if (ext.equals("yml") || ext.equals("yaml")) {
            return "simple-icons:yaml";
        }
        if (ext.equals("sh") || ext.equals("bash") || ext.equals("zsh")) {
            return "simple-icons:gnubash";
        }
        if (ext.equals("svg")) return "simple-icons:svg";
        if (ext.equals("xml")) return "file-code";
        if (ext.equals("gradle")) return "simple-icons:gradle";
        if (ext.equals("jar") || ext.equals("aar")) return "file-archive";
        if (ext.equals("apk")) return "simple-icons:android";
        if (ext.equals("zip") || ext.equals("tar") || ext.equals("gz")
                || ext.equals("rar") || ext.equals("7z")) {
            return "file-archive";
        }
        if (ext.equals("png") || ext.equals("jpg") || ext.equals("jpeg")
                || ext.equals("gif") || ext.equals("webp")
                || ext.equals("bmp") || ext.equals("ico")) {
            return "file-image";
        }
        if (ext.equals("pdf")) return "file-text";
        if (ext.equals("txt") || ext.equals("log") || ext.equals("csv")) {
            return "file-text";
        }
        if (ext.equals("properties") || ext.equals("cfg")
                || ext.equals("ini") || ext.equals("toml")
                || ext.equals("env") || ext.equals("pro")) {
            return "file-cog";
        }
        if (ext.equals("mp3") || ext.equals("wav") || ext.equals("ogg")) {
            return "file-audio";
        }
        if (ext.equals("mp4") || ext.equals("mkv") || ext.equals("webm")) {
            return "file-video";
        }
        if (ext.equals("ttf") || ext.equals("otf") || ext.equals("woff")
                || ext.equals("woff2")) return "file-type";
        return "file";
    }
}
