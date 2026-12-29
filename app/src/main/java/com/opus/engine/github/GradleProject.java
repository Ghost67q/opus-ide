package com.opus.engine.github;


import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Leitura de projeto Gradle/Android Studio para a
 * deteccao de config (GithubImport.detectConfig):
 * settings, modulos, variaveis e nome do app. So le —
 * nunca escreve nem converte nada do projeto.
 */
public final class GradleProject {

    private GradleProject() {}

    /** Texto do settings.gradle(.kts), ou "". */
    public static String settingsText(File repoRoot) {
        String text = GradleModules.readIf(
                new File(repoRoot, "settings.gradle"));
        if (text.isEmpty()) {
            text = GradleModules.readIf(
                    new File(repoRoot, "settings.gradle.kts"));
        }
        return text;
    }

    /**
     * Módulos declarados no settings: include ':app',
     * ':features:home' e project(':x').projectDir.
     */
    public static List<File> settingsModules(File repoRoot) {
        List<File> out = new ArrayList<File>();
        String settings = settingsText(repoRoot);
        if (settings.isEmpty()) return out;
        Map<String, String> remap = new HashMap<String, String>();
        Matcher remapMatcher = Pattern.compile(
                "project\\s*\\(\\s*[\"'](:[\\w:.-]+)[\"']\\s*\\)"
                        + "\\s*\\.projectDir\\s*=\\s*"
                        + "(?:new\\s+File\\s*\\(\\s*rootDir\\s*,\\s*)?"
                        + "(?:file\\s*\\()?\\s*[\"']([^\"']+)[\"']")
                .matcher(settings);
        while (remapMatcher.find()) {
            remap.put(remapMatcher.group(1), remapMatcher.group(2));
        }
        Matcher include = Pattern.compile(
                "include\\s*\\(?\\s*([^)\\n]+)").matcher(settings);
        while (include.find()) {
            Matcher names = Pattern.compile("[\"'](:[\\w:.-]+)[\"']")
                    .matcher(include.group(1));
            while (names.find()) {
                String path = names.group(1);
                String dir = remap.containsKey(path)
                        ? remap.get(path)
                        : path.substring(1).replace(':', '/');
                File module = new File(repoRoot, dir);
                if (module.isDirectory() && !out.contains(module)) {
                    out.add(module);
                }
            }
        }
        return out;
    }

    public static String rootProjectName(File repoRoot) {
        return GradleModules.firstMatch(settingsText(repoRoot),
                "rootProject\\.name\\s*=\\s*[\"']([^\"']+)[\"']");
    }

    /**
     * Variáveis do projeto: gradle.properties, ext/def/val
     * dos build.gradle e [versions] do catálogo.
     */
    public static Map<String, String> variables(File repoRoot,
            String... gradleTexts) {
        Map<String, String> vars = new LinkedHashMap<String, String>();
        String properties = GradleModules.readIf(
                new File(repoRoot, "gradle.properties"));
        for (String line : properties.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;
            int eq = trimmed.indexOf('=');
            if (eq > 0) {
                vars.put(trimmed.substring(0, eq).trim(),
                        trimmed.substring(eq + 1).trim());
            }
        }
        String catalog = GradleModules.readIf(new File(repoRoot,
                "gradle/libs.versions.toml"));
        Matcher versions = Pattern.compile(
                "(?ms)^\\[versions\\]\\s*$(.*?)(?=^\\[|\\z)")
                .matcher(catalog);
        if (versions.find()) {
            Matcher entries = Pattern.compile(
                    "(?m)^([\\w.-]+)\\s*=\\s*\"([^\"]+)\"")
                    .matcher(versions.group(1));
            while (entries.find()) {
                vars.put(entries.group(1), entries.group(2));
                vars.put(entries.group(1).replace('-', '.'),
                        entries.group(2));
            }
        }
        // versions.gradle: versions.x / build_versions.x
        List<String> allTexts = new ArrayList<String>();
        for (String name : new String[]{"versions.gradle",
                "dependencies.gradle"}) {
            String text = GradleModules.readIf(
                    new File(repoRoot, name));
            if (!text.isEmpty()) allTexts.add(text);
        }
        for (String text : gradleTexts) {
            if (text != null) allTexts.add(text);
        }
        for (String text : allTexts) {
            Matcher dotted = Pattern.compile(
                    "([A-Za-z_]\\w*(?:\\.[A-Za-z_]\\w*)+)\\s*=\\s*"
                            + "(?:[\"']([^\"'$]+)[\"']|(\\d+))")
                    .matcher(text);
            while (dotted.find()) {
                String value = dotted.group(2) != null
                        ? dotted.group(2) : dotted.group(3);
                if (!vars.containsKey(dotted.group(1))) {
                    vars.put(dotted.group(1), value);
                }
            }
        }
        for (String text : allTexts) {
            Matcher matcher = Pattern.compile(
                    "(?:ext\\.|def\\s+|val\\s+|var\\s+)?"
                            + "([A-Za-z_]\\w*)\\s*=\\s*"
                            + "[\"']([^\"'$]+)[\"']")
                    .matcher(text);
            while (matcher.find()) {
                if (!vars.containsKey(matcher.group(1))) {
                    vars.put(matcher.group(1), matcher.group(2));
                }
            }
            Matcher numbers = Pattern.compile(
                    "(?:ext\\.|def\\s+|val\\s+)([A-Za-z_]\\w*)"
                            + "\\s*=\\s*(\\d+)").matcher(text);
            while (numbers.find()) {
                if (!vars.containsKey(numbers.group(1))) {
                    vars.put(numbers.group(1), numbers.group(2));
                }
            }
        }
        return vars;
    }

    /** Resolve $var, ${var} e ${rootProject.ext.var}. */
    public static String interpolate(String text,
                                     Map<String, String> vars) {
        if (text == null || vars == null || vars.isEmpty()) {
            return text == null ? "" : text;
        }
        String out = text;
        for (int pass = 0; pass < 3; pass++) {
            Matcher matcher = Pattern.compile(
                    "\\$\\{(?:rootProject\\.ext\\.|ext\\.)?"
                            + "([\\w.-]+)\\}|\\$([A-Za-z_][\\w.]*)")
                    .matcher(out);
            StringBuffer buffer = new StringBuffer();
            boolean changed = false;
            while (matcher.find()) {
                String key = matcher.group(1) != null
                        ? matcher.group(1) : matcher.group(2);
                String value = vars.get(key);
                if (value == null) {
                    value = vars.get(key.replace('-', '.'));
                }
                if (value != null) changed = true;
                matcher.appendReplacement(buffer,
                        Matcher.quoteReplacement(
                                value == null ? matcher.group(0)
                                        : value));
            }
            matcher.appendTail(buffer);
            out = buffer.toString();
            if (!changed) break;
        }
        return out;
    }

    /** Nome do app em res/values/strings.xml (app_name). */
    public static String appName(File srcMain) {
        String[] candidates = {
                "res/values/strings.xml",
                "res/values-pt/strings.xml",
                "res/values-pt-rBR/strings.xml",
        };
        for (String candidate : candidates) {
            String text = GradleModules.readIf(
                    new File(srcMain, candidate));
            String name = GradleModules.firstMatch(text,
                    "name\\s*=\\s*\"app_name\"[^>]*>([^<]+)<");
            if (!name.isEmpty() && !name.startsWith("@")) {
                return name.trim();
            }
        }
        return "";
    }

}
