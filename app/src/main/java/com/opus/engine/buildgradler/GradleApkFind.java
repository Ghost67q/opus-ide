package com.opus.engine.buildgradler;

import android.os.Build;

import java.io.File;
import java.util.ArrayList;
import java.util.List;


/**
 * APK gerado na copia de build: caminho padrao do AGP
 * primeiro, varredura limitada como reserva (modulo
 * com nome proprio, flavor). Entre splits por ABI,
 * vence a ABI do aparelho (Build.SUPPORTED_ABIS, na
 * ordem dele), depois universal/sem ABI no nome;
 * split de outra arquitetura nunca e entregue como
 * instalavel havendo compativel -- e, so havendo
 * incompativel, findApk devolve null e quem chama
 * avisa nomeado (findIncompatibleApk).
 */
final class GradleApkFind {

    private GradleApkFind() {}

    /** ABIs que o AGP usa em nome de split. */
    private static final String[] KNOWN_ABIS = {
        "arm64-v8a", "armeabi-v7a", "armeabi",
        "x86_64", "x86", "mips64", "mips", "riscv64",
    };

    static File findApk(File dir, String task) {
        return pick(dir, task, true);
    }

    /** Estado dos APKs de saida antes do build. */
    static java.util.Map<String, String> snapshot(
            File dir, String task) {
        java.util.Map<String, String> out =
                new java.util.HashMap<String, String>();
        String kind = task != null && task.contains("Release")
                ? "release" : "debug";
        java.util.List<File> found =
                new java.util.ArrayList<File>();
        collectApks(dir, kind, found, 0);
        for (File apk : found) {
            out.put(apk.getAbsolutePath(),
                    apk.length() + ":"
                            + apk.lastModified());
        }
        return out;
    }

    /**
     * APK que este build gerou/tocou vence o que ja
     * estava na copia (flavor/modulo de build anterior
     * mais novo que o atual). Sem nenhum tocado
     * (UP-TO-DATE), vale a escolha normal.
     */
    static File findApk(File dir, String task,
            java.util.Map<String, String> before) {
        if (before == null) return findApk(dir, task);
        String kind = task != null && task.contains("Release")
                ? "release" : "debug";
        java.util.List<File> found =
                new java.util.ArrayList<File>();
        collectApks(dir, kind, found, 0);
        java.util.List<File> changed =
                new java.util.ArrayList<File>();
        for (File apk : found) {
            String stamp = apk.length() + ":"
                    + apk.lastModified();
            if (!stamp.equals(before.get(
                    apk.getAbsolutePath()))) {
                changed.add(apk);
            }
        }
        if (!changed.isEmpty()) {
            File picked = choose(changed,
                    android.os.Build.SUPPORTED_ABIS, true);
            if (picked != null) return picked;
        }
        return findApk(dir, task);
    }

    /**
     * Split mais novo de arquitetura que o aparelho nao
     * roda, ou null. So pra aviso nomeado quando nao ha
     * APK compativel.
     */
    static File findIncompatibleApk(File dir, String task) {
        return pick(dir, task, false);
    }

    private static File pick(File dir, String task,
            boolean compatible) {
        String kind = task != null && task.contains("Release")
                ? "release" : "debug";
        // Caminho padrao do AGP primeiro: varrer a copia
        // inteira (intermediates, .gradle) a cada build
        // era desperdicio puro no caso comum. Sem ABI no
        // nome = universal, sempre compativel.
        if (compatible) {
            String[] direct = {
                "app/build/outputs/apk/" + kind
                        + "/app-" + kind + ".apk",
                "app/build/outputs/apk/" + kind
                        + "/app-" + kind + "-unsigned.apk",
            };
            for (String path : direct) {
                File apk = new File(dir, path);
                if (apk.isFile()) return apk;
            }
        }
        List<File> found = new ArrayList<File>();
        collectApks(dir, kind, found, 0);
        return choose(found, Build.SUPPORTED_ABIS,
                compatible);
    }

    /**
     * Escolha entre candidatos: menor rank vence; empate
     * (mesma ABI, flavors) vai pro mais novo. Rank:
     * indice da ABI em supported; universal/sem ABI =
     * supported.length; ABI estrangeira = -1 (fora do
     * compativel, unico rank do incompativel).
     */
    static File choose(List<File> found, String[] supported,
            boolean compatible) {
        File best = null;
        int bestRank = Integer.MAX_VALUE;
        for (File apk : found) {
            int rank = rank(apk.getName(), supported);
            if (compatible == (rank < 0)) continue;
            if (best == null || rank < bestRank
                    || (rank == bestRank
                        && apk.lastModified()
                            > best.lastModified())) {
                best = apk;
                bestRank = rank;
            }
        }
        return best;
    }

    static int rank(String apkName, String[] supported) {
        String abi = abiOf(apkName);
        if (abi == null) {
            return supported == null ? 0 : supported.length;
        }
        if (supported != null) {
            for (int i = 0; i < supported.length; i++) {
                if (abi.equals(supported[i])) return i;
            }
        }
        return -1;
    }

    /**
     * ABI nomeada no arquivo (app-arm64-v8a-debug.apk,
     * app-prod-x86_64-release-unsigned.apk), ou null pra
     * universal/sem ABI. Token delimitado por - _ . pra
     * modulo chamado x86tools nao virar split x86.
     * x86_64 antes de x86, armeabi-v7a antes de armeabi:
     * KNOWN_ABIS ja esta nessa ordem.
     */
    static String abiOf(String apkName) {
        String name = apkName.toLowerCase();
        for (String abi : KNOWN_ABIS) {
            int at = name.indexOf(abi);
            while (at >= 0) {
                char before = at == 0 ? '-'
                        : name.charAt(at - 1);
                int end = at + abi.length();
                char after = end >= name.length() ? '.'
                        : name.charAt(end);
                if (isDelimiter(before)
                        && isDelimiter(after)) {
                    return abi;
                }
                at = name.indexOf(abi, at + 1);
            }
        }
        return null;
    }

    private static boolean isDelimiter(char c) {
        return c == '-' || c == '_' || c == '.';
    }

    static void collectApks(File dir, String kind,
            List<File> found, int depth) {
        if (depth > 6 || dir == null) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (child.isDirectory()) {
                String name = child.getName();
                if (name.equals(".git")
                        || name.equals(".gradle")
                        || name.equals("intermediates")
                        || name.equals("generated")
                        || name.equals("tmp")) continue;
                collectApks(child, kind, found, depth + 1);
            } else if (child.getName().endsWith(".apk")
                    && isApkOutput(child, kind)) {
                found.add(child);
            }
        }
    }

    /**
     * Saida de APK do tipo pedido: outputs/apk/... com
     * o tipo como segmento de caminho (debug/release),
     * nao substring -- modulo chamado debug-tools com
     * APK release nao entra na busca de debug, e flavor
     * (outputs/apk/prod/release) continua entrando.
     */
    private static boolean isApkOutput(File apk,
            String kind) {
        String path = apk.getAbsolutePath()
                .replace(File.separatorChar, '/');
        int at = path.indexOf("/outputs/apk/");
        if (at < 0) return false;
        String tail = path.substring(
                at + "/outputs/apk/".length());
        for (String segment : tail.split("/")) {
            if (segment.equals(kind)) return true;
        }
        return false;
    }
}
