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
 * Delegacao ao PackageManager do host para o resto
 * do aparelho e variantes Flags (API 33+), com a IDE
 * removida das listas.
 */
final class SandboxPackageDelegation {

    final SandboxPackageManager pm;

    SandboxPackageDelegation(SandboxPackageManager pm) {
        this.pm = pm;
    }

    public List<PackageInfo> getInstalledPackages(
            int flags) {
        List<PackageInfo> out = new ArrayList<PackageInfo>();
        for (PackageInfo info : pm.host.getInstalledPackages(flags)) {
            // A IDE nao aparece como vizinha do guest.
            if (info != null
                    && !pm.context.hostPackageName()
                            .equals(info.packageName)) {
                out.add(info);
            }
        }
        if ((flags & PackageManager.MATCH_SYSTEM_ONLY) == 0) {
            out.add(pm.guestPackageInfo(flags));
        }
        return out;
    }

    public List<ApplicationInfo> getInstalledApplications(
            int flags) {
        List<ApplicationInfo> out =
                new ArrayList<ApplicationInfo>();
        for (ApplicationInfo info
                : pm.host.getInstalledApplications(flags)) {
            if (info != null
                    && !pm.context.hostPackageName()
                            .equals(info.packageName)) {
                out.add(info);
            }
        }
        if ((flags & PackageManager.MATCH_SYSTEM_ONLY) == 0) {
            out.add(pm.guestApplicationInfo());
        }
        return out;
    }

    // ---- delegacao ao host (resto do aparelho) ----
    // Com guest/host tratados: permissao definida pelo
    // guest existe, IDE nao existe, instant app nao e o
    // guest, instalador e contido.

    public String[] currentToCanonicalPackageNames(
            String[] names) {
        return canonicalNames(names, true);
    }

    public String[] canonicalToCurrentPackageNames(
            String[] names) {
        return canonicalNames(names, false);
    }

    String[] canonicalNames(String[] names,
                                    boolean current) {
        if (names == null) return null;
        String[] out = current
                ? pm.host.currentToCanonicalPackageNames(names)
                : pm.host.canonicalToCurrentPackageNames(names);
        if (out == null) out = new String[names.length];
        for (int i = 0; i < names.length && i < out.length; i++) {
            if (pm.isGuest(names[i])) out[i] = names[i];
            if (pm.isHost(names[i])) out[i] = null;
        }
        return out;
    }

    public android.content.pm.PermissionInfo
            getPermissionInfo(String name, int flags)
            throws PackageManager.NameNotFoundException {
        android.content.pm.PermissionInfo own =
                pm.context.ownPermissionInfo(name);
        if (own != null) {
            return new android.content.pm.PermissionInfo(own);
        }
        return pm.host.getPermissionInfo(name, flags);
    }

    public List<android.content.pm.PermissionInfo>
            queryPermissionsByGroup(String group, int flags)
            throws PackageManager.NameNotFoundException {
        List<android.content.pm.PermissionInfo> out =
                new ArrayList<android.content.pm
                        .PermissionInfo>();
        boolean found = false;
        try {
            out.addAll(pm.host.queryPermissionsByGroup(group,
                    flags));
            found = true;
        } catch (PackageManager.NameNotFoundException e) {
            // Grupo pode ser so do guest.
        }
        if (pm.manifest.archiveInfo != null
                && pm.manifest.archiveInfo.permissions != null) {
            for (android.content.pm.PermissionInfo info
                    : pm.manifest.archiveInfo.permissions) {
                if (info != null && group != null
                        && group.equals(info.group)) {
                    out.add(new android.content.pm
                            .PermissionInfo(info));
                    found = true;
                }
            }
        }
        if (!found) throw new PackageManager.NameNotFoundException(group);
        return out;
    }

