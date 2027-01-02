package com.opus.engine;

import java.io.File;
import java.io.IOException;

/**
 * Templates de projeto: o conteudo mora em templates/ no
 * repo, empacotado em assets/templates.zip (build.js).
 * Aqui so orquestracao de pastas/arquivos e render dos
 * placeholders {{package}} {{name}} {{nameJava}} etc.
 */
public final class Templates {

    private static android.content.Context appContext;

    private Templates() {}

    public static void init(android.content.Context ctx) {
        appContext = ctx.getApplicationContext();
    }

    private static String tpl(String entry, ProjectConfig c)
            throws IOException {
        if (appContext == null) {
            throw new IOException("Templates sem contexto");
        }
        String s = TemplateAssets.read(appContext, entry);
        if (s == null) {
            throw new IOException("Template ausente no zip: " + entry);
        }
        return s.replace("{{package}}", c.packageName)
                .replace("{{nameJava}}", escapeJava(c.name))
                .replace("{{nameXml}}", escapeXml(c.name))
                .replace("{{name}}", c.name)
                .replace("{{icon}}", c.useDx
                        ? "@mipmap/ic_launcher" : "@drawable/ic_launcher")
                .replace("{{minSdk}}", String.valueOf(c.minSdk))
                .replace("{{targetSdk}}", String.valueOf(c.targetSdk))
                .replace("{{versionCode}}", String.valueOf(c.versionCode))
                .replace("{{versionName}}", c.versionName);
    }

    private static void createLibraryProject(
            File projectDir, ProjectConfig config)
            throws IOException {
        File main = new File(projectDir, "app/src/main");
        String pkgPath = config.packageName.replace('.', '/');
        File pkgDir = new File(main, "java/" + pkgPath);
        pkgDir.mkdirs();
        new File(main, "res/values").mkdirs();
        config.save(projectDir);
        Files.writeText(new File(projectDir, "app/libs.json"),
                "{\"dependencies\": []}\n");
        Files.writeText(new File(pkgDir, "MinhaLib.java"),
                tpl("library/MinhaLib.java", config));
        {
            Files.writeText(new File(main,
                    "AndroidManifest.xml"),
                    tpl("library/manifest.xml", config));
            Files.writeText(new File(main,
                    "res/values/strings.xml"),
                    tpl("gradle/strings.xml", config));
        }
        Files.writeText(new File(projectDir, "README.md"),
                "# " + config.name + "\n\nBiblioteca "
                        + config.kind.toUpperCase()
                        + " criada na Opus IDE. Build gera "
                        + "build/" + config.name + "."
                        + config.kind + "\n");
    }

