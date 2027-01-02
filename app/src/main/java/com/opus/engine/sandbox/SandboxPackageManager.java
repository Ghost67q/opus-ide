package com.opus.engine.sandbox;

import com.opus.engine.EngineTexts;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageItemInfo;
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
 * PackageManager do guest: delega ao host para o resto do
 * aparelho, mas responde pelo guest a partir do PackageInfo
 * de arquivo (o APK de preview nao esta instalado; sem isto,
 * getPackageInfo(guest) lancava NameNotFound e biblioteca
 * real quebrava). Label/icone/tema saem dos Resources do
 * guest, nunca dos da IDE. Mutacoes no sistema (instalar,
 * preferred, permissao nova) ficam contidas.
 */
public final class SandboxPackageManager extends PackageManager {

    final SandboxPackageState state = new SandboxPackageState(this);

    final SandboxPackageInfo info = new SandboxPackageInfo(this);
    final SandboxPackageResolve resolve = new SandboxPackageResolve(this);
    final SandboxPackageLabels labels = new SandboxPackageLabels(this);
    final SandboxPackageDelegation delegation = new SandboxPackageDelegation(this);

    final PackageManager host;
    final SandboxContext context;
    final SandboxManifest manifest;
    int applicationEnabled =
            COMPONENT_ENABLED_STATE_DEFAULT;

    public SandboxPackageManager(PackageManager host,
                                 SandboxContext context,
                                 SandboxManifest manifest) {
        this.host = host;
        this.context = context;
        this.manifest = manifest;
    }

    boolean isGuest(String packageName) { return info.isGuest(packageName); }

    boolean isGuest(ComponentName component) { return info.isGuest(component); }

    boolean isHost(String packageName) { return info.isHost(packageName); }

    boolean isHost(ComponentName component) { return info.isHost(component); }

    void logOnce(String key, String line) { info.logOnce(key, line); }

    List<ResolveInfo> withoutHost(
    List<ResolveInfo> found) { return info.withoutHost(found); }

    boolean componentEnabled(String className,
    boolean archiveEnabled) { return info.componentEnabled(className, archiveEnabled); }

    boolean applicationEnabledNow() { return info.applicationEnabledNow(); }

    ApplicationInfo guestApplicationInfo() { return info.guestApplicationInfo(); }

