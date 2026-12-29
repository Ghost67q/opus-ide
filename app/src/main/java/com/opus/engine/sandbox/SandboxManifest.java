package com.opus.engine.sandbox;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.ProviderInfo;
import android.content.pm.ServiceInfo;
import android.os.Bundle;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import javax.xml.parsers.DocumentBuilderFactory;

/** Lê o AndroidManifest do projeto: pacote, permissões e launcher. */
public final class SandboxManifest {

    final SandboxManifestParse parseOps = new SandboxManifestParse(this);

    public String packageName = "";
    public String launcherActivity = "";
    public String applicationClass = "";
    public String theme = "";
    public String applicationTheme = "";
    public String activityTheme = "";
    public String label = "";
    public String icon = "";
    public String roundIcon = "";
    public String logo = "";
    public String banner = "";
    public String activityLabel = "";
    public String activityIcon = "";
    // Identidade real lida do APK compilado (manifest binario):
    // IDs de recurso do guest, usados quando a referencia do
    // manifest fonte nao resolve por nome. 0 = nao lido.
    public int archiveIcon;
    public int archiveLabelRes;
    public int archiveTheme;
    public int archiveActivityIcon;
    public int archiveActivityLabelRes;
    public int archiveActivityTheme;
    public final List<String> permissions = new ArrayList<String>();
    public final List<String> activities = new ArrayList<String>();
    // Componentes declarados no manifest fonte (fallback quando
    // o arquivo nao le): nomes completos.
    public final List<String> services = new ArrayList<String>();
    public final List<String> receivers = new ArrayList<String>();
    public final List<String> providers = new ArrayList<String>();
    // ProviderInfo lidos do manifest texto (fonte ou
    // mesclado do Gradle): provider de biblioteca so existe
    // no mesclado/binario. Sem PackageInfo do preview
    // enxuto (APK sem assinatura), era esta lista que
    // faltava e nenhum provider de inicializacao subia.
    public final List<ProviderInfo> providerInfos =
            new ArrayList<ProviderInfo>();
    public String appComponentFactory = "";
    // Actions de intent-filter dos receivers do manifest
    // fonte (o PackageInfo de arquivo nao traz filtros):
    // classe -> actions, p/ broadcast local.
    public final java.util.Map<String, List<String>>
            receiverActions =
            new java.util.HashMap<String, List<String>>();
    // Actions de intent-filter das activities do manifest
    // fonte: classe -> actions, p/ intent implicito interno
    // abrir no preview em vez de cair em "externo contido".
    public final java.util.Map<String, List<String>>
            activityActions =
            new java.util.HashMap<String, List<String>>();
    // Categorias/esquemas dos intent-filters da fonte, p/
    // queryIntentActivities do guest casar como o PM real
    // (antes devolvia todas as activities p/ qualquer
    // action e resolveActivity pegava a primeira).
    public final java.util.Map<String, List<String>>
            activityCategories =
            new java.util.HashMap<String, List<String>>();
    public final java.util.Map<String, List<String>>
            activitySchemes =
            new java.util.HashMap<String, List<String>>();
    public final java.util.Map<String, List<String>>
            serviceActions =
            new java.util.HashMap<String, List<String>>();
    public final java.util.Map<String, List<String>>
            serviceCategories =
            new java.util.HashMap<String, List<String>>();
    public final java.util.Map<String, List<String>>
            receiverCategories =
            new java.util.HashMap<String, List<String>>();
    // <queries> do guest: pacotes/authorities/actions que
    // ele declarou enxergar (visibilidade Android 11+).
    public final List<String> queryPackages =
            new ArrayList<String>();
    public final List<String> queryAuthorities =
            new ArrayList<String>();
    public final List<String> queryActions =
            new ArrayList<String>();
    // Tema declarado por activity (classe -> @style/...):
    // sem PackageInfo do preview enxuto, era o tema do
    // launcher p/ TODAS as telas — tela sem tema proprio
    // herdava o Starting (sem AppCompat) em vez do tema
    // da application e componente Material quebrava.
    public final java.util.Map<String, String>
            activityThemes =
            new java.util.HashMap<String, String>();
    // activity-alias -> activity alvo (classe real).
    public final java.util.Map<String, String> activityAliases =
            new java.util.HashMap<String, String>();

    // ---- Contrato de app real: PackageInfo de arquivo ----
    // Lido do APK compilado (getPackageArchiveInfo com todas
    // as flags de componente/meta-data/assinatura). E a verdade
    // sobre o guest: componentes, meta-data, versao, assinatura,
    // min/target SDK, flags, tema e icone vem daqui, nunca da IDE.
    public PackageInfo archiveInfo;
    public ApplicationInfo archiveApplicationInfo;
    public String versionName = "";
    public long versionCode;
    public String[] requestedPermissions;
    public int minSdkVersion;
    public int targetSdkVersion;
    public Bundle applicationMetaData;

    /** ActivityInfo de arquivo pelo nome completo, ou null. */
    public ActivityInfo archiveActivity(String className) {
        if (archiveInfo == null || archiveInfo.activities == null) {
            return null;
        }
        for (ActivityInfo info : archiveInfo.activities) {
            if (info != null && className != null
                    && className.equals(info.name)) return info;
        }
        return null;
    }