    public static void createProject(File projectDir, ProjectConfig config)
            throws IOException {
        if (config.gradle) {
            createGradleProject(projectDir, config);
            return;
        }
        if (!"app".equals(config.kind)) {
            createLibraryProject(projectDir, config);
            return;
        }
        File app = new File(projectDir, "app");
        File main = new File(app, "src/main");
        String pkgPath = config.packageName.replace('.', '/');
        File javaDir = new File(main, "java/" + pkgPath);
        File res = new File(main, "res");
        javaDir.mkdirs();
        new File(res, "values").mkdirs();
        new File(res, "drawable").mkdirs();
        new File(main, "assets").mkdirs();

        config.save(projectDir);
        Files.writeText(new File(app, "libs.json"), libsJson(config));
        Files.writeText(new File(main, "AndroidManifest.xml"),
                tpl("project/manifest.xml", config));
        Files.writeText(new File(res, "values/strings.xml"),
                tpl("gradle/strings.xml", config));
        Files.writeText(new File(res, "drawable/ic_launcher.xml"),
                defaultIconXml());
        ProjectTheme defaultTheme = new ProjectTheme();
        Files.writeText(new File(res, "values/colors.xml"),
                defaultTheme.colorsXml());
        Files.writeText(new File(res, "values/themes.xml"),
                defaultTheme.themesXml(config.useDx));

        if (config.useDx) {
            new File(res, "layout").mkdirs();
            new File(res, "mipmap-anydpi-v26").mkdirs();
            Files.writeText(new File(res, "layout/activity_main.xml"),
                    tpl("project/activity_main.xml", config));
            Files.writeText(new File(res, "mipmap-anydpi-v26/ic_launcher.xml"),
                    tpl("project/ic_launcher_adaptive.xml", config));
        }
        if (config.isTv()) {
            Files.writeText(new File(res, "drawable/tv_banner.xml"),
                    TvSupport.bannerXml(config.name));
            TvSupport.applyManifest(projectDir, config);
        }
        if (config.hasJava()) {
            String entry = config.isTv() ? "project/tv/MyActivity.java"
                    : config.useDx ? "project/java/MyActivityDx.java"
                    : "project/java/MyActivity.java";
            String extra = ProjectConfig.TYPE_BOTH.equals(config.type)
                    ? "\n        setTitle(Mensagem.INSTANCE.texto());" : "";
            String message = ProjectConfig.TYPE_BOTH.equals(config.type)
                    ? "Mensagem.INSTANCE.texto()"
                    : "\"Olá, " + escapeJava(config.name) + "!\"";
            Files.writeText(new File(javaDir, "MyActivity.java"),
                    tpl(entry, config)
                            .replace("{{extra}}", extra)
                            .replace("{{message}}", message));
        }
        if ("c".equals(config.nativeLanguage)
                || "cpp".equals(config.nativeLanguage)) {
            writeNativeTemplate(projectDir, javaDir, config);
        }
        if (config.hasKotlin()) {
            if (ProjectConfig.TYPE_BOTH.equals(config.type)) {
                Files.writeText(new File(javaDir, "Mensagem.kt"),
                        tpl("project/kotlin/Mensagem.kt", config));
            } else if (!nativePlain(config)) {
                String entry = config.isTv() ? "project/tv/MyActivity.kt"
                        : config.useDx ? "project/kotlin/MyActivityDx.kt"
                        : "project/kotlin/MyActivity.kt";
                Files.writeText(new File(javaDir, "MyActivity.kt"),
                        tpl(entry, config));
            }
            // Kotlin + nativo (sem TV/AndroidX): a activity
            // ja veio do template nativo em Kotlin; escrever
            // a generica por cima perderia a chamada nativa.
        }
    }

    public static String defaultIconXml() {
        if (appContext != null) {
            String s = TemplateAssets.read(appContext,
                    "project/ic_launcher.xml");
            if (s != null) return s;
        }
        return "";
    }

    private static String libsJson(ProjectConfig c) throws IOException {
        String entry = !c.useDx ? "project/libs.json"
                : c.isTv() ? "project/libs-dx-tv.json"
                : "project/libs-dx.json";
        return tpl(entry, c);
    }

    /** Conteúdo inicial ao criar um arquivo pelo editor. */
    /** Package pelo caminho: tudo depois da pasta java/kotlin. */
    public static String packageForPath(File target,
                                        ProjectConfig config) {
        if (target == null || target.getParentFile() == null) {
            return config.packageName;
        }
        String path = target.getParentFile().getAbsolutePath()
                .replace('\\', '/');
        for (String root : new String[]{"/src/main/java/",
                "/src/main/kotlin/", "/java/", "/kotlin/"}) {
            int i = path.lastIndexOf(root);
            if (i >= 0) {
                String rel = path.substring(i + root.length());
                return rel.isEmpty() ? config.packageName
                        : rel.replace('/', '.');
            }
            if (path.endsWith(root.substring(0, root.length() - 1))) {
                return config.packageName;
            }
        }
        return config.packageName;
    }

    public static String newFileTemplate(File target,
                                         ProjectConfig config) {
        String fileName = target.getName();
        String lower = fileName.toLowerCase();
        String base = fileName.replaceAll("\\.[^.]+$", "");
        String kind = lower.endsWith(".java") ? "java"
                : lower.endsWith(".kt") ? "kt"
                : lower.endsWith(".xml") ? "xml"
                : lower.endsWith(".json") ? "json"
                : lower.endsWith(".md") ? "md" : null;
        if (kind == null || appContext == null) return "";
        String s = TemplateAssets.read(appContext,
                "newfile/" + kind + ".txt");
        if (s == null) return "";
        return s.replace("{{package}}",
                        packageForPath(target, config))
                .replace("{{name}}", base);
    }

