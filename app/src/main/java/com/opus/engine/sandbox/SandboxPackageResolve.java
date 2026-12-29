package com.opus.engine.sandbox;

import com.opus.engine.EngineTexts;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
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
 * Resolucao de intents do guest: activities,
 * receivers, servicos e providers que casam com o
 * manifest, como o PackageManager real.
 */
final class SandboxPackageResolve {

    final SandboxPackageManager pm;

    SandboxPackageResolve(SandboxPackageManager pm) {
        this.pm = pm;
    }

    ResolveInfo resolveOf(ActivityInfo info) {
        ResolveInfo out = new ResolveInfo();
        out.activityInfo = pm.copyActivity(info);
        out.labelRes = info.labelRes;
        out.nonLocalizedLabel = info.nonLocalizedLabel;
        out.icon = info.icon;
        out.resolvePackageName = pm.manifest.packageName;
        out.priority = 0;
        out.preferredOrder = 0;
        out.match = 0;
        out.isDefault = true;
        return out;
    }

    List<ResolveInfo> guestActivities(Intent intent) {
        return guestActivities(intent, 0);
    }

    /** Casa como o PM real: componente exato, ou filtro
     *  conhecido (action/category/scheme da fonte).
     *  Activity de biblioteca sem filtro conhecido entra
     *  (manifest mesclado nao esta na fonte); conhecida
     *  que nao casa sai — antes qualquer action devolvia
     *  todas e resolveActivity pegava a primeira. */
    List<ResolveInfo> guestActivities(Intent intent,
                                              int flags) {
        List<ResolveInfo> out = new ArrayList<ResolveInfo>();
        if (pm.manifest.archiveInfo == null
                || pm.manifest.archiveInfo.activities == null) {
            return out;
        }
        if (!pm.applicationEnabledNow()
                && (flags & PackageManager.MATCH_DISABLED_COMPONENTS) == 0) {
            return out;
        }
        ComponentName component = intent == null
                ? null : intent.getComponent();
        for (ActivityInfo info : pm.manifest.archiveInfo.activities) {
            if (info == null) continue;
            if (!pm.componentEnabled(info.name, info.enabled)
                    && (flags & PackageManager.MATCH_DISABLED_COMPONENTS)
                            == 0) {
                continue;
            }
            if (component != null) {
                if (!component.getClassName().equals(info.name)
                        && !component.getClassName().equals(
                                pm.manifest.activityAliases
                                        .get(info.name))) {
                    continue;
                }
            } else if (!matchesFilter(intent,
                    pm.manifest.activityActions.get(info.name),
                    pm.manifest.activityCategories.get(info.name),
                    pm.manifest.activitySchemes.get(info.name),
                    info.name)) {
                continue;
            }
            out.add(resolveOf(info));
        }
        return out;
    }

    /** Activities do guest cujo filtro conhecido casa
     *  com intent implicito (action customizada/deep
     *  link): PM real as enxerga, host nao. */
    List<ResolveInfo> guestKnownMatches(Intent intent) {
        List<ResolveInfo> out = new ArrayList<ResolveInfo>();
        if (intent == null || intent.getAction() == null
                || pm.manifest.archiveInfo == null
                || pm.manifest.archiveInfo.activities == null) {
            return out;
        }
        for (ActivityInfo info
                : pm.manifest.archiveInfo.activities) {
            if (info == null) continue;
            List<String> actions =
                    pm.manifest.activityActions.get(info.name);
            if (actions == null
                    || !actions.contains(intent.getAction())) {
                continue;
            }
            if (matchesFilter(intent, actions,
                    pm.manifest.activityCategories.get(info.name),
                    pm.manifest.activitySchemes.get(info.name),
                    info.name)) {
                out.add(resolveOf(info));
            }
        }
        return out;
    }

    boolean matchesFilter(Intent intent,
            List<String> actions, List<String> categories,
            List<String> schemes, String className) {
        if (intent == null) return true;
        String action = intent.getAction();
        boolean launcherQuery = Intent.ACTION_MAIN.equals(action)
                && intent.hasCategory(
                        Intent.CATEGORY_LAUNCHER);
        if (launcherQuery) {
            return className.equals(pm.manifest.launcherActivity)
                    || className.equals(pm.manifest.activityAliases
                            .get(pm.manifest.launcherActivity));
        }
        if (actions == null) {
            // Activity da fonte sem intent-filter so casa
            // com intent explicito. Filtro desconhecido
            // (biblioteca, fora da fonte): nao exclui.
            return !pm.manifest.activities.contains(className);
        }
        if (action != null && !actions.contains(action)) {
            return false;
        }
        if (intent.getCategories() != null
                && categories != null
                && !categories.isEmpty()) {
            for (String category : intent.getCategories()) {
                if (!categories.contains(category)) {
                    return false;
                }
            }
        }
        String scheme = intent.getScheme();
        if (scheme != null && schemes != null
                && !schemes.isEmpty()
                && !schemes.contains(scheme)) {
            return false;
        }
        return true;
    }

