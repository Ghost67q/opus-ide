package com.opus.engine.buildgradler;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Manifest do source set debug com provider/activity
 * da ferramenta, mesclando sem apagar o do usuario.
 */
final class GradleDebugManifest {

    private GradleDebugManifest() {}

    /**
     * Manifest do source set debug: sem manifest do usuario,
     * cria um so com os componentes; com manifest dele, mescla
     * os que faltam sem apagar nada dele. Null = ja tem os
     * dois, nada a gravar. Authorities com ${applicationId}:
     * o AGP substitui pelo applicationId real da variante
     * (inclui applicationIdSuffix), sem depender do config.
     */
    static String mergeDebugManifest(String base) {
        boolean provider = base != null && base.contains(
                "opus.debug.OpusDebugProvider");
        boolean activity = base != null && base.contains(
                "opus.debug.OpusDebugActivity");
        if (provider && activity) return null;
        StringBuilder components = new StringBuilder();
        components.append("        ")
                .append(GradleSync.DEBUG_MARKER_START)
                .append("\n");
        if (!provider) {
            components.append(
                    "        <provider\n"
                    + "            android:name="
                    + "\"opus.debug.OpusDebugProvider\"\n"
                    + "            android:authorities="
                    + "\"${applicationId}.opusdebug\"\n"
                    + "            android:exported=\"false\"\n"
                    + "            android:initOrder=\"100\" />\n");
        }
        if (!activity) {
            components.append(
                    "        <activity\n"
                    + "            android:name="
                    + "\"opus.debug.OpusDebugActivity\"\n"
                    + "            android:exported=\"false\"\n"
                    + "            android:excludeFromRecents"
                    + "=\"true\"\n"
                    + "            android:process="
                    + "\":opusdebug\"\n"
                    + "            android:theme=\"@android:style/"
                    + "Theme.Translucent.NoTitleBar\" />\n");
        }
        components.append("        ")
                .append(GradleSync.DEBUG_MARKER_END)
                .append("\n    ");
        String block = components.toString();
        if (base == null) {
            return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                    + "<manifest xmlns:android="
                    + "\"http://schemas.android.com/apk/res/"
                    + "android\">\n"
                    + "    <application>\n"
                    + block + "</application>\n"
                    + "</manifest>\n";
        }
        int close = base.lastIndexOf("</application>");
        if (close >= 0) {
            return base.substring(0, close) + block
                    + base.substring(close);
        }
        Matcher selfClosing = Pattern.compile(
                "<application[^>]*/>").matcher(base);
        if (selfClosing.find()) {
            String open = selfClosing.group().substring(0,
                    selfClosing.group().length() - 2) + ">";
            return base.substring(0, selfClosing.start())
                    + open + "\n" + block + "</application>"
                    + base.substring(selfClosing.end());
        }
        int manifestClose = base.lastIndexOf("</manifest>");
        if (manifestClose >= 0) {
            return base.substring(0, manifestClose)
                    + "    <application>\n" + block
                    + "</application>\n"
                    + base.substring(manifestClose);
        }
        throw new IllegalStateException(
                "src/debug/AndroidManifest.xml sem"
                + " </manifest>");
    }
}
