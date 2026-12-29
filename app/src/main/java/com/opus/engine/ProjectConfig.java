package com.opus.engine;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Configuração de um projeto da IDE, guardada em config.json
 * na raiz do projeto (mesmo arquivo que o Opus já usava).
 */
public class ProjectConfig {

    public static final String TYPE_JAVA = "java";
    public static final String TYPE_KOTLIN = "kotlin";
    public static final String TYPE_BOTH = "both";

    public String name = "";
    public String packageName = "";
    public String id = "";
    public String type = TYPE_JAVA;
    public boolean useDx = false;
    public boolean gradle = false;
    /**
     * Raiz Gradle relativa a pasta do projeto: "" quando o
     * settings.gradle esta na raiz; num monorepo de projetos
     * independentes, a subpasta do subprojeto escolhido
     * (ex.: "BasicRxJavaSample"). A estrutura do repo fica
     * intacta; quem compila/le manifest usa esta raiz.
     */
    public String gradleRoot = "";
    /**
     * Modulo application relativo a raiz Gradle (ex.: "app");
     * "" quando o modulo e a propria raiz ou nao se aplica.
     */
    public String gradleModule = "";
    public String kind = "app";
    /** Fixado no topo da lista de projetos. */
    public boolean pinned = false;
    /** Arquivado: fora da lista (salvo mostrar arquivados). */
    public boolean archived = false;
    public boolean gradleStacktrace = false;
    public boolean gradleInfo = false;
    public boolean gradleOffline = false;
    public boolean gradleParallel = false;
    public int gradleWorkers = 2;
    // 1024: AGP com 512 passa o configure em GC no
    // aparelho; config existente mantem o valor salvo.
    public int gradleHeapMb = 1024;
    public String gradleFlags = "";
    /**
     * ABIs do APK Gradle (csv, ex.: "arm64-v8a,x86_64").
     * "" = padrao do projeto, nada e aplicado. Com
     * selecao, a IDE aplica via init script (abiFilters
     * + splits.abi include), sem editar o build file.
     */
    public String gradleAbis = "";
    /** Aparelho alvo: "phone" (celular) ou "tv" (televisão). */
    public String deviceType = DEVICE_PHONE;
    /** TV: exigir Leanback (só roda em TV) ou também celular. */
    public boolean tvOnly = false;

    public static final String DEVICE_PHONE = "phone";
    public static final String DEVICE_TV = "tv";

    public boolean isTv() {
        return DEVICE_TV.equals(deviceType);
    }

    public String deviceLabel() {
        return isTv() ? "Televisão" : "Celular";
    }
    public String versionName = "1.0";
    public int versionCode = 1;
    public String javaVersion = "8";
    public int minSdk = 21;
    public int targetSdk = 34;
    /** Repositórios Maven extras do projeto (além de Central/Google). */
    public final List<String> repositories = new ArrayList<String>();
    /** Resolver dependências transitivas dos POMs. */
    public boolean transitiveDeps = true;
    /** Modo do aplicativo final: debug (ferramenta injetada) ou release. */
    public String buildMode = MODE_DEBUG;
    /** Minify com R8 (shrink + otimização) no modo release. */
    public boolean minify = false;
    /** Ofuscar nomes no minify (regras em app/proguard-rules.pro). */
    public boolean obfuscate = true;
    /** Assinatura: "debug" (integrada) ou "custom" (keystore do usuário). */
    public String signMode = "debug";
    public String keystorePath = "";
    public String keyAlias = "";

    // Build nativo C/C++ (Clang da toolchain integrada).
    public boolean nativeEnabled = true;
    public String nativeLanguage = "";
    public String nativeLibraryName = "native";
    public String nativeAbi = "arm64-v8a";
    /** ABIs nativas compiladas (csv). Padrão: 64 + 32 bits. */
    public String nativeAbis = "arm64-v8a,armeabi-v7a";

    public static final String ABI_ARM64 = "arm64-v8a";
    public static final String ABI_ARM32 = "armeabi-v7a";
    public static final String ABI_X86_64 = "x86_64";
    public static final String ABI_X86 = "x86";

    /** Todas as ABIs nativas, na ordem de exibição/build. */
    public static final String[] NATIVE_ABIS = {
            ABI_ARM64, ABI_ARM32, ABI_X86_64, ABI_X86};

    public static boolean isNativeAbi(String abi) {
        for (String known : NATIVE_ABIS) {
            if (known.equals(abi)) return true;
        }
        return false;
    }

