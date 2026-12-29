package com.opus.engine.sandbox;

import com.opus.engine.EngineTexts;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.AssetManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.UserHandle;
import android.util.AttributeSet;
import android.view.Display;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Permissoes do guest pelo toggle do Ambiente
 * virtual: negado responde como sem permissao,
 * sem tocar na permissao real da IDE.
 */
final class SandboxContextPermissions {

    final SandboxContext ctx;

    SandboxContextPermissions(SandboxContext ctx) {
        this.ctx = ctx;
    }

    // ---------- permissões: toggle do usuário ----------

    public int checkPermission(String permission, int pid, int uid) {
        if (permission == null) {
            return PackageManager.PERMISSION_DENIED;
        }
        // INTERNET manda o toggle de rede, nunca a regra de
        // permissao normal de biblioteca abaixo: biblioteca
        // que declara INTERNET no manifest mesclado nao pode
        // reabrir a rede com o toggle desligado (socket do
        // guest sai pelo processo da IDE, que tem INTERNET
        // real). SandboxPermissions ja sincroniza os dois
        // toggles; aqui e a trava final.
        if ("android.permission.INTERNET".equals(permission)) {
            if (ctx.permissions.networkAllowed()) {
                return PackageManager.PERMISSION_GRANTED;
            }
            ctx.logContainedOnce("perm-denied|INTERNET",
                    EngineTexts.t("s_tx_eng_108", "INTERNET negada pelo toggle de rede"));
            return PackageManager.PERMISSION_DENIED;
        }
        if (ctx.permissions.isGranted(permission)) {
            return PackageManager.PERMISSION_GRANTED;
        }
        // Permissao definida pelo proprio guest (normal ou
        // assinatura): app instalado a tem concedida; o PM
        // do host nem conhece a definicao.
        android.content.pm.PermissionInfo own =
                ctx.ownPermissionInfo(permission);
        if (own != null) {
            int base = own.protectionLevel
                    & android.content.pm.PermissionInfo
                            .PROTECTION_MASK_BASE;
            if (base == android.content.pm.PermissionInfo
                            .PROTECTION_NORMAL
                    || base == android.content.pm.PermissionInfo
                            .PROTECTION_SIGNATURE) {
                return PackageManager.PERMISSION_GRANTED;
            }
        }
        // Permissao normal que so existe no manifest
        // mesclado (biblioteca): nao tem toggle na tela
        // (toggle lista o manifest fonte) e no aparelho
        // normal e concedida na instalacao, sem revogar.
        // Negar aqui fazia biblioteca concluir "sem
        // WAKE_LOCK/FOREGROUND_SERVICE/rede" mesmo com
        // todos os toggles ligados. Normal declarada na
        // fonte continua mandando o toggle do usuario.
        SandboxManifest manifest = ctx.shared.manifest;
        if (manifest != null
                && !manifest.permissions.contains(permission)
                && declaredInArchive(permission)
                && protectionBase(permission)
                        == android.content.pm.PermissionInfo
                                .PROTECTION_NORMAL) {
            ctx.logContainedOnce("perm-normal|" + permission,
                    "Permissao normal de biblioteca "
                            + "concedida como na instalacao "
                            + "(sem toggle na tela): "
                            + permission);
            return PackageManager.PERMISSION_GRANTED;
        }
        if (manifest != null
                && (manifest.permissions.contains(permission)
                || declaredInArchive(permission))) {
            ctx.logContainedOnce("perm-denied|" + permission,
                    EngineTexts.t("s_tx_eng_109", "Permissao negada pelo toggle: {0}", permission));
        }
        return PackageManager.PERMISSION_DENIED;
    }

    boolean declaredInArchive(String permission) {
        SandboxManifest manifest = ctx.shared.manifest;
        String[] declared = manifest == null ? null
                : manifest.archiveInfo != null
                        ? manifest.archiveInfo
                                .requestedPermissions
                        : manifest.requestedPermissions;
        if (declared == null) return false;
        for (String one : declared) {
            if (permission.equals(one)) return true;
        }
        return false;
    }

