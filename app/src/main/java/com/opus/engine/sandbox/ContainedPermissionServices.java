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
 * Servicos contidos de permissao/conta: appops pelo
 * toggle, contas vazias e installer local.
 */
final class ContainedPermissionServices {

    final SandboxContainedHandler h;

    ContainedPermissionServices(SandboxContainedHandler h) {
        this.h = h;
    }

    // ---- appops pelo toggle ----

    Object handleAppOps(String name,
            java.lang.reflect.Method method, Object[] args) {
        if (name.contains("checkOperation")
                || name.contains("noteOperation")
                || name.contains("noteProxyOperation")
                || name.contains("startOperation")
                || name.contains("startProxyOperation")) {
            int mode = appOpMode(args);
            // startOperation devolve token IBinder
            // (null = ignorado), nao o modo.
            if (method.getReturnType()
                    == android.os.IBinder.class) {
                return mode == 0
                        ? new android.os.Binder() : null;
            }
            return mode;
        }
        if (name.startsWith("finishOperation")
                || name.startsWith("setMode")
                || name.startsWith("setUidMode")
                || name.startsWith("resetAllModes")
                || name.contains("WatchingMode")
                || name.contains("watching")) {
            return null;
        }
        if ("checkPackage".equals(name)) {
            for (Object arg : args) {
                if (arg instanceof String
                        && !h.ctx.getPackageName().equals(arg)) {
                    throw new SecurityException(
                            "Specified package " + arg
                                    + " under uid "
                                    + android.os.Process
                                            .myUid()
                                    + " but it is really "
                                    + h.ctx.getPackageName());
                }
            }
            return null;
        }
        if (name.contains("getOpsForPackage")
                || name.contains("getPackageOps")
                || name.contains("getUidOps")
                || name.contains("getPackagesForOps")) {
            return new ArrayList<Object>();
        }
        if ("isOperationActive".equals(name)) {
            return false;
        }
        return SandboxContext.NOT_HANDLED;
    }

    int appOpMode(Object[] args) {
        String permission = null;
        for (Object arg : args) {
            if (arg instanceof String
                    && ((String) arg).startsWith(
                            "android:")) {
                permission = permissionForOpString(
                        (String) arg);
                break;
            }
            if (arg instanceof Integer) {
                permission = permissionForOpCode(
                        (Integer) arg);
                if (permission != null) break;
            }
        }
        if (permission == null) return 0;
        return h.ctx.checkSelfPermission(permission)
                == PackageManager.PERMISSION_GRANTED
                ? 0 : 1;
    }

    String permissionForOpString(String op) {
        if ("android:camera".equals(op)) {
            return "android.permission.CAMERA";
        }
        if ("android:record_audio".equals(op)) {
            return "android.permission.RECORD_AUDIO";
        }
        if ("android:fine_location".equals(op)
                || "android:gps".equals(op)
                || "android:monitor_location".equals(op)
                || "android:monitor_high_power_location"
                        .equals(op)) {
            return "android.permission"
                    + ".ACCESS_FINE_LOCATION";
        }
        if ("android:coarse_location".equals(op)) {
            return "android.permission"
                    + ".ACCESS_COARSE_LOCATION";
        }
        if ("android:read_contacts".equals(op)) {
            return "android.permission.READ_CONTACTS";
        }
        if ("android:read_call_log".equals(op)) {
            return "android.permission.READ_CALL_LOG";
        }
        if ("android:read_calendar".equals(op)) {
            return "android.permission.READ_CALENDAR";
        }
        if ("android:read_sms".equals(op)) {
            return "android.permission.READ_SMS";
        }
        if ("android:read_external_storage".equals(op)) {
            return "android.permission"
                    + ".READ_EXTERNAL_STORAGE";
        }
        if ("android:write_external_storage".equals(op)) {
            return "android.permission"
                    + ".WRITE_EXTERNAL_STORAGE";
        }
        if ("android:read_media_images".equals(op)) {
            return "android.permission.READ_MEDIA_IMAGES";
        }
        if ("android:read_media_video".equals(op)) {
            return "android.permission.READ_MEDIA_VIDEO";
        }
        if ("android:read_media_audio".equals(op)) {
            return "android.permission.READ_MEDIA_AUDIO";
        }
        if ("android:post_notification".equals(op)) {
            return "android.permission.POST_NOTIFICATIONS";
        }
        if ("android:body_sensors".equals(op)) {
            return "android.permission.BODY_SENSORS";
        }
        if ("android:activity_recognition".equals(op)) {
            return "android.permission"
                    + ".ACTIVITY_RECOGNITION";
        }
        if ("android:bluetooth_scan".equals(op)) {
            return "android.permission.BLUETOOTH_SCAN";
        }
        if ("android:bluetooth_connect".equals(op)) {
            return "android.permission.BLUETOOTH_CONNECT";
        }
        if ("android:bluetooth_advertise".equals(op)) {
            return "android.permission"
                    + ".BLUETOOTH_ADVERTISE";
        }
        if ("android:wake_lock".equals(op)) {
            return "android.permission.WAKE_LOCK";
        }
        if ("android:get_accounts".equals(op)) {
            return "android.permission.GET_ACCOUNTS";
        }
        if ("android:read_phone_state".equals(op)) {
            return "android.permission.READ_PHONE_STATE";
        }
        if ("android:call_phone".equals(op)) {
            return "android.permission.CALL_PHONE";
        }
        if ("android:send_sms".equals(op)) {
            return "android.permission.SEND_SMS";
        }
        if ("android:read_phone_numbers".equals(op)) {
            return "android.permission"
                    + ".READ_PHONE_NUMBERS";
        }
        if ("android:write_settings".equals(op)) {
            return "android.permission.WRITE_SETTINGS";
        }
        if ("android:system_alert_window".equals(op)) {
            return "android.permission"
                    + ".SYSTEM_ALERT_WINDOW";
        }
        if ("android:request_install_packages"
                .equals(op)) {
            return "android.permission"
                    + ".REQUEST_INSTALL_PACKAGES";
        }
        if ("android:schedule_exact_alarm".equals(op)) {
            return "android.permission"
                    + ".SCHEDULE_EXACT_ALARM";
        }
        if ("android:access_media_location"
                .equals(op)) {
            return "android.permission"
                    + ".ACCESS_MEDIA_LOCATION";
        }
        if ("android:manage_external_storage"
                .equals(op)) {
            return "android.permission"
                    + ".MANAGE_EXTERNAL_STORAGE";
        }
        if ("android:use_full_screen_intent"
                .equals(op)) {
            return "android.permission"
                    + ".USE_FULL_SCREEN_INTENT";
        }
        if ("android:access_notification_policy"
                .equals(op)) {
            return "android.permission"
                    + ".ACCESS_NOTIFICATION_POLICY";
        }
        return null;
    }

