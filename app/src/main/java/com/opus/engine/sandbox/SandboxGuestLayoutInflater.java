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
 * Inflater do guest: clone com Factory2/classloader
 * da sessao e decor AppCompat sem action_bar interno
 * tratado apos inflar (ver SandboxContextServices).
 */
/**
 * Inflater do guest: clone preserva Factory2/classloader
 * como o PhoneLayoutInflater, e toda janela do guest
 * (tela, dialogo AppCompat/Material, bottom sheet)
 * infla o decor por ele. Popup/menu tambem clonam
 * daqui, mas nao inflam decor de janela (root nao e
 * DecorView), entao nao sao tocados.
 */
final class SandboxGuestLayoutInflater
        extends LayoutInflater {
    final SandboxContext owner;

    SandboxGuestLayoutInflater(LayoutInflater original,
                        Context context,
                        SandboxContext owner) {
        super(original, context);
        this.owner = owner;
    }

    @Override public LayoutInflater cloneInContext(
            Context newContext) {
        return new SandboxGuestLayoutInflater(this, newContext,
                owner);
    }

    // O LayoutInflater base resolve nome sem pacote so
    // como android.view.<nome>: o decor do framework
    // (screen_toolbar, com a topbar) usa <Toolbar> sem
    // pacote e quebrava com ClassNotFoundException
    // android.view.Toolbar. Quem fazia isso certo era
    // o PhoneLayoutInflater do sistema, com os prefixos
    // abaixo; replicar aqui mantem framework, AppCompat
    // (Factory/Factory2 seguem no caminho base) e
    // classes do guest (nome completo, classloader do
    // guest) inflando como antes.
    static final String[] CLASS_PREFIXES = {
            "android.widget.", "android.webkit.",
            "android.app.", "android.view." };

    @Override protected View onCreateView(
            String name, AttributeSet attrs)
            throws ClassNotFoundException {
        if (name.indexOf('.') >= 0) {
            return createView(name, null, attrs);
        }
        ClassNotFoundException last = null;
        for (String prefix : CLASS_PREFIXES) {
            try {
                return createView(name, prefix, attrs);
            } catch (ClassNotFoundException e) {
                last = e;
            }
        }
        throw last != null ? last
                : new ClassNotFoundException(name);
    }

    @Override public View inflate(int resource,
                                  ViewGroup root,
                                  boolean attachToRoot) {
        View view = super.inflate(resource, root,
                attachToRoot);
        if (owner != null) {
            owner.afterGuestDecorInflate(resource, root,
                    view);
        }
        return view;
    }
}