    /** Copia do PackageInfo de arquivo (guest nao corrompe). */
    PackageInfo guestPackageInfo(int flags) {
        PackageInfo archive = manifest.archiveInfo;
        PackageInfo out = new PackageInfo();
        if (archive != null) {
            out.packageName = archive.packageName;
            out.versionCode = archive.versionCode;
            out.versionName = archive.versionName;
            out.setLongVersionCode(archive.getLongVersionCode());
            // Arquivo traz 0/0; app instalado tem tempos
            // reais e biblioteca le isso p/ "recem
            // instalado/atualizado". APK de preview: mtime
            // do arquivo e a aproximacao honesta.
            long apkTime = apkTime();
            out.firstInstallTime = archive.firstInstallTime != 0
                    ? archive.firstInstallTime : apkTime;
            out.lastUpdateTime = archive.lastUpdateTime != 0
                    ? archive.lastUpdateTime : apkTime;
            out.installLocation = archive.installLocation;
            out.sharedUserId = archive.sharedUserId;
            out.sharedUserLabel = archive.sharedUserLabel;
            out.baseRevisionCode = archive.baseRevisionCode;
            out.splitNames = archive.splitNames;
            out.splitRevisionCodes = archive.splitRevisionCodes;
            out.reqFeatures = archive.reqFeatures;
            out.configPreferences = archive.configPreferences;
            out.gids = archive.gids;
            if ((flags & GET_ACTIVITIES) != 0
                    && archive.activities != null) {
                out.activities =
                        new ActivityInfo[archive.activities.length];
                for (int i = 0; i < archive.activities.length; i++) {
                    out.activities[i] = info.copyActivity(
                            archive.activities[i]);
                }
            }
            if ((flags & GET_RECEIVERS) != 0
                    && archive.receivers != null) {
                out.receivers =
                        new ActivityInfo[archive.receivers.length];
                for (int i = 0; i < archive.receivers.length; i++) {
                    out.receivers[i] = info.copyActivity(
                            archive.receivers[i]);
                }
            }
            if ((flags & GET_SERVICES) != 0
                    && archive.services != null) {
                out.services =
                        new ServiceInfo[archive.services.length];
                for (int i = 0; i < archive.services.length; i++) {
                    out.services[i] = archive.services[i] == null
                            ? null : new ServiceInfo(
                                    archive.services[i]);
                    if (out.services[i] != null) {
                        out.services[i].applicationInfo =
                                guestApplicationInfo();
                    }
                }
            }
            if ((flags & GET_PROVIDERS) != 0
                    && archive.providers != null) {
                out.providers =
                        new ProviderInfo[archive.providers.length];
                for (int i = 0; i < archive.providers.length; i++) {
                    out.providers[i] = archive.providers[i] == null
                            ? null : new ProviderInfo(
                                    archive.providers[i]);
                    if (out.providers[i] != null) {
                        out.providers[i].applicationInfo =
                                guestApplicationInfo();
                    }
                }
            }
            if ((flags & GET_PERMISSIONS) != 0) {
                out.requestedPermissions =
                        archive.requestedPermissions;
                out.requestedPermissionsFlags =
                        requestedFlags(
                                archive.requestedPermissions);
                out.permissions = archive.permissions;
            }
            if ((flags & GET_SIGNATURES) != 0
                    || (flags & GET_SIGNING_CERTIFICATES) != 0) {
                out.signatures = archive.signatures;
                out.signingInfo = archive.signingInfo;
            }
            if ((flags & GET_INSTRUMENTATION) != 0) {
                out.instrumentation = archive.instrumentation;
            }
            if ((flags & GET_CONFIGURATIONS) != 0) {
                out.reqFeatures = archive.reqFeatures;
                out.configPreferences = archive.configPreferences;
            }
        } else {
            out.packageName = manifest.packageName;
            out.versionName = manifest.versionName;
            out.versionCode = (int) manifest.versionCode;
            out.setLongVersionCode(manifest.versionCode);
            if ((flags & GET_PERMISSIONS) != 0) {
                out.requestedPermissions = manifest.permissions
                        .toArray(new String[0]);
                out.requestedPermissionsFlags =
                        requestedFlags(out.requestedPermissions);
            }
            long apkTime = apkTime();
            out.firstInstallTime = apkTime;
            out.lastUpdateTime = apkTime;
        }
        if ((flags & GET_SIGNATURES) != 0
                || (flags & GET_SIGNING_CERTIFICATES) != 0) {
            if (out.signatures == null
                    && out.signingInfo == null) {
                logOnce("pm-no-signature",
                        "Assinatura do guest nao lida do "
                                + "APK: getPackageInfo volta "
                                + "sem assinatura");
            }
        }
        out.applicationInfo = guestApplicationInfo();
        return out;
    }

    long apkTime() { return info.apkTime(); }

    int[] requestedFlags(String[] requested) { return info.requestedFlags(requested); }

    ActivityInfo copyActivity(ActivityInfo activity) { return info.copyActivity(activity); }

    @Override public PackageInfo getPackageInfo(String packageName,
    int flags)
    throws NameNotFoundException { return info.getPackageInfo(packageName, flags); }

    void noteVisibility(String packageName) { info.noteVisibility(packageName); }

    @Override public PackageInfo getPackageInfo(
    VersionedPackage versionedPackage, int flags)
    throws NameNotFoundException { return info.getPackageInfo(versionedPackage, flags); }

    @Override public ApplicationInfo getApplicationInfo(
    String packageName, int flags)
    throws NameNotFoundException { return info.getApplicationInfo(packageName, flags); }

    @Override public ActivityInfo getActivityInfo(
    ComponentName component, int flags)
    throws NameNotFoundException { return info.getActivityInfo(component, flags); }

