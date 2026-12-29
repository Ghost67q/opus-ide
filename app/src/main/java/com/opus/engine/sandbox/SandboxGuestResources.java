package com.opus.engine.sandbox;

import com.opus.engine.EngineTexts;
import com.opus.engine.preview.PreviewInspector;
import android.app.Activity;
import android.app.AppComponentFactory;
import android.app.Instrumentation;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentProvider;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.content.res.AssetManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import dalvik.system.DexClassLoader;

/**
 * Recursos, tema, factory, Application e providers
 * do guest resolvidos do APK/manifest mesclado.
 */
final class SandboxGuestResources {

    final SandboxGuestApplication appOps = new SandboxGuestApplication(this);

    final SandboxRunner r;

    SandboxGuestResources(SandboxRunner r) {
        this.r = r;
    }

    /**
     * Resolve label/icon/logo/banner/tema do manifest fonte nos
     * Resources do guest (getIdentifier no pacote dele; @android:
     * no pacote android). O que não resolve vira 0 — nunca ID da
     * IDE. Era a causa do NotFoundException 0x7f070000 (mipmap/
     * ic_launcher da IDE) no preview Gradle: o ApplicationInfo
     * herdado do host apontava para um tipo que o APK do guest
     * nem tem. Roda antes do attach e alimenta o SandboxContext,
     * para Application e Activity nascerem com a mesma identidade.
     * Tema: activity > application; sem tema resolvido, AppCompat
     * cai para Theme.AppCompat do guest (erro "You need to use a
     * Theme.AppCompat theme") e o resto para o Material do Android.
     */
    SandboxGuestRes resolveGuestRes(SandboxContext sandbox,
                                     SandboxManifest manifest,
                                     SandboxRunner.Log log) {
        SandboxGuestRes out = new SandboxGuestRes();
        try {
            Resources res = sandbox.getResources();
            out.icon = resolveRef(res, manifest.icon, "mipmap", manifest);
            if (out.icon == 0) {
                out.icon = resolveRef(res, manifest.roundIcon,
                        "mipmap", manifest);
            }
            out.logo = resolveRef(res, manifest.logo, "drawable", manifest);
            out.banner = resolveRef(res, manifest.banner,
                    "drawable", manifest);
            if (isRef(manifest.label)) {
                out.labelRes = resolveRef(res, manifest.label,
                        "string", manifest);
            } else if (!manifest.label.isEmpty()) {
                out.labelText = manifest.label;
            }
            out.activityIcon = resolveRef(res, manifest.activityIcon,
                    "mipmap", manifest);
            if (out.activityIcon == 0) out.activityIcon = out.icon;
            if (isRef(manifest.activityLabel)) {
                out.activityLabelRes = resolveRef(res,
                        manifest.activityLabel, "string", manifest);
            } else if (!manifest.activityLabel.isEmpty()) {
                out.activityLabelText = manifest.activityLabel;
            }
            if (out.activityLabelRes == 0
                    && out.activityLabelText == null) {
                out.activityLabelRes = out.labelRes;
                out.activityLabelText = out.labelText;
            }
            int appTheme = resolveRef(res, manifest.applicationTheme,
                    "style", manifest);
            out.activityTheme = resolveRef(res, manifest.activityTheme,
                    "style", manifest);
            // Activity e application resolvem de forma
            // independente: nome que nao resolve cai no ID
            // real do manifest binario DAQUELA parte, nunca
            // no tema da outra.
            if (out.activityTheme == 0) {
                out.activityTheme = validGuestId(res,
                        manifest.archiveActivityTheme);
            }
            if (appTheme == 0) {
                appTheme = validGuestId(res,
                        manifest.archiveTheme);
            }
            out.effectiveTheme = out.activityTheme != 0
                    ? out.activityTheme : appTheme;
            if (out.effectiveTheme != 0) {
                out.themeLabel = manifest.theme.isEmpty()
                        ? hex(out.effectiveTheme) : manifest.theme;
            } else if (res.getIdentifier("Theme_AppCompat", "style", manifest.packageName) != 0) {
                out.effectiveTheme = res.getIdentifier(
                        "Theme_AppCompat_Light_NoActionBar",
                        "style", manifest.packageName);
                if (out.effectiveTheme == 0) {
                    out.effectiveTheme = res.getIdentifier(
                            "Theme_AppCompat", "style",
                            manifest.packageName);
                }
                if (out.effectiveTheme != 0) {
                    out.themeLabel = "Theme.AppCompat (fallback)";
                } else {
                    String line = "Aviso: tema AppCompat não "
                            + "encontrado nos recursos do "
                            + "app; a tela pode não abrir";
                    log.onLog(line);
                    r.blackBox(line);
                }
            }
            if (out.effectiveTheme == 0) {
                out.effectiveTheme =
                        android.R.style.Theme_Material_NoActionBar;
                out.themeLabel =
                        "Theme.Material.NoActionBar (fallback)";
            }
            // ApplicationInfo.theme é o da application; só herda o
            // efetivo quando nem application nem activity têm tema
            // (aí ActivityInfo.theme=0 herda dele no attach).
            out.appTheme = appTheme != 0 ? appTheme
                    : out.activityTheme != 0
                    ? android.R.style.Theme_Material_NoActionBar
                    : out.effectiveTheme;
            // Referencia por nome nao resolveu: usa o ID real
            // do manifest binario do APK (validado nos
            // Resources do guest, nunca ID do host).
            if (out.icon == 0) {
                out.icon = validGuestId(res, manifest.archiveIcon);
            }
            if (out.activityIcon == 0) {
                out.activityIcon = validGuestId(res,
                        manifest.archiveActivityIcon);
                if (out.activityIcon == 0) {
                    out.activityIcon = out.icon;
                }
            }
            if (out.labelRes == 0 && out.labelText == null) {
                out.labelRes = validGuestId(res,
                        manifest.archiveLabelRes);
            }
            if (out.activityLabelRes == 0
                    && out.activityLabelText == null) {
                out.activityLabelRes = validGuestId(res,
                        manifest.archiveActivityLabelRes);
                if (out.activityLabelRes == 0) {
                    out.activityLabelRes = out.labelRes;
                }
            }
            if (isRef(manifest.icon) && out.icon == 0) {
                String line = "Aviso: ícone do manifest não "
                        + "resolveu nos recursos do app: "
                        + manifest.icon;
                log.onLog(line);
                r.blackBox(line);
            }
            if (isRef(manifest.label) && out.labelRes == 0) {
                String line = "Aviso: label do manifest não "
                        + "resolveu nos recursos do app: "
                        + manifest.label;
                log.onLog(line);
                r.blackBox(line);
            }
            r.blackBox("Identidade do preview: ícone "
                    + hex(out.activityIcon) + " · label "
                    + (out.activityLabelText != null
                            ? "\"" + out.activityLabelText + "\""
                            : hex(out.activityLabelRes))
                    + " · tema " + hex(out.effectiveTheme));
        } catch (Throwable e) {
            String line = "Identidade do preview não "
                    + "resolvida: " + r.causeChain(e);
            log.onLog(line);
            r.blackBox(line);
            if (out.effectiveTheme == 0) {
                out.effectiveTheme =
                        android.R.style.Theme_Material_NoActionBar;
                out.themeLabel =
                        "Theme.Material.NoActionBar (fallback)";
            }
            if (out.appTheme == 0) out.appTheme = out.effectiveTheme;
        }
        sandbox.setGuestResourceIds(out.icon, out.labelRes,
                out.labelText, out.logo, out.banner, out.appTheme,
                manifest.applicationClass.isEmpty()
                        ? null : manifest.applicationClass);
        return out;
    }

