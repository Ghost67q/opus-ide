package com.opus.engine.buildgradler;

import com.opus.engine.BuildEngine;
import com.opus.engine.EngineTexts;
import com.opus.engine.Files;
import com.opus.engine.Toolchain;

import android.content.Context;

import java.io.File;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Platform e build-tools do Android SDK instalados do
 * manifesto oficial (SdkManifest), com package.xml,
 * licencas aceitas e as ferramentas host x86_64 do zip
 * trocadas pelos equivalentes ARM (aapt2 da IDE;
 * aidl/aapt/zipalign via SdkHostTools).
 */
final class SdkInstall {

    private SdkInstall() {}

    /** Platform valida: android.jar + ApiLevel batendo. */
    private static boolean platformValid(File dir, int sdk,
            int minor) {
        if (!ToolchainFiles.ok(new File(dir, "android.jar"),
                1000000)) {
            return false;
        }
        File props = new File(dir, "source.properties");
        if (!props.isFile()) return false;
        try {
            Matcher matcher = Pattern.compile(
                    "AndroidVersion\\.ApiLevel=([0-9]+)"
                            + "(?:\\.([0-9]+))?")
                    .matcher(Files.readText(props));
            if (!matcher.find()) return false;
            int api = Integer.parseInt(matcher.group(1));
            int apiMinor = matcher.group(2) == null ? 0
                    : Integer.parseInt(matcher.group(2));
            return api == sdk && apiMinor == minor;
        } catch (Exception e) {
            return false;
        }
    }

    static File platformDir(File sdkRoot, int sdk, int minor) {
        File dotted = new File(sdkRoot, "platforms/android-"
                + sdk + "." + minor);
        if (platformValid(dotted, sdk, minor)) return dotted;
        if (minor == 0) {
            File plain = new File(sdkRoot,
                    "platforms/android-" + sdk);
            if (platformValid(plain, sdk, minor)) return plain;
        }
        return null;
    }

    /** Build-tools valido: pecas que o AGP chama existem. */
    static boolean buildToolsValid(File dir) {
        return ToolchainFiles.ok(new File(dir, "aapt2"), 10000)
                && ToolchainFiles.ok(new File(dir, "aidl"), 10000)
                && ToolchainFiles.ok(new File(dir, "zipalign"),
                        10000)
                && new File(dir, "apksigner").isFile()
                && new File(dir, "source.properties").isFile();
    }

    /**
     * Duplicada que o AGP criou ao nao reconhecer a nossa
     * (android-37.0-2): com a principal valida e com
     * package.xml, a copia numerada sai.
     */
    private static void removeDuplicatePlatforms(File sdk,
            File platform) {
        if (platform == null || !new File(platform,
                "package.xml").isFile()) {
            return;
        }
        File parent = platform.getParentFile();
        File[] siblings = parent == null
                ? null : parent.listFiles();
        if (siblings == null) return;
        String prefix = platform.getName() + "-";
        for (File sibling : siblings) {
            String name = sibling.getName();
            if (sibling.isDirectory()
                    && name.startsWith(prefix)
                    && name.substring(prefix.length())
                            .matches("[0-9]+")) {
                Files.deleteRecursive(sibling);
            }
        }
    }

