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
 * Pedido de intent externo aguardando decisao do
 * usuario no dialogo da IDE.
 */
/** Pedido externo aguardando decisão: um diálogo por
 *  vez, fila na ordem dos pedidos; settled garante
 *  decisão e resultado uma vez só. */
final class SandboxExternalRequest {
    Activity caller;
    String resultWho;
    Intent intent;
    int requestCode = -1;
    String description;
    String logDescription;
    long generation;
    final java.util.concurrent.atomic.AtomicBoolean settled =
            new java.util.concurrent.atomic.AtomicBoolean();
    Runnable dismissDialog;
}
