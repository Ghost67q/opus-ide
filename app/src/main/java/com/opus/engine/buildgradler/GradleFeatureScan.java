package com.opus.engine.buildgradler;

import com.opus.engine.Files;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * O que a estrutura do projeto exige do ambiente,
 * detectado na preparacao (antes do build descobrir no
 * meio): AIDL, RenderScript, NDK/CMake, protobuf,
 * kapt/KSP, composite build e submodulos. A preparacao
 * usa isso pra garantir a peca certa (ferramenta ARM,
 * emulador x86-64, guest glibc) ou falhar nomeado antes
 * de chamar o Gradle. Generico: le declaracao e fonte,
 * nunca nome de projeto/ferramenta.
 */
final class GradleFeatureScan {

    private GradleFeatureScan() {}

    static final class Features {
        boolean aidl;
        boolean renderScript;
        boolean nativeBuild;
        boolean protobuf;
        boolean kaptKsp;
        boolean composite;
        boolean submodules;
        String ndkVersion;

        String summary() {
            List<String> parts = new ArrayList<String>();
            if (aidl) parts.add("AIDL");
            if (renderScript) parts.add("RenderScript");
            if (nativeBuild) {
                parts.add("NDK/CMake"
                        + (ndkVersion == null ? ""
                                : " " + ndkVersion));
            }
            if (protobuf) parts.add("protobuf");
            if (kaptKsp) parts.add("kapt/KSP");
            if (composite) parts.add("composite");
            if (submodules) parts.add("submodulos");
            return parts.isEmpty() ? ""
                    : NativeLibsInstall.join(parts);
        }
    }

    static Features scan(File root) {
        Features out = new Features();
        if (root == null || !root.isDirectory()) return out;
        out.submodules = new File(root, ".gitmodules")
                .isFile();
        List<File> buildFiles = new ArrayList<File>();
        List<File> configFiles = new ArrayList<File>();
        collect(root, 0, buildFiles, configFiles, out,
                false);
        for (File file : buildFiles) {
            String text;
            try {
                text = Files.readText(file);
            } catch (Exception e) {
                continue;
            }
            String clean = GradleSourceText
                    .stripComments(text, file.getName());
            if (clean.contains("aidl")
                    && (clean.contains("buildFeatures")
                            || clean.contains("aidl true")
                            || clean.contains("aidl = true")
                            || clean.contains("aidl=true"))) {
                out.aidl = true;
            }
            if (clean.contains("renderscript")
                    || clean.contains("RenderScript")) {
                out.renderScript = true;
            }
            if (clean.contains("externalNativeBuild")
                    || clean.contains("ndkVersion")
                    || clean.contains("cmake")) {
                out.nativeBuild = true;
            }
            if (clean.contains("protobuf")
                    || clean.contains("protoc")) {
                out.protobuf = true;
            }
            if (clean.contains("kapt")
                    || clean.contains("ksp")) {
                out.kaptKsp = true;
            }
            if (clean.contains("includeBuild")) {
                out.composite = true;
            }
            if (out.ndkVersion == null) {
                out.ndkVersion = ndkVersion(clean);
            }
        }
        // Constante de versao na arvore de config
        // (const val ndkVersion = "26.1..." em
        // BuildConfig.kt): so a versao sai daqui,
        // feature nenhuma se declara em fonte .kt.
        if (out.ndkVersion == null && out.nativeBuild) {
            // BuildConfig primeiro: constante de versao
            // mora nele, nao no meio de 400 fontes.
            java.util.Collections.sort(configFiles,
                    new java.util.Comparator<File>() {
                        public int compare(File a, File b) {
                            boolean aConfig = a.getName()
                                    .contains("Config");
                            boolean bConfig = b.getName()
                                    .contains("Config");
                            return aConfig == bConfig ? 0
                                    : aConfig ? -1 : 1;
                        }
                    });
            for (File file : configFiles) {
                try {
                    out.ndkVersion = ndkVersion(
                            Files.readText(file));
                } catch (Exception e) {
                    continue;
                }
                if (out.ndkVersion != null) break;
            }
        }
        return out;
    }

    private static String ndkVersion(String text) {
        java.util.regex.Matcher matcher =
                java.util.regex.Pattern.compile(
                        "ndkVersion\\s*=?\\s*[\"']"
                        + "([0-9][0-9A-Za-z.\\-]*)[\"']")
                        .matcher(text);
        return matcher.find() ? matcher.group(1) : null;
    }

    /**
     * Varre a arvore (teto de profundidade/arquivos):
     * fonte .aidl/.rs/.proto marca a feature mesmo sem
     * declaracao no build file; build file entra na
     * lista de leitura. Pasta de saida/cache nao conta.
     */
    private static void collect(File dir, int depth,
            List<File> buildFiles, List<File> configFiles,
            Features out, boolean configTree) {
        // Arvore de configuracao (build-logic/buildSrc/
        // composite) guarda constante de versao fundo
        // (const val ndkVersion em BuildConfig.kt a 11
        // niveis): la o teto e maior, so pra arquivo de
        // config, sem varrer fonte do app inteiro.
        // Tetos separados: config fundo nao pode
        // expulsar build file do teto (composite
        // grande enchia os 400 e o scan perdia o
        // externalNativeBuild do modulo).
        if (depth > (configTree ? 14 : 7)
                || buildFiles.size() > 400
                        && configFiles.size() > 3000) {
            return;
        }
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            String name = child.getName();
            if (child.isDirectory()) {
                // Na arvore de config, "build" e segmento
                // de pacote (com...build.config), nao
                // pasta de saida.
                if (name.equals("build") && !configTree
                        || name.equals(".git")
                        || name.equals(".gradle")
                        || name.equals("node_modules")) {
                    continue;
                }
                collect(child, depth + 1, buildFiles,
                        configFiles, out,
                        configTree
                                || name.equals("build-logic")
                                || name.equals("buildSrc")
                                || name.equals(
                                        "composite-builds"));
            } else if (name.endsWith(".aidl")) {
                out.aidl = true;
            } else if (name.endsWith(".rs")
                    || name.endsWith(".rsh")) {
                out.renderScript = true;
            } else if (name.endsWith(".proto")) {
                out.protobuf = true;
            } else if (name.equals("build.gradle")
                    || name.equals("build.gradle.kts")
                    || name.equals("settings.gradle")
                    || name.equals("settings.gradle.kts")
                    || name.endsWith(".gradle")
                    || name.endsWith(".gradle.kts")
                    || name.endsWith(".toml")
                    || name.equals("gradle.properties")) {
                if (buildFiles.size() <= 400) {
                    buildFiles.add(child);
                }
            } else if (configTree
                    && (name.endsWith(".kt")
                            || name.endsWith(".java"))
                    // So arquivo de constante: composite
                    // inteiro tem milhares de fontes e a
                    // versao mora em Config/Version.
                    && (name.contains("Config")
                            || name.contains("Version")
                            || name.contains("Constants"))) {
                if (configFiles.size() <= 3000) {
                    configFiles.add(child);
                }
            }
        }
    }
}