    @Override public ActivityInfo getReceiverInfo(
    ComponentName component, int flags)
    throws NameNotFoundException { return info.getReceiverInfo(component, flags); }

    @Override public ServiceInfo getServiceInfo(
    ComponentName component, int flags)
    throws NameNotFoundException { return info.getServiceInfo(component, flags); }

    @Override public ProviderInfo getProviderInfo(
    ComponentName component, int flags)
    throws NameNotFoundException { return info.getProviderInfo(component, flags); }

    @Override public ProviderInfo resolveContentProvider(
    String name, int flags) { return info.resolveContentProvider(name, flags); }

    @Override public List<ProviderInfo> queryContentProviders(
    String processName, int uid, int flags) { return info.queryContentProviders(processName, uid, flags); }

    @Override public Intent getLaunchIntentForPackage(
    String packageName) { return info.getLaunchIntentForPackage(packageName); }

    @Override public Intent getLeanbackLaunchIntentForPackage(
    String packageName) { return info.getLeanbackLaunchIntentForPackage(packageName); }

    ResolveInfo resolveOf(ActivityInfo info) { return resolve.resolveOf(info); }

    List<ResolveInfo> guestActivities(Intent intent) { return resolve.guestActivities(intent); }

    List<ResolveInfo> guestActivities(Intent intent,
    int flags) { return resolve.guestActivities(intent, flags); }

    List<ResolveInfo> guestKnownMatches(Intent intent) { return resolve.guestKnownMatches(intent); }

    boolean matchesFilter(Intent intent,
    List<String> actions, List<String> categories,
    List<String> schemes, String className) { return resolve.matchesFilter(intent, actions, categories, schemes, className); }

    boolean intentTargetsGuest(Intent intent) { return resolve.intentTargetsGuest(intent); }

    @Override public List<ResolveInfo> queryIntentActivities(
    Intent intent, int flags) { return resolve.queryIntentActivities(intent, flags); }

    @Override public ResolveInfo resolveActivity(Intent intent,
    int flags) { return resolve.resolveActivity(intent, flags); }

    @Override public List<ResolveInfo> queryBroadcastReceivers(
    Intent intent, int flags) { return resolve.queryBroadcastReceivers(intent, flags); }

    @Override public List<ResolveInfo> queryIntentServices(
    Intent intent, int flags) { return resolve.queryIntentServices(intent, flags); }

    @Override public ResolveInfo resolveService(Intent intent,
    int flags) { return resolve.resolveService(intent, flags); }

    @Override public List<ResolveInfo> queryIntentContentProviders(
    Intent intent, int flags) { return resolve.queryIntentContentProviders(intent, flags); }

    @Override public int checkPermission(String permission,
    String packageName) { return state.checkPermission(permission, packageName); }

    @Override public boolean isPermissionRevokedByPolicy(
    String permission, String packageName) { return state.isPermissionRevokedByPolicy(permission, packageName); }

    public boolean shouldShowRequestPermissionRationale(
    String permission) { return state.shouldShowRequestPermissionRationale(permission); }

    // Ocultos do fluxo requestPermissions (fora do
    // android.jar, sem @Override de proposito, como
    // loadItemIcon): sem eles Activity.requestPermissions
    // crashava no guest antes da interceptacao.
    public String getPermissionControllerPackageName() { return state.getPermissionControllerPackageName(); }

    public Intent buildRequestPermissionsIntent(
    String[] permissions) { return state.buildRequestPermissionsIntent(permissions); }

    public boolean arePermissionsIndividuallyControlled() { return state.arePermissionsIndividuallyControlled(); }

    public int getPermissionFlags(String permission,
    String packageName,
    android.os.UserHandle user) { return state.getPermissionFlags(permission, packageName, user); }

    public void updatePermissionFlags(String permission,
    String packageName, int flagMask, int flagValues,
    android.os.UserHandle user) { state.updatePermissionFlags(permission, packageName, flagMask, flagValues, user); }

    public void grantRuntimePermission(String packageName,
    String permission,
    android.os.UserHandle user) { state.grantRuntimePermission(packageName, permission, user); }

