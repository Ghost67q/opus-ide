package com.opus.engine;

import java.io.File;
import java.io.IOException;

/**
 * Suporte a aplicativos de televisão (Android TV / Leanback):
 * manifest com LEANBACK_LAUNCHER, uses-feature, banner
 * 320x180 e bibliotecas Leanback no template.
 */
public final class TvSupport {

    private TvSupport() {}

    /** Dependências do template de TV (além do AndroidX). */
    public static final String[] LIBRARIES = {
            "androidx.leanback:leanback:1.0.0",
            "androidx.recyclerview:recyclerview:1.3.2",
            "androidx.leanback:leanback-preference:1.0.0",
    };

    /** Banner de TV 320x180 (vector drawable). */
    public static String bannerXml(String appName) {
        String name = appName == null ? "Opus TV" : appName
                .replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;");
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<vector xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
                + "    android:width=\"320dp\"\n"
                + "    android:height=\"180dp\"\n"
                + "    android:viewportWidth=\"320\"\n"
                + "    android:viewportHeight=\"180\">\n"
                + "    <path android:fillColor=\"#0B0F14\"\n"
                + "        android:pathData=\"M0,0h320v180h-320z\" />\n"
                + "    <path android:fillColor=\"#8B7CFF\"\n"
                + "        android:pathData=\"M60,45 L105,90 L60,135 L35,90 Z\" />\n"
                + "    <path android:fillColor=\"#2DD4BF\"\n"
                + "        android:pathData=\"M60,68 L82,90 L60,112 L45,90 Z\" />\n"
                + "</vector>\n";
    }

    /**
     * Ajusta o manifest do projeto para TV ou celular,
     * sem apagar o restante: features Leanback/touchscreen,
     * categoria LEANBACK_LAUNCHER e banner.
     */
    public static void applyManifest(File projectDir, ProjectConfig config)
            throws IOException {
        File manifest = new File(projectDir,
                "app/src/main/AndroidManifest.xml");
        if (!manifest.isFile()) return;
        String text = Files.readText(manifest);
        // Remove ajustes anteriores de TV para reaplicar limpo.
        text = text.replaceAll(
                "\\s*<uses-feature[^>]*android\\.software\\.leanback[^>]*/>", "");
        text = text.replaceAll(
                "\\s*<uses-feature[^>]*android\\.hardware\\.touchscreen[^>]*/>", "");
        text = text.replaceAll(
                "\\s*<category android:name=\"android\\.intent\\.category\\.LEANBACK_LAUNCHER\"\\s*/>", "");
        text = text.replaceAll("\\s*android:banner=\"[^\"]*\"", "");
        if (config.isTv()) {
            String features = "\n    <uses-feature"
                    + " android:name=\"android.software.leanback\""
                    + " android:required=\"" + config.tvOnly + "\" />"
                    + "\n    <uses-feature"
                    + " android:name=\"android.hardware.touchscreen\""
                    + " android:required=\"false\" />";
            text = text.replaceFirst("(<manifest[^>]*>)",
                    "$1" + java.util.regex.Matcher.quoteReplacement(features));
            text = text.replaceFirst("(<application[^>]*?)(>)",
                    "$1 android:banner=\"@drawable/tv_banner\"$2");
            text = text.replace(
                    "<category android:name=\"android.intent.category.LAUNCHER\" />",
                    "<category android:name=\"android.intent.category.LAUNCHER\" />\n"
                            + "                <category android:name=\"android.intent.category.LEANBACK_LAUNCHER\" />");
            File drawable = new File(projectDir,
                    "app/src/main/res/drawable");
            drawable.mkdirs();
            File banner = new File(drawable, "tv_banner.xml");
            if (!banner.isFile()) {
                Files.writeText(banner, bannerXml(config.name));
            }
        }
        Files.writeText(manifest, text);
    }
}
