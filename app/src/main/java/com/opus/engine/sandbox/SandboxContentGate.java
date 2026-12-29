package com.opus.engine.sandbox;

import com.opus.engine.EngineTexts;
import android.content.ContentProvider;
import android.content.ContentProviderOperation;
import android.content.ContentProviderResult;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.OperationApplicationException;
import android.content.pm.PackageManager;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import java.io.FileNotFoundException;
import java.util.ArrayList;

/**
 * Gate de authorities sensiveis do guest: permissoes
 * de leitura/escrita pelo toggle, downloads locais e
 * ANDROID_ID sintetico.
 */
final class SandboxContentGate {

    final SandboxRoutingProvider provider;

    SandboxContentGate(SandboxRoutingProvider provider) {
        this.provider = provider;
    }

    /** Permissoes do toggle p/ authority sensivel, ou
     *  null se nao e gated. Leitura e escrita separadas:
     *  media aceita qualquer uma das de leitura de
     *  midia/armazenamento tambem na escrita (inserir
     *  midia propria nao exige WRITE no scoped
     *  storage); contatos/calendario/sms/call log
     *  exigem a WRITE_* correspondente. */
    String[] gatedPermissions(String authority,
                                      boolean write) {
        if (authority == null) return null;
        if ("media".equals(authority)
                || authority.startsWith(
                        "com.android.providers.media")) {
            return new String[]{
                    "android.permission.READ_MEDIA_IMAGES",
                    "android.permission.READ_MEDIA_VIDEO",
                    "android.permission.READ_MEDIA_AUDIO",
                    "android.permission"
                            + ".READ_EXTERNAL_STORAGE",
                    "android.permission"
                            + ".WRITE_EXTERNAL_STORAGE"};
        }
        if ("com.android.externalstorage.documents"
                        .equals(authority)
                || "com.android.providers.downloads"
                        .concat(".documents")
                        .equals(authority)) {
            return write
                    ? new String[]{"android.permission"
                            + ".WRITE_EXTERNAL_STORAGE"}
                    : new String[]{
                            "android.permission"
                                    + ".READ_MEDIA_IMAGES",
                            "android.permission"
                                    + ".READ_MEDIA_VIDEO",
                            "android.permission"
                                    + ".READ_MEDIA_AUDIO",
                            "android.permission"
                                    + ".READ_EXTERNAL_STORAGE"};
        }
        if ("com.android.contacts".equals(authority)
                || "contacts".equals(authority)
                || "com.android.providers.contacts"
                        .equals(authority)) {
            return new String[]{write
                    ? "android.permission.WRITE_CONTACTS"
                    : "android.permission.READ_CONTACTS"};
        }
        if ("com.android.calendar".equals(authority)
                || "com.android.providers.calendar"
                        .equals(authority)) {
            return new String[]{write
                    ? "android.permission.WRITE_CALENDAR"
                    : "android.permission.READ_CALENDAR"};
        }
        if ("call_log".equals(authority)
                || "com.android.calllog"
                        .equals(authority)) {
            return new String[]{write
                    ? "android.permission.WRITE_CALL_LOG"
                    : "android.permission.READ_CALL_LOG"};
        }
        if ("sms".equals(authority)
                || "mms".equals(authority)
                || "mms-sms".equals(authority)
                || "com.android.providers.telephony"
                        .equals(authority)) {
            return write
                    ? new String[]{
                            "android.permission.WRITE_SMS",
                            "android.permission.SEND_SMS"}
                    : new String[]{
                            "android.permission.READ_SMS"};
        }
        if ("telephony".equals(authority)) {
            return write
                    ? new String[]{"android.permission"
                            + ".WRITE_APN_SETTINGS"}
                    : null;
        }
        if ("settings".equals(authority)
                || "com.android.providers.settings"
                        .equals(authority)) {
            return write
                    ? new String[]{"android.permission"
                            + ".WRITE_SETTINGS"}
                    : null;
        }
        if ("com.android.voicemail".equals(authority)) {
            return new String[]{write
                    ? "com.android.voicemail.permission"
                            + ".WRITE_VOICEMAIL"
                    : "com.android.voicemail.permission"
                            + ".READ_VOICEMAIL"};
        }
        if ("com.android.providers.blockednumber"
                .equals(authority)) {
            return new String[]{write
                    ? "android.permission"
                            + ".WRITE_BLOCKED_NUMBERS"
                    : "android.permission"
                            + ".READ_BLOCKED_NUMBERS"};
        }
        if ("com.android.providers.userdictionary"
                .equals(authority)) {
            return new String[]{write
                    ? "android.permission"
                            + ".WRITE_USER_DICTIONARY"
                    : "android.permission"
                            + ".READ_USER_DICTIONARY"};
        }
        if ("browser".equals(authority)
                || "com.android.browser"
                        .equals(authority)) {
            return new String[]{write
                    ? "android.permission"
                            + ".WRITE_HISTORY_BOOKMARKS"
                    : "android.permission"
                            + ".READ_HISTORY_BOOKMARKS"};
        }
        return null;
    }