    public android.content.pm.PermissionGroupInfo
            getPermissionGroupInfo(String name, int flags)
            throws PackageManager.NameNotFoundException {
        try {
            return pm.host.getPermissionGroupInfo(name, flags);
        } catch (PackageManager.NameNotFoundException e) {
            if (pm.manifest.archiveInfo != null
                    && pm.manifest.archiveInfo.permissions
                            != null) {
                for (android.content.pm.PermissionInfo info
                        : pm.manifest.archiveInfo.permissions) {
                    if (info != null && name != null
                            && name.equals(info.group)) {
                        android.content.pm
                                .PermissionGroupInfo group =
                                new android.content.pm
                                        .PermissionGroupInfo();
                        group.name = name;
                        group.packageName =
                                pm.manifest.packageName;
                        group.nonLocalizedLabel = name;
                        return group;
                    }
                }
            }
            throw e;
        }
    }

    public List<android.content.pm
            .PermissionGroupInfo> getAllPermissionGroups(
            int flags) {
        List<android.content.pm.PermissionGroupInfo> out =
                new ArrayList<android.content.pm
                        .PermissionGroupInfo>(
                        pm.host.getAllPermissionGroups(flags));
        if (pm.manifest.archiveInfo != null
                && pm.manifest.archiveInfo.permissions != null) {
            for (android.content.pm.PermissionInfo info
                    : pm.manifest.archiveInfo.permissions) {
                if (info == null || info.group == null) {
                    continue;
                }
                boolean present = false;
                for (android.content.pm.PermissionGroupInfo one
                        : out) {
                    if (info.group.equals(one.name)) {
                        present = true;
                        break;
                    }
                }
                if (!present) {
                    android.content.pm.PermissionGroupInfo group =
                            new android.content.pm
                                    .PermissionGroupInfo();
                    group.name = info.group;
                    group.packageName = pm.manifest.packageName;
                    group.nonLocalizedLabel = info.group;
                    out.add(group);
                }
            }
        }
        return out;
    }

    public boolean isInstantApp() {
        return false;
    }

    public boolean isInstantApp(String packageName) {
        if (pm.isGuest(packageName) || pm.isHost(packageName)) {
            return false;
        }
        return pm.host.isInstantApp(packageName);
    }

    public int getInstantAppCookieMaxBytes() {
        return pm.host.getInstantAppCookieMaxBytes();
    }

    public byte[] getInstantAppCookie() {
        return new byte[0];
    }

    public void clearInstantAppCookie() {
        pm.logOnce("pm-instant-cookie",
                "Instant app cookie contido no preview");
    }

    public void updateInstantAppCookie(byte[] cookie) {
        pm.logOnce("pm-instant-cookie",
                "Instant app cookie contido no preview");
    }

    public String[] getSystemSharedLibraryNames() {
        return pm.host.getSystemSharedLibraryNames();
    }

    public List<android.content.pm.SharedLibraryInfo>
            getSharedLibraries(int flags) {
        return pm.host.getSharedLibraries(flags);
    }

    public android.content.pm.ChangedPackages
            getChangedPackages(int sequenceNumber) {
        android.content.pm.ChangedPackages changed =
                pm.host.getChangedPackages(sequenceNumber);
        if (changed == null
                || changed.getPackageNames() == null
                || !changed.getPackageNames().contains(
                        pm.context.hostPackageName())) {
            return changed;
        }
        List<String> names = new ArrayList<String>(
                changed.getPackageNames());
        names.remove(pm.context.hostPackageName());
        return new android.content.pm.ChangedPackages(
                changed.getSequenceNumber(), names);
    }

    public android.content.pm.FeatureInfo[]
            getSystemAvailableFeatures() {
        return pm.host.getSystemAvailableFeatures();
    }

    public boolean hasSystemFeature(String name) {
        return pm.host.hasSystemFeature(name);
    }

    public boolean hasSystemFeature(String name,
                                              int version) {
        return pm.host.hasSystemFeature(name, version);
    }

    public List<ResolveInfo> queryIntentActivityOptions(
            ComponentName caller, Intent[] specifics,
            Intent intent, int flags) {
        return pm.withoutHost(pm.host.queryIntentActivityOptions(
                caller, specifics, intent, flags));
    }

