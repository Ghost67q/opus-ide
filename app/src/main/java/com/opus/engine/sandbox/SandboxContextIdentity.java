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
 * Identidade e recursos do guest: ApplicationInfo,
 * Resources/AssetManager da sessao e attribution,
 * sem vazar a IDE.
 */
final class SandboxContextIdentity {

    final SandboxContext ctx;

    SandboxContextIdentity(SandboxContext ctx) {
        this.ctx = ctx;
    }

    // ---------- identidade / recursos do guest ----------

    public ApplicationInfo getApplicationInfo() {
        // ApplicationInfo real do arquivo: flags, meta-data,
        // min/target SDK, tema, icone e appComponentFactory
        // sao do guest. So caminho de dados/codigo/nativo e
        // processo/taskAffinity apontam para o sandbox.
        // Nunca meta-data/flags/targetSdk da IDE.
        ApplicationInfo archive = ctx.shared.manifest == null
                ? null : ctx.shared.manifest.archiveApplicationInfo;
        ApplicationInfo info;
        if (archive != null) {
            info = new ApplicationInfo(archive);
            info.dataDir = ctx.storage.root.getAbsolutePath();
            info.deviceProtectedDataDir =
                    ctx.storage.deviceProtectedDir.getAbsolutePath();
            info.sourceDir = ctx.shared.guestSourceDir;
            info.publicSourceDir = ctx.shared.guestSourceDir;
            info.nativeLibraryDir = ctx.shared.guestNativeLibDir;
            info.processName = ctx.getPackageName();
            info.taskAffinity = ctx.getPackageName();
            if (ctx.shared.guestIcon != 0) info.icon = ctx.shared.guestIcon;
            if (ctx.shared.guestLabelRes != 0) {
                info.labelRes = ctx.shared.guestLabelRes;
            }
            if (ctx.shared.guestLabelText != null) {
                info.nonLocalizedLabel = ctx.shared.guestLabelText;
            }
            if (ctx.shared.guestLogo != 0) info.logo = ctx.shared.guestLogo;
            if (ctx.shared.guestBanner != 0) {
                info.banner = ctx.shared.guestBanner;
            }
            if (ctx.shared.guestTheme != 0) {
                info.theme = ctx.shared.guestTheme;
            }
            if (ctx.shared.guestClassName != null) {
                info.name = ctx.shared.guestClassName;
                info.className = ctx.shared.guestClassName;
            }
            if (info.metaData == null && ctx.shared.manifest != null) {
                info.metaData =
                        ctx.shared.manifest.applicationMetaData;
            }
            finishApplicationInfo(info);
            return info;
        }
        info = new ApplicationInfo();
        info.packageName = ctx.getPackageName();
        info.name = ctx.shared.guestClassName;
        info.className = ctx.shared.guestClassName;
        info.dataDir = ctx.storage.root.getAbsolutePath();
        info.deviceProtectedDataDir =
                ctx.storage.deviceProtectedDir.getAbsolutePath();
        info.icon = ctx.shared.guestIcon;
        info.labelRes = ctx.shared.guestLabelRes;
        info.nonLocalizedLabel = ctx.shared.guestLabelText;
        info.logo = ctx.shared.guestLogo;
        info.banner = ctx.shared.guestBanner;
        info.descriptionRes = 0;
        info.theme = ctx.shared.guestTheme;
        info.sourceDir = ctx.shared.guestSourceDir;
        info.publicSourceDir = ctx.shared.guestSourceDir;
        info.nativeLibraryDir = ctx.shared.guestNativeLibDir;
        info.processName = ctx.getPackageName();
        info.taskAffinity = ctx.getPackageName();
        info.enabled = true;
        if (ctx.shared.manifest != null) {
            info.minSdkVersion =
                    ctx.shared.manifest.minSdkVersion;
            info.targetSdkVersion =
                    ctx.shared.manifest.targetSdkVersion;
            // Meta-data do manifest mesclado/fonte:
            // biblioteca de inicializacao le daqui.
            info.metaData =
                    ctx.shared.manifest.applicationMetaData;
        }
        finishApplicationInfo(info);
        return info;
    }

