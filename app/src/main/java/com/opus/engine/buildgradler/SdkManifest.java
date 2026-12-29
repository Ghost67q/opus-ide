package com.opus.engine.buildgradler;

import com.opus.engine.BuildEngine;
import com.opus.engine.EngineTexts;
import com.opus.engine.Files;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Manifesto oficial do Android SDK (Google): platform e
 * build-tools resolvidos por ele, nunca por nome de
 * arquivo chutado -- o sufixo ext/revisao muda por API
 * (platform 37 e platforms;android-37.0 ->
 * platform-37.0_r02.zip, e o repository2-1 nem lista a
 * 37; quem lista e o 2-3). Tambem monta o package.xml
 * como o sdkmanager grava, sem o qual o AGP nao
 * reconhece o pacote instalado pela IDE.
 */
final class SdkManifest {

    private SdkManifest() {}

    private static final String[] SDK_MANIFEST_URLS = {
        "https://dl.google.com/android/repository/"
                + "repository2-3.xml",
        "https://dl.google.com/android/repository/"
                + "repository2-1.xml"
    };
    private static final long SDK_MANIFEST_TTL_MS =
            24L * 60 * 60 * 1000;

    static final class SdkPackage {
        String path;
        String fileName;
        long size;
        String sha1;
        // package.xml como o sdkmanager grava, montado do
        // corpo do remotePackage no manifesto oficial.
        String localXml;
    }

    /**
     * Manifesto oficial com cache de 24h em gradle-tools.
     * Cache vencido sem rede continua valendo (melhor que
     * falhar); sem cache e sem rede, erro honesto.
     */
    static String sdkManifest(File tools,
            BuildEngine.Listener log) throws Exception {
        File cache = new File(tools, "sdk-repository.xml");
        long age = System.currentTimeMillis()
                - cache.lastModified();
        if (cache.isFile() && cache.length() > 10000
                && age >= 0 && age < SDK_MANIFEST_TTL_MS) {
            return Files.readText(cache);
        }
        Exception lastError = null;
        for (String url : SDK_MANIFEST_URLS) {
            try {
                File tmp = new File(tools,
                        "sdk-repository.xml.part");
                GradleArchive.download(url, tmp,
                        "manifesto do SDK (Google)", log);
                String xml = Files.readText(tmp);
                if (!xml.contains("remotePackage")) {
                    tmp.delete();
                    throw new IllegalStateException(
                            "manifesto do SDK invalido");
                }
                cache.delete();
                if (!tmp.renameTo(cache)) tmp.delete();
                return xml;
            } catch (Exception e) {
                lastError = e;
            }
        }
        if (cache.isFile() && cache.length() > 10000) {
            log.onLog(EngineTexts.t("s_tx_eng_54", "  manifesto do SDK: sem rede, usando cache"));
            return Files.readText(cache);
        }
        throw new IllegalStateException(EngineTexts.t("s_tx_eng_55", "manifesto do SDK nao baixou (sem rede?){0}",
                lastError == null ? ""
                        : ": " + lastError.getMessage()));
    }

    /**
     * Acha o pacote exato no manifesto e o arquivo dele
     * (archive linux ou sem host). Null se nao existir.
     */
    static SdkPackage findSdkPackage(String xml, String path) {
        Matcher packages = Pattern.compile(
                "<remotePackage path=\"([^\"]+)\">(.*?)"
                        + "</remotePackage>",
                Pattern.DOTALL).matcher(xml);
        while (packages.find()) {
            if (!path.equals(packages.group(1))) continue;
            String body = packages.group(2);
            Matcher archives = Pattern.compile(
                    "<archive>(.*?)</archive>",
                    Pattern.DOTALL).matcher(body);
            while (archives.find()) {
                String archive = archives.group(1);
                String host = tagText(archive, "host-os");
                if (host != null && !"linux".equals(host)) {
                    continue;
                }
                String url = tagText(archive, "url");
                if (url == null) continue;
                SdkPackage pkg = new SdkPackage();
                pkg.path = path;
                pkg.fileName = url;
                String size = tagText(archive, "size");
                pkg.size = size == null ? 0
                        : Long.parseLong(size.trim());
                Matcher checksum = Pattern.compile(
                        "<checksum type=\"sha1\">([^<]+)"
                                + "</checksum>")
                        .matcher(archive);
                pkg.sha1 = checksum.find()
                        ? checksum.group(1).trim() : null;
                pkg.localXml = localPackageXml(xml, path,
                        body);
                return pkg;
            }
        }
        return null;
    }

    private static String tagText(String xml, String tag) {
        Matcher matcher = Pattern.compile(
                "<" + tag + ">([^<]+)</" + tag + ">")
                .matcher(xml);
        return matcher.find() ? matcher.group(1).trim() : null;
    }

    /**
     * package.xml igual ao que o sdkmanager grava: sem ele
     * o AGP nao reconhece a platform instalada pela IDE e
     * reinstala duplicada (android-37.0-2). Corpo vem do
     * remotePackage oficial, sem archives/channelRef.
     */
    private static String localPackageXml(String xml,
            String path, String body) {
        String inner = body.replaceAll(
                "(?s)<archives>.*?</archives>", "")
                .replaceAll("<channelRef[^>]*/>", "")
                .trim();
        String license = "";
        Matcher uses = Pattern.compile(
                "<uses-license ref=\"([^\"]+)\"/>")
                .matcher(inner);
        if (uses.find()) {
            license = "<license id=\"" + uses.group(1)
                    + "\" type=\"text\"/>";
        }
        return "<?xml version=\"1.0\" encoding=\"UTF-8\""
                + " standalone=\"yes\"?>" + "<ns2:repository"
                + NAMESPACES + rootNamespaces(xml) + ">"
                + license
                + "<localPackage path=\"" + path
                + "\" obsolete=\"false\">" + inner
                + "</localPackage></ns2:repository>";
    }