    boolean intentTargetsGuest(Intent intent) {
        if (intent == null) return false;
        if (pm.isGuest(intent.getComponent())) return true;
        if (pm.isGuest(intent.getPackage())) return true;
        return Intent.ACTION_MAIN.equals(intent.getAction())
                && intent.hasCategory(Intent.CATEGORY_LAUNCHER)
                && intent.getComponent() == null
                && intent.getPackage() == null;
    }

    public List<ResolveInfo> queryIntentActivities(
            Intent intent, int flags) {
        if (pm.isGuest(intent == null ? null : intent.getComponent())
                || pm.isGuest(intent == null ? null
                        : intent.getPackage())) {
            return guestActivities(intent, flags);
        }
        if (pm.isHost(intent == null ? null : intent.getComponent())
                || pm.isHost(intent == null ? null
                        : intent.getPackage())) {
            return new ArrayList<ResolveInfo>();
        }
        List<ResolveInfo> out = pm.withoutHost(
                pm.host.queryIntentActivities(intent, flags));
        for (ResolveInfo guestMatch
                : guestKnownMatches(intent)) {
            boolean present = false;
            for (ResolveInfo existing : out) {
                if (existing.activityInfo != null
                        && guestMatch.activityInfo != null
                        && existing.activityInfo.name.equals(
                                guestMatch.activityInfo.name)
                        && pm.manifest.packageName.equals(
                                existing.activityInfo
                                        .packageName)) {
                    present = true;
                    break;
                }
            }
            if (!present) out.add(guestMatch);
        }
        if (intentTargetsGuest(intent)) {
            ActivityInfo launcher = pm.manifest.archiveActivity(
                    pm.manifest.launcherActivity);
            if (launcher != null) out.add(0, resolveOf(launcher));
        } else if (out.isEmpty() && intent != null
                && pm.manifest.queryActions.contains(
                        intent.getAction())) {
            pm.logOnce("pm-query-visibility|"
                            + intent.getAction(),
                    EngineTexts.t("s_tx_eng_115", "queryIntentActivities({0}) vazio no preview (visibilidade da IDE)",
                            intent.getAction()));
        }
        return out;
    }

    public ResolveInfo resolveActivity(Intent intent,
                                                 int flags) {
        if (pm.isGuest(intent == null ? null : intent.getComponent())
                || pm.isGuest(intent == null ? null
                        : intent.getPackage())) {
            List<ResolveInfo> found =
                    guestActivities(intent, flags);
            return found.isEmpty() ? null : found.get(0);
        }
        if (pm.isHost(intent == null ? null : intent.getComponent())
                || pm.isHost(intent == null ? null
                        : intent.getPackage())) {
            return null;
        }
        List<ResolveInfo> guestMatches =
                guestKnownMatches(intent);
        String action = intent == null ? null
                : intent.getAction();
        if (!guestMatches.isEmpty() && action != null
                && !action.startsWith("android.")) {
            return guestMatches.get(0);
        }
        ResolveInfo resolved = pm.host.resolveActivity(intent, flags);
        if (resolved != null && resolved.activityInfo != null
                && pm.isHost(resolved.activityInfo.packageName)) {
            List<ResolveInfo> alternatives = pm.withoutHost(
                    pm.host.queryIntentActivities(intent, flags));
            if (!alternatives.isEmpty()) {
                return alternatives.get(0);
            }
            return guestMatches.isEmpty()
                    ? null : guestMatches.get(0);
        }
        if (resolved == null && !guestMatches.isEmpty()) {
            return guestMatches.get(0);
        }
        return resolved;
    }

    public List<ResolveInfo> queryBroadcastReceivers(
            Intent intent, int flags) {
        if (pm.isGuest(intent == null ? null : intent.getComponent())
                || pm.isGuest(intent == null ? null
                        : intent.getPackage())) {
            List<ResolveInfo> out = new ArrayList<ResolveInfo>();
            if (pm.manifest.archiveInfo != null
                    && pm.manifest.archiveInfo.receivers != null) {
                for (ActivityInfo info
                        : pm.manifest.archiveInfo.receivers) {
                    if (info == null) continue;
                    if (!pm.componentEnabled(info.name,
                            info.enabled)
                            && (flags
                                    & PackageManager.MATCH_DISABLED_COMPONENTS)
                                    == 0) {
                        continue;
                    }
                    if (intent.getComponent() != null
                            && !intent.getComponent()
                                    .getClassName()
                                    .equals(info.name)) {
                        continue;
                    }
                    if (intent.getComponent() == null
                            && !matchesFilter(intent,
                                    pm.manifest.receiverActions
                                            .get(info.name),
                                    pm.manifest.receiverCategories
                                            .get(info.name),
                                    null, info.name)) {
                        continue;
                    }
                    out.add(resolveOf(info));
                }
            }
            return out;
        }
        if (pm.isHost(intent == null ? null : intent.getComponent())
                || pm.isHost(intent == null ? null
                        : intent.getPackage())) {
            return new ArrayList<ResolveInfo>();
        }
        return pm.withoutHost(
                pm.host.queryBroadcastReceivers(intent, flags));
    }

