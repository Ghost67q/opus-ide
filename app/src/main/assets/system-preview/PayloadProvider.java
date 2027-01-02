package opus.systempreview;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;

import java.io.FileNotFoundException;
import java.util.ArrayList;

/**
 * Stub de provider do projeto, autoridade verbatim do
 * manifesto (FileProvider, Shizuku etc. acham o preview
 * como achariam o app). Delega pro provider real do
 * payload; a frio, nao executa codigo velho.
 */
public abstract class PayloadProvider
        extends ContentProvider {

    protected abstract String targetClass();

    private ContentProvider delegate;

    @Override public boolean onCreate() {
        PayloadRuntime runtime = PayloadRuntime.current;
        if (runtime == null) return false;
        try {
            delegate = runtime.createProvider(
                    this, targetClass());
            return true;
        } catch (Throwable ignored) {
            delegate = null;
            return false;
        }
    }

    @Override public Cursor query(
            Uri uri, String[] projection,
            String selection, String[] selectionArgs,
            String sortOrder) {
        return delegate == null ? null : delegate.query(
                uri, projection, selection,
                selectionArgs, sortOrder);
    }

    @Override public Cursor query(
            Uri uri, String[] projection,
            Bundle queryArgs,
            CancellationSignal cancellationSignal) {
        return delegate == null ? null : delegate.query(
                uri, projection, queryArgs,
                cancellationSignal);
    }

    @Override public String getType(Uri uri) {
        return delegate == null ? null
                : delegate.getType(uri);
    }

    @Override public Uri insert(
            Uri uri, ContentValues values) {
        return delegate == null ? null
                : delegate.insert(uri, values);
    }

    @Override public int bulkInsert(
            Uri uri, ContentValues[] values) {
        return delegate == null ? 0
                : delegate.bulkInsert(uri, values);
    }

    @Override public int delete(
            Uri uri, String selection,
            String[] selectionArgs) {
        return delegate == null ? 0 : delegate.delete(
                uri, selection, selectionArgs);
    }

    @Override public int update(
            Uri uri, ContentValues values,
            String selection, String[] selectionArgs) {
        return delegate == null ? 0 : delegate.update(
                uri, values, selection, selectionArgs);
    }

    @Override public Bundle call(
            String method, String arg, Bundle extras) {
        return delegate == null ? null
                : delegate.call(method, arg, extras);
    }

    @Override public ParcelFileDescriptor openFile(
            Uri uri, String mode)
            throws FileNotFoundException {
        return delegate == null ? null
                : delegate.openFile(uri, mode);
    }

    @Override public AssetFileDescriptor
            openAssetFile(Uri uri, String mode)
            throws FileNotFoundException {
        return delegate == null ? null
                : delegate.openAssetFile(uri, mode);
    }

    @Override public android.content
            .ContentProviderResult[] applyBatch(
                    ArrayList<android.content
                            .ContentProviderOperation>
                            operations)
            throws android.content
                    .OperationApplicationException {
        return delegate == null ? null
                : delegate.applyBatch(operations);
    }

    @Override public void shutdown() {
        if (delegate != null) delegate.shutdown();
        super.shutdown();
    }
}
