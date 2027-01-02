package com.opus.engine.update;

/** Release do GitHub com APK, ja resolvida pra comparacao. */
public final class UpdateRelease {

    public final String tag;
    public final String version;
    public final String title;
    public final String body;
    public final String apkUrl;
    public final String apkName;
    public final long apkSize;
    public final String htmlUrl;

    public UpdateRelease(String tag, String title, String body,
                         String apkUrl, String apkName, long apkSize,
                         String htmlUrl) {
        this.tag = tag == null ? "" : tag;
        this.version = normalize(this.tag);
        this.title = title == null ? "" : title;
        this.body = body == null ? "" : body;
        this.apkUrl = apkUrl == null ? "" : apkUrl;
        this.apkName = apkName == null ? "" : apkName;
        this.apkSize = apkSize;
        this.htmlUrl = htmlUrl == null ? "" : htmlUrl;
    }

    /** "v18.231" e "18.231-beta" viram "18.231". */
    public static String normalize(String raw) {
        if (raw == null) return "";
        String v = raw.trim();
        if (v.startsWith("v") || v.startsWith("V")) v = v.substring(1);
        int cut = v.length();
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (!(Character.isDigit(c) || c == '.')) { cut = i; break; }
        }
        v = v.substring(0, cut);
        while (v.startsWith(".")) v = v.substring(1);
        while (v.endsWith(".")) v = v.substring(0, v.length() - 1);
        return v;
    }

    public static boolean isVersion(String raw) {
        String v = normalize(raw);
        if (v.isEmpty()) return false;
        for (String part : v.split("\\.")) {
            if (part.isEmpty()) return false;
            for (int i = 0; i < part.length(); i++) {
                if (!Character.isDigit(part.charAt(i))) return false;
            }
        }
        return true;
    }

    /** Comparacao numerica por parte: 18.9 < 18.10, 18.230 == 18.230.0. */
    public static int compareVersions(String a, String b) {
        String[] pa = normalize(a).split("\\.");
        String[] pb = normalize(b).split("\\.");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            long va = i < pa.length ? parsePart(pa[i]) : 0;
            long vb = i < pb.length ? parsePart(pb[i]) : 0;
            if (va != vb) return va < vb ? -1 : 1;
        }
        return 0;
    }

    private static long parsePart(String part) {
        try { return Long.parseLong(part); }
        catch (NumberFormatException e) { return 0; }
    }

    public boolean isNewerThan(String installedVersion) {
        return isVersion(version)
                && compareVersions(version, installedVersion) > 0;
    }
}