    public List<ResolveInfo> queryIntentServices(
            Intent intent, int flags) {
        if (pm.isGuest(intent == null ? null : intent.getComponent())
                || pm.isGuest(intent == null ? null
                        : intent.getPackage())) {
            List<ResolveInfo> out = new ArrayList<ResolveInfo>();
            if (pm.manifest.archiveInfo != null
                    && pm.manifest.archiveInfo.services != null) {
                for (ServiceInfo info
                        : pm.manifest.archiveInfo.services) {
                    if (info == null) continue;
                    if (!pm.componentEnabled(info.name,
                            info.enabled)
                            && (flags
                                    & PackageManager.MATCH_DISABLED_COMPONENTS)
                                    == 0) {
                        continue;
                    }
                    if (intent.getComponent() != null
                            && !intent.getComponent()
                                    .getClassName()
                                    .equals(info.name)) {
                        continue;
                    }
                    if (intent.getComponent() == null
                            && !matchesFilter(intent,
                                    pm.manifest.serviceActions
                                            .get(info.name),
                                    pm.manifest.serviceCategories
                                            .get(info.name),
                                    null, info.name)) {
                        continue;
                    }
                    ResolveInfo resolve = new ResolveInfo();
                    ServiceInfo copy = new ServiceInfo(info);
                    copy.applicationInfo =
                            pm.guestApplicationInfo();
                    copy.enabled = pm.componentEnabled(info.name,
                            info.enabled);
                    resolve.serviceInfo = copy;
                    resolve.labelRes = info.labelRes;
                    resolve.nonLocalizedLabel =
                            info.nonLocalizedLabel;
                    resolve.icon = info.icon;
                    resolve.resolvePackageName =
                            pm.manifest.packageName;
                    out.add(resolve);
                }
            }
            return out;
        }
        if (pm.isHost(intent == null ? null : intent.getComponent())
                || pm.isHost(intent == null ? null
                        : intent.getPackage())) {
            return new ArrayList<ResolveInfo>();
        }
        return pm.withoutHost(
                pm.host.queryIntentServices(intent, flags));
    }

    public ResolveInfo resolveService(Intent intent,
                                                int flags) {
        if (pm.isGuest(intent == null ? null : intent.getComponent())
                || pm.isGuest(intent == null ? null
                        : intent.getPackage())) {
            List<ResolveInfo> found =
                    queryIntentServices(intent, flags);
            return found.isEmpty() ? null : found.get(0);
        }
        if (pm.isHost(intent == null ? null : intent.getComponent())
                || pm.isHost(intent == null ? null
                        : intent.getPackage())) {
            return null;
        }
        ResolveInfo resolved = pm.host.resolveService(intent, flags);
        if (resolved != null && resolved.serviceInfo != null
                && pm.isHost(resolved.serviceInfo.packageName)) {
            return null;
        }
        return resolved;
    }

    public List<ResolveInfo> queryIntentContentProviders(
            Intent intent, int flags) {
        if (pm.isGuest(intent == null ? null : intent.getPackage())) {
            List<ResolveInfo> out = new ArrayList<ResolveInfo>();
            for (ProviderInfo info : pm.queryContentProviders(
                    null, 0, flags)) {
                ResolveInfo resolve = new ResolveInfo();
                resolve.providerInfo = info;
                resolve.resolvePackageName = pm.manifest.packageName;
                out.add(resolve);
            }
            return out;
        }
        if (pm.isHost(intent == null ? null : intent.getPackage())) {
            return new ArrayList<ResolveInfo>();
        }
        return pm.withoutHost(
                pm.host.queryIntentContentProviders(intent, flags));
    }

    public ResolveInfo resolveActivity(
            Intent intent, PackageManager.ResolveInfoFlags flags) {
        return resolveActivity(intent, (int) flags.getValue());
    }

    public List<ResolveInfo> queryIntentActivities(
            Intent intent, PackageManager.ResolveInfoFlags flags) {
        return queryIntentActivities(intent,
                (int) flags.getValue());
    }

    public List<ResolveInfo> queryBroadcastReceivers(
            Intent intent, PackageManager.ResolveInfoFlags flags) {
        return queryBroadcastReceivers(intent,
                (int) flags.getValue());
    }

    public ResolveInfo resolveService(
            Intent intent, PackageManager.ResolveInfoFlags flags) {
        return resolveService(intent, (int) flags.getValue());
    }

    public List<ResolveInfo> queryIntentServices(
            Intent intent, PackageManager.ResolveInfoFlags flags) {
        return queryIntentServices(intent,
                (int) flags.getValue());
    }

    public List<ResolveInfo>
            queryIntentContentProviders(
                    Intent intent, PackageManager.ResolveInfoFlags flags) {
        return queryIntentContentProviders(intent,
                (int) flags.getValue());
    }
}
