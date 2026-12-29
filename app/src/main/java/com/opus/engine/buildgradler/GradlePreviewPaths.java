package com.opus.engine.buildgradler;



/**
 * Criterios de caminho dos intermediarios do preview
 * (dex, synthetics, .ap_, assets mesclados) por AGP.
 * Caminho em minusculas onde o nome diz lower.
 */
final class GradlePreviewPaths {

    private GradlePreviewPaths() {}

    /**
     * Dex intermediario que entra no pacote do preview:
     * os merge*DexDebug e o global synthetics da tarefa
     * do major detectado. A saida acompanha o nome da
     * tarefa (global_synthetics_dex/debug/
     * generateDebugGlobalSynthetics/classes.dex no AGP 9,
     * .../mergeDebugGlobalSynthetics/... no AGP 8), entao
     * exigir "merge" no caminho deixava o synthetics do
     * AGP 9 fora do pacote. Filtrar pelo major tambem
     * ignora saida velha da outra tarefa numa copia de
     * trabalho que trocou de AGP. Caminho em minusculas.
     */
    static boolean isPreviewDexPath(String lower,
            int agpMajor) {
        if (!lower.endsWith(".dex")) return false;
        if (lower.contains("/dex/")
                && lower.contains("/debug/")
                && lower.contains("merge")) {
            return true;
        }
        // Global synthetics (desugar j$): qualquer saida
        // debug de synthetics, sem exigir segmento /debug/
        // nem nome de tarefa exato. O layout do
        // intermediario muda entre AGP (com/sem /debug/,
        // pasta global_synthetics_dex ou
        // global_synthetic_dex, saida em generated/ ou
        // tmp/): exigir o layout assumido deixava o dex
        // fora do pacote e classe que implementa interface
        // j$ nao linkava no guest (JNI_OnLoad abortava o
        // preview sem Lj$/io/InputStreamRetargetInterface;).
        // Variante debug se prova pelo segmento /debug/ ou
        // pelo nome da tarefa debug; release e
        // debugUnitTest/debugAndroidTest ficam fora.
        // Saida velha de outra tarefa/AGP na copia de
        // trabalho e dedupada por conteudo e conferida
        // pela cobertura j$ na montagem: synthetics a mais
        // nao aborta, synthetics faltando aborta.
        return GradlePreviewPaths.isSyntheticsPath(lower)
                && GradlePreviewPaths.isDebugVariantPath(lower)
                && !GradlePreviewPaths.isReleaseVariantPath(lower);
    }

    /** Caminho de global synthetics, qualquer grafia. */
    static boolean isSyntheticsPath(String lower) {
        return lower.contains("synthetic");
    }

    static boolean isDebugVariantPath(String lower) {
        return lower.contains("/debug/")
                || lower.contains(
                        "generatedebugglobalsynthetics")
                || lower.contains(
                        "mergedebugglobalsynthetics");
    }

    static boolean isReleaseVariantPath(
            String lower) {
        return lower.contains("/release/")
                || lower.contains(
                        "generatereleaseglobalsynthetics")
                || lower.contains(
                        "mergereleaseglobalsynthetics")
                || lower.contains("/debugunittest/")
                || lower.contains("/debugandroidtest/");
    }

    /**
     * Synthetics entregue como arquivo dex (jar/zip com
     * classes.dex dentro) em vez de .dex solto, conforme
     * o AGP: mesma prova de variante do .dex.
     */
    static boolean isPreviewSyntheticsArchive(String lower) {
        return (lower.endsWith(".jar")
                || lower.endsWith(".zip"))
                && GradlePreviewPaths.isSyntheticsPath(lower)
                && GradlePreviewPaths.isDebugVariantPath(lower)
                && !GradlePreviewPaths.isReleaseVariantPath(lower);
    }

    /** Por que um candidato a synthetics foi rejeitado. */
    static String syntheticsRejectReason(String lower) {
        if (!lower.endsWith(".dex")
                && !lower.endsWith(".jar")
                && !lower.endsWith(".zip")) {
            return "extensao nao e dex/jar/zip";
        }
        if (GradlePreviewPaths.isReleaseVariantPath(lower)) {
            return "variante nao-debug (release/teste)";
        }
        if (!GradlePreviewPaths.isDebugVariantPath(lower)) {
            return "sem prova de variante debug"
                    + " (sem /debug/ nem tarefa debug)";
        }
        return "criterio de dex nao casou";
    }