    public void revokeRuntimePermission(String packageName,
    String permission,
    android.os.UserHandle user) { state.revokeRuntimePermission(packageName, permission, user); }

    @Override public int checkSignatures(String first,
    String second) { return state.checkSignatures(first, second); }

    @Override public int checkSignatures(int firstUid,
    int secondUid) { return state.checkSignatures(firstUid, secondUid); }

    @Override public String getInstallerPackageName(
    String packageName) { return state.getInstallerPackageName(packageName); }

    @Override public void setInstallerPackageName(
    String targetPackage, String installerPackage) { state.setInstallerPackageName(targetPackage, installerPackage); }

    @Override public int getPackageUid(String packageName,
    int flags)
    throws NameNotFoundException { return state.getPackageUid(packageName, flags); }

    @Override public int[] getPackageGids(String packageName)
    throws NameNotFoundException { return state.getPackageGids(packageName); }

    @Override public int[] getPackageGids(String packageName,
    int flags)
    throws NameNotFoundException { return state.getPackageGids(packageName, flags); }

    @Override public String[] getPackagesForUid(int uid) { return state.getPackagesForUid(uid); }

    @Override public String getNameForUid(int uid) { return state.getNameForUid(uid); }

    @Override public List<PackageInfo> getInstalledPackages(
    int flags) { return delegation.getInstalledPackages(flags); }

    @Override public List<ApplicationInfo> getInstalledApplications(
    int flags) { return delegation.getInstalledApplications(flags); }

    CharSequence guestLabel(int labelRes,
    CharSequence nonLocalized) { return labels.guestLabel(labelRes, nonLocalized); }

    Drawable guestDrawable(int resId) { return labels.guestDrawable(resId); }

    @Override public CharSequence getApplicationLabel(
    ApplicationInfo info) { return labels.getApplicationLabel(info); }

    @Override public Drawable getApplicationIcon(
    ApplicationInfo info) { return labels.getApplicationIcon(info); }

    @Override public Drawable getApplicationIcon(String packageName)
    throws NameNotFoundException { return labels.getApplicationIcon(packageName); }

    @Override public Drawable getApplicationBanner(
    ApplicationInfo info) { return labels.getApplicationBanner(info); }

    @Override public Drawable getApplicationBanner(
    String packageName) throws NameNotFoundException { return labels.getApplicationBanner(packageName); }

    @Override public Drawable getApplicationLogo(
    ApplicationInfo info) { return labels.getApplicationLogo(info); }

    @Override public Drawable getApplicationLogo(String packageName)
    throws NameNotFoundException { return labels.getApplicationLogo(packageName); }

    @Override public Drawable getActivityIcon(ComponentName component)
    throws NameNotFoundException { return labels.getActivityIcon(component); }

    @Override public Drawable getActivityIcon(Intent intent)
    throws NameNotFoundException { return labels.getActivityIcon(intent); }

    @Override public Drawable getActivityBanner(
    ComponentName component) throws NameNotFoundException { return labels.getActivityBanner(component); }

    @Override public Drawable getActivityBanner(Intent intent)
    throws NameNotFoundException { return labels.getActivityBanner(intent); }

    @Override public Drawable getActivityLogo(ComponentName component)
    throws NameNotFoundException { return labels.getActivityLogo(component); }

    @Override public Drawable getActivityLogo(Intent intent)
    throws NameNotFoundException { return labels.getActivityLogo(intent); }

    // loadItemIcon/loadUnbadgedItemIcon sao abstratos
    // ocultos do framework (fora do android.jar): sem
    // implementar, ResolveInfo.loadIcon do menu de
    // selecao do Chromium estourava AbstractMethodError
    // e fechava o preview. Sem @Override de proposito.
    public Drawable loadItemIcon(PackageItemInfo item,
    ApplicationInfo appInfo) { return labels.loadItemIcon(item, appInfo); }

    public Drawable loadUnbadgedItemIcon(
    PackageItemInfo item,
    ApplicationInfo appInfo) { return labels.loadItemIcon(item, appInfo); }

