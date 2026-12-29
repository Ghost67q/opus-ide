package com.opus.engine.buildgradler;

import com.opus.engine.EngineTexts;
import com.opus.engine.BuildEngine;
import com.opus.engine.ProjectManager;
import android.content.Context;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Tarefas do preview enxuto pelo AGP/desugaring reais,
 * deteccao de flavors/desugaring e limpeza do
 * preview.apk velho no fallback completo.
 */
final class GradlePreviewTasks {

    private GradlePreviewTasks() {}

    /**
     * Tarefas do preview enxuto pro AGP real e pro
     * desugaring real do modulo. As demais existem
     * desde o AGP 7 (process/merge de recursos, assets,
     * dex, jniLibs e strip): conferidas na lista que o
     * AGP 7.4 aceita. Global synthetics so existe com
     * coreLibraryDesugaring ligado -- sem ele nao ha
     * dex j$ pra coletar e pedir a tarefa derruba a
     * selecao inteira ("Task mergeDebugGlobalSynthetics
     * not found", AGP 7.4 sem desugaring), gastando a
     * configuracao pra cair no assembleDebug. Com
     * desugaring, o nome segue o major: AGP 9+ e
     * generateDebugGlobalSynthetics (merge nao existe
     * nele); AGP 7/8 e desconhecido (0) mantem
     * mergeDebugGlobalSynthetics. Se mesmo assim alguma
     * tarefa nao existir neste AGP, o fallback nomeado
     * abaixo roda o assembleDebug completo.
     */
    static String[] previewLeanTasks(int agpMajor,
            boolean desugaring) {
        List<String> tasks = new ArrayList<String>();
        tasks.add("processDebugResources");
        tasks.add("mergeDebugAssets");
        tasks.add("mergeProjectDexDebug");
        tasks.add("mergeExtDexDebug");
        tasks.add("mergeLibDexDebug");
        if (desugaring) {
            tasks.add(agpMajor >= 9
                    ? "generateDebugGlobalSynthetics"
                    : "mergeDebugGlobalSynthetics");
        }
        tasks.add("mergeDebugJniLibFolders");
        tasks.add("stripDebugDebugSymbols");
        return tasks.toArray(new String[tasks.size()]);
    }

    /**
     * Apaga o preview.apk enxuto velho da saida quando o
     * build cai pro assembleDebug completo: sem isto, o
     * cache do launcher preferia o preview.apk antigo
     * (incompleto) ao APK completo recem-gerado e o
     * pacote usado voltava a ser o incompleto, com a
     * chave ja gravada pelo build que "deu certo".
     */
    static void deleteStalePreviewPackage(
            Context ctx, File projectDir,
            BuildEngine.Listener log, String reason) {
        try {
            File outDir = ProjectManager
                    .projectOutputsDir(ctx, projectDir);
            File stale = new File(outDir, "preview.apk");
            File part = new File(outDir, "preview.apk.part");
            boolean removed = stale.isFile() && stale.delete();
            if (part.isFile()) part.delete();
            if (removed && log != null) {
                log.onLog(EngineTexts.t("s_tx_eng_22", "  preview.apk anterior apagado ({0})", reason));
            }
        } catch (Throwable ignored) {}
    }

    static boolean hasProductFlavors(File module) {
        String text = GradleModuleFiles.readQuiet(new File(module, "build.gradle"))
                + GradleModuleFiles.readQuiet(new File(module, "build.gradle.kts"));
        return text.contains("productFlavors");
    }

    /** Core library desugaring ligado no modulo (build
     *  file do projeto, nao lista de nomes): com ele, o dex
     *  de global synthetics (classes j$) e peca essencial
     *  do pacote, igual manifest/dex. */
    static boolean coreLibraryDesugaringEnabled(File module) {
        // Modulo e raiz: convention na raiz pode ligar o
        // desugaring de todos os modulos sem o build file
        // do modulo mencionar.
        String text = GradleModuleFiles.readQuiet(new File(module, "build.gradle"))
                + GradleModuleFiles.readQuiet(new File(module,
                        "build.gradle.kts"));
        File parent = module.getParentFile();
        if (parent != null) {
            text += GradleModuleFiles.readQuiet(new File(parent, "build.gradle"))
                    + GradleModuleFiles.readQuiet(new File(parent,
                            "build.gradle.kts"));
        }
        // Ligado explicito em qualquer grafia vence: Groovy
        // "coreLibraryDesugaringEnabled = true" ou sem "=",
        // Kotlin "isCoreLibraryDesugaringEnabled = true"
        // (o contains antigo, sensivel a caixa, nao via a
        // forma Kotlin). Um "= false" de outro buildType
        // ou comentario nao desliga o debug: na duvida o
        // synthetics e exigido e o pior caso e cair no
        // assembleDebug completo, nunca pacote incompleto.
        if (Pattern.compile(
                "(?i)(is)?coreLibraryDesugaringEnabled"
                        + "\\s*(=\\s*true|\\s+true\\b)")
                .matcher(text).find()) {
            return true;
        }
        // Dependencia coreLibraryDesugaring declarada
        // (desugar_jdk_libs) so existe com desugaring
        // ligado, mesmo se o flag mora num convention
        // plugin fora destes arquivos.
        if (Pattern.compile(
                "coreLibraryDesugaring\\s*\\(?\\s*"
                        + "(['\"]|libs\\.|project\\()")
                .matcher(text).find()) {
            return true;
        }
        // Flag presente sem valor literal legivel (variavel
        // etc.) e sem false explicito: assume ligado.
        boolean mentioned = text.contains(
                "coreLibraryDesugaringEnabled")
                || text.contains(
                        "isCoreLibraryDesugaringEnabled")
                || text.contains(
                        "CoreLibraryDesugaringEnabled");
        boolean explicitFalse = Pattern.compile(
                "(?i)(is)?coreLibraryDesugaringEnabled"
                        + "\\s*(=\\s*false|\\s+false\\b)")
                .matcher(text).find();
        return mentioned && !explicitFalse;
    }
}