    String permissionForOpCode(int code) {
        switch (code) {
            case 0:
                return "android.permission"
                        + ".ACCESS_COARSE_LOCATION";
            case 1:
            case 2:
            case 41:
            case 42:
                return "android.permission"
                        + ".ACCESS_FINE_LOCATION";
            case 4:
                return "android.permission.READ_CONTACTS";
            case 6:
                return "android.permission.READ_CALL_LOG";
            case 8:
                return "android.permission.READ_CALENDAR";
            case 11:
                return "android.permission"
                        + ".POST_NOTIFICATIONS";
            case 13:
                return "android.permission.CALL_PHONE";
            case 14:
                return "android.permission.READ_SMS";
            case 26:
                return "android.permission.CAMERA";
            case 27:
                return "android.permission.RECORD_AUDIO";
            case 40:
                return "android.permission.WAKE_LOCK";
            case 51:
                return "android.permission"
                        + ".READ_PHONE_STATE";
            case 56:
                return "android.permission.BODY_SENSORS";
            case 59:
                return "android.permission"
                        + ".READ_EXTERNAL_STORAGE";
            case 60:
                return "android.permission"
                        + ".WRITE_EXTERNAL_STORAGE";
            case 62:
                return "android.permission.GET_ACCOUNTS";
            case 77:
                return "android.permission.BLUETOOTH_SCAN";
            case 79:
                return "android.permission"
                        + ".ACTIVITY_RECOGNITION";
            case 81:
                return "android.permission"
                        + ".READ_MEDIA_AUDIO";
            case 83:
                return "android.permission"
                        + ".READ_MEDIA_VIDEO";
            case 85:
                return "android.permission"
                        + ".READ_MEDIA_IMAGES";
            case 97:
                return "android.permission"
                        + ".BLUETOOTH_CONNECT";
            case 100:
                return "android.permission"
                        + ".BLUETOOTH_ADVERTISE";
            default:
                return null;
        }
    }

    // ---- contas: nenhuma, sem vazar as do aparelho ----

    Object handleAccount(String name,
            java.lang.reflect.Method method, Object[] args) {
        if (name.contains("getAccounts")
                || name.contains("getAccountsByType")) {
            return new android.accounts.Account[0];
        }
        if ("getAuthenticatorTypes".equals(name)) {
            return new android.accounts
                    .AuthenticatorDescription[0];
        }
        if (name.contains("addAccount")
                || name.contains("getAuthToken")
                || name.contains("confirmCredentials")
                || name.contains("updateCredentials")
                || name.contains("editProperties")
                || name.contains("startAddAccountSession")
                || name.contains(
                        "startUpdateCredentialsSession")) {
            Bundle error = new Bundle();
            error.putInt("errorCode", 5);
            error.putString("errorMessage",
                    "No account in preview session");
            return error;
        }
        if (name.contains("removeAccount")) {
            return method.getReturnType() == boolean.class
                    ? Boolean.TRUE
                    : h.defaultValue(method.getReturnType());
        }
        if ("hasFeatures".equals(name)) {
            return false;
        }
        if (name.startsWith("set")
                && method.getReturnType() == boolean.class) {
            return true;
        }
        if ("getPassword".equals(name)
                || "getUserData".equals(name)
                || "peekAuthToken".equals(name)) {
            return null;
        }
        return SandboxContext.NOT_HANDLED;
    }

    // ---- instalador contido ----

    Object handleInstaller(String name,
            java.lang.reflect.Method method, Object[] args) {
        if ("getMySessions".equals(name)
                || "getAllSessions".equals(name)) {
            return h.parceledList(new ArrayList<Object>());
        }
        if ("getSessionInfo".equals(name)) {
            return null;
        }
        if (name.contains("createSession")
                || name.contains("openSession")
                || name.contains("installExistingPackage")) {
            h.ctx.logContainedOnce("installer-action",
                    "Instalacao pelo guest contida no "
                            + "preview: " + name);
            throw new SecurityException(
                    "Package install contained in "
                            + "preview");
        }
        if (name.contains("uninstall")
                || name.contains("abandonSession")
                || name.contains("setPermissionsResult")) {
            h.ctx.logContainedOnce("installer-action",
                    "Instalacao pelo guest contida no "
                            + "preview: " + name);
            return null;
        }
        return SandboxContext.NOT_HANDLED;
    }
}