    /** ABIs ativas, na ordem 64 -> 32, sem duplicar. */
    public List<String> nativeAbiList() {
        List<String> out = new ArrayList<String>();
        String raw = nativeAbis == null ? "" : nativeAbis;
        for (String part : raw.split("[,; ]+")) {
            String abi = part.trim();
            if (isNativeAbi(abi) && !out.contains(abi)) {
                out.add(abi);
            }
        }
        List<String> ordered = new ArrayList<String>();
        for (String abi : NATIVE_ABIS) {
            if (out.contains(abi)) ordered.add(abi);
        }
        return ordered;
    }

    public boolean nativeAbiEnabled(String abi) {
        return nativeAbiList().contains(abi);
    }

    /** Liga/desliga uma ABI; nunca deixa a lista vazia. */
    public boolean setNativeAbiEnabled(String abi, boolean on) {
        List<String> list = nativeAbiList();
        if (on && !list.contains(abi)) list.add(abi);
        if (!on) {
            if (list.size() <= 1 && list.contains(abi)) return false;
            list.remove(abi);
        }
        StringBuilder joined = new StringBuilder();
        for (String known : NATIVE_ABIS) {
            if (!list.contains(known)) continue;
            if (joined.length() > 0) joined.append(',');
            joined.append(known);
        }
        nativeAbis = joined.toString();
        nativeAbi = list.isEmpty() ? ABI_ARM64
                : nativeAbiList().get(0);
        return true;
    }

    /** ABIs Gradle selecionadas; vazia = padrao do projeto. */
    public List<String> gradleAbiList() {
        List<String> out = new ArrayList<String>();
        String raw = gradleAbis == null ? "" : gradleAbis;
        for (String part : raw.split("[,; ]+")) {
            String abi = part.trim();
            if (isNativeAbi(abi) && !out.contains(abi)) {
                out.add(abi);
            }
        }
        List<String> ordered = new ArrayList<String>();
        for (String abi : NATIVE_ABIS) {
            if (out.contains(abi)) ordered.add(abi);
        }
        return ordered;
    }

    public boolean gradleAbiEnabled(String abi) {
        return gradleAbiList().contains(abi);
    }

    /** Liga/desliga ABI Gradle; lista vazia volta ao padrao. */
    public void setGradleAbiEnabled(String abi, boolean on) {
        List<String> list = gradleAbiList();
        if (on && !list.contains(abi)) list.add(abi);
        if (!on) list.remove(abi);
        StringBuilder joined = new StringBuilder();
        for (String known : NATIVE_ABIS) {
            if (!list.contains(known)) continue;
            if (joined.length() > 0) joined.append(',');
            joined.append(known);
        }
        gradleAbis = joined.toString();
    }
    public int nativeApiLevel = 24;
    public String nativeBuildType = "debug";
    public String nativeCStandard = "c17";
    public String nativeCppStandard = "c++17";
    public String nativeOptimization = "O2";
    public boolean nativeDebugSymbols = true;
    public boolean nativePic = true;
    public boolean nativeLto = false;
    public String nativeWarnings = "default";
    public String nativeCompilerFlags = "";
    public String nativeLinkerFlags = "";
    public String nativeIncludeDirs = "";
    public String nativeLibraryDirs = "";
    public String nativeDependencies = "";
    /** Usar CMakeLists.txt quando existir no projeto. */
    public boolean nativeUseCmake = true;
    /** Arquivos compilados ao mesmo tempo; 0 = automatico
     *  (nucleos do aparelho, teto 16). */
    public int nativeParallelJobs = 0;

    public int nativeJobs() {
        int jobs = nativeParallelJobs > 0 ? nativeParallelJobs
                : Runtime.getRuntime().availableProcessors();
        return Math.max(1, Math.min(16, jobs));
    }

    public static final String MODE_DEBUG = "debug";
    public static final String MODE_RELEASE = "release";

    public boolean isDebug() {
        return !MODE_RELEASE.equals(buildMode);
    }

    public String buildModeLabel() {
        return isDebug() ? "Debug" : "Release";
    }

    public boolean hasJava() {
        return TYPE_JAVA.equals(type) || TYPE_BOTH.equals(type);
    }

    public boolean hasKotlin() {
        return TYPE_KOTLIN.equals(type) || TYPE_BOTH.equals(type);
    }

    public String typeLabel() {
        if (TYPE_KOTLIN.equals(type)) return "Kotlin";
        if (TYPE_BOTH.equals(type)) return "Java + Kotlin";
        return "Java";
    }