    public static String newFileTemplate(String fileName,
                                         ProjectConfig config) {
        String lower = fileName.toLowerCase();
        String base = fileName.replaceAll("\\.[^.]+$", "");
        String kind = lower.endsWith(".java") ? "java"
                : lower.endsWith(".kt") ? "kt"
                : lower.endsWith(".xml") ? "xml"
                : lower.endsWith(".json") ? "json"
                : lower.endsWith(".md") ? "md" : null;
        if (kind == null || appContext == null) return "";
        String s = TemplateAssets.read(appContext,
                "newfile/" + kind + ".txt");
        if (s == null) return "";
        return s.replace("{{package}}", config.packageName)
                .replace("{{name}}", base);
    }

    private static String escapeXml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static String escapeJava(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    /** Nativo com activity simples (sem TV/AndroidX). */
    private static boolean nativePlain(ProjectConfig config) {
        return ("c".equals(config.nativeLanguage)
                || "cpp".equals(config.nativeLanguage))
                && !config.isTv() && !config.useDx;
    }

    private static void writeNativeTemplate(File projectDir, File javaDir,
                                            ProjectConfig config)
            throws IOException {
        boolean cpp = "cpp".equals(config.nativeLanguage);
        String jniName = "Java_"
                + config.packageName.replace('.', '_')
                + "_NativeBridge_hello";
        Files.writeText(new File(javaDir, "NativeBridge.java"),
                tpl("native/NativeBridge.java", config));
        // Activity na linguagem do projeto: Kotlin puro
        // ganhava MyActivity.java daqui E MyActivity.kt do
        // template Kotlin = classe duplicada no dex.
        // TV/AndroidX mantem a activity propria (AppCompat).
        if (nativePlain(config)) {
            if (config.hasJava()) {
                Files.writeText(new File(javaDir, "MyActivity.java"),
                        tpl("native/MyActivity.java", config));
            } else if (config.hasKotlin()) {
                Files.writeText(new File(javaDir, "MyActivity.kt"),
                        tpl("native/MyActivity.kt", config));
            }
        }
        File jni = new File(projectDir, "jni");
        jni.mkdirs();
        Files.writeText(new File(jni, "CMakeLists.txt"),
                tpl("native/CMakeLists.txt", config)
                        .replace("{{ext}}", cpp ? "cpp" : "c"));
        Files.writeText(new File(jni, cpp ? "native-lib.cpp" : "native-lib.c"),
                tpl(cpp ? "native/native-lib.cpp" : "native/native-lib.c",
                        config).replace("{{jniName}}", jniName));
    }

    private static void createGradleProject(File projectDir,
            ProjectConfig config) throws IOException {
        // TV e AppCompat/Leanback: sem AndroidX o tema e a
        // activity de TV nao linkam. A UI ja liga o DX ao
        // escolher TV; aqui garante mesmo se desligarem depois.
        if (config.isTv()) config.useDx = true;
        boolean kotlin = config.hasKotlin();
        File app = new File(projectDir, "app");
        File main = new File(app, "src/main");
        File res = new File(main, "res");
        String pkgPath = config.packageName.replace('.', '/');
        File javaDir = new File(main, "java/" + pkgPath);
        javaDir.mkdirs();
        new File(res, "values").mkdirs();
        new File(res, "drawable").mkdirs();
        new File(projectDir, "gradle/wrapper").mkdirs();
        config.save(projectDir);
        Files.writeText(new File(projectDir, "settings.gradle"),
                tpl("gradle/settings.gradle", config));
        Files.writeText(new File(projectDir, "build.gradle"),
                tpl("gradle/build.gradle", config).replace(
                        "{{kotlinPlugin}}", kotlin
                                ? "\n    id \"org.jetbrains.kotlin.android\""
                                        + " version \"2.0.20\" apply false"
                                : ""));
        Files.writeText(new File(projectDir,
                "gradle/wrapper/gradle-wrapper.properties"),
                tpl("gradle/gradle-wrapper.properties", config));
        StringBuilder deps = new StringBuilder();
        if (config.useDx) {
            deps.append("    implementation"
                    + " \"androidx.appcompat:appcompat:1.6.1\"\n");
        }
        if (config.isTv()) {
            for (String lib : TvSupport.LIBRARIES) {
                deps.append("    implementation \"")
                        .append(lib).append("\"\n");
            }
        }
        Files.writeText(new File(app, "build.gradle"),
                tpl("gradle/app-build.gradle", config)
                        .replace("{{kotlinPlugin}}", kotlin
                                ? "\n    id \"org.jetbrains.kotlin.android\""
                                : "")
                        .replace("{{kotlinOptions}}", kotlin
                                ? "\n    kotlinOptions {"
                                        + " jvmTarget = \"17\" }"
                                : "")
                        .replace("{{dependencies}}", deps.length() == 0
                                ? ""
                                : "dependencies {\n" + deps + "}\n"));
        // Manifest proprio do Gradle: sem package= (namespace
        // no app/build.gradle), activity .MainActivity, que e
        // o arquivo criado abaixo. O manifest do motor nativo
        // aponta MyActivity e nascia quebrado aqui.
        Files.writeText(new File(main, "AndroidManifest.xml"),
                tpl("gradle/manifest.xml", config));
        Files.writeText(new File(res, "values/strings.xml"),
                tpl("gradle/strings.xml", config));
        // Toda referencia do manifest/tema tem arquivo:
        // @drawable/ic_launcher, @color/*, @style/Theme.OpusApp.
        Files.writeText(new File(res, "drawable/ic_launcher.xml"),
                defaultIconXml());
        ProjectTheme defaultTheme = new ProjectTheme();
        Files.writeText(new File(res, "values/colors.xml"),
                defaultTheme.colorsXml());
        Files.writeText(new File(res, "values/themes.xml"),
                defaultTheme.themesXml(config.useDx));
        if (config.useDx) {
            // {{icon}} vira @mipmap/ic_launcher com AndroidX:
            // adaptive icon + layout da activity AppCompat.
            new File(res, "layout").mkdirs();
            new File(res, "mipmap-anydpi-v26").mkdirs();
            Files.writeText(new File(res, "layout/activity_main.xml"),
                    tpl("project/activity_main.xml", config));
            Files.writeText(new File(res,
                    "mipmap-anydpi-v26/ic_launcher.xml"),
                    tpl("project/ic_launcher_adaptive.xml", config));
        }
        if (config.isTv()) {
            Files.writeText(new File(res, "drawable/tv_banner.xml"),
                    TvSupport.bannerXml(config.name));
            TvSupport.applyManifest(projectDir, config);
        }
        boolean both = ProjectConfig.TYPE_BOTH.equals(config.type);
        if (both) {
            Files.writeText(new File(javaDir, "Mensagem.kt"),
                    tpl("project/kotlin/Mensagem.kt", config));
        }
        if (config.hasJava()) {
            String entry = config.isTv() ? "gradle/tv/MainActivity.java"
                    : config.useDx ? "gradle/MainActivityDx.java"
                    : "gradle/MainActivity.java";
            String extra = both
                    ? "\n        setTitle(Mensagem.INSTANCE.texto());"
                    : "";
            String message = both
                    ? "Mensagem.INSTANCE.texto()"
                    : "\"" + escapeJava(config.name) + "\"";
            Files.writeText(new File(javaDir, "MainActivity.java"),
                    tpl(entry, config)
                            .replace("{{extra}}", extra)
                            .replace("{{message}}", message));
        } else if (kotlin) {
            String entry = config.isTv() ? "gradle/tv/MainActivity.kt"
                    : config.useDx ? "gradle/MainActivityDx.kt"
                    : "gradle/MainActivity.kt";
            Files.writeText(new File(javaDir, "MainActivity.kt"),
                    tpl(entry, config));
        }
    }
}
