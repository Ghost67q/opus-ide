package opus.debug;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.io.StringWriter;

/** Ferramenta de debug da Opus IDE (sÃ³ em modo Debug). */
public class OpusDebugProvider extends ContentProvider {

    @Override public boolean onCreate() {
        final Context app = getContext().getApplicationContext();
        if (!isMainProcess(app)) return true;
        final Thread.UncaughtExceptionHandler previous =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(
                new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(
                    Thread thread, Throwable error) {
                String report = report(thread, error);
                save(app, report);
                DebugCore.crash(report);
                if (!DebugCore.dialogEnabled()) {
                    if (previous != null) {
                        previous.uncaughtException(thread, error);
                    } else {
                        android.os.Process.killProcess(
                                android.os.Process.myPid());
                        System.exit(1);
                    }
                    return;
                }
                try {
                    Intent intent = new Intent(app,
                            OpusDebugActivity.class);
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                            | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                    intent.putExtra("report", report);
                    app.startActivity(intent);
                    Thread.sleep(700);
                } catch (Throwable ignored) {}
                if (previous != null) {
                    previous.uncaughtException(thread, error);
                } else {
                    android.os.Process.killProcess(
                            android.os.Process.myPid());
                    System.exit(1);
                }
            }
        });
        DebugCore.start(app);
        return true;
    }

    private boolean isMainProcess(Context app) {
        try {
            java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.FileReader("/proc/self/cmdline"));
            String name = reader.readLine();
            reader.close();
            if (name != null) {
                name = name.replace('\0', ' ').trim();
                return name.equals(app.getPackageName());
            }
        } catch (Throwable ignored) {}
        return true;
    }

    private String report(Thread thread, Throwable error) {
        StringWriter writer = new StringWriter();
        error.printStackTrace(new PrintWriter(writer));
        String text = System.currentTimeMillis()
                + " Â· thread " + thread.getName() + "\n"
                + writer.toString();
        return text.length() > 12000
                ? text.substring(0, 12000) : text;
    }

    private void save(Context app, String report) {
        try {
            File dir = new File(app.getExternalFilesDir(null),
                    "opus-debug");
            dir.mkdirs();
            FileWriter writer = new FileWriter(
                    new File(dir, "crash-last.txt"));
            writer.write(report);
            writer.close();
        } catch (Throwable ignored) {}
    }

    @Override public Cursor query(Uri uri, String[] p,
            String s, String[] a, String o) { return null; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues v) {
        return null;
    }
    @Override public int delete(Uri uri, String s, String[] a) {
        return 0;
    }
    @Override public int update(Uri uri, ContentValues v,
            String s, String[] a) { return 0; }
}
