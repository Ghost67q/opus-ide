package com.opus.engine;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

/**
 * Provider mínimo para abrir/compartilhar o APK gerado sem AndroidX
 * (substitui o FileProvider). Serve só .apk das pastas conhecidas:
 * app/ = pasta externa da IDE, opus/ = OpusProjects, download/ = Download,
 * sempre com proteção contra path traversal.
 */
public class ApkFileProvider extends ContentProvider {

    public static final String MIME_APK = "application/vnd.android.package-archive";

    @Override
    public boolean onCreate() {
        return true;
    }

    private File resolve(Uri uri) throws FileNotFoundException {
        if (getContext() == null) throw new FileNotFoundException("sem contexto");
        List<String> segments = uri.getPathSegments();
        if (segments.isEmpty()) throw new FileNotFoundException("caminho vazio");
        String rootName = segments.get(0);
        File base;
        if ("internal".equals(rootName)) {
            // APK gerado fica na pasta privada do app (execução interna).
            base = getContext().getFilesDir();
        } else if ("opus".equals(rootName)) {
            base = new File(android.os.Environment.getExternalStorageDirectory(),
                    "OpusProjects");
        } else if ("download".equals(rootName)) {
            base = new File(android.os.Environment.getExternalStorageDirectory(),
                    "Download");
        } else {
            base = getContext().getExternalFilesDir(null);
        }
        if (base == null) throw new FileNotFoundException("sem armazenamento externo");
        File file = base;
        for (String segment : segments.subList(1, segments.size())) {
            if (segment.equals("..") || segment.contains("/") || segment.contains("\\")) {
                throw new FileNotFoundException("caminho inválido");
            }
            file = new File(file, segment);
        }
        try {
            String basePath = base.getCanonicalPath();
            String filePath = file.getCanonicalPath();
            if (!filePath.startsWith(basePath + File.separator)
                    || !filePath.toLowerCase().endsWith(".apk")) {
                throw new FileNotFoundException("fora das pastas permitidas");
            }
        } catch (java.io.IOException e) {
            throw new FileNotFoundException(e.getMessage());
        }
        if (!file.isFile()) throw new FileNotFoundException(file.getName());
        return file;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        return ParcelFileDescriptor.open(resolve(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        MatrixCursor cursor = new MatrixCursor(
                new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        try {
            File file = resolve(uri);
            cursor.addRow(new Object[]{file.getName(), file.length()});
        } catch (FileNotFoundException ignored) {
            // cursor vazio
        }
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        // O mesmo provider serve APK e arquivo do projeto
        // (compartilhar/abrir pelo Explorer): tipo pela extensão.
        String name = uri.getLastPathSegment();
        if (name != null) {
            int dot = name.lastIndexOf('.');
            if (dot > 0) {
                String mime = android.webkit.MimeTypeMap.getSingleton()
                        .getMimeTypeFromExtension(
                                name.substring(dot + 1).toLowerCase(
                                        java.util.Locale.US));
                if (mime != null) return mime;
            }
        }
        return MIME_APK;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }
}
