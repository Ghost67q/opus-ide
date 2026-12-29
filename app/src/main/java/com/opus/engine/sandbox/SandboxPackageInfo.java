package com.opus.engine.sandbox;

import com.opus.engine.EngineTexts;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.content.pm.Signature;
import android.content.pm.VersionedPackage;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.graphics.drawable.Drawable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Identidade do guest no PackageManager: PackageInfo,
 * ApplicationInfo e infos de componentes do arquivo,
 * sem vazar a IDE como instalada.
 */
final class SandboxPackageInfo {

    final SandboxPackageManager pm;

    SandboxPackageInfo(SandboxPackageManager pm) {
        this.pm = pm;
    }

    final Map<String, Integer> componentEnabled =
            new HashMap<String, Integer>();

    boolean isGuest(String packageName) {
        return packageName != null
                && packageName.equals(pm.manifest.packageName);
    }

    boolean isGuest(ComponentName component) {
        return component != null
                && isGuest(component.getPackageName());
    }

    /** Pacote da IDE: p/ o guest ele nao esta instalado.
     *  Sem isto, getPackageInfo(IDE) e queries implicitas
     *  vazavam a identidade do host (getInstalledPackages
     *  ja filtrava, o resto nao). */
    boolean isHost(String packageName) {
        return packageName != null
                && packageName.equals(
                        pm.context.hostPackageName());
    }

    boolean isHost(ComponentName component) {
        return component != null
                && isHost(component.getPackageName());
    }

    void logOnce(String key, String line) {
        pm.context.logContainedOnce(key, line);
    }

    List<ResolveInfo> withoutHost(
            List<ResolveInfo> found) {
        List<ResolveInfo> out = new ArrayList<ResolveInfo>();
        if (found == null) return out;
        for (ResolveInfo info : found) {
            String pkg = info == null ? null
                    : info.activityInfo != null
                            ? info.activityInfo.packageName
                            : info.serviceInfo != null
                                    ? info.serviceInfo
                                            .packageName
                                    : info.providerInfo != null
                                            ? info.providerInfo
                                                    .packageName
                                            : info.resolvePackageName;
            if (!isHost(pkg)) out.add(info);
        }
        return out;
    }

    boolean componentEnabled(String className,
                                     boolean archiveEnabled) {
        Integer state = componentEnabled.get(
                new ComponentName(pm.manifest.packageName,
                        className).flattenToString());
        if (state == null) return archiveEnabled;
        return state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                || (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                        && archiveEnabled);
    }

    boolean applicationEnabledNow() {
        return pm.applicationEnabled
                != PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                && pm.applicationEnabled
                        != PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
                && pm.applicationEnabled
                        != PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED;
    }

    ApplicationInfo guestApplicationInfo() {
        ApplicationInfo info = pm.context.getApplicationInfo();
        info.enabled = applicationEnabledNow()
                && info.enabled;
        return info;
    }

    long apkTime() {
        try {
            long modified = new java.io.File(
                    pm.context.getPackageCodePath())
                    .lastModified();
            if (modified > 0) return modified;
        } catch (Throwable ignored) {}
        return System.currentTimeMillis();
    }

    /** REQUESTED_PERMISSION_GRANTED coerente com toggle/
     *  normal de biblioteca; arquivo traz null e biblioteca
     *  que le os flags concluia "nada concedido". */
    int[] requestedFlags(String[] requested) {
        if (requested == null) return null;
        int[] flags = new int[requested.length];
        for (int i = 0; i < requested.length; i++) {
            // REQUESTED_PERMISSION_REQUIRED (oculto) = 1
            flags[i] = 1;
            if (requested[i] != null
                    && pm.context.checkSelfPermission(requested[i])
                            == PackageManager.PERMISSION_GRANTED) {
                flags[i] |= PackageInfo
                        .REQUESTED_PERMISSION_GRANTED;
            }
        }
        return flags;
    }

    ActivityInfo copyActivity(ActivityInfo info) {
        if (info == null) return null;
        ActivityInfo copy = new ActivityInfo(info);
        copy.applicationInfo = guestApplicationInfo();
        copy.enabled = componentEnabled(info.name,
                info.enabled);
        return copy;
    }

    public PackageInfo getPackageInfo(String packageName,
                                                int flags)
            throws PackageManager.NameNotFoundException {
        if (isGuest(packageName)) return pm.guestPackageInfo(flags);
        if (isHost(packageName)) {
            throw new PackageManager.NameNotFoundException(packageName);
        }
        try {
            return pm.host.getPackageInfo(packageName, flags);
        } catch (PackageManager.NameNotFoundException e) {
            noteVisibility(packageName);
            throw e;
        }
    }

