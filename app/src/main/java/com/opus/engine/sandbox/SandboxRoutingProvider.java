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
 * Provider roteador local do guest: authority do guest
 * vai ao provider real da sessao, o resto delega ao
 * resolver do host com gate por toggle (SandboxContentGate).
 */
final class SandboxRoutingProvider
        extends ContentProvider {

    final SandboxContentGate gate = new SandboxContentGate(this);

    interface Op<T> {
        T run() throws Exception;
    }

    final SandboxContext context;
    final SandboxHost host;
    long nextDownloadId = 1;

    SandboxRoutingProvider(SandboxContext context, SandboxHost host) {
        this.context = context;
        this.host = host;
    }

    @Override public boolean onCreate() {
        return true;
    }

    ContentProvider guest(Uri uri) {
        if (uri == null || host == null) return null;
        return host.providerForAuthority(uri.getAuthority());
    }

    ContentProvider guest(String authority) {
        return host == null ? null
                : host.providerForAuthority(authority);
    }

    boolean guestAuthority(String authority) {
        return host != null
                && host.isGuestAuthority(authority);
    }

    ContentResolver hostResolver() {
        return context.hostContentResolver();
    }

    void logOnce(String key, String line) {
        context.logContainedOnce(key, line);
    }

    Cursor emptyCursor(String[] projection) {
        return new MatrixCursor(projection == null
                ? new String[0] : projection);
    }

    String[] gatedPermissions(String authority,
    boolean write) { return gate.gatedPermissions(authority, write); }

    boolean gatedDenied(String authority) { return gate.gatedDenied(authority); }

    boolean gatedWriteDenied(String authority) { return gate.gatedWriteDenied(authority); }

    boolean gatedDenied(String authority,
    boolean write) { return gate.gatedDenied(authority, write); }

    boolean gatedForMode(String authority,
    String mode) { return gate.gatedForMode(authority, mode); }

    boolean downloads(String authority) { return gate.downloads(authority); }

    Cursor downloadCursor() { return gate.downloadCursor(); }

    String guestAndroidId() { return gate.guestAndroidId(); }

    boolean androidIdQuery(Uri uri) { return gate.androidIdQuery(uri); }

    Cursor androidIdCursor(String[] projection) { return gate.androidIdCursor(projection); }

    <T> T external(String what, String authority,
    T fallback, Op<T> op) { return gate.external(what, authority, fallback, op); }

    @Override public Cursor query(final Uri uri,
            final String[] projection,
            final String selection,
            final String[] selectionArgs,
            final String sortOrder) {
        return query(uri, projection, selection,
                selectionArgs, sortOrder, null);
    }

    @Override public Cursor query(final Uri uri,
            final String[] projection,
            final String selection,
            final String[] selectionArgs,
            final String sortOrder,
            final CancellationSignal signal) {
        String authority = uri == null ? null
                : uri.getAuthority();
        ContentProvider provider = guest(uri);
        if (provider != null) {
            return provider.query(uri, projection,
                    selection, selectionArgs, sortOrder,
                    signal);
        }
        if (androidIdQuery(uri)) {
            return androidIdCursor(projection);
        }
        if (downloads(authority)) return downloadCursor();
        if (guestAuthority(authority)) {
            logOnce("cr-guest-missing|" + authority,
                    "Provider do guest nao registrado: "
                            + authority
                            + " (cursor vazio)");
            return emptyCursor(projection);
        }
        if (gatedDenied(authority)) {
            return emptyCursor(projection);
        }
        return external("query", authority,
                emptyCursor(projection),
                new Op<Cursor>() {
                    @Override public Cursor run() {
                        return hostResolver().query(uri,
                                projection, selection,
                                selectionArgs, sortOrder,
                                signal);
                    }
                });
    }

    @Override public Cursor query(final Uri uri,
            final String[] projection,
            final Bundle queryArgs,
            final CancellationSignal signal) {
        String authority = uri == null ? null
                : uri.getAuthority();
        ContentProvider provider = guest(uri);
        if (provider != null) {
            return provider.query(uri, projection,
                    queryArgs, signal);
        }
        if (androidIdQuery(uri)) {
            return androidIdCursor(projection);
        }
        if (downloads(authority)) return downloadCursor();
        if (guestAuthority(authority)
                || gatedDenied(authority)) {
            if (guestAuthority(authority)) {
                logOnce("cr-guest-missing|" + authority,
                        "Provider do guest nao "
                                + "registrado: " + authority
                                + " (cursor vazio)");
            }
            return emptyCursor(projection);
        }
        return external("query", authority,
                emptyCursor(projection),
                new Op<Cursor>() {
                    @Override public Cursor run() {
                        return hostResolver().query(uri,
                                projection, queryArgs,
                                signal);
                    }
                });
    }

    @Override public String getType(final Uri uri) {
        String authority = uri == null ? null
                : uri.getAuthority();
        ContentProvider provider = guest(uri);
        if (provider != null) return provider.getType(uri);
        if (guestAuthority(authority)
                || downloads(authority)
                || gatedDenied(authority)) {
            return null;
        }
        return external("getType", authority, null,
                new Op<String>() {
                    @Override public String run() {
                        return hostResolver().getType(uri);
                    }
                });
    }

    @Override public String[] getStreamTypes(final Uri uri,
            final String mime) {
        String authority = uri == null ? null
                : uri.getAuthority();
        ContentProvider provider = guest(uri);
        if (provider != null) {
            return provider.getStreamTypes(uri, mime);
        }
        if (guestAuthority(authority)
                || gatedDenied(authority)) {
            return null;
        }
        return external("getStreamTypes", authority, null,
                new Op<String[]>() {
                    @Override public String[] run() {
                        return hostResolver()
                                .getStreamTypes(uri, mime);
                    }
                });
    }

    @Override public Uri insert(final Uri uri,
            final ContentValues values) {
        return insert(uri, values, null);
    }

    @Override public Uri insert(final Uri uri,
            final ContentValues values,
            final Bundle extras) {
        String authority = uri == null ? null
                : uri.getAuthority();
        ContentProvider provider = guest(uri);
        if (provider != null) {
            return extras == null
                    ? provider.insert(uri, values)
                    : provider.insert(uri, values, extras);
        }
        if (downloads(authority)) {
            long id;
            synchronized (this) {
                id = nextDownloadId++;
            }
            logOnce("cr-downloads",
                    "Download do guest registrado local "
                            + "na sessao (nada baixa como "
                            + "IDE; query volta vazia)");
            return Uri.parse(
                    "content://downloads/my_downloads/"
                            + id);
        }
        if (guestAuthority(authority)
                || gatedWriteDenied(authority)) {
            return null;
        }
        return external("insert", authority, null,
                new Op<Uri>() {
                    @Override public Uri run() {
                        return extras == null
                                ? hostResolver().insert(
                                        uri, values)
                                : hostResolver().insert(
                                        uri, values, extras);
                    }
                });
    }

    @Override public int bulkInsert(final Uri uri,
            final ContentValues[] values) {
        String authority = uri == null ? null
                : uri.getAuthority();
        ContentProvider provider = guest(uri);
        if (provider != null) {
            return provider.bulkInsert(uri, values);
        }
        if (guestAuthority(authority)
                || gatedWriteDenied(authority)
                || downloads(authority)) {
            return 0;
        }
        return external("bulkInsert", authority, 0,
                new Op<Integer>() {
                    @Override public Integer run() {
                        return hostResolver().bulkInsert(
                                uri, values);
                    }
                });
    }

    @Override public int delete(final Uri uri,
            final String selection,
            final String[] selectionArgs) {
        String authority = uri == null ? null
                : uri.getAuthority();
        ContentProvider provider = guest(uri);
        if (provider != null) {
            return provider.delete(uri, selection,
                    selectionArgs);
        }
        if (guestAuthority(authority)
                || gatedWriteDenied(authority)
                || downloads(authority)) {
            return 0;
        }
        return external("delete", authority, 0,
                new Op<Integer>() {
                    @Override public Integer run() {
                        return hostResolver().delete(uri,
                                selection, selectionArgs);
                    }
                });
    }

    @Override public int delete(final Uri uri,
            final Bundle extras) {
        String authority = uri == null ? null
                : uri.getAuthority();
        ContentProvider provider = guest(uri);
        if (provider != null) {
            return provider.delete(uri, extras);
        }
        if (guestAuthority(authority)
                || gatedWriteDenied(authority)
                || downloads(authority)) {
            return 0;
        }
        return external("delete", authority, 0,
                new Op<Integer>() {
                    @Override public Integer run() {
                        return hostResolver().delete(uri,
                                extras);
                    }
                });
    }

    @Override public int update(final Uri uri,
            final ContentValues values,
            final String selection,
            final String[] selectionArgs) {
        String authority = uri == null ? null
                : uri.getAuthority();
        ContentProvider provider = guest(uri);
        if (provider != null) {
            return provider.update(uri, values, selection,
                    selectionArgs);
        }
        if (guestAuthority(authority)
                || gatedWriteDenied(authority)
                || downloads(authority)) {
            return 0;
        }
        return external("update", authority, 0,
                new Op<Integer>() {
                    @Override public Integer run() {
                        return hostResolver().update(uri,
                                values, selection,
                                selectionArgs);
                    }
                });
    }

    @Override public int update(final Uri uri,
            final ContentValues values,
            final Bundle extras) {
        String authority = uri == null ? null
                : uri.getAuthority();
        ContentProvider provider = guest(uri);
        if (provider != null) {
            return provider.update(uri, values, extras);
        }
        if (guestAuthority(authority)
                || gatedWriteDenied(authority)
                || downloads(authority)) {
            return 0;
        }
        return external("update", authority, 0,
                new Op<Integer>() {
                    @Override public Integer run() {
                        return hostResolver().update(uri,
                                values, extras);
                    }
                });
    }

    @Override public Bundle call(final String authority,
            final String method, final String arg,
            final Bundle extras) {
        ContentProvider provider = guest(authority);
        if (provider != null) {
            return provider.call(authority, method, arg,
                    extras);
        }
        if ("settings".equals(authority)
                && "android_id".equals(arg)
                && method != null
                && method.contains("secure")) {
            Bundle out = new Bundle();
            out.putString("value", guestAndroidId());
            return out;
        }
        if (guestAuthority(authority)
                || downloads(authority)
                || gatedDenied(authority)
                || (method != null
                        && method.contains("put")
                        && gatedWriteDenied(authority))) {
            logOnce("cr-call-missing|" + authority,
                    "call() em provider nao registrado: "
                            + authority + "/" + method
                            + " (Bundle vazio)");
            return new Bundle();
        }
        return external("call", authority, new Bundle(),
                new Op<Bundle>() {
                    @Override public Bundle run() {
                        Bundle result = hostResolver().call(
                                authority, method, arg,
                                extras);
                        return result == null
                                ? new Bundle() : result;
                    }
                });
    }

    @Override public ParcelFileDescriptor openFile(
            Uri uri, String mode)
            throws FileNotFoundException {
        return openFile(uri, mode, null);
    }

    @Override public ParcelFileDescriptor openFile(
            final Uri uri, final String mode,
            final CancellationSignal signal)
            throws FileNotFoundException {
        String authority = uri == null ? null
                : uri.getAuthority();
        ContentProvider provider = guest(uri);
        if (provider != null) {
            return provider.openFile(uri, mode, signal);
        }
        if (guestAuthority(authority)
                || downloads(authority)
                || gatedForMode(authority, mode)) {
            throw new FileNotFoundException(
                    String.valueOf(uri));
        }
        try {
            return hostResolver().openFile(uri, mode,
                    signal);
        } catch (SecurityException e) {
            logOnce("cr-security|" + authority,
                    EngineTexts.t("s_tx_eng_118", "openFile negado p/ a IDE: {0}", authority));
            throw new FileNotFoundException(
                    String.valueOf(uri));
        }
    }

    @Override public AssetFileDescriptor openAssetFile(
            final Uri uri, final String mode)
            throws FileNotFoundException {
        String authority = uri == null ? null
                : uri.getAuthority();
        ContentProvider provider = guest(uri);
        if (provider != null) {
            return provider.openAssetFile(uri, mode);
        }
        if (guestAuthority(authority)
                || downloads(authority)
                || gatedForMode(authority, mode)) {
            throw new FileNotFoundException(
                    String.valueOf(uri));
        }
        try {
            return hostResolver().openAssetFile(uri, mode,
                    null);
        } catch (SecurityException e) {
            throw new FileNotFoundException(
                    String.valueOf(uri));
        }
    }

    @Override public AssetFileDescriptor
            openTypedAssetFile(final Uri uri,
                    final String mime, final Bundle opts)
            throws FileNotFoundException {
        String authority = uri == null ? null
                : uri.getAuthority();
        ContentProvider provider = guest(uri);
        if (provider != null) {
            return provider.openTypedAssetFile(uri, mime,
                    opts);
        }
        if (guestAuthority(authority)
                || downloads(authority)
                || gatedDenied(authority)) {
            throw new FileNotFoundException(
                    String.valueOf(uri));
        }
        try {
            return hostResolver().openTypedAssetFile(uri,
                    mime, opts, null);
        } catch (SecurityException e) {
            throw new FileNotFoundException(
                    String.valueOf(uri));
        }
    }

    @Override public Uri canonicalize(final Uri uri) {
        String authority = uri == null ? null
                : uri.getAuthority();
        ContentProvider provider = guest(uri);
        if (provider != null) {
            return provider.canonicalize(uri);
        }
        if (guestAuthority(authority)
                || gatedDenied(authority)) {
            return uri;
        }
        return external("canonicalize", authority, uri,
                new Op<Uri>() {
                    @Override public Uri run() {
                        return hostResolver()
                                .canonicalize(uri);
                    }
                });
    }

    @Override public Uri uncanonicalize(final Uri uri) {
        String authority = uri == null ? null
                : uri.getAuthority();
        ContentProvider provider = guest(uri);
        if (provider != null) {
            return provider.uncanonicalize(uri);
        }
        if (guestAuthority(authority)
                || gatedDenied(authority)) {
            return uri;
        }
        return external("uncanonicalize", authority, uri,
                new Op<Uri>() {
                    @Override public Uri run() {
                        return hostResolver()
                                .uncanonicalize(uri);
                    }
                });
    }

    @Override public boolean refresh(final Uri uri,
            final Bundle extras,
            final CancellationSignal signal) {
        String authority = uri == null ? null
                : uri.getAuthority();
        ContentProvider provider = guest(uri);
        if (provider != null) {
            return provider.refresh(uri, extras, signal);
        }
        if (guestAuthority(authority)
                || gatedDenied(authority)) {
            return false;
        }
        return external("refresh", authority, false,
                new Op<Boolean>() {
                    @Override public Boolean run() {
                        return hostResolver().refresh(uri,
                                extras, signal);
                    }
                });
    }

    @Override public ContentProviderResult[] applyBatch(
            final String authority,
            final ArrayList<ContentProviderOperation>
                    operations)
            throws OperationApplicationException {
        ContentProvider provider = guest(authority);
        if (provider != null) {
            return provider.applyBatch(authority,
                    operations);
        }
        ContentProviderResult[] empty =
                new ContentProviderResult[
                        operations == null
                                ? 0 : operations.size()];
        for (int i = 0; i < empty.length; i++) {
            empty[i] = new ContentProviderResult(0);
        }
        if (guestAuthority(authority)
                || gatedWriteDenied(authority)
                || downloads(authority)) {
            return empty;
        }
        try {
            return hostResolver().applyBatch(authority,
                    operations);
        } catch (SecurityException e) {
            logOnce("cr-security|" + authority,
                    EngineTexts.t("s_tx_eng_119", "applyBatch negado p/ a IDE: {0}", authority));
            return empty;
        } catch (android.os.RemoteException e) {
            throw new OperationApplicationException(
                    String.valueOf(e));
        }
    }

    @Override public ContentProviderResult[] applyBatch(
            ArrayList<ContentProviderOperation> operations)
            throws OperationApplicationException {
        return super.applyBatch(operations);
    }
}
