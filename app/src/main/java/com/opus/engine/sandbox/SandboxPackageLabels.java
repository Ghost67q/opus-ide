package com.opus.engine.sandbox;

import com.opus.engine.EngineTexts;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageItemInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.content.pm.Signature;
import android.content.pm.VersionedPackage;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.graphics.drawable.Drawable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Label, icone e Resources do guest a partir dos
 * recursos dele (nunca os da IDE).
 */
final class SandboxPackageLabels {

    final SandboxPackageManager pm;

    SandboxPackageLabels(SandboxPackageManager pm) {
        this.pm = pm;
    }

    // ---- label / icone nos Resources do guest ----

    CharSequence guestLabel(int labelRes,
                                    CharSequence nonLocalized) {
        if (nonLocalized != null) return nonLocalized;
        if (labelRes != 0) {
            try {
                return pm.context.getResources().getText(labelRes);
            } catch (Throwable ignored) {}
        }
        return pm.manifest.packageName;
    }

    Drawable guestDrawable(int resId) {
        if (resId != 0) {
            try {
                Drawable drawable = pm.context.getResources()
                        .getDrawable(resId, null);
                if (drawable != null) return drawable;
            } catch (Throwable ignored) {}
        }
        return pm.host.getDefaultActivityIcon();
    }

    public CharSequence getApplicationLabel(
            ApplicationInfo info) {
        if (info != null && pm.isGuest(info.packageName)) {
            return guestLabel(info.labelRes,
                    info.nonLocalizedLabel);
        }
        if (info != null && pm.isHost(info.packageName)) {
            return info.packageName;
        }
        return pm.host.getApplicationLabel(info);
    }

    public Drawable getApplicationIcon(
            ApplicationInfo info) {
        if (info != null && pm.isGuest(info.packageName)) {
            return guestDrawable(info.icon);
        }
        if (info != null && pm.isHost(info.packageName)) {
            return pm.host.getDefaultActivityIcon();
        }
        return pm.host.getApplicationIcon(info);
    }

    public Drawable getApplicationIcon(String packageName)
            throws PackageManager.NameNotFoundException {
        if (pm.isGuest(packageName)) {
            return guestDrawable(
                    pm.guestApplicationInfo().icon);
        }
        if (pm.isHost(packageName)) {
            throw new PackageManager.NameNotFoundException(packageName);
        }
        return pm.host.getApplicationIcon(packageName);
    }

    public Drawable getApplicationBanner(
            ApplicationInfo info) {
        if (info != null && pm.isGuest(info.packageName)) {
            return info.banner == 0 ? null
                    : guestDrawable(info.banner);
        }
        if (info != null && pm.isHost(info.packageName)) {
            return null;
        }
        return pm.host.getApplicationBanner(info);
    }

    public Drawable getApplicationBanner(
            String packageName) throws PackageManager.NameNotFoundException {
        if (pm.isGuest(packageName)) {
            int banner = pm.guestApplicationInfo().banner;
            return banner == 0 ? null : guestDrawable(banner);
        }
        if (pm.isHost(packageName)) {
            throw new PackageManager.NameNotFoundException(packageName);
        }
        return pm.host.getApplicationBanner(packageName);
    }

    public Drawable getApplicationLogo(
            ApplicationInfo info) {
        if (info != null && pm.isGuest(info.packageName)) {
            return info.logo == 0 ? null
                    : guestDrawable(info.logo);
        }
        if (info != null && pm.isHost(info.packageName)) {
            return null;
        }
        return pm.host.getApplicationLogo(info);
    }

    public Drawable getApplicationLogo(String packageName)
            throws PackageManager.NameNotFoundException {
        if (pm.isGuest(packageName)) {
            int logo = pm.guestApplicationInfo().logo;
            return logo == 0 ? null : guestDrawable(logo);
        }
        if (pm.isHost(packageName)) {
            throw new PackageManager.NameNotFoundException(packageName);
        }
        return pm.host.getApplicationLogo(packageName);
    }

    public Drawable getActivityIcon(ComponentName component)
            throws PackageManager.NameNotFoundException {
        if (pm.isHost(component)) {
            throw new PackageManager.NameNotFoundException(
                    component.flattenToString());
        }
        if (pm.isGuest(component)) {
            ActivityInfo info = pm.getActivityInfo(component, 0);
            return guestDrawable(info.icon != 0 ? info.icon
                    : info.applicationInfo.icon);
        }
        return pm.host.getActivityIcon(component);
    }

    public Drawable getActivityIcon(Intent intent)
            throws PackageManager.NameNotFoundException {
        if (intent != null && pm.isHost(intent.getComponent())) {
            throw new PackageManager.NameNotFoundException(
                    intent.getComponent().flattenToString());
        }
        if (intent != null && pm.isGuest(intent.getComponent())) {
            return getActivityIcon(intent.getComponent());
        }
        return pm.host.getActivityIcon(intent);
    }

    public Drawable getActivityBanner(
            ComponentName component) throws PackageManager.NameNotFoundException {
        if (pm.isGuest(component)) {
            ActivityInfo info = pm.getActivityInfo(component, 0);
            return info.banner == 0 ? null
                    : guestDrawable(info.banner);
        }
        return pm.host.getActivityBanner(component);
    }

    public Drawable getActivityBanner(Intent intent)
            throws PackageManager.NameNotFoundException {
        if (intent != null && pm.isHost(intent.getComponent())) {
            throw new PackageManager.NameNotFoundException(
                    intent.getComponent().flattenToString());
        }
        if (intent != null && pm.isGuest(intent.getComponent())) {
            return getActivityBanner(intent.getComponent());
        }
        return pm.host.getActivityBanner(intent);
    }

