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
 * Estado local do PackageManager do guest:
 * permissoes, assinaturas, uid e componentes
 * habilitados da sessao.
 */
final class SandboxPackageState {

    final SandboxPackageManager pm;

    SandboxPackageState(SandboxPackageManager pm) {
        this.pm = pm;
    }

    public int checkPermission(String permission,
                                         String packageName) {
        if (pm.isGuest(packageName)) {
            return pm.context.checkSelfPermission(permission);
        }
        if (pm.isHost(packageName)) return PackageManager.PERMISSION_DENIED;
        return pm.host.checkPermission(permission, packageName);
    }

    public boolean isPermissionRevokedByPolicy(
            String permission, String packageName) {
        if (pm.isGuest(packageName) || pm.isHost(packageName)) {
            return false;
        }
        return pm.host.isPermissionRevokedByPolicy(
                permission, packageName);
    }

    public boolean shouldShowRequestPermissionRationale(
            String permission) {
        // Nunca "negado pra sempre" no preview: ver
        // SandboxPermissions.shouldShowRationale.
        return pm.context != null
                && pm.context.permissions != null
                && pm.context.permissions
                        .shouldShowRationale(permission);
    }

    // ---- fluxo requestPermissions do guest ----
    // Activity.requestPermissions monta o intent pelo
    // PackageManager do guest
    // (buildRequestPermissionsIntent ->
    // getPermissionControllerPackageName, ocultos fora
    // do android.jar): sem implementar, a base do
    // framework lancava "Not implemented" e o preview
    // crashava antes da interceptacao do intent. O
    // controller do preview e a propria sessao: o
    // intent nasce apontando pro pacote do guest e
    // quem decide e a interceptacao
    // (SandboxPermissionRequests: desativado nega sem
    // dialog, ativado sem consentimento abre o dialog
    // da IDE, consentido concede), nunca o controller
    // real do sistema nem permissao da IDE.

    public String getPermissionControllerPackageName() {
        return pm.manifest.packageName;
    }

    public Intent buildRequestPermissionsIntent(
            String[] permissions) {
        Intent intent = new Intent(
                "android.content.pm.action"
                        + ".REQUEST_PERMISSIONS");
        intent.setPackage(pm.manifest.packageName);
        intent.putExtra("android.content.pm.extra"
                + ".REQUEST_PERMISSIONS_NAMES",
                permissions);
        return intent;
    }

    // Abstratos ocultos do mesmo fluxo (framework/
    // biblioteca chamando nao pode cair em
    // AbstractMethodError): estado contido da sessao,
    // mutacao nunca delega ao host (conceder/revogar
    // no sistema seria mexer na permissao da IDE).

    public boolean arePermissionsIndividuallyControlled() {
        return true;
    }

    public int getPermissionFlags(String permission,
            String packageName,
            android.os.UserHandle user) {
        return 0;
    }

    public void updatePermissionFlags(String permission,
            String packageName, int flagMask, int flagValues,
            android.os.UserHandle user) {
        pm.logOnce("pm-update-permission-flags|"
                + permission,
                "updatePermissionFlags contido no "
                        + "preview: " + permission);
    }

    public void grantRuntimePermission(String packageName,
            String permission,
            android.os.UserHandle user) {
        pm.logOnce("pm-grant-runtime|" + permission,
                "grantRuntimePermission contido no "
                        + "preview (consentimento e do "
                        + "dialog da IDE): " + permission);
    }

    public void revokeRuntimePermission(String packageName,
            String permission,
            android.os.UserHandle user) {
        pm.logOnce("pm-revoke-runtime|" + permission,
                "revokeRuntimePermission contido no "
                        + "preview: " + permission);
    }

    public int checkSignatures(String first,
                                         String second) {
        boolean firstGuest = pm.isGuest(first);
        boolean secondGuest = pm.isGuest(second);
        if (firstGuest && secondGuest) return PackageManager.SIGNATURE_MATCH;
        if (!firstGuest && !secondGuest) {
            return pm.host.checkSignatures(first, second);
        }
        // Guest x outro: compara assinatura de arquivo com a
        // do pacote instalado, se houver.
        try {
            Signature[] guest = pm.manifest.archiveInfo == null
                    ? null : pm.manifest.archiveInfo.signatures;
            String other = firstGuest ? second : first;
            PackageInfo otherInfo = pm.host.getPackageInfo(other,
                    PackageManager.GET_SIGNATURES);
            if (guest != null && guest.length > 0
                    && otherInfo.signatures != null
                    && otherInfo.signatures.length > 0) {
                return guest[0].equals(otherInfo.signatures[0])
                        ? PackageManager.SIGNATURE_MATCH : PackageManager.SIGNATURE_NO_MATCH;
            }
        } catch (Throwable ignored) {}
        return PackageManager.SIGNATURE_NO_MATCH;
    }

    public int checkSignatures(int firstUid,
                                         int secondUid) {
        int myUid = android.os.Process.myUid();
        if (firstUid == myUid && secondUid == myUid) {
            return PackageManager.SIGNATURE_MATCH;
        }
        return pm.host.checkSignatures(firstUid, secondUid);
    }

