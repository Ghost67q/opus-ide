package com.opus.engine.buildgradler;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


/**
 * compileSdk/minor e build-tools declarados: direto,
 * variavel de versions.gradle/buildSrc/
 * gradle.properties, catalogo (compile-sdk/build-
 * tools), mapa [compileSdk: 34], referencia
 * (libs.versions.x, Versions.x) e release(36) do DSL
 * novo. Sem declaracao, 0/null: nada chutado.
 */
final class GradleSdkDetect {

    private GradleSdkDetect() {}

    /**
     * compileSdk declarado, direto ou via referencia
     * (libs.versions.compileSdk.get().toInt(),
     * Versions.compileSdk, rootProject.ext.x, variavel
     * de versions.gradle/buildSrc/gradle.properties,
     * catalogo compile-sdk, mapa [compileSdk: 34],
     * release(36) do DSL novo). Vale o maior declarado
     * entre modulos. Sem declaracao: 0, nao 34 chutado
     * -- platform errada baixada em silencio custa mais
     * que o erro nomeado de quem chama.
     */
    static int compileSdk(
            List<GradleProjectFiles.Source> sources) {
        int sdk = 0;
        for (String name : new String[] {
                "compileSdk", "compileSdkVersion"}) {
            Integer value = GradleVariables.intVariable(sources, name);
            if (value != null && plausibleSdk(value)) {
                sdk = Math.max(sdk, value);
            }
        }
        Pattern direct = Pattern.compile(
                "(?<![A-Za-z])compileSdk(?:Version)?"
                + "\\s*(?:=\\s*release\\s*\\(|\\(\\s*|=\\s*"
                + "|:\\s*|\\s+)[\"']?([0-9]{2})\\b");
        Pattern reference = Pattern.compile(
                "(?<![A-Za-z])compileSdk(?:Version)?"
                + "\\s*(?:=|\\()\\s*([A-Za-z_]"
                + "[A-Za-z0-9_.]*)");
        for (GradleProjectFiles.Source source : sources) {
            Matcher matcher = direct.matcher(source.text);
            while (matcher.find()) {
                int value = Integer.parseInt(matcher.group(1));
                if (plausibleSdk(value)) {
                    sdk = Math.max(sdk, value);
                }
            }
            Matcher ref = reference.matcher(source.text);
            while (ref.find()) {
                Integer value = GradleVariables.resolveIntRef(sources,
                        ref.group(1));
                if (value != null && plausibleSdk(value)) {
                    sdk = Math.max(sdk, value);
                }
            }
        }
        return sdk;
    }

    private static boolean plausibleSdk(int value) {
        return value >= 14 && value <= 45;
    }

    /** compileSdkMinor do projeto (0 se nao declara). */
    static int compileSdkMinor(
            List<GradleProjectFiles.Source> sources) {
        Pattern direct = Pattern.compile(
                "(?:compileSdkMinor|minorApiLevel)"
                + "\\s*(?:=|\\(|:)\\s*[\"']?([0-9]+)");
        Pattern reference = Pattern.compile(
                "compileSdkMinor\\s*(?:=|\\()\\s*([A-Za-z_]"
                + "[A-Za-z0-9_.]*)");
        for (GradleProjectFiles.Source source : sources) {
            Matcher matcher = direct.matcher(source.text);
            if (matcher.find()) {
                return Integer.parseInt(matcher.group(1));
            }
            Matcher ref = reference.matcher(source.text);
            while (ref.find()) {
                Integer value = GradleVariables.resolveIntRef(sources,
                        ref.group(1));
                if (value != null) return value;
            }
        }
        for (String name : new String[] {
                "compileSdkMinor", "minorApiLevel"}) {
            Integer value = GradleVariables.intVariable(sources, name);
            if (value != null) return value;
        }
        return 0;
    }

    /**
     * buildToolsVersion declarado (direto, variavel,
     * catalogo build-tools, referencia); sem declarar, o
     * padrao do AGP detectado -- e a versao que o AGP
     * procura no SDK, entao e ela que a configuracao
     * inicial instala (com o aapt2 ARM no lugar do x86).
     * AGP desconhecido acompanha o compileSdk, como
     * antes; sem nenhum dos dois, null (nada chutado).
     */
    static String buildToolsVersion(
            List<GradleProjectFiles.Source> sources,
            int compileSdk) {
        // Uso direto, inclusive Groovy sem '=':
        // buildToolsVersion '33.0.2'.
        Pattern direct = Pattern.compile(
                "buildToolsVersion\\s*(?:=|\\(|\\s)\\s*[\"']"
                + GradleVariables.VERSION + "[\"']");
        for (GradleProjectFiles.Source source : sources) {
            Matcher matcher = direct.matcher(source.text);
            if (matcher.find()) return matcher.group(1);
        }
        for (String name : new String[] {
                "buildToolsVersion", "buildTools"}) {
            String value = GradleVariables.versionVariable(sources, name);
            if (value != null) return value;
        }
        Pattern reference = Pattern.compile(
                "buildToolsVersion\\s*(?:=|\\()\\s*([A-Za-z_]"
                + "[A-Za-z0-9_.]*)");
        for (GradleProjectFiles.Source source : sources) {
            Matcher ref = reference.matcher(source.text);
            while (ref.find()) {
                String value = GradleVariables.resolveVersionRef(sources,
                        ref.group(1));
                if (value != null) return value;
            }
        }
        String agpDefault = GradleVersions
                .defaultBuildTools(GradleAgpDetect.agpVersion(sources));
        if (agpDefault != null) return agpDefault;
        return compileSdk > 0 ? compileSdk + ".0.0" : null;
    }

}
