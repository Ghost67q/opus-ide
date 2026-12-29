package com.opus.engine.buildgradler;



/**
 * Mensagem de falha com causa nomeada e rotulo de
 * progresso por linha da saida do Gradle.
 */
final class GradleOutput {

    private GradleOutput() {}

    /** Falha do Gradle com causa nomeada quando conhecida. */
    static String gradleFailureMessage(int exit) {
        if (GradleRunState.lastNativeGlibc) {
            return "processador com nativo glibc"
                    + " (libc.so.6) incompativel com o"
                    + " Android/bionic (exit " + exit + ")"
                    + (GradleRunState.nativeFixApplied
                            ? "; correcao sqlite-jdbc Android"
                                    + " ja estava ligada"
                                    + (GradleRunState.lastNativeAndroidFailure
                                            != null
                                            ? " e a .so Android"
                                                    + " falhou no"
                                                    + " dlopen: "
                                                    + GradleRunState.lastNativeAndroidFailure
                                                    + " (o loader"
                                                    + " caiu pra"
                                                    + " .so glibc"
                                                    + " do jar)"
                                            : " e nao bastou")
                            : "; correcao nao aplicada");
        }
        if (GradleRunState.lastIncompatibleJdk) {
            return "Gradle " + GradleRunState.currentGradleVersion
                    + " incompativel com o JDK "
                    + GradleRunState.currentJdkVersion
                    + " (exit " + exit + "): este Gradle"
                    + " aceita JDK ate "
                    + GradleDetect.maxDaemonJdk(
                            GradleRunState.currentGradleVersion)
                    + "; confira o wrapper/criterio de JVM"
                    + " do projeto";
        }
        return "Gradle falhou (exit " + exit + ")";
    }

    /** Rotulo de progresso pra linha da saida do Gradle. */
    static String stepForLine(String shown) {
        if (shown.startsWith("Starting a Gradle Daemon")) {
            return "Gradle \u00b7 subindo daemon";
        }
        if (shown.startsWith("> Configure project")) {
            String rest = shown.substring(
                    "> Configure project".length()).trim();
            return "Gradle \u00b7 configurando"
                    + (rest.isEmpty() ? " projeto"
                            : " " + rest);
        }
        if (shown.startsWith("> Task ")) {
            String rest = shown.substring(7).trim();
            int space = rest.indexOf(' ');
            String task = space > 0
                    ? rest.substring(0, space) : rest;
            int colon = task.lastIndexOf(':');
            String name = colon >= 0
                    ? task.substring(colon + 1) : task;
            String module = colon > 0
                    ? task.substring(0, colon) : "";
            return "Gradle \u00b7 " + name
                    + (module.isEmpty() || ":app".equals(module)
                            ? "" : " (" + module + ")");
        }
        if (shown.startsWith("Download http")
                || shown.startsWith("Downloading http")) {
            return "Gradle \u00b7 baixando dependencias";
        }
        if (shown.startsWith("BUILD SUCCESSFUL")) {
            return "Gradle \u00b7 empacotando APK";
        }
        return null;
    }
}