    /**
     * Baixa o zip do pacote e confere tamanho/SHA-1 do
     * manifesto; uma repeticao nomeada pra download
     * cortado nao derrubar a preparacao.
     */
    private static File downloadPackage(File tools,
            SdkManifest.SdkPackage pkg, String label,
            BuildEngine.Listener log) throws Exception {
        File zip = new File(tools, pkg.fileName);
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                GradleArchive.download(
                        "https://dl.google.com/android/repository/"
                                + pkg.fileName,
                        zip, SdkManifest.packageLabel(label, pkg),
                        log);
                SdkManifest.verifyDownload(zip, pkg, label);
                return zip;
            } catch (Exception e) {
                if (attempt == 1) throw e;
                log.onLog("  " + label + ": "
                        + ToolchainFiles.shortReason(e)
                        + "; tentando de novo");
            }
        }
        return zip;
    }

    static File ensureSdk(Context ctx, File tools,
            int compileSdk, int minor,
            String buildToolsVersion,
            BuildEngine.Listener log) throws Exception {
        File sdk = new File(tools, "sdk");
        File platform = platformDir(sdk, compileSdk, minor);
        File buildTools = new File(sdk,
                "build-tools/" + buildToolsVersion);
        boolean needPlatform = platform == null;
        boolean needBuildTools = !buildToolsValid(buildTools);
        // Instalado sem package.xml (versoes anteriores):
        // AGP nao reconhece e reinstala duplicado. Reparo
        // busca o manifesto uma vez; sem rede, segue sem
        // reparo em vez de quebrar build que ja funcionava.
        boolean needXml = (!needPlatform && !new File(platform,
                        "package.xml").isFile())
                || (!needBuildTools && !new File(buildTools,
                        "package.xml").isFile());
        String xml = null;
        if (needPlatform || needBuildTools) {
            xml = SdkManifest.sdkManifest(tools, log);
        } else if (needXml) {
            try {
                xml = SdkManifest.sdkManifest(tools, log);
            } catch (Exception e) {
                log.onLog(EngineTexts.t("s_tx_eng_58", "  package.xml do SDK: reparo adiado (sem manifesto)"));
            }
        }

        if (needPlatform) {
            String wanted = "platforms;android-" + compileSdk
                    + (minor > 0 ? "." + minor : "");
            SdkManifest.SdkPackage pkg =
                    SdkManifest.findSdkPackage(xml, wanted);
            if (pkg == null && minor == 0) {
                // API nova mora com minor .0 no manifesto
                // (37 -> android-37.0); nao e outra API.
                wanted = "platforms;android-" + compileSdk
                        + ".0";
                pkg = SdkManifest.findSdkPackage(xml, wanted);
            }
            if (pkg == null) {
                throw new IllegalStateException(EngineTexts.t("s_tx_eng_59", "SDK platform {0} nao existe (maior: {1}); ajuste o compileSdk",
                        compileSdk + (minor > 0 ? "." + minor : ""),
                        SdkManifest.maxStablePlatform(xml)));
            }
            String label = "Android SDK platform "
                    + compileSdk
                    + (minor > 0 ? "." + minor : "");
            File zip = downloadPackage(tools, pkg, label, log);
            File staging = new File(tools, "sdk-staging");
            Files.deleteRecursive(staging);
            staging.mkdirs();
            GradleArchive.unzip(zip, staging);
            zip.delete();
            File extracted =
                    ToolchainFiles.firstDirectory(staging);
            // Pasta final = nome real do pacote
            // (android-37.0, android-34...), como o
            // sdkmanager instala; o AGP le daqui.
            String dirName = wanted.substring(
                    "platforms;".length());
            platform = new File(sdk, "platforms/" + dirName);
            platform.getParentFile().mkdirs();
            Files.deleteRecursive(platform);
            if (extracted == null
                    || !extracted.renameTo(platform)) {
                throw new IllegalStateException(
                        "SDK platform nao extraiu");
            }
            Files.deleteRecursive(staging);
            if (!platformValid(platform, compileSdk, minor)) {
                Files.deleteRecursive(platform);
                throw new IllegalStateException(EngineTexts.t("s_tx_eng_61", "{0} baixou mas nao conferiu; tente de novo",
                        label));
            }
            SdkManifest.writePackageXml(platform, pkg);
        } else if (xml != null) {
            SdkManifest.writePackageXml(platform,
                    SdkManifest.findSdkPackage(xml,
                            "platforms;" + platform.getName()));
        }
        removeDuplicatePlatforms(sdk, platform);

        if (needBuildTools) {
            String wanted = "build-tools;"
                    + buildToolsVersion;
            SdkManifest.SdkPackage pkg =
                    SdkManifest.findSdkPackage(xml, wanted);
            if (pkg == null) {
                throw new IllegalStateException(EngineTexts.t("s_tx_eng_60", "SDK build-tools {0} nao existe; ajuste o buildToolsVersion",
                        buildToolsVersion));
            }
            String label = "Android SDK build-tools "
                    + buildToolsVersion;
            File zip = downloadPackage(tools, pkg, label, log);
            File staging = new File(tools, "sdk-staging");
            Files.deleteRecursive(staging);
            staging.mkdirs();
            GradleArchive.unzip(zip, staging);
            zip.delete();
            File extracted =
                    ToolchainFiles.firstDirectory(staging);
            buildTools.getParentFile().mkdirs();
            Files.deleteRecursive(buildTools);
            if (extracted == null
                    || !extracted.renameTo(buildTools)) {
                throw new IllegalStateException(
                        "SDK build-tools nao extraiu");
            }
            Files.deleteRecursive(staging);
            if (!buildToolsValid(buildTools)) {
                Files.deleteRecursive(buildTools);
                throw new IllegalStateException(label
                        + " baixou mas nao conferiu"
                        + " (aapt2/aidl/zipalign);"
                        + " tente de novo");
            }
            SdkManifest.writePackageXml(buildTools, pkg);
        } else if (xml != null) {
            SdkManifest.writePackageXml(buildTools,
                    SdkManifest.findSdkPackage(xml,
                            "build-tools;" + buildToolsVersion));
        }
        // aapt2 do zip e x86_64: o das build-tools vira o ARM
        // da IDE tambem quando veio do cache (antes so copiava
        // na instalacao, cache velho ficava com o x86).
        File armAapt2 = Toolchain.aapt2(ctx);
        File sdkAapt2 = new File(buildTools, "aapt2");
        if (armAapt2 != null && ToolchainFiles.ok(armAapt2, 10000)
                && (!ToolchainFiles.ok(sdkAapt2, 10000)
                        || sdkAapt2.length()
                                != armAapt2.length())) {
            Files.copy(armAapt2, sdkAapt2);
        }
        if (sdkAapt2.isFile() && !sdkAapt2.canExecute()) {
            sdkAapt2.setExecutable(true);
        }
        ToolchainFiles.require(sdkAapt2, 10000,
                "Android SDK build-tools "
                        + buildToolsVersion);
        // Mesma classe do aapt2: aidl/aapt/zipalign do
        // zip sao x86_64 e o AGP executa o aidl; os ARM
        // entram por cima na preparacao (SdkHostTools).
        SdkHostTools.ensure(ctx, tools, buildTools, log);
        acceptSdkLicenses(sdk);
        return sdk;
    }

    /**
     * Licencas do SDK aceitas como o sdkmanager grava:
     * hashes SHA-1 oficiais dos textos em sdk/licenses.
     * Sem isso o AGP avisa "license not accepted" pra
     * platform-tools e nao baixa componente que faltar.
     */
    private static void acceptSdkLicenses(File sdk) {
        File licenses = new File(sdk, "licenses");
        licenses.mkdirs();
        writeLicense(new File(licenses, "android-sdk-license"),
                "8933bad161af4178b1185d1a37fbf41ea5269c55\n"
                + "d56f5187479451eabf01fb78af6dfcb131a6481e\n"
                + "24333f8a63b6825ea9c5514f83c2829b004d1fee\n");
        writeLicense(new File(licenses,
                "android-sdk-preview-license"),
                "84831b9409646a918e30573bab4c9c91346d8abd\n"
                + "504667f4c0de7af1a06de9f41123c7b83a130bcd\n");
    }

    private static void writeLicense(File file, String hashes) {
        try {
            String existing = file.isFile()
                    ? Files.readText(file) : "";
            StringBuilder out = new StringBuilder(existing);
            for (String hash : hashes.split("\n")) {
                if (!hash.isEmpty() && !existing.contains(hash)) {
                    if (out.length() > 0
                            && out.charAt(out.length() - 1) != '\n') {
                        out.append("\n");
                    }
                    out.append(hash).append("\n");
                }
            }
            // So grava se mudou: reescrever identico a
            // cada build e escrita a toa no setup.
            if (!out.toString().equals(existing)) {
                Files.writeText(file, out.toString());
            }
        } catch (Exception ignored) {}
    }
}