    public Drawable loadItemLogo(PackageItemInfo item,
    ApplicationInfo appInfo) { return labels.loadItemLogo(item, appInfo); }

    public Drawable loadItemBanner(PackageItemInfo item,
    ApplicationInfo appInfo) { return labels.loadItemBanner(item, appInfo); }

    @Override public Drawable getDrawable(String packageName,
    int resid,
    ApplicationInfo info) { return labels.getDrawable(packageName, resid, info); }

    @Override public CharSequence getText(String packageName,
    int resid,
    ApplicationInfo info) { return labels.getText(packageName, resid, info); }

    @Override public XmlResourceParser getXml(String packageName,
    int resid,
    ApplicationInfo info) { return labels.getXml(packageName, resid, info); }

    @Override public Resources getResourcesForActivity(
    ComponentName component) throws NameNotFoundException { return labels.getResourcesForActivity(component); }

    @Override public Resources getResourcesForApplication(
    ApplicationInfo info) throws NameNotFoundException { return labels.getResourcesForApplication(info); }

    @Override public Resources getResourcesForApplication(
    String packageName) throws NameNotFoundException { return labels.getResourcesForApplication(packageName); }

    @Override public void setComponentEnabledSetting(
    ComponentName component, int newState, int flags) { state.setComponentEnabledSetting(component, newState, flags); }

    @Override public int getComponentEnabledSetting(
    ComponentName component) { return state.getComponentEnabledSetting(component); }

    @Override public void setApplicationEnabledSetting(
    String packageName, int newState, int flags) { state.setApplicationEnabledSetting(packageName, newState, flags); }

    @Override public int getApplicationEnabledSetting(
    String packageName) { return state.getApplicationEnabledSetting(packageName); }

    @Override public boolean canRequestPackageInstalls() { return state.canRequestPackageInstalls(); }

    @Override public boolean addPermission(
    android.content.pm.PermissionInfo info) { return state.addPermission(info); }

    @Override public boolean addPermissionAsync(
    android.content.pm.PermissionInfo info) { return state.addPermissionAsync(info); }

    @Override public void removePermission(String name) { state.removePermission(name); }

    @Override public void verifyPendingInstall(int id, int code) { state.verifyPendingInstall(id, code); }

    @Override public void extendVerificationTimeout(int id,
    int code,
    long timeout) { state.extendVerificationTimeout(id, code, timeout); }

    @Override public void addPackageToPreferred(String packageName) { state.addPackageToPreferred(packageName); }

    @Override public void removePackageFromPreferred(
    String packageName) { state.removePackageFromPreferred(packageName); }

    @Override public void addPreferredActivity(
    android.content.IntentFilter filter, int match,
    ComponentName[] set, ComponentName activity) { state.addPreferredActivity(filter, match, set, activity); }

    @Override public void clearPackagePreferredActivities(
    String packageName) { state.clearPackagePreferredActivities(packageName); }

    @Override public void setApplicationCategoryHint(
    String packageName, int categoryHint) { state.setApplicationCategoryHint(packageName, categoryHint); }

    @Override public String[] currentToCanonicalPackageNames(
    String[] names) { return delegation.currentToCanonicalPackageNames(names); }

    @Override public String[] canonicalToCurrentPackageNames(
    String[] names) { return delegation.canonicalToCurrentPackageNames(names); }

    String[] canonicalNames(String[] names,
    boolean current) { return delegation.canonicalNames(names, current); }

    @Override public android.content.pm.PermissionInfo
    getPermissionInfo(String name, int flags)
    throws NameNotFoundException { return delegation.getPermissionInfo(name, flags); }

    @Override public List<android.content.pm.PermissionInfo>
    queryPermissionsByGroup(String group, int flags)
    throws NameNotFoundException { return delegation.queryPermissionsByGroup(group, flags); }

    @Override public android.content.pm.PermissionGroupInfo
    getPermissionGroupInfo(String name, int flags)
    throws NameNotFoundException { return delegation.getPermissionGroupInfo(name, flags); }