    /**
     * Le pacote e IDs de identidade do manifest binario do
     * APK (PackageManager de arquivo, sem instalar). Falha
     * silenciosa: preview segue com manifest fonte + config.
     */
    void enrichFromArchive(Context host, File apk,
                                   SandboxManifest manifest,
                                   SandboxRunner.Log log) {
        try {
            int flags = PackageManager.GET_ACTIVITIES
                    | PackageManager.GET_PROVIDERS
                    | PackageManager.GET_SERVICES
                    | PackageManager.GET_RECEIVERS
                    | PackageManager.GET_META_DATA
                    | PackageManager.GET_PERMISSIONS
                    | PackageManager.GET_SIGNING_CERTIFICATES
                    | PackageManager.GET_SIGNATURES
                    | PackageManager.GET_CONFIGURATIONS
                    | PackageManager.GET_INSTRUMENTATION;
            // Flags progressivas: preview enxuto sem
            // assinatura pode voltar null com flags de
            // assinatura; sem elas o arquivo ainda le
            // componentes (providers de biblioteca
            // inclusive). So desistir depois de tentar
            // o minimo.
            PackageInfo info = null;
            int[] attempts = new int[]{flags,
                    flags & ~PackageManager
                            .GET_SIGNING_CERTIFICATES
                            & ~PackageManager.GET_SIGNATURES,
                    PackageManager.GET_ACTIVITIES
                            | PackageManager.GET_PROVIDERS
                            | PackageManager.GET_SERVICES
                            | PackageManager.GET_RECEIVERS
                            | PackageManager.GET_META_DATA,
                    0};
            for (int attempt : attempts) {
                try {
                    info = host.getPackageManager()
                            .getPackageArchiveInfo(
                                    apk.getAbsolutePath(),
                                    attempt);
                } catch (Throwable ignored) {
                    info = null;
                }
                if (info != null) break;
            }
            if (info == null) {
                String line = "Aviso: PackageInfo do APK "
                        + "não lido; identidade vem do "
                        + "manifest fonte/mesclado/config "
                        + "(pacote " + manifest.packageName
                        + ")";
                log.onLog(line);
                r.blackBox(line);
                readMergedManifest(apk, manifest, log);
                return;
            }
            manifest.archiveInfo = info;
            if (info.packageName != null
                    && !info.packageName.isEmpty()) {
                manifest.packageName = info.packageName;
            }
            manifest.launcherActivity = manifest.qualify(
                    manifest.launcherActivity);
            manifest.applicationClass = manifest.qualify(
                    manifest.applicationClass);
            manifest.versionName = info.versionName == null
                    ? "" : info.versionName;
            manifest.versionCode = info.getLongVersionCode();
            manifest.requestedPermissions =
                    info.requestedPermissions;
            if (info.requestedPermissions != null) {
                for (String permission
                        : info.requestedPermissions) {
                    if (!manifest.permissions
                            .contains(permission)) {
                        manifest.permissions.add(permission);
                    }
                }
            }
            ApplicationInfo app = info.applicationInfo;
            manifest.archiveApplicationInfo = app;
            if (app != null) {
                manifest.archiveIcon = app.icon;
                manifest.archiveLabelRes = app.labelRes;
                manifest.archiveTheme = app.theme;
                manifest.applicationMetaData = app.metaData;
                if (app.className != null
                        && !app.className.isEmpty()) {
                    manifest.applicationClass = app.className;
                }
                if (app.appComponentFactory != null
                        && !app.appComponentFactory.isEmpty()) {
                    manifest.appComponentFactory =
                            app.appComponentFactory;
                }
            }
            if (info.activities != null) {
                for (ActivityInfo act : info.activities) {
                    if (act == null || act.name == null) continue;
                    if (!manifest.activities.contains(act.name)) {
                        manifest.activities.add(act.name);
                    }
                    if (act.name.equals(
                            manifest.launcherActivity)) {
                        manifest.archiveActivityIcon = act.icon;
                        manifest.archiveActivityLabelRes =
                                act.labelRes;
                        manifest.archiveActivityTheme = act.theme;
                    }
                }
            }
            if (info.services != null) {
                for (ServiceInfo service : info.services) {
                    if (service != null && service.name != null
                            && !manifest.services
                                    .contains(service.name)) {
                        manifest.services.add(service.name);
                    }
                }
            }
            if (info.receivers != null) {
                for (ActivityInfo receiver : info.receivers) {
                    if (receiver != null && receiver.name != null
                            && !manifest.receivers
                                    .contains(receiver.name)) {
                        manifest.receivers.add(receiver.name);
                    }
                }
            }
            if (info.providers != null) {
                for (ProviderInfo provider : info.providers) {
                    if (provider != null && provider.name != null
                            && !manifest.providers
                                    .contains(provider.name)) {
                        manifest.providers.add(provider.name);
                    }
                }
            }
            readMergedManifest(apk, manifest, log);
        } catch (Throwable e) {
            String line = "Aviso: PackageInfo do APK não "
                    + "lido (" + r.causeChain(e)
                    + "); identidade vem do manifest "
                    + "fonte/mesclado/config (pacote "
                    + manifest.packageName + ")";
            log.onLog(line);
            r.blackBox(line);
            readMergedManifest(apk, manifest, log);
        }
    }

