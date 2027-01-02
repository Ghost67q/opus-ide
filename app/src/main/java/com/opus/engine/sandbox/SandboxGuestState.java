package com.opus.engine.sandbox;

import com.opus.engine.EngineTexts;

import android.content.pm.PackageManager;
import android.content.res.AssetManager;
import android.content.res.Resources;

/**
 * Estado do guest na sessao: Application, classloader,
 * Resources/assets, caminhos, manifest/host e tema
 * deste contexto (application ou tela).
 */
final class SandboxGuestState {

    final SandboxContext ctx;

    /** Tema DESTE contexto (application ou tela): no
     *  Android real cada ContextImpl tem o seu;
     *  compartilhar um objeto so fazia setTheme/applyStyle
     *  de uma tela vazar pra outra. */
    int themeRes;
    android.content.res.Resources.Theme themeObject;

    SandboxGuestState(SandboxContext ctx) {
        this.ctx = ctx;
    }

    public void setGuestApplication(
            android.app.Application application) {
        ctx.shared.guestApplication = application;
    }

    public void setGuestClassLoader(ClassLoader loader) {
        ctx.shared.guestClassLoader = loader;
    }

    public ClassLoader getClassLoader() {
        return ctx.shared.guestClassLoader != null
                ? ctx.shared.guestClassLoader : ctx.superClassLoader();
    }

    public void setGuestResources(Resources resources,
                                  AssetManager assets) {
        ctx.shared.guestResources = resources;
        ctx.shared.guestAssets = assets;
        ctx.shared.guestResourcesStopped = false;
        themeObject = null;
    }

    /** AssetManager da sessao fechado por codigo do guest
     *  (ou de biblioteca dele) quebra resolveAttribute de
     *  valor string: getApkAssets() volta vazio com
     *  mOpen=false e getPooledStringForCookie estoura
     *  AIOOBE length=0 no layout, mesmo com o nativo vivo
     *  (temas seguram refs). A sessao e dona do
     *  AssetManager: reabre e loga 1x, em vez de deixar
     *  o app complexo quebrar ao interagir. Retorna true
     *  se estava fechado e reabriu. */
    public boolean ensureGuestAssetsOpen() {
        AssetManager assets = ctx.shared.guestAssets;
        if (assets == null || ctx.shared.guestResourcesStopped) {
            return false;
        }
        try {
            java.lang.reflect.Field open =
                    AssetManager.class.getDeclaredField("mOpen");
            open.setAccessible(true);
            synchronized (assets) {
                if (open.getBoolean(assets)) return false;
                open.setBoolean(assets, true);
            }
            ctx.logContainedOnce("assets-reopened",
                    "AssetManager do guest estava fechado e "
                    + "foi reaberto pela sessao (tema/layout "
                    + "nao quebram por cookie sem pool)");
            return true;
        } catch (Throwable e) {
            ctx.logContainedOnce("assets-reopen-fail",
                    EngineTexts.t("s_tx_eng_106", "Assets do guest nao reabriram: {0}", e));
            return false;
        }
    }

    /** Quantidade de ApkAssets visiveis (0 = fechado). */
    public int guestApkAssetsCount() {
        AssetManager assets = ctx.shared.guestAssets;
        if (assets == null) return -1;
        try {
            Object[] apkAssets = (Object[]) AssetManager.class
                    .getMethod("getApkAssets").invoke(assets);
            return apkAssets == null ? -1 : apkAssets.length;
        } catch (Throwable e) {
            return -1;
        }
    }

    public void setGuestPaths(String sourceDir, String nativeLibDir) {
        ctx.shared.guestSourceDir = sourceDir;
        ctx.shared.guestNativeLibDir = nativeLibDir;
    }

    /** Manifest completo (arquivo) + host da sessao: PM/CR
     *  wrappers e navegacao/servicos locais nascem daqui. */
    public void setGuestManifest(SandboxManifest manifest,
                                 SandboxHost host) {
        ctx.shared.manifest = manifest;
        ctx.shared.host = host;
        ctx.shared.hostPackageName = ctx.hostBase().getPackageName();
        ctx.shared.packageManager = new SandboxPackageManager(
                ctx.hostBase().getPackageManager(), ctx, manifest);
        ctx.shared.contentResolver =
                SandboxContentResolver.create(ctx, host);
    }

    public SandboxManifest guestManifest() {
        return ctx.shared.manifest;
    }

