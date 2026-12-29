package com.opus.engine.buildgradler;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


/**
 * Variavel de versao/inteiro declarada no projeto e
 * resolucao de referencia (libs.versions.x, Versions.x,
 * $variavel) pelo nome normalizado.
 */
final class GradleVariables {

    private GradleVariables() {}

    static final String VERSION =
            "([0-9]+\\.[0-9]+(?:\\.[0-9]+)?"
            + "(?:-[A-Za-z0-9.]+)?)";

    /**
     * Valor de variavel de versao: nome = 'x.y.z' (com ou
     * sem prefixo versions./ext./const val, tipo Kotlin
     * opcional, mapa nome: 'x.y.z', TOML e properties sem
     * aspas). Nome casa normalizado: compileSdk,
     * compile-sdk, compile_sdk e COMPILE_SDK sao o mesmo
     * nome (o catalogo usa kebab, o acessor camel).
     * Primeira fonte na ordem de prioridade manda.
     */
    static String versionVariable(
            List<GradleProjectFiles.Source> sources,
            String name) {
        String wanted = normalize(name);
        Pattern quoted = Pattern.compile(
                "(?:^|[\\s.{\\[,;])([A-Za-z_][A-Za-z0-9_-]*)"
                + "\\s*(?::\\s*[A-Za-z][A-Za-z0-9<>]*)?"
                + "\\s*[:=]\\s*[\"']" + VERSION + "[\"']");
        Pattern properties = Pattern.compile(
                "(?m)^\\s*([A-Za-z_][A-Za-z0-9_.-]*)"
                + "\\s*=\\s*" + VERSION + "\\s*$");
        for (GradleProjectFiles.Source source : sources) {
            Matcher matcher = quoted.matcher(source.text);
            while (matcher.find()) {
                if (normalize(matcher.group(1))
                        .equals(wanted)) {
                    return matcher.group(2);
                }
            }
            if (source.file.getName()
                    .endsWith(".properties")) {
                Matcher prop = properties
                        .matcher(source.text);
                while (prop.find()) {
                    if (normalize(lastSegment(prop.group(1)))
                            .equals(wanted)) {
                        return prop.group(2);
                    }
                }
            }
        }
        return null;
    }

    /** Valor inteiro de variavel (34 ou "34"), ou null. */
    static Integer intVariable(
            List<GradleProjectFiles.Source> sources,
            String name) {
        String wanted = normalize(name);
        Pattern pattern = Pattern.compile(
                "(?:^|[\\s.{\\[,;])([A-Za-z_][A-Za-z0-9_-]*)"
                + "\\s*(?::\\s*[A-Za-z][A-Za-z0-9<>]*)?"
                + "\\s*[:=]\\s*[\"']?([0-9]+)[\"']?\\b");
        Pattern properties = Pattern.compile(
                "(?m)^\\s*([A-Za-z_][A-Za-z0-9_.-]*)"
                + "\\s*=\\s*([0-9]+)\\s*$");
        Integer best = null;
        for (GradleProjectFiles.Source source : sources) {
            Matcher matcher = pattern.matcher(source.text);
            while (matcher.find()) {
                if (normalize(matcher.group(1))
                        .equals(wanted)) {
                    int value = Integer.parseInt(
                            matcher.group(2));
                    // compileSdk: vale o maior entre
                    // modulos; quem chama filtra a faixa.
                    if (best == null || value > best) {
                        best = value;
                    }
                }
            }
            if (source.file.getName()
                    .endsWith(".properties")) {
                Matcher prop = properties
                        .matcher(source.text);
                while (prop.find()) {
                    if (normalize(lastSegment(prop.group(1)))
                            .equals(wanted)) {
                        int value = Integer.parseInt(
                                prop.group(2));
                        if (best == null || value > best) {
                            best = value;
                        }
                    }
                }
            }
        }
        return best;
    }

    /**
     * Resolve referencia de versao (libs.versions.agp,
     * versions.agp, $agpVersion ja sem $) pelo ultimo
     * segmento significativo.
     */
    static String resolveVersionRef(
            List<GradleProjectFiles.Source> sources,
            String ref) {
        String name = refName(ref);
        return name == null ? null
                : versionVariable(sources, name);
    }

    static Integer resolveIntRef(
            List<GradleProjectFiles.Source> sources,
            String ref) {
        String name = refName(ref);
        return name == null ? null : intVariable(sources, name);
    }

    /**
     * Nome da variavel numa referencia: tira .get()/
     * .toInt() ja sem parenteses no grupo, prefixos de
     * caminho e palavras que nao sao variavel.
     */
    private static String refName(String ref) {
        if (ref == null) return null;
        String[] parts = ref.split("\\.");
        for (int i = parts.length - 1; i >= 0; i--) {
            String part = parts[i];
            if (part.equals("get") || part.equals("toInt")
                    || part.equals("toString")
                    || part.equals("versions")
                    || part.equals("libs")
                    || part.equals("ext")
                    || part.equals("release")) {
                continue;
            }
            return part;
        }
        return null;
    }

    private static String lastSegment(String dotted) {
        int dot = dotted.lastIndexOf('.');
        return dot < 0 ? dotted : dotted.substring(dot + 1);
    }

    private static String normalize(String name) {
        return name.toLowerCase(java.util.Locale.US)
                .replace("-", "").replace("_", "");
    }

}
