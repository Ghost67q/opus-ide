package com.opus.engine.sandbox;

import com.opus.engine.EngineTexts;
import com.opus.engine.preview.PreviewInspector;
import android.app.Activity;
import android.app.AppComponentFactory;
import android.app.Instrumentation;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentProvider;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.content.res.AssetManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import dalvik.system.DexClassLoader;

/**
 * Tela do guest na pilha da sessao: Activity, tema,
 * token proprio e token de janela do host.
 */
final class SandboxEntry {
    Activity activity;
    ActivityInfo info;
    /** Base da tela com o tema dela (forActivity). */
    SandboxContext baseContext;
    int theme;
    String themeOrigin = "";
    Intent intent;
    Activity caller;
    int requestCode = -1;
    Bundle savedState;
    /** Identidade do guest p/ finish/permissoes/start:
     *  token proprio, nunca o da IDE (contencao). */
    IBinder token = new android.os.Binder();
    /** Token da janela: o real do host do preview, p/
     *  dialogo/popup do guest nao cair em BadToken. */
    IBinder windowToken;
    int requestedOrientation =
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
    View decor;
    /** Ponte takeSurface/takeInputQueue da janela
     *  (NativeActivity/nativo), null sem pedido. */
    SandboxWindowSurface windowSurface;
    boolean started;
    boolean resumed;
    boolean destroyed;
}