    /** Manifest mesclado em texto dentro do pacote do
     *  preview (entrada extra do enxuto): providers de
     *  biblioteca e meta-data que a fonte nao declara. */
    void readMergedManifest(File apk,
                                    SandboxManifest manifest,
                                    SandboxRunner.Log log) {
        java.util.zip.ZipFile zip = null;
        try {
            zip = new java.util.zip.ZipFile(apk);
            java.util.zip.ZipEntry entry = zip.getEntry(
                    "opus-merged-manifest.xml");
            if (entry == null) return;
            java.io.InputStream in = zip.getInputStream(entry);
            try {
                manifest.mergeMergedManifest(in);
            } finally {
                in.close();
            }
            String line = "manifest mesclado lido: "
                    + manifest.providerInfos.size()
                    + " provider(s) declarado(s)";
            r.blackBox(line);
        } catch (Throwable e) {
            String line = "manifest mesclado nao lido: "
                    + r.causeChain(e);
            log.onLog(line);
            r.blackBox(line);
        } finally {
            if (zip != null) {
                try { zip.close(); } catch (Throwable ignored) {}
            }
        }
    }

    /** ID do APK so vale se existir nos Resources do guest. */
    static int validGuestId(Resources res, int id) {
        if (id == 0) return 0;
        try {
            res.getResourceTypeName(id);
            return id;
        } catch (Throwable e) {
            return 0;
        }
    }