    public SandboxHost guestHost() {
        return ctx.shared.host;
    }

    public String hostPackageName() {
        return ctx.shared.hostPackageName;
    }

    /** Resolver real do host (delegacao do roteador). */
    public android.content.ContentResolver hostContentResolver() {
        return ctx.hostBase().getContentResolver();
    }

    public PackageManager getPackageManager() {
        return ctx.shared.packageManager != null
                ? ctx.shared.packageManager
                : ctx.superPackageManager();
    }

    public android.content.ContentResolver getContentResolver() {
        return ctx.shared.contentResolver != null
                ? ctx.shared.contentResolver
                : ctx.superContentResolver();
    }

    public String getPackageCodePath() {
        return ctx.shared.guestSourceDir != null
                ? ctx.shared.guestSourceDir
                : ctx.superPackageCodePath();
    }

    public String getPackageResourcePath() {
        return ctx.shared.guestSourceDir != null
                ? ctx.shared.guestSourceDir
                : ctx.superPackageResourcePath();
    }

    // Tema da application do guest (resolvido nos Resources
    // dele), nao o tema da IDE.
    public android.content.res.Resources.Theme
            getTheme() {
        if (themeObject == null) {
            android.content.res.Resources.Theme theme =
                    ctx.getResources().newTheme();
            int res = themeRes != 0
                    ? themeRes : ctx.shared.guestTheme;
            if (res != 0) {
                try {
                    theme.applyStyle(res, true);
                } catch (Throwable e) {
                    // Tema que nao aplica = attrs AppCompat/
                    // Material ausentes na inflacao ("requires
                    // Theme.AppCompat"). Silencio aqui escondia
                    // a causa; loga 1x com o ID.
                    ctx.logContainedOnce("theme-apply|" + res,
                            EngineTexts.t("s_tx_eng_107", "Tema do guest nao aplicou (0x{0}): {1}",
                                    Integer.toHexString(res), e));
                }
            }
            themeObject = theme;
        }
        return themeObject;
    }

    public void setTheme(int resid) {
        themeRes = resid;
        themeObject = null;
    }

    /** Contexto base de uma tela do guest, com o tema dela:
     *  mesmo estado da sessao, tema proprio (como o
     *  ContextImpl de cada Activity no Android real).
     *  Dialogo criado da tela resolve alertDialogTheme/
     *  windowNoTitle/windowActionBar deste tema, nao do
     *  tema compartilhado da application/tela anterior. */
    public SandboxContext forActivity(int activityThemeRes) {
        SandboxContext wrapper = new SandboxContext(
                ctx.hostBase(), ctx, ctx.deviceProtected);
        wrapper.guestOps.themeRes = activityThemeRes != 0
                ? activityThemeRes : ctx.shared.guestTheme;
        return wrapper;
    }

    public void setGuestResourceIds(int icon, int labelRes,
                                    CharSequence labelText, int logo,
                                    int banner, int theme,
                                    String className) {
        ctx.shared.guestIcon = icon;
        ctx.shared.guestLabelRes = labelRes;
        ctx.shared.guestLabelText = labelText;
        ctx.shared.guestLogo = logo;
        ctx.shared.guestBanner = banner;
        ctx.shared.guestTheme = theme;
        ctx.shared.guestClassName = className;
        // Tema resolvido depois de algum getTheme() antigo:
        // objeto cacheado (possivelmente vazio) nao pode
        // sobreviver e virar a base de toda tela/dialogo.
        themeObject = null;
        if (themeRes == 0) themeRes = theme;
    }

    public String getPackageName() {
        return ctx.projectPackage == null || ctx.projectPackage.isEmpty()
                ? ctx.superPackageName() : ctx.projectPackage;
    }

    /** Solta Resources do guest no stop SEM fechar o
     *  AssetManager: decor/tema ainda anexado pode ter
     *  traversal pendente, e AssetManager fechado faz
     *  resolveAttribute de valor string estourar
     *  AIOOBE (getApkAssets vazio) derrubando a IDE no
     *  layout. Sem referencia da sessao, o GC finaliza
     *  temas/blocks e o nativo morre pelas refs. */
    public void closeGuestResources() {
        // Recurso simulado nao segura callback depois
        // do preview (localizacao periodica etc).
        SandboxResourceAdapters.stopSession(ctx);
        ctx.shared.guestResourcesStopped = true;
        ctx.shared.guestAssets = null;
        ctx.shared.guestResources = null;
    }
}