    @Override public List<android.content.pm
    .PermissionGroupInfo> getAllPermissionGroups(
    int flags) { return delegation.getAllPermissionGroups(flags); }

    @Override public List<PackageInfo>
            getPackagesHoldingPermissions(String[] permissions,
                                          int flags) {
        List<PackageInfo> out = new ArrayList<PackageInfo>();
        for (PackageInfo info : host
                .getPackagesHoldingPermissions(permissions,
                        flags)) {
            if (info != null && !isHost(info.packageName)) {
                out.add(info);
            }
        }
        if (permissions != null) {
            for (String permission : permissions) {
                if (permission != null
                        && context.checkSelfPermission(
                                permission)
                                == PERMISSION_GRANTED) {
                    out.add(guestPackageInfo(flags));
                    break;
                }
            }
        }
        return out;
    }

    @Override public boolean isInstantApp() { return delegation.isInstantApp(); }

    @Override public boolean isInstantApp(String packageName) { return delegation.isInstantApp(packageName); }

    @Override public int getInstantAppCookieMaxBytes() { return delegation.getInstantAppCookieMaxBytes(); }

    @Override public byte[] getInstantAppCookie() { return delegation.getInstantAppCookie(); }

    @Override public void clearInstantAppCookie() { delegation.clearInstantAppCookie(); }

    @Override public void updateInstantAppCookie(byte[] cookie) { delegation.updateInstantAppCookie(cookie); }

    @Override public String[] getSystemSharedLibraryNames() { return delegation.getSystemSharedLibraryNames(); }

    @Override public List<android.content.pm.SharedLibraryInfo>
    getSharedLibraries(int flags) { return delegation.getSharedLibraries(flags); }

    @Override public android.content.pm.ChangedPackages
    getChangedPackages(int sequenceNumber) { return delegation.getChangedPackages(sequenceNumber); }

    @Override public android.content.pm.FeatureInfo[]
    getSystemAvailableFeatures() { return delegation.getSystemAvailableFeatures(); }

    @Override public boolean hasSystemFeature(String name) { return delegation.hasSystemFeature(name); }

    @Override public boolean hasSystemFeature(String name,
    int version) { return delegation.hasSystemFeature(name, version); }

    @Override public List<ResolveInfo> queryIntentActivityOptions(
    ComponentName caller, Intent[] specifics,
    Intent intent, int flags) { return delegation.queryIntentActivityOptions(caller, specifics, intent, flags); }

    @Override public android.content.pm.InstrumentationInfo
    getInstrumentationInfo(ComponentName component,
    int flags)
    throws NameNotFoundException { return delegation.getInstrumentationInfo(component, flags); }

    @Override public List<android.content.pm
    .InstrumentationInfo> queryInstrumentation(
    String targetPackage, int flags) { return delegation.queryInstrumentation(targetPackage, flags); }

    @Override public Drawable getDefaultActivityIcon() { return delegation.getDefaultActivityIcon(); }

    @Override public Drawable getUserBadgedIcon(
    Drawable icon, android.os.UserHandle user) { return delegation.getUserBadgedIcon(icon, user); }

    @Override public Drawable getUserBadgedDrawableForDensity(
    Drawable drawable, android.os.UserHandle user,
    android.graphics.Rect badgeLocation,
    int badgeDensity) { return delegation.getUserBadgedDrawableForDensity(drawable, user, badgeLocation, badgeDensity); }

    @Override public CharSequence getUserBadgedLabel(
    CharSequence label, android.os.UserHandle user) { return delegation.getUserBadgedLabel(label, user); }

    @Override public List<PackageInfo> getPreferredPackages(
    int flags) { return delegation.getPreferredPackages(flags); }

    @Override public int getPreferredActivities(
    List<android.content.IntentFilter> outFilters,
    List<ComponentName> outActivities,
    String packageName) { return delegation.getPreferredActivities(outFilters, outActivities, packageName); }

    @Override public boolean isSafeMode() { return delegation.isSafeMode(); }

