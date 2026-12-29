package com.opus.engine.buildgradler;

import java.io.File;
import java.util.List;


/**
 * Fachada da deteccao do projeto Gradle: versao do
 * wrapper, AGP, compileSdk, build-tools e a matriz
 * Gradle x JDK que decide em qual JDK o daemon roda.
 * Tudo lido dos arquivos do projeto, sem branch por
 * app. A implementacao mora em tres pecas:
 * GradleVersions (matrizes e matematica de versao),
 * GradleProjectFiles/GradleWrapper/GradleSourceText
 * (coleta e leitura dos arquivos) e GradleAgpDetect/
 * GradleSdkDetect/GradleVariables (declaracoes).
 * API publica identica a de antes.
 */
final class GradleDetect {

    private GradleDetect() {}

    public static boolean isGradleProject(File dir) {
        return GradleWrapper.isGradleProject(dir);
    }

    /**
     * Versao do wrapper, ou null quando nao detecta
     * (sem chute: distribuicao adivinhada e peca errada
     * baixada). Quem precisa da versao pra baixar usa
     * detectionError pra falhar com erro curto nomeado.
     */
    static String wrapperVersion(File projectDir) {
        return GradleWrapper.wrapperVersion(projectDir);
    }

    /**
     * Erro curto nomeado do que nao deu pra detectar
     * neste projeto, ou null se wrapper e compileSdk
     * estao declarados de forma detectavel. Pra quem
     * vai baixar peca (distribuicao/platform) falhar
     * antes do download, nomeando o que falta, em vez
     * de chutar versao. AGP ausente nao entra: o build
     * segue pela versao do wrapper e o log nomeia
     * "AGP nao detectado".
     */
    static String detectionError(File projectDir) {
        if (!isGradleProject(projectDir)) {
            return "projeto Gradle nao detectado"
                    + " (sem settings/wrapper)";
        }
        if (wrapperVersion(projectDir) == null) {
            return "versao do Gradle nao detectada"
                    + " (gradle-wrapper.properties sem"
                    + " distributionUrl gradle-X.Y)";
        }
        if (compileSdk(projectDir) <= 0) {
            return "compileSdk nao detectado"
                    + " nos arquivos do projeto";
        }
        return null;
    }

    /** {major, minor, patch} de "7.5"/"8.9.1"; zeros se ilegivel. */
    static int[] parseVersion(String version) {
        return GradleVersions.parseVersion(version);
    }

    /** Maior JDK que roda o daemon desta versao do Gradle. */
    static int maxDaemonJdk(String gradleVersion) {
        return GradleVersions.maxDaemonJdk(gradleVersion);
    }

    /** Menor JDK que roda o daemon (Gradle 9 exige 17+). */
    static int minDaemonJdk(String gradleVersion) {
        return GradleVersions.minDaemonJdk(gradleVersion);
    }

    /** Menor JDK que o AGP aceita (8.x/9.x: 17; 7.x: 11). */
    static int minAgpJdk(int agpMajor) {
        return GradleVersions.minAgpJdk(agpMajor);
    }

    /** JDKs que a IDE sabe baixar/instalar (pool Termux). */
    static final int[] INSTALLABLE_JDKS =
            GradleVersions.INSTALLABLE_JDKS;

    /**
     * JDK do daemon pra este projeto; -1 se nenhum
     * serve. declaredJavaLevel e o nivel Java que o
     * projeto declara (declaredJavaLevel); 0 = nao
     * declara, matriz decide como antes.
     */
    static int chooseJdk(String gradleVersion, int agpMajor,
            int daemonCriteriaJdk, int declaredJavaLevel) {
        return GradleVersions.chooseJdk(gradleVersion,
                agpMajor, daemonCriteriaJdk,
                declaredJavaLevel);
    }

    /**
     * Maior nivel Java declarado nos arquivos do projeto
     * (jvmTarget, compileOptions, toolchain, catalogo);
     * 0 se nao declara.
     */
    static int declaredJavaLevel(File projectDir) {
        return GradleJavaDetect.declaredJavaLevel(
                GradleProjectFiles.sources(projectDir));
    }

    static boolean isInstallableJdk(int jdk) {
        return GradleVersions.isInstallableJdk(jdk);
    }

    /** Compara versoes completas (major.minor.patch). */
    static int compareVersions(String a, String b) {
        return GradleVersions.compareVersions(a, b);
    }

    /** Menor Gradle que o AGP aceita; null se AGP desconhecido. */
    static String agpMinGradle(String agpVersion) {
        return GradleVersions.agpMinGradle(agpVersion);
    }

    /**
     * Versao em cache dentro da faixa compativel que
     * dispensa baixar a exata do wrapper, ou null.
     */
    static String chooseCachedGradle(String wrapperVersion,
            String agpVersion, int daemonCriteriaJdk,
            int declaredJavaLevel,
            List<String> cachedVersions) {
        return GradleVersions.chooseCachedGradle(
                wrapperVersion, agpVersion,
                daemonCriteriaJdk, declaredJavaLevel,
                cachedVersions);
    }

    /** Criterio de JVM do daemon do projeto; 0 se nao declara. */
    static int daemonCriteriaJdk(File projectDir) {
        return GradleWrapper.daemonCriteriaJdk(projectDir);
    }

    /**
     * compileSdk declarado (maior entre modulos); 0 se
     * nao detecta -- sem o 34 chutado de antes.
     */
    static int compileSdk(File projectDir) {
        return GradleSdkDetect.compileSdk(
                GradleProjectFiles.sources(projectDir));
    }

    static int compileSdk(List<File> builds) {
        return GradleSdkDetect.compileSdk(
                GradleProjectFiles.sources(builds, null));
    }

    /** compileSdkMinor do projeto (0 se nao declara). */
    static int compileSdkMinor(File projectDir) {
        return GradleSdkDetect.compileSdkMinor(
                GradleProjectFiles.sources(projectDir));
    }

    /**
     * buildToolsVersion declarado; sem declarar, o
     * padrao do AGP detectado. Null sem AGP e sem
     * compileSdk (nada chutado).
     */
    static String buildToolsVersion(File projectDir,
            int compileSdk) {
        return GradleSdkDetect.buildToolsVersion(
                GradleProjectFiles.sources(projectDir),
                compileSdk);
    }

    /** Build-tools padrao de cada AGP; null se desconhecido. */
    static String defaultBuildTools(String agpVersion) {
        return GradleVersions.defaultBuildTools(agpVersion);
    }

    /** Versao do AGP do projeto. Null se nao achar. */
    static String agpVersion(File projectDir) {
        return GradleAgpDetect.agpVersion(
                GradleProjectFiles.sources(projectDir));
    }

    static String agpVersion(List<File> builds) {
        return GradleAgpDetect.agpVersion(
                GradleProjectFiles.sources(builds, null));
    }

    /** Major do AGP do projeto. 0 se nao achar. */
    static int agpMajor(File projectDir) {
        return GradleAgpDetect.agpMajor(
                GradleProjectFiles.sources(projectDir));
    }

    static int agpMajor(List<File> builds) {
        return GradleAgpDetect.agpMajor(
                GradleProjectFiles.sources(builds, null));
    }

    /** Arquivos onde o projeto declara versoes. */
    static void collectBuildFiles(File dir,
            List<File> found, int depth) {
        GradleProjectFiles.collectBuildFiles(dir, found, depth);
    }
}