    public String getInstallerPackageName(
            String packageName) {
        // Preview nao esta instalado: sem instalador.
        if (pm.isGuest(packageName)) return null;
        return pm.host.getInstallerPackageName(packageName);
    }

    public void setInstallerPackageName(
            String targetPackage, String installerPackage) {
        pm.logOnce("pm-set-installer|" + targetPackage,
                "setInstallerPackageName contido no "
                        + "preview: " + targetPackage);
    }

    public int getPackageUid(String packageName,
                                       int flags)
            throws PackageManager.NameNotFoundException {
        // Uid real e o da IDE (mesmo processo): honesto.
        if (pm.isGuest(packageName)) {
            return android.os.Process.myUid();
        }
        if (pm.isHost(packageName)) {
            throw new PackageManager.NameNotFoundException(packageName);
        }
        return pm.host.getPackageUid(packageName, flags);
    }

    public int[] getPackageGids(String packageName)
            throws PackageManager.NameNotFoundException {
        if (pm.isGuest(packageName)) return new int[0];
        if (pm.isHost(packageName)) {
            throw new PackageManager.NameNotFoundException(packageName);
        }
        return pm.host.getPackageGids(packageName);
    }

    public int[] getPackageGids(String packageName,
                                          int flags)
            throws PackageManager.NameNotFoundException {
        if (pm.isGuest(packageName)) return new int[0];
        if (pm.isHost(packageName)) {
            throw new PackageManager.NameNotFoundException(packageName);
        }
        return pm.host.getPackageGids(packageName, flags);
    }

    public String[] getPackagesForUid(int uid) {
        if (uid == android.os.Process.myUid()) {
            return new String[]{pm.manifest.packageName};
        }
        return pm.host.getPackagesForUid(uid);
    }

    public String getNameForUid(int uid) {
        if (uid == android.os.Process.myUid()) {
            return pm.manifest.packageName;
        }
        return pm.host.getNameForUid(uid);
    }

    // ---- estado local / contido ----

    public void setComponentEnabledSetting(
            ComponentName component, int newState, int flags) {
        if (pm.isGuest(component)) {
            pm.info.componentEnabled.put(component.flattenToString(),
                    newState);
            return;
        }
        pm.logOnce("pm-set-component|" + component,
                "setComponentEnabledSetting contido no "
                        + "preview: " + component);
    }

    public int getComponentEnabledSetting(
            ComponentName component) {
        if (pm.isGuest(component)) {
            Integer state = pm.info.componentEnabled.get(
                    component.flattenToString());
            return state == null
                    ? PackageManager.COMPONENT_ENABLED_STATE_DEFAULT : state;
        }
        if (pm.isHost(component)) {
            throw new IllegalArgumentException(
                    "Unknown component: " + component);
        }
        return pm.host.getComponentEnabledSetting(component);
    }

    public void setApplicationEnabledSetting(
            String packageName, int newState, int flags) {
        if (pm.isGuest(packageName)) {
            pm.applicationEnabled = newState;
            return;
        }
        pm.logOnce("pm-set-app-enabled|" + packageName,
                "setApplicationEnabledSetting contido no "
                        + "preview: " + packageName);
    }

    public int getApplicationEnabledSetting(
            String packageName) {
        if (pm.isGuest(packageName)) return pm.applicationEnabled;
        if (pm.isHost(packageName)) {
            throw new IllegalArgumentException(
                    "Unknown package: " + packageName);
        }
        return pm.host.getApplicationEnabledSetting(packageName);
    }

    public boolean canRequestPackageInstalls() {
        return pm.context.checkSelfPermission(
                "android.permission.REQUEST_INSTALL_PACKAGES")
                == PackageManager.PERMISSION_GRANTED;
    }

    public boolean addPermission(
            android.content.pm.PermissionInfo info) {
        pm.logOnce("pm-add-permission",
                "addPermission contido no preview: "
                        + (info == null ? null : info.name));
        return false;
    }

    public boolean addPermissionAsync(
            android.content.pm.PermissionInfo info) {
        return false;
    }

    public void removePermission(String name) {
        pm.logOnce("pm-remove-permission|" + name,
                "removePermission contido no preview: "
                        + name);
    }

    public void verifyPendingInstall(int id, int code) {
    }

    public void extendVerificationTimeout(int id,
                                                    int code,
                                                    long timeout) {
    }

    public void addPackageToPreferred(String packageName) {
    }

    public void removePackageFromPreferred(
            String packageName) {
    }

    public void addPreferredActivity(
            android.content.IntentFilter filter, int match,
            ComponentName[] set, ComponentName activity) {
    }

    public void clearPackagePreferredActivities(
            String packageName) {
    }

    public void setApplicationCategoryHint(
            String packageName, int categoryHint) {
    }

    public int getPackageUid(String packageName,
                                       PackageManager.PackageInfoFlags flags)
            throws PackageManager.NameNotFoundException {
        return getPackageUid(packageName,
                (int) flags.getValue());
    }

    public int[] getPackageGids(String packageName,
                                          PackageManager.PackageInfoFlags flags)
            throws PackageManager.NameNotFoundException {
        return getPackageGids(packageName,
                (int) flags.getValue());
    }
}