    @Override public android.content.pm.PackageInstaller
    getPackageInstaller() { return delegation.getPackageInstaller(); }

    @Override public PackageInfo getPackageInfo(
    String packageName, PackageInfoFlags flags)
    throws NameNotFoundException { return info.getPackageInfo(packageName, flags); }

    @Override public PackageInfo getPackageInfo(
    VersionedPackage versionedPackage,
    PackageInfoFlags flags)
    throws NameNotFoundException { return info.getPackageInfo(versionedPackage, flags); }

    @Override public ApplicationInfo getApplicationInfo(
    String packageName, ApplicationInfoFlags flags)
    throws NameNotFoundException { return info.getApplicationInfo(packageName, flags); }

    @Override public ActivityInfo getActivityInfo(
    ComponentName component, PackageManager.ComponentInfoFlags flags)
    throws NameNotFoundException { return info.getActivityInfo(component, flags); }

    @Override public ActivityInfo getReceiverInfo(
    ComponentName component, PackageManager.ComponentInfoFlags flags)
    throws NameNotFoundException { return info.getReceiverInfo(component, flags); }

    @Override public ServiceInfo getServiceInfo(
    ComponentName component, PackageManager.ComponentInfoFlags flags)
    throws NameNotFoundException { return info.getServiceInfo(component, flags); }

    @Override public ProviderInfo getProviderInfo(
    ComponentName component, PackageManager.ComponentInfoFlags flags)
    throws NameNotFoundException { return info.getProviderInfo(component, flags); }

    @Override public List<PackageInfo> getInstalledPackages(
    PackageInfoFlags flags) { return delegation.getInstalledPackages(flags); }

    @Override public List<ApplicationInfo>
    getInstalledApplications(
    ApplicationInfoFlags flags) { return delegation.getInstalledApplications(flags); }

    @Override public ResolveInfo resolveActivity(
    Intent intent, PackageManager.ResolveInfoFlags flags) { return resolve.resolveActivity(intent, flags); }

    @Override public List<ResolveInfo> queryIntentActivities(
    Intent intent, PackageManager.ResolveInfoFlags flags) { return resolve.queryIntentActivities(intent, flags); }

    @Override public List<ResolveInfo> queryBroadcastReceivers(
    Intent intent, PackageManager.ResolveInfoFlags flags) { return resolve.queryBroadcastReceivers(intent, flags); }

    @Override public ResolveInfo resolveService(
    Intent intent, PackageManager.ResolveInfoFlags flags) { return resolve.resolveService(intent, flags); }

    @Override public List<ResolveInfo> queryIntentServices(
    Intent intent, PackageManager.ResolveInfoFlags flags) { return resolve.queryIntentServices(intent, flags); }

    @Override public List<ResolveInfo>
    queryIntentContentProviders(
    Intent intent, PackageManager.ResolveInfoFlags flags) { return resolve.queryIntentContentProviders(intent, flags); }

    @Override public ProviderInfo resolveContentProvider(
    String name, PackageManager.ComponentInfoFlags flags) { return info.resolveContentProvider(name, flags); }

    @Override public List<ProviderInfo> queryContentProviders(
    String processName, int uid,
    PackageManager.ComponentInfoFlags flags) { return info.queryContentProviders(processName, uid, flags); }

    @Override public int getPackageUid(String packageName,
    PackageInfoFlags flags)
    throws NameNotFoundException { return state.getPackageUid(packageName, flags); }

    @Override public int[] getPackageGids(String packageName,
    PackageInfoFlags flags)
    throws NameNotFoundException { return state.getPackageGids(packageName, flags); }

    @Override public List<PackageInfo>
            getPackagesHoldingPermissions(
                    String[] permissions,
                    PackageInfoFlags flags) {
        return getPackagesHoldingPermissions(permissions,
                (int) flags.getValue());
    }

    @Override public List<android.content.pm.SharedLibraryInfo>
    getSharedLibraries(PackageInfoFlags flags) { return delegation.getSharedLibraries(flags); }
}