    /**
     * Declaracoes xmlns da raiz do manifesto: o corpo usa
     * prefixos dele (sdk:, generic:, xsi:) que precisam
     * existir no package.xml, senao o parser do AGP
     * rejeita o arquivo inteiro.
     */
    private static String rootNamespaces(String xml) {
        Matcher root = Pattern.compile(
                "<[^!?][^>]*sdk-repository[^>]*>")
                .matcher(xml);
        if (!root.find()) return "";
        StringBuilder out = new StringBuilder();
        Matcher decl = Pattern.compile(
                " xmlns:([A-Za-z0-9_-]+)=\"[^\"]+\"")
                .matcher(root.group());
        while (decl.find()) {
            if (!decl.group(1).startsWith("ns")) {
                out.append(decl.group());
            }
        }
        return out.toString();
    }

    private static final String NAMESPACES =
                ""
                + " xmlns:ns2=\"http://schemas.android.com/repository/android/common/02\""
                + " xmlns:ns3=\"http://schemas.android.com/repository/android/common/01\""
                + " xmlns:ns4=\"http://schemas.android.com/repository/android/generic/01\""
                + " xmlns:ns5=\"http://schemas.android.com/repository/android/generic/02\""
                + " xmlns:ns6=\"http://schemas.android.com/sdk/android/repo/addon2/01\""
                + " xmlns:ns7=\"http://schemas.android.com/sdk/android/repo/addon2/02\""
                + " xmlns:ns8=\"http://schemas.android.com/sdk/android/repo/addon2/03\""
                + " xmlns:ns9=\"http://schemas.android.com/sdk/android/repo/repository2/01\""
                + " xmlns:ns10=\"http://schemas.android.com/sdk/android/repo/repository2/02\""
                + " xmlns:ns11=\"http://schemas.android.com/sdk/android/repo/repository2/03\""
                + " xmlns:ns12=\"http://schemas.android.com/sdk/android/repo/sys-img2/04\""
                + " xmlns:ns13=\"http://schemas.android.com/sdk/android/repo/sys-img2/03\""
                + " xmlns:ns14=\"http://schemas.android.com/sdk/android/repo/sys-img2/02\""
                + " xmlns:ns15=\"http://schemas.android.com/sdk/android/repo/sys-img2/01\"";

    /** Grava package.xml se faltar ou estiver diferente. */
    static void writePackageXml(File dir, SdkPackage pkg) {
        if (pkg == null || pkg.localXml == null
                || !dir.isDirectory()) {
            return;
        }
        try {
            File file = new File(dir, "package.xml");
            String existing = file.isFile()
                    ? Files.readText(file) : "";
            if (!pkg.localXml.equals(existing)) {
                Files.writeText(file, pkg.localXml);
            }
        } catch (Exception ignored) {}
    }

    /** Maior platform estavel (sem ext/beta) do manifesto. */
    static String maxStablePlatform(String xml) {
        Matcher matcher = Pattern.compile(
                "path=\"platforms;android-([0-9]+)"
                        + "(?:\\.([0-9]+))?\"").matcher(xml);
        int bestMajor = -1;
        int bestMinor = 0;
        while (matcher.find()) {
            int major = Integer.parseInt(matcher.group(1));
            int minor = matcher.group(2) == null ? 0
                    : Integer.parseInt(matcher.group(2));
            if (major > bestMajor
                    || (major == bestMajor
                            && minor > bestMinor)) {
                bestMajor = major;
                bestMinor = minor;
            }
        }
        if (bestMajor < 0) return "?";
        return bestMinor > 0
                ? bestMajor + "." + bestMinor
                : String.valueOf(bestMajor);
    }

    static void verifyDownload(File zip, SdkPackage pkg,
            String label) throws Exception {
        if (pkg.size > 0 && zip.length() != pkg.size) {
            long actual = zip.length();
            zip.delete();
            throw new IllegalStateException(EngineTexts.t("s_tx_eng_56", "{0}: tamanho {1} difere do manifesto ({2}); tente de novo",
                    label, GradleArchive.humanSize(actual),
                    GradleArchive.humanSize(pkg.size)));
        }
        if (pkg.sha1 != null && !pkg.sha1.isEmpty()) {
            String actual = sha1Hex(zip);
            if (!pkg.sha1.equalsIgnoreCase(actual)) {
                zip.delete();
                throw new IllegalStateException(EngineTexts.t("s_tx_eng_57", "{0}: checksum difere do manifesto; tente de novo",
                        label));
            }
        }
    }

    private static String sha1Hex(File file) throws Exception {
        java.security.MessageDigest digest =
                java.security.MessageDigest.getInstance("SHA-1");
        InputStream in = new BufferedInputStream(
                new FileInputStream(file));
        byte[] buffer = new byte[65536];
        int read;
        while ((read = in.read(buffer)) > 0) {
            digest.update(buffer, 0, read);
        }
        in.close();
        StringBuilder out = new StringBuilder();
        for (byte b : digest.digest()) {
            out.append(String.format("%02x", b & 0xff));
        }
        return out.toString();
    }

    static String packageLabel(String label, SdkPackage pkg) {
        return label + " (" + pkg.fileName
                + (pkg.size > 0
                        ? " \u00b7 " + GradleArchive.humanSize(
                                pkg.size)
                        : "")
                + ")";
    }
}
