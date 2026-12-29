package com.opus.engine.buildgradler;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


/**
 * Versao do AGP declarada: classpath literal/
 * interpolado, plugin DSL (app/library/dynamic-
 * feature/test), catalogo inline/sub-tabela com
 * version/version.ref e variavel de script irmao/
 * buildSrc/gradle.properties. Null quando nao acha:
 * nomeado no log de quem chama, nunca adivinhado.
 */
final class GradleAgpDetect {

    private GradleAgpDetect() {}

    // Plugin Android que carrega a versao do AGP.
    private static final String ANDROID_PLUGIN =
            "com\\.android\\.(?:application|library"
            + "|dynamic-feature|test)";

    private static final String VERSION =
            GradleVariables.VERSION;

    /**
     * Versao do AGP do projeto ("7.4.0-rc03"). Null se
     * nao achar em nenhuma forma -- null nomeado no log
     * de quem chama, nunca versao adivinhada.
     */
    static String agpVersion(
            List<GradleProjectFiles.Source> sources) {
        String direct = agpDirect(sources);
        if (direct != null) return direct;
        String referenced = agpReferenced(sources);
        if (referenced != null) return referenced;
        String catalog = agpFromCatalog(sources);
        if (catalog != null) return catalog;
        // Variavel de versao do AGP em script/catalogo/
        // properties/buildSrc, com plausibilidade: nome
        // generico (android/agp) com valor fora da faixa
        // de AGP e outra coisa (kotlin 1.9, sdk 34.0).
        for (String name : new String[] {
                "android_gradle_plugin", "androidGradlePlugin",
                "androidPluginVersion", "agpVersion",
                "agp_version", "agp", "android"}) {
            String found = GradleVariables.versionVariable(sources, name);
            if (found != null && plausibleAgp(found)) {
                return found;
            }
        }
        return null;
    }

    /** Classpath literal e plugin DSL com version literal. */
    private static String agpDirect(
            List<GradleProjectFiles.Source> sources) {
        Pattern[] patterns = {
            Pattern.compile("com\\.android\\.tools\\.build"
                    + ":gradle:" + VERSION),
            // id("com.android.application") version "8.5.2"
            // e id 'com.android.library' version '8.5.2',
            // sem atravessar o proximo id/alias do bloco
            // (a versao dele nao e a do AGP).
            Pattern.compile(ANDROID_PLUGIN
                    + "(?:(?!\\bid\\s*\\(?\\s*[\"']"
                    + "|\\balias\\s*\\().){0,160}?"
                    + "version\\s*=?\\s*[\"']"
                    + VERSION + "[\"']",
                    Pattern.DOTALL),
        };
        for (GradleProjectFiles.Source source : sources) {
            for (Pattern pattern : patterns) {
                Matcher matcher = pattern.matcher(source.text);
                if (matcher.find()) return matcher.group(1);
            }
        }
        return null;
    }

    /**
     * AGP via referencia: classpath interpolado/concatenado
     * ("...:gradle:$agpVersion", "${versions.agp}",
     * '...:gradle:' + versions.agp) e plugin DSL com
     * version vindo de catalogo/variavel
     * (version libs.versions.agp.get()).
     */
    private static String agpReferenced(
            List<GradleProjectFiles.Source> sources) {
        Pattern[] patterns = {
            Pattern.compile("com\\.android\\.tools\\.build"
                    + ":gradle:\\$\\{?([A-Za-z_]"
                    + "[A-Za-z0-9_.]*)\\}?"),
            Pattern.compile("com\\.android\\.tools\\.build"
                    + ":gradle:[\"']\\s*\\+\\s*([A-Za-z_]"
                    + "[A-Za-z0-9_.]*)"),
            Pattern.compile(ANDROID_PLUGIN
                    + "(?:(?!\\bid\\s*\\(?\\s*[\"']"
                    + "|\\balias\\s*\\().){0,160}?"
                    + "version\\s*=?\\s*\\(?\\s*([A-Za-z_]"
                    + "[A-Za-z0-9_.]*)",
                    Pattern.DOTALL),
        };
        for (GradleProjectFiles.Source source : sources) {
            for (Pattern pattern : patterns) {
                Matcher matcher = pattern.matcher(source.text);
                while (matcher.find()) {
                    String found = GradleVariables.resolveVersionRef(sources,
                            matcher.group(1));
                    if (found != null && plausibleAgp(found)) {
                        return found;
                    }
                }
            }
        }
        return null;
    }

    /**
     * Catalogo: entrada de plugin Android com version ou
     * version.ref, na mesma tabela inline (ordem livre,
     * pode quebrar linha) ou sub-tabela [plugins.x].
     * A busca fica dentro do segmento da entrada: o
     * version.ref do plugin vizinho nao vaza.
     */
    private static String agpFromCatalog(
            List<GradleProjectFiles.Source> sources) {
        Pattern id = Pattern.compile(
                "id\\s*=\\s*[\"']" + ANDROID_PLUGIN + "[\"']");
        Pattern version = Pattern.compile(
                "version\\s*=\\s*[\"']" + VERSION + "[\"']");
        Pattern ref = Pattern.compile(
                "version\\.ref\\s*=\\s*[\"']"
                + "([A-Za-z0-9_.-]+)[\"']");
        for (GradleProjectFiles.Source source : sources) {
            if (!source.file.getName().endsWith(".toml")) {
                continue;
            }
            Matcher matcher = id.matcher(source.text);
            while (matcher.find()) {
                String segment = catalogSegment(source.text,
                        matcher.start(), matcher.end());
                Matcher refMatcher = ref.matcher(segment);
                if (refMatcher.find()) {
                    String found = GradleVariables.versionVariable(sources,
                            refMatcher.group(1));
                    if (found != null) return found;
                }
                Matcher versionMatcher =
                        version.matcher(segment);
                if (versionMatcher.find()) {
                    return versionMatcher.group(1);
                }
            }
        }
        return null;
    }

    /** Trecho da entrada do catalogo em volta do id. */
    private static String catalogSegment(String text,
            int start, int end) {
        int open = text.lastIndexOf('{', start);
        int close = text.indexOf('}', end);
        int prevClose = text.lastIndexOf('}', start);
        if (open > prevClose && close > end) {
            return text.substring(open, close + 1);
        }
        // Sub-tabela: da secao anterior ate a proxima.
        int section = text.lastIndexOf("\n[", start);
        int next = text.indexOf("\n[", end);
        return text.substring(section < 0 ? 0 : section,
                next < 0 ? text.length() : next);
    }

    private static boolean plausibleAgp(String version) {
        int major = GradleVersions.parseVersion(version)[0];
        return major >= 3 && major <= 12;
    }

    static int agpMajor(
            List<GradleProjectFiles.Source> sources) {
        String version = agpVersion(sources);
        return version == null ? 0
                : GradleVersions.parseVersion(version)[0];
    }

}
