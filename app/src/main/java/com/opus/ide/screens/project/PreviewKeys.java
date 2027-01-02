package com.opus.ide.screens.project;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.opus.engine.AndroidLogger;
import com.opus.engine.BuildCache;
import com.opus.engine.BuildEngine;
import com.opus.engine.Files;
import com.opus.engine.Models;
import com.opus.engine.Prefs;
import com.opus.engine.ProjectConfig;
import com.opus.engine.ProjectManager;
import com.opus.engine.Templates;
import com.opus.ui.core.I18n;
import com.opus.ui.components.ConsoleView;
import com.opus.ui.components.Dialogs;
import com.opus.ui.components.OpusProgress;
import com.opus.ui.theme.Theme;
import com.opus.ui.core.Ui;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import com.opus.ide.core.MainActivity;
import com.opus.ide.components.Widgets;
import com.opus.ui.core.UiStyle;
import com.opus.ui.core.UiLayout;
import com.opus.ui.core.UiText;
import com.opus.ui.core.UiButtons;
import com.opus.ui.core.UiRows;
import com.opus.ui.theme.DesignTokens;

/** Chaves de cache do preview. */
public final class PreviewKeys {

    public final ProjectExecutionTab host;

    public PreviewKeys(ProjectExecutionTab host) {
        this.host = host;
    }

    /**
     * Chave do sandbox com hash forte (SHA-256 do caminho):
     * hashCode de 32 bits colidia entre projetos e misturava
     * storage/prefs/permissões. Migra a pasta da chave antiga
     * quando ela existe e a nova ainda não.
     */
    public String sandboxKey() {
        return sandboxKey(host.activity, host.project.dir);
    }