    /** PROTECTION_* base da permissao, -1 se desconhecida. */
    int protectionBase(String permission) {
        synchronized (ctx.shared.protectionCache) {
            Integer cached =
                    ctx.shared.protectionCache.get(permission);
            if (cached != null) return cached;
        }
        int base = -1;
        try {
            android.content.pm.PermissionInfo info = ctx.hostBase()
                    .getPackageManager()
                    .getPermissionInfo(permission, 0);
            base = info.protectionLevel
                    & android.content.pm.PermissionInfo
                            .PROTECTION_MASK_BASE;
        } catch (Throwable ignored) {}
        synchronized (ctx.shared.protectionCache) {
            ctx.shared.protectionCache.put(permission, base);
        }
        return base;
    }

    public int checkSelfPermission(String permission) {
        return checkPermission(permission, 0, 0);
    }

    public int checkCallingOrSelfPermission(String permission) {
        return checkPermission(permission, 0, 0);
    }

    public int checkCallingPermission(String permission) {
        return checkPermission(permission, 0, 0);
    }

    public void enforcePermission(String permission, int pid,
                                  int uid, String message) {
        if (checkPermission(permission, pid, uid)
                != PackageManager.PERMISSION_GRANTED) {
            throw new SecurityException(message == null
                    ? "Permission Denial: " + permission
                    : message);
        }
    }

    public void enforceCallingPermission(String permission,
                                         String message) {
        enforcePermission(permission, 0, 0, message);
    }

    public void enforceCallingOrSelfPermission(String permission,
                                               String message) {
        enforcePermission(permission, 0, 0, message);
    }

    // getString/getText/getColor/getDrawable/
    // obtainStyledAttributes sao final no Context e usam
    // getResources()/getTheme() virtuais: ja resolvem no
    // guest, nada a corrigir aqui.

    // URI permission: host responderia pela IDE (uid e
    // grants dela). Authority do guest e do proprio app;
    // externa segue o host (grant real do aparelho),
    // mas nunca concede so porque a IDE tem acesso a
    // provider dela mesma.
    public int checkUriPermission(Uri uri, int pid,
                                            int uid,
                                            int modeFlags) {
        if (uri != null && ctx.shared.host != null
                && ctx.shared.host.isGuestAuthority(
                        uri.getAuthority())) {
            return PackageManager.PERMISSION_GRANTED;
        }
        return ctx.hostBase().checkUriPermission(uri, pid, uid,
                modeFlags);
    }

    public int checkCallingUriPermission(
            Uri uri, int modeFlags) {
        return checkUriPermission(uri, 0, 0, modeFlags);
    }

    public int checkCallingOrSelfUriPermission(
            Uri uri, int modeFlags) {
        return checkUriPermission(uri, 0, 0, modeFlags);
    }

    public int checkUriPermission(
            Uri uri, String readPermission,
            String writePermission, int pid, int uid,
            int modeFlags) {
        if (uri != null && ctx.shared.host != null
                && ctx.shared.host.isGuestAuthority(
                        uri.getAuthority())) {
            return PackageManager.PERMISSION_GRANTED;
        }
        return ctx.hostBase().checkUriPermission(uri,
                readPermission, writePermission, pid, uid,
                modeFlags);
    }

    public void enforceUriPermission(
            Uri uri, int pid, int uid, int modeFlags,
            String message) {
        if (checkUriPermission(uri, pid, uid, modeFlags)
                != PackageManager.PERMISSION_GRANTED) {
            throw new SecurityException(message == null
                    ? "Permission Denial: uri " + uri
                    : message);
        }
    }

    public void enforceCallingUriPermission(
            Uri uri, int modeFlags, String message) {
        enforceUriPermission(uri, 0, 0, modeFlags, message);
    }

    public void enforceCallingOrSelfUriPermission(
            Uri uri, int modeFlags, String message) {
        enforceUriPermission(uri, 0, 0, modeFlags, message);
    }

    /** PermissionInfo definida pelo guest, ou null. */
    android.content.pm.PermissionInfo ownPermissionInfo(
            String permission) {
        SandboxManifest manifest = ctx.shared.manifest;
        if (manifest == null || manifest.archiveInfo == null
                || manifest.archiveInfo.permissions == null
                || permission == null) {
            return null;
        }
        for (android.content.pm.PermissionInfo info
                : manifest.archiveInfo.permissions) {
            if (info != null
                    && permission.equals(info.name)) {
                return info;
            }
        }
        return null;
    }
}
