package com.opus.engine.buildgradler;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


/**
 * Matematica de versao e matrizes de compatibilidade
 * (Gradle x JDK, AGP x Gradle, AGP x build-tools).
 * Regras oficiais, sem leitura de arquivo: quem le o
 * projeto e GradleProjectFiles/GradleAgpDetect,
 * quem executa e GradleEngine/GradleToolchain.
 */
final class GradleVersions {

    private GradleVersions() {}

    /** {major, minor, patch} de "7.5"/"8.9.1"; zeros se ilegivel. */
    static int[] parseVersion(String version) {
        int[] out = new int[3];
        if (version == null) return out;
        Matcher matcher = Pattern.compile(
                "([0-9]+)(?:\\.([0-9]+))?(?:\\.([0-9]+))?")
                .matcher(version.trim());
        if (!matcher.find()) return out;
        for (int i = 0; i < 3; i++) {
            String part = matcher.group(i + 1);
            out[i] = part == null ? 0 : Integer.parseInt(part);
        }
        return out;
    }

    /** Compara versoes completas (major.minor.patch). */
    static int compareVersions(String a, String b) {
        int[] va = parseVersion(a);
        int[] vb = parseVersion(b);
        for (int i = 0; i < 3; i++) {
            if (va[i] != vb[i]) return va[i] < vb[i] ? -1 : 1;
        }
        return 0;
    }

    /**
     * Maior JDK que roda o daemon desta versao do Gradle
     * (matriz oficial docs.gradle.org compatibility,
     * "Support for running Gradle"): Gradle 7.5 para no
     * JDK 18 -- com JDK 21 ele morre na analise do
     * settings.gradle com "Unsupported class file major
     * version 65". JDK 21 so roda daemon do Gradle 8.5+.
     */
    static int maxDaemonJdk(String gradleVersion) {
        int[] v = parseVersion(gradleVersion);
        if (v[0] >= 9) return 99;
        if (v[0] == 8) {
            if (v[1] >= 14) return 24;
            if (v[1] >= 10) return 23;
            if (v[1] >= 8) return 22;
            if (v[1] >= 5) return 21;
            if (v[1] >= 3) return 20;
            return 19;
        }
        if (v[0] == 7) {
            if (v[1] >= 6) return 19;
            if (v[1] == 5) return 18;
            if (v[1] >= 3) return 17;
            return 16;
        }
        if (v[0] == 6) {
            if (v[1] >= 7) return 15;
            if (v[1] >= 3) return 14;
            return 13;
        }
        if (v[0] == 5) return v[1] >= 4 ? 12 : 11;
        return 8;
    }

    /** Menor JDK que roda o daemon (Gradle 9 exige 17+). */
    static int minDaemonJdk(String gradleVersion) {
        return parseVersion(gradleVersion)[0] >= 9 ? 17 : 8;
    }

    /** Menor JDK que o AGP aceita (8.x/9.x: 17; 7.x: 11). */
    static int minAgpJdk(int agpMajor) {
        if (agpMajor >= 8) return 17;
        if (agpMajor == 7) return 11;
        return 8;
    }

    /** JDKs que a IDE sabe baixar/instalar (pool Termux). */
    static final int[] INSTALLABLE_JDKS = {17, 21};

    static boolean isInstallableJdk(int jdk) {
        for (int candidate : INSTALLABLE_JDKS) {
            if (candidate == jdk) return true;
        }
        return false;
    }

    /**
     * JDK do daemon pra este projeto. Ordem: criterio
     * explicito do projeto (gradle-daemon-jvm.properties),
     * depois o nivel Java que o projeto declara pros
     * modulos (jvmTarget/compileOptions/toolchain,
     * GradleJavaDetect) e por fim o maior instalavel da
     * matriz Gradle x AGP. O nivel declarado manda
     * porque modulo que declara so o jvmTarget do Kotlin
     * compila o Java no nivel do daemon: no Android
     * Studio o daemon roda no JDK embutido do nivel do
     * projeto e os dois casam; daemon acima do declarado
     * quebra com "Inconsistent JVM-target compatibility"
     * num projeto certo. Declarado fora da matriz ou nao
     * instalavel (11, 8) nao muda nada: alvo explicito
     * abaixo do daemon compila igual, e quem nao declara
     * segue na matriz (Gradle 8.5+/9.x no 21, 7.3-8.4 no
     * 17). Devolve -1 quando nenhum instalavel serve
     * (Gradle <= 7.2 pede JDK <= 16, que o pool do
     * Termux nao tem mais): quem chama falha com
     * mensagem nomeada, nao stack cru.
     */
    static int chooseJdk(String gradleVersion, int agpMajor,
            int daemonCriteriaJdk, int declaredJavaLevel) {
        int max = maxDaemonJdk(gradleVersion);
        int min = Math.max(minDaemonJdk(gradleVersion),
                minAgpJdk(agpMajor));
        if (daemonCriteriaJdk > 0
                && daemonCriteriaJdk >= min
                && daemonCriteriaJdk <= max
                && isInstallableJdk(daemonCriteriaJdk)) {
            return daemonCriteriaJdk;
        }
        if (declaredJavaLevel > 0
                && declaredJavaLevel >= min
                && declaredJavaLevel <= max
                && isInstallableJdk(declaredJavaLevel)) {
            return declaredJavaLevel;
        }
        int best = -1;
        for (int jdk : INSTALLABLE_JDKS) {
            if (jdk >= min && jdk <= max) best = jdk;
        }
        return best;
    }

