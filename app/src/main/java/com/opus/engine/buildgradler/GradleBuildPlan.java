package com.opus.engine.buildgradler;

import com.opus.engine.BuildEngine;
import com.opus.engine.Models;
import android.content.Context;
import java.io.File;
import java.util.List;

/**
 * Dados de um build Gradle entre as fases (preparar,
 * comando/ambiente, executar, empacotar). So carrega
 * valores; nenhuma regra mora aqui.
 */
final class GradleBuildPlan {

    final Context ctx;
    final Models.ProjectInfo project;
    final BuildEngine.Listener log;
    final boolean preview;
    final boolean forceFullPreview;
    long started;
    File projectDir;
    File sourceRoot;
    File tools;
    String agpVersion;
    int agpMajor;
    String gradleVersion;
    int jdkVersion;
    int compileSdk;
    File jdk;
    File git;
    File gradle;
    File sdk;
    File armAapt2;
    File work;
    String task;
    File appModule;
    boolean previewLean;
    int previewAgpMajor;
    List<String> gradleTasks;
    String aapt2Path;
    ProcessBuilder builder;
    /** Props de assinatura do init script; apagar no fim. */
    File signPropsFile;
    /** APKs de saida antes do build (escolha pos-build). */
    java.util.Map<String, String> apkSnapshot;

    GradleBuildPlan(Context ctx, Models.ProjectInfo project,
            BuildEngine.Listener log, boolean preview,
            boolean forceFullPreview) {
        this.ctx = ctx;
        this.project = project;
        this.log = log;
        this.preview = preview;
        this.forceFullPreview = forceFullPreview;
    }
}