    /** Mesma chave, sem depender da tela de execução:
     *  Configurações de build lê as mesmas permissões. */
    public static String sandboxKey(
            android.content.Context activity, File dir) {
        String path = dir.getAbsolutePath();
        String key;
        try {
            java.security.MessageDigest digest =
                    java.security.MessageDigest
                            .getInstance("SHA-256");
            byte[] hash = digest.digest(path.getBytes("UTF-8"));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 16; i++) {
                hex.append(String.format("%02x", hash[i] & 0xff));
            }
            key = hex.toString();
        } catch (Exception e) {
            key = String.valueOf(path.hashCode());
        }
        try {
            File sandboxRoot = new File(activity.getFilesDir(),
                    "sandbox");
            File oldDir = new File(sandboxRoot,
                    String.valueOf(path.hashCode()));
            File newDir = new File(sandboxRoot, key);
            if (oldDir.isDirectory() && !newDir.exists()) {
                oldDir.renameTo(newDir);
            }
        } catch (Throwable ignored) {}
        return key;
    }

    /**
     * Chave de cache da compilação de preview: fontes Java/
     * Kotlin/C/C++, recursos, manifest, libs.json, libs
     * locais, config.json (incluindo a seção nativa) e
     * parâmetros de compilação/assinatura. Se a chave é a
     * mesma, nada precisa recompilar; se qualquer arquivo
     * necessário mudou, a chave muda e o iniciar compila a
     * atualização reaproveitando as etapas sem mudança.
     *
     * Atenção: jni/ e cpp/ ficam na RAIZ do projeto, fora
     * de app/ — sem incluí-los, editar um .c reaproveitava
     * o APK anterior desatualizado.
     */
    /**
     * Versao da montagem do preview (coleta de intermediarios,
     * assets, estrutura). Sobe quando a logica de montagem
     * muda: sem isto, preview.apk montado por IDE antiga (ex.:
     * 0 assets antes da coleta do AGP 9) era reaproveitado pra
     * sempre enquanto o projeto nao mudava, e a correcao nunca
     * chegava no aparelho. O versionCode da IDE entra junto:
     * atualizar a IDE recompila o preview uma vez.
     */
    // 4: coleta de global synthetics fechada por
    // conteudo (cobertura j$) + preview.apk velho apagado
    // no fallback; pacote montado pela logica anterior
    // (ex.: 32 dex sem synthetics) nao e reaproveitado.
    // 5: chave por conteudo (SHA-256) e raizes Gradle
    // inteiras; chave antiga tamanho+mtime/hashCode nao
    // reaproveita preview montado pela logica anterior.
    static final int PREVIEW_ASSEMBLY_VERSION = 5;

    public String previewBuildKey(Models.ProjectInfo target) {
        StringBuilder sb = new StringBuilder();
        sb.append("assembly:").append(PREVIEW_ASSEMBLY_VERSION)
                .append("|ide:").append(ideVersionCode())
                .append('|');
        ProjectConfig c = target.config;
        sb.append(c.packageName).append('|').append(c.versionName)
                .append('|').append(c.versionCode)
                .append('|').append(c.javaVersion)
                .append('|').append(c.minSdk).append('|').append(c.targetSdk)
                .append('|').append(c.buildMode)
                .append('|').append(c.minify).append('|').append(c.obfuscate)
                .append('|').append(c.signMode).append('|').append(c.keystorePath)
                .append('|').append(c.keyAlias)
                .append('|').append(c.type).append('|').append(c.useDx)
                .append('|').append(c.repositories)
                .append('|').append(c.transitiveDeps)
                .append('|').append(c.nativeEnabled)
                .append('|').append(c.nativeLanguage)
                .append('|').append(c.nativeLibraryName)
                .append('|').append(c.nativeAbis)
                .append('|').append(c.nativeApiLevel)
                .append('|').append(c.nativeBuildType)
                .append('|').append(c.nativeCStandard)
                .append('|').append(c.nativeCppStandard)
                .append('|').append(c.nativeOptimization)
                .append('|').append(c.nativeDebugSymbols)
                .append('|').append(c.nativePic)
                .append('|').append(c.nativeLto)
                .append('|').append(c.nativeWarnings)
                .append('|').append(c.nativeCompilerFlags)
                .append('|').append(c.nativeLinkerFlags)
                .append('|').append(c.nativeIncludeDirs)
                .append('|').append(c.nativeLibraryDirs)
                .append('|').append(c.nativeDependencies)
                .append('|').append(c.nativeUseCmake)
                // Modulo/raiz/flags Gradle decidem o que
                // entra no pacote: sem eles, trocar o
                // modulo reaproveitava o preview do outro.
                .append('|').append(c.gradle)
                .append('|').append(c.gradleRoot)
                .append('|').append(c.gradleModule)
                .append('|').append(c.gradleFlags);
        // Build files da raiz Gradle (AGP, catalogo,
        // settings): ficam fora das raizes de fonte
        // quando o modulo e app/, e mudar o AGP muda os
        // intermediarios que a coleta le.
        File gradleRoot = target.buildRoot();
        String[] rootFiles = {"build.gradle",
                "build.gradle.kts", "settings.gradle",
                "settings.gradle.kts", "gradle.properties",
                "gradle/libs.versions.toml"};
        for (String name : rootFiles) {
            File file = new File(gradleRoot, name);
            if (file.isFile()) {
                sb.append("|gradle:").append(name)
                        .append(':').append(
                                BuildCache.fileIdentity(
                                        file,
                                        CONTENT_LIMIT));
            }
        }
        // CMakeLists.txt na raiz do projeto também alimenta
        // o build (os de jni//cpp//app já entram nas raízes).
        File rootCmake = new File(target.dir, "CMakeLists.txt");
        if (rootCmake.isFile()) {
            sb.append("|cmake:").append(
                    BuildCache.fileIdentity(rootCmake,
                            CONTENT_LIMIT));
        }
        for (File root : sourceRoots(target)) {
            sb.append("|root:").append(root.getName());
            appendTreeKey(sb, root, root);
        }
        File config = new File(target.dir, "config.json");
        if (config.isFile()) {
            sb.append("|config:").append(
                    BuildCache.fileIdentity(config,
                            CONTENT_LIMIT));
        }
        // SHA-256 da chave inteira: hashCode de 32 bits
        // colidia e reaproveitava preview de outro estado.
        String key = BuildCache.sha256(sb.toString());
        // Sem linha de chave no console: hit/miss ja se le
        // na linha curta de quem decide (cache reaproveitado
        // x mudancas detectadas, no SandboxLauncher).
        // Chave calculada/gravada explicando o mecanismo
        // era 2-3 linhas por launch sem mudar decisao.
        return key;
    }

    /**
     * Raízes que alimentam o build: app/ inteira (Java,
     * Kotlin, res, assets, manifest, libs), jni/ e cpp/ da
     * raiz do projeto e pastas de include/biblioteca
     * nativa configuradas. Raiz contida em outra não entra
     * duas vezes.
     */
    /** Conteudo ate 4 MB por arquivo; acima, stamp. */
    private static final long CONTENT_LIMIT =
            4L * 1024 * 1024;

    public List<File> sourceRoots(Models.ProjectInfo target) {
        List<File> roots = new ArrayList<File>();
        if (target.config != null
                && target.config.gradle) {
            // Modulo irmao tambem alimenta o APK: so app/
            // na chave deixava edicao em biblioteca local
            // reaproveitar o preview velho. Saida de build
            // e pulada na arvore (appendTreeKey).
            addRoot(roots, target.buildRoot());
        }
        addRoot(roots, target.appDir());
        addRoot(roots, new File(target.dir, "jni"));
        addRoot(roots, new File(target.dir, "cpp"));
        for (String dir : splitPaths(
                target.config.nativeIncludeDirs)) {
            addRoot(roots, resolve(target.dir, dir));
        }
        for (String dir : splitPaths(
                target.config.nativeLibraryDirs)) {
            addRoot(roots, resolve(target.dir, dir));
        }
        return roots;
    }

    private void addRoot(List<File> roots, File root) {
        if (root == null || !root.isDirectory()) return;
        try {
            String path = root.getCanonicalPath();
            for (File existing : roots) {
                String other = existing.getCanonicalPath();
                if (path.equals(other)
                        || path.startsWith(other + File.separator)) {
                    return;
                }
            }
        } catch (Exception ignored) {
            return;
        }
        roots.add(root);
    }

    private File resolve(File base, String path) {
        File file = new File(path);
        return file.isAbsolute() ? file : new File(base, path);
    }

    private List<String> splitPaths(String paths) {
        List<String> out = new ArrayList<String>();
        if (paths == null) return out;
        for (String part : paths.split("[,;]")) {
            String value = part.trim();
            if (!value.isEmpty()) out.add(value);
        }
        return out;
    }

    public void appendTreeKey(StringBuilder sb, File root,
                              File file) {
        if (file == null || !file.exists()) return;
        if (file.isFile()) {
            String path = file.getAbsolutePath();
            String base = root.getAbsolutePath();
            String relative = path.startsWith(base)
                    ? path.substring(base.length()) : file.getName();
            // Conteudo, nao so tamanho+mtime: edicao de
            // mesmo tamanho dentro da granularidade do
            // mtime (ou com mtime preservado por copia/
            // unzip) mudava o codigo sem mudar a chave e
            // o preview entregava a versao defasada.
            sb.append('|').append(relative).append(':')
                    .append(BuildCache.fileIdentity(file,
                            CONTENT_LIMIT));
            return;
        }
        File[] children = file.listFiles();
        if (children == null) return;
        java.util.Arrays.sort(children);
        for (File child : children) {
            if (child.isDirectory()
                    && ((I18n.t("s429").equals(
                                    child.getName())
                            && isBuildOutputDir(root, child))
                            || ".gradle".equals(
                                    child.getName())
                            || ".git".equals(child.getName())
                            || ".opus".equals(
                                    child.getName())
                            || ".idea".equals(
                                    child.getName())
                            || "node_modules".equals(
                                    child.getName()))) {
                continue;
            }
            appendTreeKey(sb, root, child);
        }
    }

    /**
     * build/ de saida fica na raiz ou no modulo
     * (app/build); pacote chamado build dentro de src/
     * e fonte e entra na chave.
     */
    private boolean isBuildOutputDir(File root, File dir) {
        File parent = dir.getParentFile();
        if (parent != null
                && (new File(parent, "build.gradle")
                        .isFile()
                        || new File(parent,
                                "build.gradle.kts")
                                .isFile())) {
            return true;
        }
        String rootPath = root.getAbsolutePath();
        String path = dir.getAbsolutePath();
        if (!path.startsWith(rootPath)) return true;
        String relative = path.substring(
                rootPath.length());
        int depth = 0;
        for (String part : relative.split("/")) {
            if (!part.isEmpty()) depth++;
        }
        return depth <= 2;
    }

    private long ideVersionCode() {
        try {
            return host.activity.getPackageManager()
                    .getPackageInfo(
                            host.activity.getPackageName(), 0)
                    .getLongVersionCode();
        } catch (Exception e) {
            return 0;
        }
    }

    public File previewKeyFile() {
        File out = ProjectManager.projectOutputsDir(host.activity, host.project.dir);
        out.mkdirs();
        return new File(out, ".preview-key");
    }

    public String readPreviewKey() {
        String stored = "";
        try {
            byte[] data = java.nio.file.Files.readAllBytes(
                    previewKeyFile().toPath());
            stored = new String(data, "UTF-8").trim();
        } catch (Exception e) {
            stored = "";
        }
        return stored;
    }

    public void writePreviewKey(String key) {
        try {
            java.nio.file.Files.write(previewKeyFile().toPath(),
                    key.getBytes("UTF-8"));
        } catch (Exception ignored) {}
    }

    public long newestSourceTime(Models.ProjectInfo target) {
        long newest = 0;
        for (File root : sourceRoots(target)) {
            newest = Math.max(newest, newestIn(root));
        }
        File config = new File(target.dir, "config.json");
        if (config.isFile()) newest = Math.max(newest, config.lastModified());
        return newest;
    }

    public long newestIn(File file) {
        if (file == null || !file.exists()) return 0;
        if (file.isFile()) return file.lastModified();
        long newest = 0;
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                if (I18n.t("s429").equals(child.getName())) continue;
                newest = Math.max(newest, newestIn(child));
            }
        }
        return newest;
    }
}
