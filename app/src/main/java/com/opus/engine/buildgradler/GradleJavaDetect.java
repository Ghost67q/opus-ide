package com.opus.engine.buildgradler;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


/**
 * Nivel Java que o projeto declara pros modulos dele:
 * jvmTarget do Kotlin, source/targetCompatibility e
 * compileOptions do Java/AGP, toolchain
 * (JavaLanguageVersion.of) e variavel/catalogo
 * (javaVersion, jvmTarget...). Vale o maior declarado
 * entre modulos e build-logic; fixture de teste
 * (resources/sample-project e afins) nao declara o
 * nivel do projeto. Sem declaracao: 0, nada chutado.
 *
 * Por que importa: modulo que declara so o jvmTarget
 * do Kotlin (sem targetCompatibility) compila o Java
 * no nivel do JDK do daemon. No Android Studio o
 * Gradle roda no JDK embutido (17) e os dois casam;
 * daemon em JDK mais novo que o declarado quebra com
 * "Inconsistent JVM-target compatibility" mesmo com o
 * projeto certo. Quem escolhe o JDK do daemon
 * (GradleVersions.chooseJdk) respeita este nivel
 * quando ele e instalavel e cabe na matriz
 * Gradle x AGP.
 */
final class GradleJavaDetect {

    private GradleJavaDetect() {}

    static int declaredJavaLevel(
            List<GradleProjectFiles.Source> all) {
        List<GradleProjectFiles.Source> sources =
                new java.util.ArrayList<
                        GradleProjectFiles.Source>();
        for (GradleProjectFiles.Source source : all) {
            if (!isFixture(source.rel)) sources.add(source);
        }
        int level = 0;
        for (String name : new String[] {
                "javaVersion", "jvmTarget",
                "javaTargetVersion", "jdkVersion"}) {
            Integer value = GradleVariables.intVariable(
                    sources, name);
            if (value != null && plausible(value)) {
                level = Math.max(level, value);
            }
        }
        // JavaVersion.VERSION_17 / VERSION_1_8 em qualquer
        // declaracao: compileOptions, source/target, a
        // constante do build-logic (BuildConfig.javaVersion)
        // que os modulos referenciam.
        level = Math.max(level, maxMatch(sources,
                "JavaVersion\\.VERSION_(?:1_)?([0-9]+)"));
        // JvmTarget.JVM_17 (compilerOptions novo do Kotlin).
        level = Math.max(level, maxMatch(sources,
                "JvmTarget\\.JVM_(?:1_)?([0-9]+)"));
        // Toolchain declarada: java.toolchain
        // .languageVersion = JavaLanguageVersion.of(17).
        level = Math.max(level, maxMatch(sources,
                "JavaLanguageVersion\\.of\\s*\\(\\s*"
                + "(?:1\\.)?([0-9]+)"));
        // Direto numerico/string: jvmTarget = "17",
        // jvmTarget.set("17"), sourceCompatibility = 17,
        // targetCompatibility("1.8") do Groovy.
        level = Math.max(level, maxMatch(sources,
                "(?:jvmTarget|sourceCompatibility"
                + "|targetCompatibility)"
                + "\\s*(?:\\.set\\s*)?"
                + "(?:=|\\()\\s*[\"']?(?:1\\.)?"
                + "([0-9]+)[\"']?"));
        // Referencia a variavel/catalogo:
        // jvmTarget = libs.versions.java.get().toInt(),
        // sourceCompatibility = Versions.javaVersion.
        Pattern reference = Pattern.compile(
                "(?:jvmTarget|sourceCompatibility"
                + "|targetCompatibility)"
                + "\\s*(?:\\.set\\s*)?(?:=|\\()\\s*"
                + "([A-Za-z_][A-Za-z0-9_.]*)");
        for (GradleProjectFiles.Source source : sources) {
            Matcher matcher = reference.matcher(source.text);
            while (matcher.find()) {
                Integer value = GradleVariables
                        .resolveIntRef(sources,
                                matcher.group(1));
                if (value != null && plausible(value)) {
                    level = Math.max(level, value);
                }
            }
        }
        return level;
    }

    private static int maxMatch(
            List<GradleProjectFiles.Source> sources,
            String regex) {
        int level = 0;
        Pattern pattern = Pattern.compile(regex);
        for (GradleProjectFiles.Source source : sources) {
            Matcher matcher = pattern.matcher(source.text);
            while (matcher.find()) {
                int value = Integer.parseInt(
                        matcher.group(1));
                if (plausible(value)) {
                    level = Math.max(level, value);
                }
            }
        }
        return level;
    }

    /**
     * Fixture de teste nao declara o nivel do projeto:
     * sample/test-project em resources, fixtures e
     * testdata compilam como dado, nao como modulo.
     */
    private static boolean isFixture(String rel) {
        String path = "/" + rel + "/";
        return path.contains("/resources/")
                || path.contains("/fixtures/")
                || path.contains("/testdata/")
                || path.contains("/sample-project/")
                || path.contains("/test-project/");
    }

    private static boolean plausible(int value) {
        return value >= 8 && value <= 25;
    }
}
