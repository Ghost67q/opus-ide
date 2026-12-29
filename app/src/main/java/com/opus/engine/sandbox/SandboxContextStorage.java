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
 * Storage do guest: arquivos, cache, bancos e
 * preferencias dentro do sandbox, nada na IDE.
 */
final class SandboxContextStorage {

    final SandboxContext ctx;

    SandboxContextStorage(SandboxContext ctx) {
        this.ctx = ctx;
    }

    // ---------- storage: tudo dentro do sandbox ----------

    File protectedFiles() {
        File dir = new File(ctx.storage.deviceProtectedDir, "files");
        dir.mkdirs();
        return dir;
    }

    File protectedCache() {
        File dir = new File(ctx.storage.deviceProtectedDir, "cache");
        dir.mkdirs();
        return dir;
    }

    public File getDataDir() {
        ctx.storage.ensure();
        return ctx.deviceProtected ? ctx.storage.deviceProtectedDir
                : ctx.storage.root;
    }

    public File getFilesDir() {
        ctx.storage.ensure();
        return ctx.deviceProtected ? protectedFiles() : ctx.storage.filesDir;
    }

    public File getCacheDir() {
        ctx.storage.ensure();
        return ctx.deviceProtected ? protectedCache() : ctx.storage.cacheDir;
    }

    public File getCodeCacheDir() {
        ctx.storage.ensure();
        return ctx.storage.codeCacheDir;
    }

    public File getNoBackupFilesDir() {
        ctx.storage.ensure();
        return ctx.storage.noBackupDir;
    }

    public File getDir(String name, int mode) {
        File base = getFilesDir();
        File dir = SandboxStorage.containedChild(base, "app_" + name);
        if (dir == null) {
            // Traversal no nome: cai numa pasta segura fixa.
            dir = new File(base, "app_sandbox");
        }
        dir.mkdirs();
        return dir;
    }

    public File getExternalFilesDir(String type) {
        ctx.storage.ensure();
        if (type == null) return ctx.storage.externalFilesDir;
        File dir = SandboxStorage.containedChild(
                ctx.storage.externalFilesDir, type);
        if (dir == null) dir = ctx.storage.externalFilesDir;
        dir.mkdirs();
        return dir;
    }

    public File[] getExternalFilesDirs(String type) {
        return new File[]{getExternalFilesDir(type)};
    }

    public File getExternalCacheDir() {
        ctx.storage.ensure();
        return ctx.storage.externalCacheDir;
    }

    public File[] getExternalCacheDirs() {
        return new File[]{getExternalCacheDir()};
    }

    public File[] getExternalMediaDirs() {
        ctx.storage.ensure();
        return new File[]{ctx.storage.externalMediaDir};
    }

    public File getObbDir() {
        ctx.storage.ensure();
        return ctx.storage.obbDir;
    }

    public File[] getObbDirs() {
        return new File[]{getObbDir()};
    }

    static void checkFileName(String name) {
        if (name == null || name.contains("/")
                || name.contains("\\") || name.contains("..")) {
            throw new IllegalArgumentException(
                    "File " + name + " contains a path separator");
        }
    }

    public FileInputStream openFileInput(String name)
            throws FileNotFoundException {
        checkFileName(name);
        return new FileInputStream(new File(getFilesDir(), name));
    }

    public FileOutputStream openFileOutput(String name,
                                                     int mode)
            throws FileNotFoundException {
        checkFileName(name);
        File file = new File(getFilesDir(), name);
        boolean append = (mode & Context.MODE_APPEND) != 0;
        return new FileOutputStream(file, append);
    }

    public File getFileStreamPath(String name) {
        checkFileName(name);
        return new File(getFilesDir(), name);
    }

    public String[] fileList() {
        String[] names = getFilesDir().list();
        return names == null ? new String[0] : names;
    }

    public boolean deleteFile(String name) {
        checkFileName(name);
        File file = new File(getFilesDir(), name);
        return file.delete();
    }

    // ---------- bancos: databases/ do sandbox ----------

    public File getDatabasePath(String name) {
        ctx.storage.ensure();
        // Nome absoluto ou com caminho: só o basename entra,
        // sempre dentro de databases/ do sandbox.
        String base = name == null ? "sandbox.db"
                : new File(name).getName();
        if (base.isEmpty() || base.contains("..")) base = "sandbox.db";
        return new File(ctx.storage.databasesDir, base);
    }

    public SQLiteDatabase openOrCreateDatabase(
            String name, int mode,
            SQLiteDatabase.CursorFactory factory) {
        File path = getDatabasePath(name);
        if (path.getParentFile() != null) {
            path.getParentFile().mkdirs();
        }
        return SQLiteDatabase.openOrCreateDatabase(path, factory);
    }

    public SQLiteDatabase openOrCreateDatabase(
            String name, int mode,
            SQLiteDatabase.CursorFactory factory,
            android.database.DatabaseErrorHandler errorHandler) {
        File path = getDatabasePath(name);
        if (path.getParentFile() != null) {
            path.getParentFile().mkdirs();
        }
        return SQLiteDatabase.openDatabase(path.getAbsolutePath(),
                factory,
                SQLiteDatabase.CREATE_IF_NECESSARY
                        | SQLiteDatabase.OPEN_READWRITE,
                errorHandler);
    }

    public boolean deleteDatabase(String name) {
        File path = getDatabasePath(name);
        boolean deleted = path.delete();
        new File(path.getPath() + "-journal").delete();
        new File(path.getPath() + "-wal").delete();
        new File(path.getPath() + "-shm").delete();
        return deleted;
    }

    public String[] databaseList() {
        ctx.storage.ensure();
        String[] names = ctx.storage.databasesDir.list();
        return names == null ? new String[0] : names;
    }

    // ---------- preferências prefixadas ----------

    String prefName(String name) {
        String clean = name == null ? "prefs"
                : name.replace('/', '_').replace('\\', '_');
        return "sandbox_" + ctx.projectKey + "_" + clean;
    }

    public SharedPreferences getSharedPreferences(String name,
                                                  int mode) {
        return ctx.hostBase().getSharedPreferences(prefName(name), mode);
    }

    // Sem @Override: método oculto no android.jar; guest via
    // reflexão cai aqui, caminho normal usa o prefixo.
    public File getSharedPreferencesFile(String name) {
        File dataDir = ctx.hostBase().getFilesDir().getParentFile();
        File prefsDir = dataDir == null ? ctx.storage.filesDir
                : new File(dataDir, "shared_prefs");
        return new File(prefsDir, prefName(name) + ".xml");
    }

    public boolean deleteSharedPreferences(String name) {
        return ctx.hostBase().deleteSharedPreferences(prefName(name));
    }

    public boolean moveSharedPreferencesFrom(
            Context sourceContext, String name) {
        // Mover prefs de outro contexto vazaria da IDE.
        ctx.logContained("moveSharedPreferencesFrom", null);
        return false;
    }

    public boolean moveDatabaseFrom(Context sourceContext,
                                              String name) {
        ctx.logContained("moveDatabaseFrom", null);
        return false;
    }
}