    /** Guest declarou <queries> p/ pacote que o PM do
     *  host nao enxerga (visibilidade e da IDE, nao do
     *  guest): nao da p/ fabricar PackageInfo/assinatura,
     *  mas fica logado em vez de "nao instalado" mudo. */
    void noteVisibility(String packageName) {
        if (packageName != null
                && pm.manifest.queryPackages.contains(packageName)) {
            logOnce("pm-visibility|" + packageName,
                    EngineTexts.t("s_tx_eng_114", "getPackageInfo({0}) nao achado no preview (visibilidade da IDE)", packageName));
        }
    }

    public PackageInfo getPackageInfo(
            VersionedPackage versionedPackage, int flags)
            throws PackageManager.NameNotFoundException {
        if (versionedPackage != null
                && isGuest(versionedPackage.getPackageName())) {
            long wanted = versionedPackage.getLongVersionCode();
            PackageInfo info = pm.guestPackageInfo(flags);
            if (wanted != 0
                    && wanted != info.getLongVersionCode()) {
                throw new PackageManager.NameNotFoundException(
                        versionedPackage.getPackageName()
                                + " version " + wanted);
            }
            return info;
        }
        if (versionedPackage != null
                && isHost(versionedPackage.getPackageName())) {
            throw new PackageManager.NameNotFoundException(
                    versionedPackage.getPackageName());
        }
        return pm.host.getPackageInfo(versionedPackage, flags);
    }

    public ApplicationInfo getApplicationInfo(
            String packageName, int flags)
            throws PackageManager.NameNotFoundException {
        if (isGuest(packageName)) {
            return guestApplicationInfo();
        }
        if (isHost(packageName)) {
            throw new PackageManager.NameNotFoundException(packageName);
        }
        try {
            return pm.host.getApplicationInfo(packageName, flags);
        } catch (PackageManager.NameNotFoundException e) {
            noteVisibility(packageName);
            throw e;
        }
    }

    public ActivityInfo getActivityInfo(
            ComponentName component, int flags)
            throws PackageManager.NameNotFoundException {
        if (isHost(component)) {
            throw new PackageManager.NameNotFoundException(
                    component.flattenToString());
        }
        if (isGuest(component)) {
            ActivityInfo info = pm.manifest.archiveActivity(
                    component.getClassName());
            if (info == null) {
                throw new PackageManager.NameNotFoundException(
                        component.flattenToString());
            }
            return copyActivity(info);
        }
        return pm.host.getActivityInfo(component, flags);
    }

    public ActivityInfo getReceiverInfo(
            ComponentName component, int flags)
            throws PackageManager.NameNotFoundException {
        if (isHost(component)) {
            throw new PackageManager.NameNotFoundException(
                    component.flattenToString());
        }
        if (isGuest(component)) {
            ActivityInfo info = pm.manifest.archiveReceiver(
                    component.getClassName());
            if (info == null) {
                throw new PackageManager.NameNotFoundException(
                        component.flattenToString());
            }
            return copyActivity(info);
        }
        return pm.host.getReceiverInfo(component, flags);
    }

    public ServiceInfo getServiceInfo(
            ComponentName component, int flags)
            throws PackageManager.NameNotFoundException {
        if (isHost(component)) {
            throw new PackageManager.NameNotFoundException(
                    component.flattenToString());
        }
        if (isGuest(component)) {
            ServiceInfo info = pm.manifest.archiveService(
                    component.getClassName());
            if (info == null) {
                throw new PackageManager.NameNotFoundException(
                        component.flattenToString());
            }
            ServiceInfo copy = new ServiceInfo(info);
            copy.applicationInfo = guestApplicationInfo();
            copy.enabled = componentEnabled(info.name,
                    info.enabled);
            return copy;
        }
        return pm.host.getServiceInfo(component, flags);
    }

    public ProviderInfo getProviderInfo(
            ComponentName component, int flags)
            throws PackageManager.NameNotFoundException {
        if (isHost(component)) {
            throw new PackageManager.NameNotFoundException(
                    component.flattenToString());
        }
        if (isGuest(component)) {
            ProviderInfo info = pm.manifest.archiveProvider(
                    component.getClassName());
            if (info == null) {
                throw new PackageManager.NameNotFoundException(
                        component.flattenToString());
            }
            ProviderInfo copy = new ProviderInfo(info);
            copy.applicationInfo = guestApplicationInfo();
            copy.enabled = componentEnabled(info.name,
                    info.enabled);
            return copy;
        }
        return pm.host.getProviderInfo(component, flags);
    }

