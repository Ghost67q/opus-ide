package com.opus.engine.buildgradler;

import java.io.File;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


/**
 * Identidade Gradle do projeto: e projeto Gradle,
 * versao do wrapper e criterio de JVM do daemon.
 */
final class GradleWrapper {

    private GradleWrapper() {}

    static boolean isGradleProject(File dir) {
        if (dir == null || !dir.isDirectory()) return false;
        boolean settings = new File(dir, "settings.gradle").isFile()
                || new File(dir, "settings.gradle.kts").isFile();
        boolean rootBuild = new File(dir, "build.gradle").isFile()
                || new File(dir, "build.gradle.kts").isFile();
        boolean wrapper = new File(dir,
                "gradle/wrapper/gradle-wrapper.properties").isFile();
        // Projeto de modulo unico sem settings (o Gradle
        // assume um vazio) tambem e Gradle: wrapper +
        // build da raiz nao acontece por acaso.
        return (settings && (rootBuild || wrapper))
                || (wrapper && rootBuild);
    }

    /**
     * Versao declarada no wrapper, ou null quando nao da
     * pra detectar (sem properties, sem distributionUrl
     * ou URL sem gradle-X.Y). Null e nao um chute: baixar
     * distribuicao adivinhada e baixar a peca errada;
     * quem chama falha com erro nomeado
     * (GradleDetect.detectionError). Qualificador de
     * pre-release (-rc-1/-milestone-1) faz parte da
     * versao que o download pede.
     */
    static String wrapperVersion(File projectDir) {
        if (projectDir == null) return null;
        File props = new File(projectDir,
                "gradle/wrapper/gradle-wrapper.properties");
        String text = GradleProjectFiles.readQuiet(props);
        if (text == null) return null;
        for (String line : text.split("\n")) {
            String t = line.trim();
            if (t.startsWith("#") || t.startsWith("!")) continue;
            if (!t.startsWith("distributionUrl")) continue;
            int eq = t.indexOf('=');
            if (eq < 0) continue;
            String url = t.substring(eq + 1).trim()
                    .replace("\\:", ":").replace("\\=", "=");
            Matcher matcher = Pattern.compile(
                    "gradle-([0-9]+\\.[0-9]+(?:\\.[0-9]+)?)"
                    + "(?:-(rc-[0-9]+|milestone-[0-9]+"
                    + "|snapshot))?"
                    + "(?:-(?:bin|all))?(?:\\.zip|/|$)")
                    .matcher(url);
            if (matcher.find()) {
                return matcher.group(2) == null
                        ? matcher.group(1)
                        : matcher.group(1) + "-"
                                + matcher.group(2);
            }
            return null;
        }
        return null;
    }

    /**
     * Criterio de JVM do daemon declarado pelo projeto
     * (gradle/gradle-daemon-jvm.properties), 0 se nao
     * declara. Aceita espaco em volta do '=' e "21.0".
     * Lido da fonte; a adaptacao na copia e do
     * GradleEngine.
     */
    static int daemonCriteriaJdk(File projectDir) {
        if (projectDir == null) return 0;
        String text = GradleProjectFiles.readQuiet(new File(projectDir,
                "gradle/gradle-daemon-jvm.properties"));
        if (text == null) return 0;
        Matcher matcher = Pattern.compile(
                "(?m)^\\s*toolchainVersion\\s*=\\s*\"?"
                + "([0-9]+)").matcher(text);
        return matcher.find()
                ? Integer.parseInt(matcher.group(1)) : 0;
    }

}
