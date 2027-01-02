package com.opus.engine.sandbox;

import android.content.ContentResolver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.AssetManager;

/**
 * Base do contexto de aplicacao que o Chromium guarda
 * uma vez por processo (ContextUtils). O provider do
 * WebView ignora o contexto da WebView e guarda a
 * Application real do processo (a da IDE) embrulhada;
 * SandboxLaunch troca a base desse embrulho por este
 * wrapper. Identidade, assets e classloader delegam
 * pro guest da sessao atual — e assim que
 * file:///android_asset/ (AndroidProtocolHandler:
 * ContextUtils.getApplicationContext().getAssets())
 * resolve nos assets do guest, nao nos da IDE.
 * Trocar de projeto troca o delegado, sem
 * reinicializar o Chromium. Sem sessao, delega ao
 * host: WebView da IDE depois do preview nao herda
 * asset do guest.
 *
 * Recursos, servicos e pastas de dados ficam no host
 * de proposito: a UI interna do Chromium (selecao,
 * busca) resolve recursos no AssetManager do host,
 * onde o framework ja adicionou o caminho do
 * provider do WebView — o AssetManager do guest nao
 * tem esse caminho e trocar quebraria essa UI. E o
 * perfil/dados do Chromium ja nasceu nas pastas do
 * host com suffix por projeto; mover no meio do
 * processo dessincronizaria o perfil aberto.
 */
final class SandboxWebViewContext extends ContextWrapper {

    static volatile SandboxContext guest;

    SandboxWebViewContext(Context host) {
        super(host);
    }

    private SandboxContext guest() {
        return guest;
    }

    @Override public Context getApplicationContext() {
        return this;
    }

    @Override public AssetManager getAssets() {
        SandboxContext g = guest();
        return g != null ? g.getAssets() : super.getAssets();
    }

    @Override public ClassLoader getClassLoader() {
        SandboxContext g = guest();
        return g != null ? g.getClassLoader()
                : super.getClassLoader();
    }

    @Override public String getPackageName() {
        SandboxContext g = guest();
        return g != null ? g.getPackageName()
                : super.getPackageName();
    }

    @Override public ApplicationInfo getApplicationInfo() {
        SandboxContext g = guest();
        return g != null ? g.getApplicationInfo()
                : super.getApplicationInfo();
    }

    @Override public PackageManager getPackageManager() {
        SandboxContext g = guest();
        return g != null ? g.getPackageManager()
                : super.getPackageManager();
    }

    @Override public ContentResolver getContentResolver() {
        SandboxContext g = guest();
        return g != null ? g.getContentResolver()
                : super.getContentResolver();
    }

    @Override public String getPackageCodePath() {
        SandboxContext g = guest();
        return g != null ? g.getPackageCodePath()
                : super.getPackageCodePath();
    }

    @Override public String getPackageResourcePath() {
        SandboxContext g = guest();
        return g != null ? g.getPackageResourcePath()
                : super.getPackageResourcePath();
    }
}