    public Drawable getActivityLogo(ComponentName component)
            throws PackageManager.NameNotFoundException {
        if (pm.isHost(component)) {
            throw new PackageManager.NameNotFoundException(
                    component.flattenToString());
        }
        if (pm.isGuest(component)) {
            ActivityInfo info = pm.getActivityInfo(component, 0);
            return info.logo == 0 ? null
                    : guestDrawable(info.logo);
        }
        return pm.host.getActivityLogo(component);
    }

    public Drawable getActivityLogo(Intent intent)
            throws PackageManager.NameNotFoundException {
        if (intent != null && pm.isHost(intent.getComponent())) {
            throw new PackageManager.NameNotFoundException(
                    intent.getComponent().flattenToString());
        }
        if (intent != null && pm.isGuest(intent.getComponent())) {
            return getActivityLogo(intent.getComponent());
        }
        return pm.host.getActivityLogo(intent);
    }

    public Drawable loadItemIcon(PackageItemInfo item,
            ApplicationInfo appInfo) {
        String pkg = item != null ? item.packageName
                : appInfo != null ? appInfo.packageName
                : null;
        if (pm.isGuest(pkg)) {
            int icon = item != null && item.icon != 0
                    ? item.icon
                    : appInfo != null ? appInfo.icon : 0;
            return guestDrawable(icon);
        }
        if (pm.isHost(pkg)) {
            return pm.host.getDefaultActivityIcon();
        }
        Drawable real = hostLoadItem("loadItemIcon",
                item, appInfo);
        if (real != null) return real;
        return appInfo != null
                ? pm.host.getApplicationIcon(appInfo)
                : pm.host.getDefaultActivityIcon();
    }

    public Drawable loadItemLogo(PackageItemInfo item,
            ApplicationInfo appInfo) {
        String pkg = item != null ? item.packageName
                : appInfo != null ? appInfo.packageName
                : null;
        if (pm.isGuest(pkg)) {
            int logo = item != null && item.logo != 0
                    ? item.logo
                    : appInfo != null ? appInfo.logo : 0;
            return logo == 0 ? null : guestDrawable(logo);
        }
        if (pm.isHost(pkg)) return null;
        Drawable real = hostLoadItem("loadItemLogo",
                item, appInfo);
        return real != null ? real
                : appInfo != null
                ? pm.host.getApplicationLogo(appInfo)
                : null;
    }

    public Drawable loadItemBanner(PackageItemInfo item,
            ApplicationInfo appInfo) {
        String pkg = item != null ? item.packageName
                : appInfo != null ? appInfo.packageName
                : null;
        if (pm.isGuest(pkg)) {
            int banner = item != null && item.banner != 0
                    ? item.banner
                    : appInfo != null ? appInfo.banner : 0;
            return banner == 0 ? null
                    : guestDrawable(banner);
        }
        if (pm.isHost(pkg)) return null;
        Drawable real = hostLoadItem("loadItemBanner",
                item, appInfo);
        return real != null ? real
                : appInfo != null
                ? pm.host.getApplicationBanner(appInfo)
                : null;
    }

    /** Metodo oculto do PM real, por reflexao. */
    Drawable hostLoadItem(String name,
            PackageItemInfo item, ApplicationInfo appInfo) {
        try {
            java.lang.reflect.Method method = pm.host
                    .getClass().getMethod(name,
                            PackageItemInfo.class,
                            ApplicationInfo.class);
            return (Drawable) method.invoke(pm.host,
                    item, appInfo);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public Drawable getDrawable(String packageName,
                                          int resid,
                                          ApplicationInfo info) {
        if (pm.isGuest(packageName)) return guestDrawable(resid);
        if (pm.isHost(packageName)) return null;
        return pm.host.getDrawable(packageName, resid, info);
    }

    public CharSequence getText(String packageName,
                                          int resid,
                                          ApplicationInfo info) {
        if (pm.isGuest(packageName)) {
            try {
                return pm.context.getResources().getText(resid);
            } catch (Throwable e) {
                return null;
            }
        }
        return pm.isHost(packageName) ? null
                : pm.host.getText(packageName, resid, info);
    }

    public XmlResourceParser getXml(String packageName,
                                              int resid,
                                              ApplicationInfo info) {
        if (pm.isGuest(packageName)) {
            try {
                return pm.context.getResources().getXml(resid);
            } catch (Throwable e) {
                return null;
            }
        }
        return pm.isHost(packageName) ? null
                : pm.host.getXml(packageName, resid, info);
    }

    public Resources getResourcesForActivity(
            ComponentName component) throws PackageManager.NameNotFoundException {
        if (pm.isGuest(component)) return pm.context.getResources();
        if (pm.isHost(component)) {
            throw new PackageManager.NameNotFoundException(
                    component.flattenToString());
        }
        return pm.host.getResourcesForActivity(component);
    }

    public Resources getResourcesForApplication(
            ApplicationInfo info) throws PackageManager.NameNotFoundException {
        if (info != null && pm.isGuest(info.packageName)) {
            return pm.context.getResources();
        }
        if (info != null && pm.isHost(info.packageName)) {
            throw new PackageManager.NameNotFoundException(info.packageName);
        }
        return pm.host.getResourcesForApplication(info);
    }

    public Resources getResourcesForApplication(
            String packageName) throws PackageManager.NameNotFoundException {
        if (pm.isGuest(packageName)) return pm.context.getResources();
        if (pm.isHost(packageName)) {
            throw new PackageManager.NameNotFoundException(packageName);
        }
        return pm.host.getResourcesForApplication(packageName);
    }
}