    /**
     * Versão do Java no formato canônico das telas ("8", "11",
     * "17", "21"). Aceita "1.8", "17.0", "Java 17" etc. para
     * a seleção, o config.json e o build falarem o mesmo valor
     * — sem isso o chip da tela não casava com o salvo e o
     * nível efetivo divergia do selecionado.
     */
    public static String normalizeJavaVersion(String value) {
        if (value == null) return "8";
        String v = value.trim().toLowerCase(java.util.Locale.US);
        if (v.startsWith("java")) v = v.substring(4).trim();
        if (v.startsWith("jdk")) v = v.substring(3).trim();
        int major = 0;
        int i = 0;
        while (i < v.length() && Character.isDigit(v.charAt(i))) {
            major = major * 10 + (v.charAt(i) - '0');
            i++;
        }
        if (major == 1 && i + 1 < v.length() && v.charAt(i) == '.'
                && Character.isDigit(v.charAt(i + 1))) {
            major = v.charAt(i + 1) - '0';
        }
        return major == 0 ? "8" : String.valueOf(major);
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("name", name);
            o.put("package", packageName);
            o.put("id", id);
            o.put("type", type);
            o.put("language", TYPE_KOTLIN.equals(type) ? "kotlin" : "java");
            o.put("useDx", useDx);
            o.put("gradle", gradle);
            o.put("gradleRoot", gradleRoot == null ? "" : gradleRoot);
            o.put("gradleModule",
                    gradleModule == null ? "" : gradleModule);
            o.put("kind", kind);
            o.put("pinned", pinned);
            o.put("archived", archived);
            JSONObject gr = new JSONObject();
            gr.put("stacktrace", gradleStacktrace);
            gr.put("info", gradleInfo);
            gr.put("offline", gradleOffline);
            gr.put("parallel", gradleParallel);
            gr.put("workers", gradleWorkers);
            gr.put("heapMb", gradleHeapMb);
            gr.put("flags", gradleFlags);
            gr.put("abis", gradleAbis == null ? "" : gradleAbis);
            o.put("gradleSettings", gr);
            o.put("deviceType", deviceType);
            o.put("tvOnly", tvOnly);
            o.put("versionName", versionName);
            o.put("versionCode", versionCode);
            o.put("javaVersion", normalizeJavaVersion(javaVersion));
            o.put("minSdk", minSdk);
            o.put("targetSdk", targetSdk);
            JSONArray repos = new JSONArray();
            for (String repo : repositories) repos.put(repo);
            o.put("repositories", repos);
            o.put("transitiveDeps", transitiveDeps);
            o.put("buildMode", buildMode);
            o.put("minify", minify);
            o.put("obfuscate", obfuscate);
            o.put("signMode", signMode);
            o.put("keystorePath", keystorePath);
            o.put("keyAlias", keyAlias);
            JSONObject nat = new JSONObject();
            nat.put("enabled", nativeEnabled);
            nat.put("language", nativeLanguage);
            nat.put("libraryName", nativeLibraryName);
            nat.put("abi", nativeAbi);
            nat.put("abis", nativeAbis);
            nat.put("apiLevel", nativeApiLevel);
            nat.put("buildType", nativeBuildType);
            nat.put("cStandard", nativeCStandard);
            nat.put("cppStandard", nativeCppStandard);
            nat.put("optimization", nativeOptimization);
            nat.put("debugSymbols", nativeDebugSymbols);
            nat.put("pic", nativePic);
            nat.put("lto", nativeLto);
            nat.put("warnings", nativeWarnings);
            nat.put("compilerFlags", nativeCompilerFlags);
            nat.put("linkerFlags", nativeLinkerFlags);
            nat.put("includeDirs", nativeIncludeDirs);
            nat.put("libraryDirs", nativeLibraryDirs);
            nat.put("dependencies", nativeDependencies);
            nat.put("useCmake", nativeUseCmake);
            nat.put("parallelJobs", nativeParallelJobs);
            o.put("native", nat);
        } catch (Exception ignored) {}
        return o;
    }

    public static ProjectConfig fromJson(JSONObject o) {
        ProjectConfig c = new ProjectConfig();
        if (o == null) return c;
        c.name = o.optString("name", "");
        c.packageName = o.optString("package", "");
        c.id = o.optString("id", "");
        c.type = o.optString("type", "");
        if (c.type.isEmpty()) {
            c.type = "kotlin".equals(o.optString("language", "java"))
                    ? TYPE_KOTLIN : TYPE_JAVA;
        }
        c.useDx = o.optBoolean("useDx", false);
        c.gradle = o.optBoolean("gradle", false);
        c.gradleRoot = cleanRelative(o.optString("gradleRoot", ""));
        c.gradleModule = cleanRelative(
                o.optString("gradleModule", ""));
        c.kind = o.optString("kind", "app");
        c.pinned = o.optBoolean("pinned", false);
        c.archived = o.optBoolean("archived", false);
        JSONObject gr = o.optJSONObject("gradleSettings");
        if (gr != null) {
            c.gradleStacktrace = gr.optBoolean("stacktrace", false);
            c.gradleInfo = gr.optBoolean("info", false);
            c.gradleOffline = gr.optBoolean("offline", false);
            c.gradleParallel = gr.optBoolean("parallel", false);
            c.gradleWorkers = gr.optInt("workers", 2);
            c.gradleHeapMb = gr.optInt("heapMb", 1024);
            c.gradleFlags = gr.optString("flags", "");
            c.gradleAbis = gr.optString("abis", "");
        }
        c.deviceType = o.optString("deviceType", DEVICE_PHONE);
        c.tvOnly = o.optBoolean("tvOnly", false);
        c.versionName = o.optString("versionName", "1.0");
        c.versionCode = o.optInt("versionCode", 1);
        c.javaVersion = normalizeJavaVersion(
                o.optString("javaVersion", "8"));
        c.minSdk = o.optInt("minSdk", 21);
        c.targetSdk = o.optInt("targetSdk", 34);
        JSONArray repos = o.optJSONArray("repositories");
        if (repos != null) {
            for (int i = 0; i < repos.length(); i++) {
                String repo = repos.optString(i, "").trim();
                if (!repo.isEmpty()) c.repositories.add(repo);
            }
        }
        c.transitiveDeps = o.optBoolean("transitiveDeps", true);
        c.buildMode = MODE_RELEASE.equals(o.optString("buildMode", MODE_DEBUG))
                ? MODE_RELEASE : MODE_DEBUG;
        c.minify = o.optBoolean("minify", false);
        c.obfuscate = o.optBoolean("obfuscate", true);
        c.signMode = "custom".equals(o.optString("signMode", "debug"))
                ? "custom" : "debug";
        c.keystorePath = o.optString("keystorePath", "");
        c.keyAlias = o.optString("keyAlias", "");
        JSONObject nat = o.optJSONObject("native");
        if (nat != null) {
            c.nativeEnabled = nat.optBoolean("enabled", true);
            c.nativeLanguage = nat.optString("language", "");
            c.nativeLibraryName = nat.optString("libraryName", "native");
            c.nativeAbi = nat.optString("abi", "arm64-v8a");
            // Sem "abis" (projeto antigo): padrão novo, as
            // duas ABIs. Com "abis": escolha do usuário.
            c.nativeAbis = nat.optString("abis",
                    "arm64-v8a,armeabi-v7a");
            c.nativeApiLevel = nat.optInt("apiLevel", 24);
            c.nativeBuildType = nat.optString("buildType", "debug");
            c.nativeCStandard = nat.optString("cStandard", "c17");
            c.nativeCppStandard = nat.optString("cppStandard", "c++17");
            c.nativeOptimization = nat.optString("optimization", "O2");
            c.nativeDebugSymbols = nat.optBoolean("debugSymbols", true);
            c.nativePic = nat.optBoolean("pic", true);
            c.nativeLto = nat.optBoolean("lto", false);
            c.nativeWarnings = nat.optString("warnings", "default");
            c.nativeCompilerFlags = nat.optString("compilerFlags", "");
            c.nativeLinkerFlags = nat.optString("linkerFlags", "");
            c.nativeIncludeDirs = nat.optString("includeDirs", "");
            c.nativeLibraryDirs = nat.optString("libraryDirs", "");
            c.nativeDependencies = nat.optString("dependencies", "");
            c.nativeUseCmake = nat.optBoolean("useCmake", true);
            c.nativeParallelJobs = Math.max(0, Math.min(16,
                    nat.optInt("parallelJobs", 0)));
        }
        return c;
    }

    /** Caminho relativo seguro: sem absoluto, sem "..". */
    static String cleanRelative(String value) {
        if (value == null) return "";
        String clean = value.trim().replace('\\', '/');
        while (clean.startsWith("/")) clean = clean.substring(1);
        while (clean.endsWith("/")) {
            clean = clean.substring(0, clean.length() - 1);
        }
        if (clean.equals(".") || clean.contains("..")) return "";
        return clean;
    }

    /** Raiz Gradle efetiva (subprojeto no monorepo). */
    public File gradleRootDir(File projectDir) {
        String root = cleanRelative(gradleRoot);
        return root.isEmpty() ? projectDir
                : new File(projectDir, root);
    }

    /** Modulo application dentro da raiz Gradle. */
    public File gradleModuleDir(File projectDir) {
        File root = gradleRootDir(projectDir);
        String module = cleanRelative(gradleModule);
        return module.isEmpty() ? root : new File(root, module);
    }

    public static ProjectConfig load(File projectDir) {
        File file = new File(projectDir, "config.json");
        if (file.isFile()) {
            try {
                String text = Files.readText(file);
                return fromJson(new JSONObject(text));
            } catch (Exception ignored) {}
        }
        ProjectConfig c = new ProjectConfig();
        c.name = projectDir.getName();
        return c;
    }

    public void save(File projectDir) {
        try {
            Files.writeText(new File(projectDir, "config.json"), toJson().toString(2));
        } catch (Exception ignored) {}
    }
}
