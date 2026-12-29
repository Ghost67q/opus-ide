package com.opus.engine.buildgradler;

import com.opus.engine.EngineTexts;
import com.opus.engine.BuildEngine;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Coleta e validacao dos intermediarios do preview
 * enxuto (manifest, .ap_, dex, assets, .so, cobertura
 * j$): faltou peca, null e quem chama cai pro
 * assembleDebug completo.
 */
final class GradlePreviewPackage {

    private GradlePreviewPackage() {}

    /**
     * Monta o pacote do preview a partir dos intermediarios
     * do AGP, sem package/assinatura/zipalign: manifest
     * mesclado + resources.arsc/res do .ap_ processado +
     * dexes mesclados + assets + .so. E exatamente o que o
     * SandboxPackage extrai. Null se faltar peca essencial
     * (quem chama cai pro assembleDebug completo).
     */
    static File assemblePreviewPackage(File module,
            File out, int agpMajor,
            BuildEngine.Listener log) {
        GradleRunState.lastPreviewLeanFailure = null;
        try {
            File intermediates = new File(module,
                    "build/intermediates");
            List<File> all = new ArrayList<File>();
            GradlePreviewPackage.collectFiles(intermediates, all);
            // Global synthetics pode morar fora de
            // intermediates conforme o AGP: varrer tambem
            // build/generated e build/tmp, mas so dex/jar
            // de synthetics entra por aqui (o criterio
            // filtra). Candidato rejeitado vai pro log com
            // motivo: o proximo log nomeia o elo em vez de
            // so mostrar o abort no guest.
            List<String> rejectedSynthetics =
                    new ArrayList<String>();
            for (String extra : new String[]{
                    "build/generated", "build/tmp"}) {
                List<File> found = new ArrayList<File>();
                GradlePreviewPackage.collectFiles(new File(module, extra), found);
                for (File file : found) {
                    String lower = file.getAbsolutePath()
                            .replace('\\', '/')
                            .toLowerCase(
                                    java.util.Locale.ROOT);
                    if (!GradlePreviewPaths.isSyntheticsPath(lower)) continue;
                    if (GradlePreviewPaths.isPreviewDexPath(lower, agpMajor)
                            || GradlePreviewPaths.isPreviewSyntheticsArchive(
                                    lower)) {
                        all.add(file);
                    } else if (lower.endsWith(".dex")
                            || lower.endsWith(".jar")
                            || lower.endsWith(".zip")) {
                        rejectedSynthetics.add(
                                file.getAbsolutePath()
                                        + " ("
                                        + GradlePreviewPaths.syntheticsRejectReason(
                                                lower)
                                        + ")");
                    }
                }
            }
            File ap = null;
            File manifest = null;
            List<File> dexes = new ArrayList<File>();
            List<File> assets = new ArrayList<File>();
            List<File> natives = new ArrayList<File>();
            List<File> syntheticsArchives =
                    new ArrayList<File>();
            java.util.Map<File, GradleEngine.DexScan> dexScans =
                    new java.util.HashMap<File, GradleEngine.DexScan>();
            java.util.Set<String> dexSeen =
                    new java.util.HashSet<String>();
            int assetTier = Integer.MAX_VALUE;
            for (File file : all) {
                String path = file.getAbsolutePath()
                        .replace('\\', '/');
                String lower = path.toLowerCase(
                        java.util.Locale.ROOT);
                int tier = GradlePreviewPaths.previewAssetTier(path);
                if (tier >= 0) {
                    // Um tier so, o mais novo presente:
                    // formato novo (assets/) vence o velho
                    // (merged_assets/) e saida velha de
                    // outro AGP na copia de trabalho nao
                    // polui o pacote, igual ao .ap_ novo
                    // vencendo o processed_res. Asset vem
                    // antes de ap/dex/manifest na coleta:
                    // asset chamado classes.dex ou .ap_
                    // continua asset; a prioridade entre
                    // entradas do zip segue na montagem.
                    if (tier < assetTier) {
                        assetTier = tier;
                        assets.clear();
                    }
                    if (tier == assetTier) {
                        assets.add(file);
                    }
                } else if (GradlePreviewPaths.isPreviewResourcesAp(lower)) {
                    // linked_resources_binary_format (AGP novo)
                    // vence processed_res (AGP antigo) se os
                    // dois existirem na copia de trabalho.
                    if (ap == null || lower.contains(
                            "/linked_resources_binary_format/")) {
                        ap = file;
                    }
                } else if (lower.contains(
                        "/packaged_manifests/")
                        && lower.contains("debug")
                        && lower.endsWith(
                                "/androidmanifest.xml")) {
                    manifest = file;
                } else if (manifest == null
                        && lower.contains("/merged_manifest/")
                        && lower.contains("debug")
                        && lower.endsWith(
                                "/androidmanifest.xml")) {
                    manifest = file;
                } else if (GradlePreviewPaths.isPreviewDexPath(lower,
                        agpMajor)) {
                    GradleEngine.DexScan scan = GradleDexScan.scanDex(file);
                    String key = file.length() + ":"
                            + scan.crc;
                    if (dexSeen.add(key)) {
                        dexes.add(file);
                        dexScans.put(file, scan);
                    }
                } else if (GradlePreviewPaths.isPreviewSyntheticsArchive(
                        lower)) {
                    syntheticsArchives.add(file);
                } else if (GradlePreviewPaths.isSyntheticsPath(lower)
                        && (lower.endsWith(".dex")
                                || lower.endsWith(".jar")
                                || lower.endsWith(".zip"))) {
                    rejectedSynthetics.add(
                            file.getAbsolutePath() + " ("
                                    + GradlePreviewPaths.syntheticsRejectReason(
                                            lower)
                                    + ")");
                } else if ((lower.contains(
                        "/stripped_native_libs/")
                        || lower.contains("/merged_jni_libs/"))
                        && lower.contains("debug")
                        && lower.endsWith(".so")) {
                    natives.add(file);
                }
            }
            // 0 assets coletados com assets na fonte e erro
            // de coleta, nao preview valido: app abre e
            // crasha no primeiro asset (Lottie etc.) sem
            // rastro. Cai pro assembleDebug completo, que
            // empacota os assets de verdade.
            if (assets.isEmpty()) {
                int sourceAssets = GradlePreviewPackage.countSourceAssets(module);
                if (sourceAssets > 0) {
                    GradleRunState.lastPreviewLeanFailure = EngineTexts.t("s_tx_eng_24", "assets nao coletados (fonte tem {0})",
                            sourceAssets);
                    if (log != null) {
                        log.onLog(EngineTexts.t("s_tx_eng_25", "ERRO: preview enxuto com 0 assets (fonte tem {0}); assembleDebug completo",
                                sourceAssets));
                    }
                    return null;
                }
            }
            // Synthetics em jar/zip: extrair os .dex de
            // dentro pra coleta, com o mesmo dedupe/scan.
            int archiveIndex = 0;
            for (File archive : syntheticsArchives) {
                for (File extracted
                        : GradleDexScan.extractSyntheticsArchive(archive,
                                out.getParentFile(),
                                archiveIndex++)) {
                    GradleEngine.DexScan scan = GradleDexScan.scanDex(extracted);
                    String key = extracted.length() + ":"
                            + scan.crc;
                    if (dexSeen.add(key)) {
                        dexes.add(extracted);
                        dexScans.put(extracted, scan);
                    }
                    if (log != null) {
                        log.onLog(EngineTexts.t("s_tx_eng_26", "  synthetics extraido: {0}",
                                extracted.getName()));
                    }
                }
            }
            if (log != null) {
                int shown = 0;
                for (String rejected : rejectedSynthetics) {
                    if (shown++ < 20) {
                        log.onLog(EngineTexts.t("s_tx_eng_27", "  synthetics rejeitado: {0}", rejected));
                    }
                }
                if (rejectedSynthetics.size() > 20) {
                    log.onLog(EngineTexts.t("s_tx_eng_28", "  synthetics rejeitados: {0} no total",
                            rejectedSynthetics.size()));
                }
            }
            // Dex coletado e fato no log: sem isso, dex de
            // synthetics faltando so aparecia como abort
            // nativo no guest, sem rastro da coleta.
            boolean syntheticsCollected = false;
            for (File dex : dexes) {
                String lower = dex.getAbsolutePath()
                        .replace('\\', '/')
                        .toLowerCase(java.util.Locale.ROOT);
                if (GradlePreviewPaths.isSyntheticsPath(lower)) {
                    syntheticsCollected = true;
                }
                if (log != null) {
                    log.onLog(EngineTexts.t("s_tx_eng_197", "  dex do preview: {0}", dex.getName()));
                }
            }
            boolean desugaring =
                    GradlePreviewTasks.coreLibraryDesugaringEnabled(module);
            if (log != null) {
                log.onLog(EngineTexts.t("s_tx_eng_29", "  dexes do preview: {0} · synthetics {1} · desugaring {2}", dexes.size(),
                        syntheticsCollected ? "ok" : "AUSENTE",
                        desugaring
                                ? EngineTexts.t("s_tx_eng_1", "sim")
                                : EngineTexts.t("s_tx_eng_2", "nao")));
            }
            // Invariante de conteudo, independente de
            // caminho/deteccao: toda classe j$ referenciada
            // pelos dex coletados tem que estar DEFINIDA
            // num dex coletado. Pega synthetics ausente,
            // stale (coletado mas sem a classe nova) e
            // desugaring nao detectado no build file. Sem
            // cobertura nao monta: assembleDebug completo.
            java.util.Set<String> missing = GradleDexScan.missingJDollar(
                    new ArrayList<GradleEngine.DexScan>(
                            dexScans.values()));
            if (!missing.isEmpty()) {
                java.util.List<String> sample =
                        new ArrayList<String>(missing);
                java.util.Collections.sort(sample);
                String first = sample.get(0)
                        + (sample.size() > 1
                                ? " (+" + (sample.size() - 1)
                                        + " outra(s))"
                                : "");
                GradleRunState.lastPreviewLeanFailure = EngineTexts.t("s_tx_eng_207", "classe sem definicao: {0}", first);
                if (log != null) {
                    log.onLog(EngineTexts.t("s_tx_eng_30", "ERRO: preview enxuto sem definicao de {0}; assembleDebug completo", first));
                }
                return null;
            }
            // Core library desugaring ligado sem dex de
            // synthetics coletado = pacote incompleto, mesmo
            // sem referencia j$ visivel hoje: classe que
            // implementa interface j$ nao linka e JNI_OnLoad
            // aborta o guest. Nao montar; cair pro
            // assembleDebug completo, que empacota todos os
            // dex de verdade.
            if (!syntheticsCollected && desugaring) {
                GradleRunState.lastPreviewLeanFailure = EngineTexts.t("s_tx_eng_31", "desugaring ligado sem dex de synthetics");
                if (log != null) {
                    log.onLog(EngineTexts.t("s_tx_eng_32", "ERRO: preview enxuto sem dex de synthetics; assembleDebug completo"));
                }
                return null;
            }
            if (ap == null || manifest == null
                    || dexes.isEmpty()) {
                GradleRunState.lastPreviewLeanFailure = EngineTexts.t("s_tx_eng_208", "intermediarios faltando:")
                        + (ap == null
                                ? " recursos processados" : "")
                        + (manifest == null ? " manifest" : "")
                        + (dexes.isEmpty() ? " dex" : "");
                return null;
            }
            return GradlePreviewZip.writePackage(manifest,
                    ap, dexes, assets, natives, out, log);
        } catch (Exception e) {
            GradleRunState.lastPreviewLeanFailure = EngineTexts.t("s_tx_eng_209", "falha ao montar: {0}",
                    e.getMessage());
            return null;
        }
    }

    /** Assets declarados na fonte do modulo (src/<set>/assets). */
    static int countSourceAssets(File module) {
        File src = new File(module, "src");
        File[] sets = src.listFiles();
        if (sets == null) return 0;
        int count = 0;
        for (File set : sets) {
            List<File> found = new ArrayList<File>();
            GradlePreviewPackage.collectFiles(new File(set, "assets"), found);
            count += found.size();
        }
        return count;
    }

    static void collectFiles(File dir, List<File> out) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (child.isDirectory()) GradlePreviewPackage.collectFiles(child, out);
            else out.add(child);
        }
    }

}
