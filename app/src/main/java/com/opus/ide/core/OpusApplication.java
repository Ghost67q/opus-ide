package com.opus.ide.core;

import android.app.Application;
import android.content.Context;

import com.opus.engine.CrashLogger;

import rikka.shizuku.ShizukuProvider;

/**
 * Application da IDE.
 *
 * O bloco estático roda antes do ShizukuProvider.onCreate():
 * desliga a inicialização automática do Sui (Magisk), que a IDE
 * não usa — só o Shizuku. Isso evita caminho de crash na abertura
 * quando o Shizuku está ligado.
 *
 * Guard de processo: no :preview quem roda é o guest. Crash
 * lá é do preview (caixa-preta + morte detectada pela IDE
 * pelo binder), não da IDE — CrashLogger não instala, senão
 * crash do guest abriria a tela de crash da IDE e encerraria
 * o processo como se a IDE tivesse caído. onTrimMemory segue
 * nos dois: no :preview ele entrega pressão de memória ao
 * guest da sessão ativa daquele processo.
 */
public class OpusApplication extends Application {

    static {
        try {
            ShizukuProvider.disableAutomaticSuiInitialization();
        } catch (Throwable ignored) {}
    }

    /** Nome do processo atual ("" se não der pra saber). */
    public static String processName(Context ctx) {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                String name = Application.getProcessName();
                return name == null ? "" : name;
            }
        } catch (Throwable ignored) {}
        try {
            android.app.ActivityManager am =
                    (android.app.ActivityManager) ctx
                            .getSystemService(
                                    Context.ACTIVITY_SERVICE);
            if (am != null) {
                for (android.app.ActivityManager
                        .RunningAppProcessInfo info
                        : am.getRunningAppProcesses()) {
                    if (info.pid
                            == android.os.Process.myPid()) {
                        return info.processName == null
                                ? "" : info.processName;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return "";
    }

    public static boolean isPreviewProcess(Context ctx) {
        return processName(ctx).endsWith(":preview");
    }

    @Override
    public void onCreate() {
        super.onCreate();
        if (!isPreviewProcess(this)) {
            CrashLogger.install(this);
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        com.opus.engine.sandbox.SandboxRunner.lowMemoryActive();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        // Pressão de memória: preview solta o guest limpo em
        // vez de a IDE morrer junto com ele.
        com.opus.engine.sandbox.SandboxRunner.trimActive(level);
    }
}