    public ProviderInfo resolveContentProvider(
            String name, int flags) {
        ProviderInfo info = pm.manifest.archiveProviderByAuthority(name);
        if (info != null) {
            ProviderInfo copy = new ProviderInfo(info);
            copy.applicationInfo = guestApplicationInfo();
            copy.enabled = componentEnabled(info.name,
                    info.enabled);
            return copy;
        }
        ProviderInfo external =
                pm.host.resolveContentProvider(name, flags);
        return external != null
                && isHost(external.packageName)
                ? null : external;
    }

    public List<ProviderInfo> queryContentProviders(
            String processName, int uid, int flags) {
        List<ProviderInfo> out = new ArrayList<ProviderInfo>();
        if (pm.manifest.archiveInfo != null
                && pm.manifest.archiveInfo.providers != null) {
            for (ProviderInfo info
                    : pm.manifest.archiveInfo.providers) {
                if (info == null) continue;
                if (processName == null
                        || processName.equals(info.processName)
                        || processName.equals(pm.manifest.packageName)) {
                    ProviderInfo copy = new ProviderInfo(info);
                    copy.applicationInfo =
                            guestApplicationInfo();
                    out.add(copy);
                }
            }
        }
        return out;
    }

    public Intent getLaunchIntentForPackage(
            String packageName) {
        if (isGuest(packageName)) {
            if (pm.manifest.launcherActivity == null
                    || pm.manifest.launcherActivity.isEmpty()) {
                return null;
            }
            Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(Intent.CATEGORY_LAUNCHER);
            String launcher = pm.manifest.launcherActivity;
            for (java.util.Map.Entry<String, String> alias
                    : pm.manifest.activityAliases.entrySet()) {
                if (launcher.equals(alias.getValue())) {
                    launcher = alias.getKey();
                    break;
                }
            }
            intent.setComponent(new ComponentName(
                    pm.manifest.packageName, launcher));
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            return intent;
        }
        if (isHost(packageName)) return null;
        return pm.host.getLaunchIntentForPackage(packageName);
    }

    public Intent getLeanbackLaunchIntentForPackage(
            String packageName) {
        if (isGuest(packageName)) {
            return getLaunchIntentForPackage(packageName);
        }
        if (isHost(packageName)) return null;
        return pm.host.getLeanbackLaunchIntentForPackage(packageName);
    }

    // ---- variantes Flags (API 33+) ----
    // Base do framework delega p/ int truncando long;
    // explicito aqui p/ guest/host valerem igual.

    public PackageInfo getPackageInfo(
            String packageName, PackageManager.PackageInfoFlags flags)
            throws PackageManager.NameNotFoundException {
        return getPackageInfo(packageName,
                (int) flags.getValue());
    }

    public PackageInfo getPackageInfo(
            VersionedPackage versionedPackage,
            PackageManager.PackageInfoFlags flags)
            throws PackageManager.NameNotFoundException {
        return getPackageInfo(versionedPackage,
                (int) flags.getValue());
    }

    public ApplicationInfo getApplicationInfo(
            String packageName, PackageManager.ApplicationInfoFlags flags)
            throws PackageManager.NameNotFoundException {
        return getApplicationInfo(packageName,
                (int) flags.getValue());
    }

    public ActivityInfo getActivityInfo(
            ComponentName component, PackageManager.ComponentInfoFlags flags)
            throws PackageManager.NameNotFoundException {
        return getActivityInfo(component,
                (int) flags.getValue());
    }

    public ActivityInfo getReceiverInfo(
            ComponentName component, PackageManager.ComponentInfoFlags flags)
            throws PackageManager.NameNotFoundException {
        return getReceiverInfo(component,
                (int) flags.getValue());
    }

    public ServiceInfo getServiceInfo(
            ComponentName component, PackageManager.ComponentInfoFlags flags)
            throws PackageManager.NameNotFoundException {
        return getServiceInfo(component,
                (int) flags.getValue());
    }

    public ProviderInfo getProviderInfo(
            ComponentName component, PackageManager.ComponentInfoFlags flags)
            throws PackageManager.NameNotFoundException {
        return getProviderInfo(component,
                (int) flags.getValue());
    }

    public ProviderInfo resolveContentProvider(
            String name, PackageManager.ComponentInfoFlags flags) {
        return resolveContentProvider(name,
                (int) flags.getValue());
    }

    public List<ProviderInfo> queryContentProviders(
            String processName, int uid,
            PackageManager.ComponentInfoFlags flags) {
        return queryContentProviders(processName, uid,
                (int) flags.getValue());
    }
}