    boolean gatedDenied(String authority) {
        return gatedDenied(authority, false);
    }

    boolean gatedWriteDenied(String authority) {
        return gatedDenied(authority, true);
    }

    boolean gatedDenied(String authority,
                                boolean write) {
        String[] permissions =
                gatedPermissions(authority, write);
        if (permissions == null) return false;
        for (String permission : permissions) {
            if (provider.context.checkSelfPermission(permission)
                    == PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }
        provider.logOnce("cr-gated|" + authority + "|" + write,
                EngineTexts.t("s_tx_eng_116", "ContentResolver barrado pelo toggle: {0}{1}", authority,
                        write ? " (escrita)" : ""));
        return true;
    }

    /** openFile em modo escrita exige a WRITE_*;
     *  leitura, a READ_*. */
    boolean gatedForMode(String authority,
                                 String mode) {
        boolean write = mode != null
                && (mode.contains("w")
                        || mode.contains("a"));
        return gatedDenied(authority, write);
    }

    boolean downloads(String authority) {
        return "downloads".equals(authority);
    }

    Cursor downloadCursor() {
        return new MatrixCursor(new String[]{
                "_id", "title", "description",
                "mime_type", "total_size",
                "bytes_so_far", "status", "reason",
                "local_uri", "local_filename", "uri",
                "mediaprovider_uri", "last_modified"});
    }

    /** ANDROID_ID estavel do guest (hash do pacote):
     *  mesmo formato hex de 16, sem vazar o da IDE. */
    String guestAndroidId() {
        long hash = 0xcbf29ce484222325L;
        String seed = provider.context.getPackageName();
        for (int i = 0; i < seed.length(); i++) {
            hash ^= seed.charAt(i);
            hash *= 0x100000001b3L;
        }
        return String.format("%016x", hash);
    }

    boolean androidIdQuery(Uri uri) {
        return uri != null
                && "settings".equals(uri.getAuthority())
                && uri.getPath() != null
                && uri.getPath().endsWith(
                        "/secure/android_id");
    }

    Cursor androidIdCursor(String[] projection) {
        MatrixCursor cursor = new MatrixCursor(
                projection == null
                        ? new String[]{"name", "value"}
                        : projection);
        Object[] row = new Object[cursor.getColumnCount()];
        for (int i = 0; i < row.length; i++) {
            String column = cursor.getColumnName(i);
            row[i] = "value".equals(column)
                    ? guestAndroidId() : "android_id";
        }
        cursor.addRow(row);
        return cursor;
    }

    /** Chamada externa contida: Security/unknown
     *  authority vira padrao logado, nao crash. */
    <T> T external(String what, String authority,
                           T fallback, SandboxRoutingProvider.Op<T> op) {
        try {
            return op.run();
        } catch (SecurityException e) {
            provider.logOnce("cr-security|" + authority,
                    EngineTexts.t("s_tx_eng_117", "ContentResolver.{0} negado p/ a IDE: {1}", what, authority));
            return fallback;
        } catch (IllegalArgumentException e) {
            provider.logOnce("cr-unknown|" + authority,
                    "ContentResolver." + what + " em "
                            + authority
                            + " sem provider no aparelho: "
                            + "resposta vazia em vez de "
                            + "IllegalArgumentException");
            return fallback;
        } catch (Exception e) {
            if (e instanceof RuntimeException) {
                throw (RuntimeException) e;
            }
            return fallback;
        }
    }
}