    /** Campos que o arquivo nao traz e app instalado tem:
     *  uid do processo, FLAG_INSTALLED e seInfo. Sem uid,
     *  biblioteca que compara com Process.myUid concluia
     *  "outro app/processo"; sem FLAG_INSTALLED, leitura
     *  de "nao instalado/adulterado". */
    void finishApplicationInfo(ApplicationInfo info) {
        info.uid = android.os.Process.myUid();
        info.flags |= ApplicationInfo.FLAG_INSTALLED
                | ApplicationInfo.FLAG_HAS_CODE;
        if (info.targetSdkVersion == 0) {
            info.targetSdkVersion =
                    android.os.Build.VERSION.SDK_INT;
        }
        try {
            java.lang.reflect.Field seInfo =
                    ApplicationInfo.class
                            .getDeclaredField("seInfo");
            seInfo.setAccessible(true);
            if (seInfo.get(info) == null) {
                seInfo.set(info,
                        "default:targetSdkVersion="
                                + info.targetSdkVersion);
            }
        } catch (Throwable ignored) {}
    }

    // ---------- identidade / recursos sem vazar a IDE ----------

    public String getOpPackageName() {
        return ctx.getPackageName();
    }

    public String getAttributionTag() {
        return ctx.attributionTag;
    }

    /** AttributionSource do guest (API 31+; metodo so e
     *  chamado pelo framework novo). Sem isto, delegava
     *  ao host e devolvia pacote da IDE. */
    public android.content.AttributionSource
            getAttributionSource() {
        return new android.content.AttributionSource.Builder(
                android.os.Process.myUid())
                .setPackageName(ctx.getPackageName())
                .setAttributionTag(ctx.attributionTag)
                .build();
    }

    /** Um unico Resources/AssetManager por sessao, mesma
     *  instancia p/ application, telas, dialogos e
     *  inflacao: tema criado num Resources e resolvido
     *  noutro (cookie de ApkAssets divergente) quebrava
     *  resolveAttribute ao interagir. */
    /** Sem recursos do guest (antes do prepare/depois do
     *  stop): framework puro, nunca Resources/tema da IDE
     *  vazando pro guest. */
    AssetManager systemAssets() {
        AssetManager cached = ctx.shared.systemAssets;
        if (cached == null) {
            try {
                cached = (AssetManager) AssetManager.class
                        .getMethod("getSystem").invoke(null);
            } catch (Throwable e) {
                try {
                    java.lang.reflect.Constructor<AssetManager>
                            ctor = AssetManager.class
                            .getDeclaredConstructor();
                    ctor.setAccessible(true);
                    cached = ctor.newInstance();
                } catch (Throwable ignored) {}
            }
            ctx.shared.systemAssets = cached;
        }
        return cached;
    }

    Resources frameworkResources() {
        Resources cached = ctx.shared.frameworkResources;
        if (cached == null) {
            cached = new Resources(systemAssets(),
                    ctx.hostResources().getDisplayMetrics(),
                    ctx.hostResources().getConfiguration());
            ctx.shared.frameworkResources = cached;
        }
        return cached;
    }

    public Resources getResources() {
        return ctx.shared.guestResources != null
                ? ctx.shared.guestResources : frameworkResources();
    }

    public AssetManager getAssets() {
        return ctx.shared.guestAssets != null
                ? ctx.shared.guestAssets : systemAssets();
    }

    public Context getApplicationContext() {
        android.app.Application application = ctx.shared.guestApplication;
        return application != null ? application : ctx;
    }

    public boolean isDeviceProtectedStorage() {
        return ctx.deviceProtected;
    }

    public boolean isCredentialProtectedStorage() {
        return !ctx.deviceProtected;
    }
}
