package com.opus.engine.plugin;

/** Compatibilidade engines.opus e comparacao de versoes. */
final class PluginVersions {

    private PluginVersions() {}


    /**
     * Faixa engines.opus: "*", exata "18.178", comparadores
     * ">=18.170" (combinaveis por espaco, AND), "^18.170"
     * (mesma serie maior, >=) e "~18.170" (>= e mesma
     * serie menor). Versao e numerica pontuada; sufixo
     * nao numerico e ignorado na comparacao.
     */
    static boolean satisfiesEngines(String range,
            String version) {
        if (range == null || range.trim().length() == 0
                || "*".equals(range.trim())) {
            return true;
        }
        if (version == null) return false;
        String[] parts = range.trim().split("\\s+");
        for (int i = 0; i < parts.length; i++) {
            if (!satisfiesPart(parts[i], version)) {
                return false;
            }
        }
        return true;
    }

    private static boolean satisfiesPart(String part,
            String version) {
        if ("*".equals(part)) return true;
        String op = "=";
        String wanted = part;
        String[] ops = { ">=", "<=", ">", "<", "^", "~", "=" };
        for (int i = 0; i < ops.length; i++) {
            if (part.startsWith(ops[i])) {
                op = ops[i];
                wanted = part.substring(ops[i].length());
                break;
            }
        }
        int cmp = compareVersions(version, wanted);
        if (">=".equals(op)) return cmp >= 0;
        if ("<=".equals(op)) return cmp <= 0;
        if (">".equals(op)) return cmp > 0;
        if ("<".equals(op)) return cmp < 0;
        if ("^".equals(op)) {
            return cmp >= 0
                    && versionPart(version, 0)
                            == versionPart(wanted, 0);
        }
        if ("~".equals(op)) {
            return cmp >= 0
                    && versionPart(version, 0)
                            == versionPart(wanted, 0)
                    && versionPart(version, 1)
                            == versionPart(wanted, 1);
        }
        return cmp == 0;
    }

    static boolean isValidEngines(String range) {
        if (range == null) return true;
        String trimmed = range.trim();
        if (trimmed.length() == 0 || trimmed.length() > 64) {
            return false;
        }
        String[] parts = trimmed.split("\\s+");
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if ("*".equals(part)) continue;
            String wanted = part.replaceFirst(
                    "^(>=|<=|>|<|\\^|~|=)", "");
            if (!wanted.matches("[0-9]+(\\.[0-9]+)*")) {
                return false;
            }
        }
        return true;
    }

    /** -1/0/1 comparando versoes numericas pontuadas. */
    static int compareVersions(String a, String b) {
        int[] av = versionParts(a);
        int[] bv = versionParts(b);
        int len = Math.max(av.length, bv.length);
        for (int i = 0; i < len; i++) {
            int x = i < av.length ? av[i] : 0;
            int y = i < bv.length ? bv[i] : 0;
            if (x != y) return x < y ? -1 : 1;
        }
        return 0;
    }

    private static int versionPart(String version, int index) {
        int[] parts = versionParts(version);
        return index < parts.length ? parts[index] : 0;
    }

    private static int[] versionParts(String version) {
        if (version == null) return new int[0];
        String[] split = version.trim().split("\\.");
        int[] out = new int[split.length];
        for (int i = 0; i < split.length; i++) {
            String digits = split[i].replaceAll("[^0-9].*$", "");
            try {
                out[i] = digits.length() == 0 ? 0
                        : Integer.parseInt(digits);
            } catch (Exception e) {
                out[i] = 0;
            }
        }
        return out;
    }
}
