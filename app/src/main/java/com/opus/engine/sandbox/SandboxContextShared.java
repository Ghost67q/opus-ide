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
 * Estado compartilhado entre o SandboxContext e os
 * wrappers create*Context dele (sessao do guest).
 */
/** Estado compartilhado entre o sandbox e os wrappers
 *  create*Context dele. */
final class SandboxContextShared {
    Resources guestResources;
    AssetManager guestAssets;
    Resources frameworkResources;
    AssetManager systemAssets;
    /** Stop da sessao: depois dele ninguem reabre o
     *  AssetManager (decor morto nao resolve tema). */
    boolean guestResourcesStopped;
    ClassLoader guestClassLoader;
    int guestIcon;
    int guestLabelRes;
    CharSequence guestLabelText;
    int guestLogo;
    int guestBanner;
    int guestTheme;
    String guestClassName;
    volatile android.app.Application guestApplication;
    String guestSourceDir;
    String guestNativeLibDir;
    final List<Object[]> receivers = new ArrayList<Object[]>();
    // Contrato de app real (parte 2):
    SandboxManifest manifest;
    SandboxHost host;
    SandboxPackageManager packageManager;
    android.content.ContentResolver contentResolver;
    // Tema e por contexto (themeRes/themeObject), nao compartilhado.
    String hostPackageName = "";
    // Contexto terminal do unwrap (ver SandboxContext
    // .getBaseContext): um por sessao.
    SandboxContext terminalContext;
    // Receivers dinamicos do guest p/ broadcast local:
    // pares {receiver, IntentFilter}.
    final List<Object[]> localReceivers =
            new ArrayList<Object[]>();
    // Servicos contidos ja materializados (stub local
    // por nome) e cache de protectionLevel.
    final java.util.Map<String, Object> containedServices =
            new java.util.HashMap<String, Object>();
    final java.util.Map<String, Integer> protectionCache =
            new java.util.HashMap<String, Integer>();
    // Registros de recurso simulado da sessao
    // (localizacao): parados no teardown.
    SandboxResourceAdapters.Session resourceSession;
}