    /**
     * Menor Gradle que o AGP aceita (tabela oficial de
     * compatibilidade AGP x Gradle). Null se AGP
     * desconhecido. So entra como piso da faixa: a
     * escolha normal continua sendo a versao do wrapper
     * ou uma em cache acima dela.
     */
    static String agpMinGradle(String agpVersion) {
        if (agpVersion == null) return null;
        int[] v = parseVersion(agpVersion);
        if (v[0] == 7) {
            if (v[1] >= 4) return "7.5";
            if (v[1] == 3) return "7.4";
            if (v[1] == 2) return "7.3.3";
            if (v[1] == 1) return "7.2";
            return "7.0.2";
        }
        if (v[0] == 8) {
            if (v[1] >= 11) return "8.13";
            if (v[1] >= 9) return "8.11.1";
            if (v[1] == 8) return "8.10.2";
            if (v[1] == 7) return "8.9";
            if (v[1] >= 5) return "8.7";
            if (v[1] == 4) return "8.6";
            if (v[1] == 3) return "8.4";
            if (v[1] == 2) return "8.2";
            return "8.0";
        }
        if (v[0] >= 9) return "9.1";
        return null;
    }

    /**
     * Melhor caminho de download: nao baixar a versao
     * exata do wrapper quando uma ja em cache serve.
     * Faixa compativel = mesmo teto de major do AGP
     * (AGP 7 nao roda Gradle 8/9, AGP 8 nao roda
     * Gradle 9: API removida entre majors), piso do
     * AGP, nao abaixo do wrapper (plugin do projeto
     * pode exigir o que o wrapper declara) e mesmo
     * JDK de daemon que o wrapper usaria (trocar de
     * faixa nao pode custar baixar outro JDK).
     * Criterio de JVM do projeto, quando instalavel,
     * tem que continuar valendo na versao reusada.
     * Devolve a mais nova em cache dentro da faixa, ou
     * null se nenhuma serve (ai baixa a do wrapper).
     * AGP desconhecido: so a exata do wrapper, sem
     * apostar compatibilidade que nao da pra provar.
     * Wrapper sem JDK instalavel (<= 7.2) pode ser
     * resgatado por uma em cache da faixa com JDK.
     */
    static String chooseCachedGradle(String wrapperVersion,
            String agpVersion, int daemonCriteriaJdk,
            int declaredJavaLevel,
            List<String> cachedVersions) {
        if (wrapperVersion == null || cachedVersions == null
                || cachedVersions.isEmpty()) {
            return null;
        }
        int agpMajor = agpVersion == null ? 0
                : parseVersion(agpVersion)[0];
        if (agpMajor <= 0) {
            return cachedVersions.contains(wrapperVersion)
                    ? wrapperVersion : null;
        }
        String minGradle = agpMinGradle(agpVersion);
        int wrapperJdk = chooseJdk(wrapperVersion, agpMajor,
                daemonCriteriaJdk, declaredJavaLevel);
        String best = null;
        for (String candidate : cachedVersions) {
            if (candidate == null) continue;
            int[] cv = parseVersion(candidate);
            if (cv[0] <= 0 || cv[0] > agpMajor) continue;
            if (compareVersions(candidate, wrapperVersion) < 0) {
                continue;
            }
            if (minGradle != null && compareVersions(
                    candidate, minGradle) < 0) {
                continue;
            }
            int candidateJdk = chooseJdk(candidate, agpMajor,
                    daemonCriteriaJdk, declaredJavaLevel);
            if (candidateJdk <= 0) continue;
            if (wrapperJdk > 0 && candidateJdk != wrapperJdk) {
                continue;
            }
            if (daemonCriteriaJdk > 0
                    && isInstallableJdk(daemonCriteriaJdk)
                    && candidateJdk != daemonCriteriaJdk) {
                continue;
            }
            if (best == null
                    || compareVersions(candidate, best) > 0) {
                best = candidate;
            }
        }
        return best;
    }

    /**
     * Build-tools padrao de cada AGP (o que ele baixa se
     * nao achar no SDK). Null se AGP desconhecido.
     */
    static String defaultBuildTools(String agpVersion) {
        if (agpVersion == null) return null;
        int[] v = parseVersion(agpVersion);
        if (v[0] >= 9) return "36.0.0";
        if (v[0] == 8) {
            if (v[1] >= 6) return "35.0.0";
            if (v[1] >= 3) return "34.0.0";
            if (v[1] >= 1) return "33.0.1";
            return "30.0.3";
        }
        if (v[0] == 7) return v[1] >= 1 ? "30.0.3" : "30.0.2";
        if (v[0] == 4) return v[1] >= 1 ? "30.0.2" : "29.0.2";
        return null;
    }
}
