package com.opus.engine.sandbox;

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
import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;

/** * Contexto controlado entregue ao app em preview: so * delega. Cada area mora no seu helper: storage,
 * permissoes, identidade, servicos, navegacao, * broadcasts, log de contencao, estado do guest e
 * wrappers create*Context. * * getBaseContext() devolve um SandboxContext terminal
 * da sessao: unwrap de ContextWrapper termina (devolver
 * o proprio sandbox girava infinito no WebView/Chromium). Wrappers devolvem outro SandboxContext
 * compartilhando o mesmo estado da sessao. */ public final class SandboxContext extends ContextWrapper {

    final SandboxContextStorage storageOps = new SandboxContextStorage(this);
    final SandboxContextPermissions permissionOps = new SandboxContextPermissions(this);
    final SandboxContextIdentity identityOps = new SandboxContextIdentity(this);
    final SandboxContextServices serviceOps = new SandboxContextServices(this);
    final SandboxContextNavigation navigationOps = new SandboxContextNavigation(this);
    final SandboxContextBroadcasts broadcastOps = new SandboxContextBroadcasts(this);
    final SandboxContextLog logOps = new SandboxContextLog(this);
    final SandboxGuestState guestOps = new SandboxGuestState(this);
    final SandboxContextWrappers wrapperOps = new SandboxContextWrappers(this);

    final SandboxStorage storage;
    final SandboxPermissions permissions;
    final String projectPackage;
    final String projectKey;
    final SandboxContextShared shared;
    /** True no wrapper device-protected: storage proprio. */ final boolean deviceProtected;
    String attributionTag;
    static final Object NOT_HANDLED = new Object();
    android.view.LayoutInflater cachedInflater;
    static boolean hiddenExemptionsTried;

    public SandboxContext(Context base, SandboxStorage storage, SandboxPermissions permissions, String projectPackage,
                          String projectKey) {
        super(base);
        this.storage = storage;
        this.permissions = permissions;
        this.projectPackage = projectPackage;
        this.projectKey = projectKey;
        this.shared = new SandboxContextShared();
        this.deviceProtected = false;
    }

    SandboxContext(Context base, SandboxContext other, boolean deviceProtected) {
        super(base);
        this.storage = other.storage;
        this.permissions = other.permissions;
        this.projectPackage = other.projectPackage;
        this.projectKey = other.projectKey;
        this.shared = other.shared;
        this.deviceProtected = deviceProtected;
        this.attributionTag = other.attributionTag;
        this.guestOps.themeRes = other.guestOps.themeRes;
    }

    /** True so no contexto terminal do unwrap. */
    boolean terminal;

    /**
     * Unwrap termina, sem girar pra sempre: devolver
     * `this` aqui fazia qualquer loop de unwrap do
     * framework/Chromium (while ContextWrapper:
     * ctx = ctx.getBaseContext()) girar infinito na
     * thread principal — provado no WebView do guest
     * (main RUNNABLE em WebViewChromium.init, nenhum
     * lock segurado, heap em GC, ANR; com contexto do
     * host o mesmo WebView abria). Agora o primeiro
     * passo do unwrap cai num SandboxContext terminal
     * da sessao (identidade/storage/servicos contidos
     * iguais) e o passo seguinte e a base real do
     * host, como num app instalado: loop de unwrap do
     * framework termina. Guest determinado que
     * desembrulha ate o fim alcanca a base do host —
     * mesmo uid, limite ja declarado do preview.
     */
    @Override public Context getBaseContext() {
        if (terminal) return super.getBaseContext();
        SandboxContext term = shared.terminalContext;
        if (term == null
                || term.deviceProtected != deviceProtected) {
            term = new SandboxContext(hostBase(), this,
                    deviceProtected);
            term.terminal = true;
            if (shared.terminalContext == null) {
                shared.terminalContext = term;
            }
        }
        return term;
    }

    /** Base real do host, so para uso interno. */ Context hostBase() { return super.getBaseContext(); }

    Object hostSystemService(String name) {
        return super.getSystemService(name);
    }

    Resources hostResources() { return super.getResources(); }

    // Fallbacks super.* pros helpers (guest/identidade).
    ClassLoader superClassLoader() {
        return super.getClassLoader();
    }

    PackageManager superPackageManager() {
        return super.getPackageManager();
    }

    android.content.ContentResolver superContentResolver() {
        return super.getContentResolver();
    }

    String superPackageCodePath() {
        return super.getPackageCodePath();
    }

    String superPackageResourcePath() {
        return super.getPackageResourcePath();
    }

    String superPackageName() { return super.getPackageName(); }

    // ---------- log de contencao ----------
    public static void resetContainmentLog() {
        SandboxContextLog.resetContainmentLog();
    }
    void logContained(String what, Intent intent) {
        logOps.logContained(what, intent);
    }
    void logContainedService(String name) {
        logOps.logContainedService(name);
    }
    void logContainedOnce(String key, String line) {
        logOps.logContainedOnce(key, line);
    }

    // ---------- estado do guest ----------
    public void setGuestApplication( android.app.Application application) {
        guestOps.setGuestApplication(application);
    }
    public void setGuestClassLoader(ClassLoader loader) {
        guestOps.setGuestClassLoader(loader);
    }
    @Override public ClassLoader getClassLoader() {
        return guestOps.getClassLoader();
    }
    public void setGuestResources(Resources resources, AssetManager assets) {
        guestOps.setGuestResources(resources, assets);
    }
    public boolean ensureGuestAssetsOpen() {
        return guestOps.ensureGuestAssetsOpen();
    }
    public int guestApkAssetsCount() {
        return guestOps.guestApkAssetsCount();
    }
    public void setGuestPaths(String sourceDir, String nativeLibDir) {
        guestOps.setGuestPaths(sourceDir, nativeLibDir);
    }
    public void setGuestManifest(SandboxManifest manifest, SandboxHost host) {
        guestOps.setGuestManifest(manifest, host);
    }
    public SandboxManifest guestManifest() {
        return guestOps.guestManifest();
    }
    public SandboxHost guestHost() {
        return guestOps.guestHost();
    }
    public String hostPackageName() {
        return guestOps.hostPackageName();
    }
    public android.content.ContentResolver hostContentResolver() {
        return guestOps.hostContentResolver();
    }
    @Override public PackageManager getPackageManager() {
        return guestOps.getPackageManager();
    }
    @Override public android.content.ContentResolver getContentResolver() {
        return guestOps.getContentResolver();
    }
    @Override public String getPackageCodePath() {
        return guestOps.getPackageCodePath();
    }
    @Override public String getPackageResourcePath() {
        return guestOps.getPackageResourcePath();
    }
    @Override public android.content.res.Resources.Theme getTheme() {
        return guestOps.getTheme();
    }
    @Override public void setTheme(int resid) {
        guestOps.setTheme(resid);
    }
    public SandboxContext forActivity(int activityThemeRes) {
        return guestOps.forActivity(activityThemeRes);
    }
    public void setGuestResourceIds(int icon, int labelRes, CharSequence labelText, int logo, int banner,
            int theme, String className) {
        guestOps.setGuestResourceIds(icon, labelRes, labelText, logo, banner, theme, className);
    }
    @Override public String getPackageName() {
        return guestOps.getPackageName();
    }

    // ---------- wrappers create*Context ----------
    @Override public Context createPackageContext( String packageName, int flags)
            throws PackageManager.NameNotFoundException {
        return wrapperOps.createPackageContext( packageName, flags);
    }
    @Override public Context createConfigurationContext( Configuration overrideConfiguration) {
        return wrapperOps.createConfigurationContext( overrideConfiguration);
    }
    @Override public Context createDisplayContext( Display display) {
        return wrapperOps.createDisplayContext(display);
    }
    @Override public Context createDeviceProtectedStorageContext() {
        return wrapperOps .createDeviceProtectedStorageContext();
    }
    public Context createCredentialProtectedStorageContext() {
        return wrapperOps .createCredentialProtectedStorageContext();
    }
    @Override public Context createAttributionContext( String attributionTag) {
        return wrapperOps.createAttributionContext( attributionTag);
    }
    @Override public Context createWindowContext(int type, Bundle options) {
        return wrapperOps.createWindowContext(type, options);
    }
    public Context createContextForSplit(String splitName) {
        return wrapperOps.createContextForSplit(splitName);
    }

// ---------- storage / permissoes / identidade ----------
    File protectedFiles() { return storageOps.protectedFiles(); }
    File protectedCache() { return storageOps.protectedCache(); }
    @Override public File getDataDir() { return storageOps.getDataDir(); }
    @Override public File getFilesDir() { return storageOps.getFilesDir(); }
    @Override public File getCacheDir() { return storageOps.getCacheDir(); }
    @Override public File getCodeCacheDir() { return storageOps.getCodeCacheDir(); }
    @Override public File getNoBackupFilesDir() { return storageOps.getNoBackupFilesDir(); }
    @Override public File getDir(String name, int mode) { return storageOps.getDir(name, mode); }
    @Override public File getExternalFilesDir(String type) { return storageOps.getExternalFilesDir(type); }
    @Override public File[] getExternalFilesDirs(String type) { return storageOps.getExternalFilesDirs(type); }
    @Override public File getExternalCacheDir() { return storageOps.getExternalCacheDir(); }
    @Override public File[] getExternalCacheDirs() { return storageOps.getExternalCacheDirs(); }
    @Override public File[] getExternalMediaDirs() { return storageOps.getExternalMediaDirs(); }
    @Override public File getObbDir() { return storageOps.getObbDir(); }
    @Override public File[] getObbDirs() { return storageOps.getObbDirs(); }
    static void checkFileName(String name) { SandboxContextStorage.checkFileName(name); }
    @Override public FileInputStream openFileInput(String name)
    throws FileNotFoundException { return storageOps.openFileInput(name); }
    @Override public FileOutputStream openFileOutput(String name, int mode)
    throws FileNotFoundException { return storageOps.openFileOutput(name, mode); }
    @Override public File getFileStreamPath(String name) { return storageOps.getFileStreamPath(name); }
    @Override public String[] fileList() { return storageOps.fileList(); }
    @Override public boolean deleteFile(String name) { return storageOps.deleteFile(name); }
    @Override public File getDatabasePath(String name) { return storageOps.getDatabasePath(name); }
    @Override public SQLiteDatabase openOrCreateDatabase( String name, int mode,
    SQLiteDatabase.CursorFactory factory) { return storageOps.openOrCreateDatabase(name, mode, factory); }
    @Override public SQLiteDatabase openOrCreateDatabase( String name, int mode, SQLiteDatabase.CursorFactory factory,
    android.database.DatabaseErrorHandler errorHandler) { return storageOps.openOrCreateDatabase(name, mode, factory, errorHandler); }
    @Override public boolean deleteDatabase(String name) { return storageOps.deleteDatabase(name); }
    @Override public String[] databaseList() { return storageOps.databaseList(); }
    String prefName(String name) { return storageOps.prefName(name); }
    @Override public SharedPreferences getSharedPreferences(String name,
    int mode) { return storageOps.getSharedPreferences(name, mode); }
    public File getSharedPreferencesFile(String name) { return storageOps.getSharedPreferencesFile(name); }
    @Override public boolean deleteSharedPreferences(String name) { return storageOps.deleteSharedPreferences(name); }
    @Override public boolean moveSharedPreferencesFrom(
    Context sourceContext, String name) { return storageOps.moveSharedPreferencesFrom(sourceContext, name); }
    @Override public boolean moveDatabaseFrom(Context sourceContext,
    String name) { return storageOps.moveDatabaseFrom(sourceContext, name); }
    @Override
    public int checkPermission(String permission, int pid, int uid) { return permissionOps.checkPermission(permission, pid, uid); }
    android.content.pm.PermissionInfo ownPermissionInfo( String permission) {
        return permissionOps.ownPermissionInfo(permission);
    }
    boolean declaredInArchive(String permission) { return permissionOps.declaredInArchive(permission); }
    int protectionBase(String permission) { return permissionOps.protectionBase(permission); }
    @Override
    public int checkSelfPermission(String permission) { return permissionOps.checkSelfPermission(permission); }
    @Override
    public int checkCallingOrSelfPermission(String permission) { return permissionOps.checkCallingOrSelfPermission(permission); }
    @Override
    public int checkCallingPermission(String permission) { return permissionOps.checkCallingPermission(permission); }
    @Override public void enforcePermission(String permission, int pid,
    int uid, String message) { permissionOps.enforcePermission(permission, pid, uid, message); }
    @Override public void enforceCallingPermission(String permission,
    String message) { permissionOps.enforceCallingPermission(permission, message); }
    @Override public void enforceCallingOrSelfPermission(String permission,
    String message) { permissionOps.enforceCallingOrSelfPermission(permission, message); }
    @Override public ApplicationInfo getApplicationInfo() { return identityOps.getApplicationInfo(); }
    void finishApplicationInfo(ApplicationInfo info) { identityOps.finishApplicationInfo(info); }
    @Override public String getOpPackageName() { return identityOps.getOpPackageName(); }
    @Override public String getAttributionTag() { return identityOps.getAttributionTag(); }
    public android.content.AttributionSource getAttributionSource() { return identityOps.getAttributionSource(); }
    @Override public int checkUriPermission(Uri uri, int pid, int uid,
    int modeFlags) { return permissionOps.checkUriPermission(uri, pid, uid, modeFlags); }
    @Override public int checkCallingUriPermission(
    Uri uri, int modeFlags) { return permissionOps.checkCallingUriPermission(uri, modeFlags); }
    @Override public int checkCallingOrSelfUriPermission(
    Uri uri, int modeFlags) { return permissionOps.checkCallingOrSelfUriPermission(uri, modeFlags); }
    @Override public int checkUriPermission( Uri uri, String readPermission, String writePermission, int pid, int uid,
    int modeFlags) { return permissionOps.checkUriPermission(uri, readPermission, writePermission, pid, uid, modeFlags); }
    @Override public void enforceUriPermission( Uri uri, int pid, int uid, int modeFlags,
    String message) { permissionOps.enforceUriPermission(uri, pid, uid, modeFlags, message); }
    @Override public void enforceCallingUriPermission(
    Uri uri, int modeFlags, String message) { permissionOps.enforceCallingUriPermission(uri, modeFlags, message); }
    @Override public void enforceCallingOrSelfUriPermission(
    Uri uri, int modeFlags, String message) { permissionOps.enforceCallingOrSelfUriPermission(uri, modeFlags, message); }
    /** Sem recursos do guest (antes do prepare/depois do *  stop): framework puro, nunca Resources/tema da IDE
    *  vazando pro guest. */ AssetManager systemAssets() { return identityOps.systemAssets(); }
    Resources frameworkResources() { return identityOps.frameworkResources(); }
    @Override public Resources getResources() { return identityOps.getResources(); }
    @Override public AssetManager getAssets() { return identityOps.getAssets(); }
    @Override public Context getApplicationContext() { return identityOps.getApplicationContext(); }
    @Override public boolean isDeviceProtectedStorage() { return identityOps.isDeviceProtectedStorage(); }
    public boolean isCredentialProtectedStorage() { return identityOps.isCredentialProtectedStorage(); }
    static boolean isBridgeService(String name) { return SandboxContextServices.isBridgeService(name); }
    static boolean isContainedService(String name) { return SandboxContextServices.isContainedService(name); }
    void logBridgeLimit(String name) { serviceOps.logBridgeLimit(name); }
    android.view.LayoutInflater guestInflater() { return serviceOps.guestInflater(); }
    void afterGuestDecorInflate(int resource, ViewGroup root,
    View view) { serviceOps.afterGuestDecorInflate(resource, root, view); }
    static Window decorWindow(View decor) { return SandboxContextServices.decorWindow(decor); }
    @Override public Object getSystemService(String name) { return serviceOps.getSystemService(name); }
    @Override public void startActivity(Intent intent) { navigationOps.startActivity(intent); }
    @Override
    public void startActivity(Intent intent, Bundle options) { navigationOps.startActivity(intent, options); }
    void throwIfNoHandler(Intent intent) {
        navigationOps.throwIfNoHandler(intent);
    }
    @Override public void startActivities(Intent[] intents) { navigationOps.startActivities(intents); }
    @Override
    public void startActivities(Intent[] intents, Bundle options) { navigationOps.startActivities(intents, options); }
    @Override public ComponentName startService(Intent intent) { return navigationOps.startService(intent); }
    @Override
    public ComponentName startForegroundService(Intent intent) { return navigationOps.startForegroundService(intent); }
    @Override public boolean stopService(Intent intent) { return navigationOps.stopService(intent); }
    @Override public boolean bindService(Intent intent,
    ServiceConnection conn, int flags) { return navigationOps.bindService(intent, conn, flags); }
    @Override public boolean bindService(Intent intent, int flags, java.util.concurrent.Executor executor,
    ServiceConnection conn) { return navigationOps.bindService(intent, flags, executor, conn); }
    @Override public void unbindService(ServiceConnection conn) { navigationOps.unbindService(conn); }
    @Override public void sendBroadcast(Intent intent) { broadcastOps.sendBroadcast(intent); }
    void sendLocal(Intent intent, boolean ordered, BroadcastReceiver resultReceiver,
    Handler scheduler, int initialCode,
    String initialData, Bundle initialExtras) { broadcastOps.sendLocal(intent, ordered, resultReceiver, scheduler, initialCode, initialData, initialExtras); }
    public java.util.List<BroadcastReceiver> localReceiversFor(
    Intent intent) { return broadcastOps.localReceiversFor(intent); }
    @Override public void sendBroadcast(Intent intent,
    String receiverPermission) { broadcastOps.sendBroadcast(intent, receiverPermission); }
    @Override public void sendBroadcast(Intent intent, String receiverPermission,
    Bundle options) { broadcastOps.sendBroadcast(intent, receiverPermission, options); }
    @Override public void sendOrderedBroadcast(Intent intent,
    String receiverPermission) { broadcastOps.sendOrderedBroadcast(intent, receiverPermission); }
    @Override public void sendOrderedBroadcast( Intent intent, String receiverPermission,
    BroadcastReceiver resultReceiver, Handler scheduler,
    int initialCode, String initialData, Bundle initialExtras) { broadcastOps.sendOrderedBroadcast(intent, receiverPermission, resultReceiver, scheduler, initialCode, initialData, initialExtras); }
    public void sendOrderedBroadcast( Intent intent, int appOp, String receiverPermission,
    BroadcastReceiver resultReceiver, Handler scheduler,
    int initialCode, String initialData, Bundle initialExtras) { broadcastOps.sendOrderedBroadcast(intent, appOp, receiverPermission, resultReceiver, scheduler, initialCode, initialData, initialExtras); }
    @Override public void sendOrderedBroadcast( Intent intent, String receiverPermission, Bundle options,
    BroadcastReceiver resultReceiver, Handler scheduler,
    int initialCode, String initialData, Bundle initialExtras) { broadcastOps.sendOrderedBroadcast(intent, receiverPermission, options, resultReceiver, scheduler, initialCode, initialData, initialExtras); }
    @Override public void sendStickyBroadcast(Intent intent) { broadcastOps.sendStickyBroadcast(intent); }
    @Override public void sendStickyOrderedBroadcast( Intent intent, BroadcastReceiver resultReceiver,
    Handler scheduler, int initialCode, String initialData,
    Bundle initialExtras) { broadcastOps.sendStickyOrderedBroadcast(intent, resultReceiver, scheduler, initialCode, initialData, initialExtras); }
    @Override public void removeStickyBroadcast(Intent intent) { broadcastOps.removeStickyBroadcast(intent); }
    @Override public void sendBroadcastAsUser(Intent intent,
    UserHandle user) { broadcastOps.sendBroadcastAsUser(intent, user); }
    @Override public void sendBroadcastAsUser( Intent intent, UserHandle user,
    String receiverPermission) { broadcastOps.sendBroadcastAsUser(intent, user, receiverPermission); }
    @Override public void sendOrderedBroadcastAsUser( Intent intent, UserHandle user, String receiverPermission,
    BroadcastReceiver resultReceiver, Handler scheduler,
    int initialCode, String initialData, Bundle initialExtras) { broadcastOps.sendOrderedBroadcastAsUser(intent, user, receiverPermission, resultReceiver, scheduler, initialCode, initialData, initialExtras); }
    @Override public void sendStickyBroadcastAsUser(Intent intent,
    UserHandle user) { broadcastOps.sendStickyBroadcastAsUser(intent, user); }
    @Override public void sendStickyOrderedBroadcastAsUser( Intent intent, UserHandle user,
    BroadcastReceiver resultReceiver, Handler scheduler,
    int initialCode, String initialData, Bundle initialExtras) { broadcastOps.sendStickyOrderedBroadcastAsUser(intent, user, resultReceiver, scheduler, initialCode, initialData, initialExtras); }
    @Override public void removeStickyBroadcastAsUser(
    Intent intent, UserHandle user) { broadcastOps.removeStickyBroadcastAsUser(intent, user); }
    /** * Receiver do guest registrado via wrapper: o sistema
    * entrega o contexto da IDE no onReceive, o wrapper troca
    * pelo sandbox. Tudo rastreado para desregistrar no stop. */ BroadcastReceiver wrapReceiver(
    final BroadcastReceiver receiver) { return broadcastOps.wrapReceiver(receiver); }
    Intent registerWrapped(BroadcastReceiver receiver, IntentFilter filter, String broadcastPermission,
    Handler scheduler, int flags) { return broadcastOps.registerWrapped(receiver, filter, broadcastPermission, scheduler, flags); }
    @Override public Intent registerReceiver(BroadcastReceiver receiver,
    IntentFilter filter) { return broadcastOps.registerReceiver(receiver, filter); }
    @Override public Intent registerReceiver(BroadcastReceiver receiver,
    IntentFilter filter, int flags) { return broadcastOps.registerReceiver(receiver, filter, flags); }
    @Override public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter,
    String broadcastPermission,
    Handler scheduler) { return broadcastOps.registerReceiver(receiver, filter, broadcastPermission, scheduler); }
    @Override public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter,
    String broadcastPermission,
    Handler scheduler, int flags) { return broadcastOps.registerReceiver(receiver, filter, broadcastPermission, scheduler, flags); }
    @Override
    public void unregisterReceiver(BroadcastReceiver receiver) { broadcastOps.unregisterReceiver(receiver); }
    public void unregisterAllReceivers() { broadcastOps.unregisterAllReceivers(); }
    @Override public void grantUriPermission(String toPackage, Uri uri,
    int modeFlags) { broadcastOps.grantUriPermission(toPackage, uri, modeFlags); }
    @Override
    public void revokeUriPermission(Uri uri, int modeFlags) { broadcastOps.revokeUriPermission(uri, modeFlags); }
    @Override public void revokeUriPermission(String toPackage, Uri uri,
    int modeFlags) { broadcastOps.revokeUriPermission(toPackage, uri, modeFlags); }
    public void closeGuestResources() {
        guestOps.closeGuestResources();
    }

    // ---------- servicos contidos: stub local ----------
    void tryServiceExemptions() { serviceOps.tryServiceExemptions(); }
    Object containedService(String name) { return serviceOps.containedService(name); }
    Object containedPackageInstaller(Object real) { return serviceOps.containedPackageInstaller(real); }
    Object cloneWithLocalService(String name, Object real)
    throws Exception { return serviceOps.cloneWithLocalService(name, real); }
    java.lang.reflect.Field findServiceField( Class<?> clazz) { return serviceOps.findServiceField(clazz); }
    Object constructClone(String name, Object real,
    Object proxy) { return serviceOps.constructClone(name, real, proxy); }
    Object constructorArg(String name, Object real, Object proxy,
    Class<?> type) { return serviceOps.constructorArg(name, real, proxy, type); }
    Object allocateClone(Object real) throws Exception { return serviceOps.allocateClone(real); }
    void copyFields(Object from, Object to) { serviceOps.copyFields(from, to); }
    void replaceIdentityFields(Object clone) { serviceOps.replaceIdentityFields(clone); }
}