    public android.content.pm.InstrumentationInfo
            getInstrumentationInfo(ComponentName component,
                                   int flags)
            throws PackageManager.NameNotFoundException {
        if (pm.isHost(component)) {
            throw new PackageManager.NameNotFoundException(
                    component.flattenToString());
        }
        if (pm.isGuest(component)
                && pm.manifest.archiveInfo != null
                && pm.manifest.archiveInfo.instrumentation
                        != null) {
            for (android.content.pm.InstrumentationInfo info
                    : pm.manifest.archiveInfo.instrumentation) {
                if (info != null && component.getClassName()
                        .equals(info.name)) {
                    return info;
                }
            }
            throw new PackageManager.NameNotFoundException(
                    component.flattenToString());
        }
        return pm.host.getInstrumentationInfo(component, flags);
    }

    public List<android.content.pm
            .InstrumentationInfo> queryInstrumentation(
            String targetPackage, int flags) {
        if (pm.isHost(targetPackage)) {
            return new ArrayList<android.content.pm
                    .InstrumentationInfo>();
        }
        if (pm.isGuest(targetPackage)
                && pm.manifest.archiveInfo != null
                && pm.manifest.archiveInfo.instrumentation
                        != null) {
            List<android.content.pm.InstrumentationInfo> out =
                    new ArrayList<android.content.pm
                            .InstrumentationInfo>();
            for (android.content.pm.InstrumentationInfo info
                    : pm.manifest.archiveInfo.instrumentation) {
                if (info != null) out.add(info);
            }
            return out;
        }
        return pm.host.queryInstrumentation(targetPackage, flags);
    }

    public Drawable getDefaultActivityIcon() {
        return pm.host.getDefaultActivityIcon();
    }

    public Drawable getUserBadgedIcon(
            Drawable icon, android.os.UserHandle user) {
        return pm.host.getUserBadgedIcon(icon, user);
    }

    public Drawable getUserBadgedDrawableForDensity(
            Drawable drawable, android.os.UserHandle user,
            android.graphics.Rect badgeLocation,
            int badgeDensity) {
        return pm.host.getUserBadgedDrawableForDensity(drawable,
                user, badgeLocation, badgeDensity);
    }

    public CharSequence getUserBadgedLabel(
            CharSequence label, android.os.UserHandle user) {
        return pm.host.getUserBadgedLabel(label, user);
    }

    public List<PackageInfo> getPreferredPackages(
            int flags) {
        List<PackageInfo> out = new ArrayList<PackageInfo>();
        for (PackageInfo info
                : pm.host.getPreferredPackages(flags)) {
            if (info != null && !pm.isHost(info.packageName)) {
                out.add(info);
            }
        }
        return out;
    }

    public int getPreferredActivities(
            List<android.content.IntentFilter> outFilters,
            List<ComponentName> outActivities,
            String packageName) {
        if (pm.isHost(packageName)) return 0;
        int count = pm.host.getPreferredActivities(outFilters,
                outActivities, packageName);
        if (outActivities != null) {
            for (int i = outActivities.size() - 1; i >= 0; i--) {
                if (pm.isHost(outActivities.get(i))) {
                    outActivities.remove(i);
                    if (outFilters != null
                            && i < outFilters.size()) {
                        outFilters.remove(i);
                    }
                    count--;
                }
            }
        }
        return Math.max(0, count);
    }

    public boolean isSafeMode() {
        return pm.host.isSafeMode();
    }

    public android.content.pm.PackageInstaller
            getPackageInstaller() {
        Object stub = pm.context.containedPackageInstaller(
                pm.host.getPackageInstaller());
        return stub instanceof android.content.pm
                .PackageInstaller
                ? (android.content.pm.PackageInstaller) stub
                : pm.host.getPackageInstaller();
    }

    public List<PackageInfo> getInstalledPackages(
            PackageManager.PackageInfoFlags flags) {
        return getInstalledPackages((int) flags.getValue());
    }

    public List<ApplicationInfo>
            getInstalledApplications(
                    PackageManager.ApplicationInfoFlags flags) {
        return getInstalledApplications(
                (int) flags.getValue());
    }

    public List<android.content.pm.SharedLibraryInfo>
            getSharedLibraries(PackageManager.PackageInfoFlags flags) {
        return getSharedLibraries((int) flags.getValue());
    }
}