    public ServiceInfo archiveService(String className) {
        if (archiveInfo == null || archiveInfo.services == null) {
            return null;
        }
        for (ServiceInfo info : archiveInfo.services) {
            if (info != null && className != null
                    && className.equals(info.name)) return info;
        }
        return null;
    }

    public ActivityInfo archiveReceiver(String className) {
        if (archiveInfo == null || archiveInfo.receivers == null) {
            return null;
        }
        for (ActivityInfo info : archiveInfo.receivers) {
            if (info != null && className != null
                    && className.equals(info.name)) return info;
        }
        return null;
    }

    public ProviderInfo archiveProvider(String className) {
        if (archiveInfo != null && archiveInfo.providers != null) {
            for (ProviderInfo info : archiveInfo.providers) {
                if (info != null && className != null
                        && className.equals(info.name)) return info;
            }
        }
        for (ProviderInfo info : providerInfos) {
            if (className != null
                    && className.equals(info.name)) return info;
        }
        return null;
    }

    public ProviderInfo archiveProviderByAuthority(String authority) {
        if (authority == null) return null;
        List<ProviderInfo> all = new ArrayList<ProviderInfo>();
        if (archiveInfo != null && archiveInfo.providers != null) {
            for (ProviderInfo info : archiveInfo.providers) {
                if (info != null) all.add(info);
            }
        }
        all.addAll(providerInfos);
        for (ProviderInfo info : all) {
            if (info == null || info.authority == null) continue;
            for (String one : info.authority.split(";")) {
                if (authority.equals(one.trim())) return info;
            }
        }
        return null;
    }

    /**
     * Providers do guest na ordem real de subida do Android:
     * initOrder decrescente (maior primeiro), estavel no empate.
     */
    public List<ProviderInfo> providersByInitOrder() {
        List<ProviderInfo> out = new ArrayList<ProviderInfo>();
        java.util.Set<String> seen =
                new java.util.HashSet<String>();
        if (archiveInfo != null && archiveInfo.providers != null) {
            for (ProviderInfo info : archiveInfo.providers) {
                if (info != null && info.name != null
                        && info.enabled && seen.add(info.name)) {
                    out.add(info);
                }
            }
        }
        // Manifest texto (fonte/mesclado) completa o que o
        // arquivo nao trouxe: provider de biblioteca de
        // inicializacao mora so no mesclado.
        for (ProviderInfo info : providerInfos) {
            if (info != null && info.name != null
                    && info.enabled && seen.add(info.name)) {
                out.add(info);
            }
        }
        Collections.sort(out, new Comparator<ProviderInfo>() {
            @Override public int compare(ProviderInfo a,
                                         ProviderInfo b) {
                return b.initOrder - a.initOrder;
            }
        });
        return out;
    }

    /** Nome completo a partir do nome do manifest fonte. */
    public String qualify(String name) {
        if (name == null || name.isEmpty()) return "";
        return name.startsWith(".") ? packageName + name
                : name.contains(".") ? name
                : packageName + "." + name;
    }

    public static SandboxManifest read(File manifestFile) throws Exception { return SandboxManifestParse.read(manifestFile); }

    public static SandboxManifest read(File manifestFile,
    String fallbackPackage)
    throws Exception { return SandboxManifestParse.read(manifestFile, fallbackPackage); }

    static int parseInt(String value) { return SandboxManifestParse.parseInt(value); }

    static boolean contains(String csv, String value) { return SandboxManifestParse.contains(csv, value); }

    static void addAll(
    java.util.Map<String, List<String>> map,
    String key, String csv) { SandboxManifestParse.addAll(map, key, csv); }

    static List<String[]> readFilters(Element owner) { return SandboxManifestParse.readFilters(owner); }

    static String joinNames(Element filter, String tag,
    String attribute) { return SandboxManifestParse.joinNames(filter, tag, attribute); }

    static void readComponentFilters(
    Document doc, String tag, SandboxManifest out,
    java.util.Map<String, List<String>> actions,
    java.util.Map<String, List<String>> categories,
    java.util.Map<String, List<String>> schemes) { SandboxManifestParse.readComponentFilters(doc, tag, out, actions, categories, schemes); }

    static void readQueries(Document doc,
    SandboxManifest out) { SandboxManifestParse.readQueries(doc, out); }

    public void mergeMergedManifest(InputStream in)
    throws Exception { parseOps.mergeMergedManifest(in); }

    static void readProviderInfos(Document doc,
    SandboxManifest out) { SandboxManifestParse.readProviderInfos(doc, out); }

    static Bundle readMetaData(Element owner) { return SandboxManifestParse.readMetaData(owner); }

    static String expandPlaceholders(String value,
    String packageName) { return SandboxManifestParse.expandPlaceholders(value, packageName); }

    static String emptyToNull(String value) { return SandboxManifestParse.emptyToNull(value); }

    static void collectComponents(Document doc, String tag,
    SandboxManifest out) { SandboxManifestParse.collectComponents(doc, tag, out); }

    static String attr(Element element, String name) { return SandboxManifestParse.attr(element, name); }
}