    static boolean isRef(String value) {
        return value != null && value.trim().startsWith("@");
    }

    static String hex(int id) {
        return id == 0 ? "0" : "0x" + Integer.toHexString(id);
    }

    /**
     * @tipo/nome, @android:tipo/nome ou @pacote:tipo/nome ->
     * ID nos Resources do guest; 0 se não resolve. Nome com
     * ponto (Theme.AppCompat...) tenta também com "_" — é como
     * o aapt grava o nome da entrada no resources.arsc.
     */
    int resolveRef(Resources res, String ref,
                           String defaultType,
                           SandboxManifest manifest) {
        if (!isRef(ref)) return 0;
        String body = ref.trim().substring(1);
        int slash = body.indexOf('/');
        if (slash <= 0 || slash == body.length() - 1) return 0;
        String before = body.substring(0, slash);
        String name = body.substring(slash + 1);
        String pkg = manifest.packageName;
        String type = defaultType;
        int colon = before.indexOf(':');
        if (colon >= 0) {
            pkg = before.substring(0, colon);
            type = before.substring(colon + 1);
        } else {
            type = before;
        }
        if (pkg == null || pkg.isEmpty() || type.isEmpty()) return 0;
        int id = res.getIdentifier(name, type, pkg);
        if (id == 0 && name.indexOf('.') >= 0) {
            id = res.getIdentifier(name.replace('.', '_'), type, pkg);
        }
        return id;
    }

    /**
     * Tema já resolvido antes do attach (ActivityInfo.theme /
     * ApplicationInfo.theme); reaplica na Activity antes do
     * onCreate para janela e contexto concordarem.
     */
    void applyGuestTheme(Activity guest, SandboxGuestRes guestRes,
                                 SandboxRunner.Log log) {
        try {
            if (guestRes.effectiveTheme != 0) {
                guest.setTheme(guestRes.effectiveTheme);
                r.blackBox("Tema aplicado ao preview: "
                        + guestRes.themeLabel);
            }
        } catch (Throwable e) {
            String line = "Tema do preview não aplicado: "
                    + r.causeChain(e);
            log.onLog(line);
            r.blackBox(line);
        }
    }

    AppComponentFactory instantiateFactory(SandboxRunner.Log log) { return appOps.instantiateFactory(log); }

    android.app.Application createGuestApplication(
    SandboxRunner.Log log) throws Exception { return appOps.createGuestApplication(log); }

    /** Meta-data @tipo/nome do manifest texto vira ID
    *  nos recursos do guest, como no arquivo binario. */
    void resolveMetaDataRefs(ProviderInfo info) { appOps.resolveMetaDataRefs(info); }

    void createProviders(SandboxRunner.Log log) throws Exception { appOps.createProviders(log); }

    public ContentProvider providerForAuthority(
    String authority) { return appOps.providerForAuthority(authority); }

    public boolean isGuestAuthority(String authority) { return appOps.isGuestAuthority(authority); }
}