    /**
     * .ap_ de recursos processados da variante debug. O
     * AGP novo guarda em linked_resources_binary_format/
     * debug/processDebugResources/linked-resources-binary
     * -format-debug.ap_; o antigo, em processed_res/debug/
     * processDebugResources/out/resources-debug.ap_. So
     * olhar processed_res fazia o enxuto do AGP 9 cair no
     * assembleDebug completo com BUILD SUCCESSFUL.
     * Caminho em minusculas.
     */
    static boolean isPreviewResourcesAp(String lower) {
        return lower.endsWith(".ap_")
                && lower.contains("/debug/")
                && (lower.contains(
                        "/linked_resources_binary_format/")
                    || lower.contains("/processed_res/"));
    }

    /**
     * Asset mesclado da variante debug, no formato real
     * de cada AGP (intermediarios publicos):
     * - tier 0, AGP 8.3+/9 (inclui 9.4.1):
     *   build/intermediates/assets/debug/
     *   mergeDebugAssets/<rel>
     * - tier 1, AGP 8 antigo (antes do 8.3):
     *   build/intermediates/assets/debug/<rel>
     * - tier 2, AGP bem antigo:
     *   build/intermediates/merged_assets/debug/
     *   mergeDebugAssets/out/<rel> (sem o out/ tambem)
     * - tier 3, idem: .../merged_assets/debug/out/<rel>
     * So olhar merged_assets deixava o preview do AGP 9
     * com 0 assets: o mergeDebugAssets ja rodava, mas a
     * saida dele mora em assets/, nao em merged_assets/.
     * O merge ja mescla app + library/AAR com a
     * prioridade do AGP (app vence library; ex.: o
     * PublicSuffixDatabase.list do Sketchware vem de
     * library e entra nos 46 do assembleDebug), entao
     * exploded_aar/library_assets nao se coleta a parte:
     * duplicaria e poderia inverter essa prioridade.
     * compressed_assets tambem fora: e saida do
     * compressDebugAssets, nao do merge; o asset cru
     * entra e o zip do preview comprime. O segmento
     * /debug/ e ancorado logo depois de assets/ ou
     * merged_assets/: release (e debugUnitTest) fica
     * fora mesmo se o asset tiver subpasta debug/
     * (assets/debug/*.java do Sketchware entra pelo
     * tier 0, nao confunde a variante).
     * Retorna {tier, rel} ou null se nao for asset
     * mesclado debug. Rel preserva o case do caminho.
     */
    static String[] previewAsset(String path) {
        String[] seg = path.replace('\\', '/').split("/");
        int at = -1;
        for (int i = 1; i < seg.length; i++) {
            if ("intermediates".equals(seg[i])
                    && "build".equals(seg[i - 1])) {
                at = i;
                break;
            }
        }
        if (at < 0 || at + 3 >= seg.length
                || !"debug".equals(seg[at + 2])) {
            return null;
        }
        int tier;
        int start;
        if ("assets".equals(seg[at + 1])) {
            if ("mergeDebugAssets".equals(seg[at + 3])) {
                tier = 0;
                start = at + 4;
            } else {
                tier = 1;
                start = at + 3;
            }
        } else if ("merged_assets".equals(seg[at + 1])) {
            if ("mergeDebugAssets".equals(seg[at + 3])) {
                tier = 2;
                start = at + 4;
                if (start < seg.length
                        && "out".equals(seg[start])) {
                    start++;
                }
            } else if ("out".equals(seg[at + 3])) {
                tier = 3;
                start = at + 4;
            } else {
                return null;
            }
        } else {
            return null;
        }
        if (start >= seg.length) return null;
        StringBuilder rel = new StringBuilder();
        for (int i = start; i < seg.length; i++) {
            if (seg[i].isEmpty()) return null;
            if (rel.length() > 0) rel.append('/');
            rel.append(seg[i]);
        }
        return rel.length() == 0 ? null
                : new String[]{String.valueOf(tier),
                        rel.toString()};
    }

    /** Tier do asset mesclado debug, -1 se nao for. */
    static int previewAssetTier(String path) {
        String[] asset = GradlePreviewPaths.previewAsset(path);
        return asset == null ? -1
                : Integer.parseInt(asset[0]);
    }

    /** Relativo do asset mesclado debug, null se nao for. */
    static String previewAssetRel(String path) {
        String[] asset = GradlePreviewPaths.previewAsset(path);
        return asset == null ? null : asset[1];
    }

}
