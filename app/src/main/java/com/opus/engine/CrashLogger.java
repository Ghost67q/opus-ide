package com.opus.engine;

import android.content.Context;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;

/**
 * Erro inesperado não fecha a IDE do nada: grava o relatório
 * e abre a tela de crash (CrashActivity) na hora, com o erro
 * para copiar e reabrir a IDE.
 *
 * A tela roda em processo próprio (:crash no manifest): o
 * handler abre a tela direto (o app está em primeiro plano
 * no crash) e só então encerra o processo quebrado, sem
 * matar a tela junto. Nada de AlarmManager: sem permissão
 * de alarme exato o agendamento virava alarme inexato,
 * adiado até reabrir o app — era o comportamento antigo
 * (fechava, e só na reabertura vinha diálogo + tela).
 *
 * Crash repetido em menos de 8s não relança a tela
 * (anti-loop) e crash dentro do processo :crash também não.
 * Se a abertura for bloqueada (crash em segundo plano), o
 * relatório fica pendente e o diálogo da próxima abertura
 * mostra o erro como reserva.
 */
public final class CrashLogger {

    private static boolean installed;

    private CrashLogger() {}

    public static synchronized void install(final Context ctx) {
        if (installed) return;
        installed = true;
        final Context app = ctx.getApplicationContext();
        final Thread.UncaughtExceptionHandler previous =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(
                new Thread.UncaughtExceptionHandler() {
                    @Override
                    public void uncaughtException(Thread thread, Throwable error) {
                        record(app, "thread " + thread.getName(), error);
                        if (!inCrashProcess(app)
                                && shouldShowCrashScreen(app)
                                && launchCrashScreen(app)) {
                            android.os.Process.killProcess(
                                    android.os.Process.myPid());
                            System.exit(10);
                            return;
                        }
                        if (previous != null) {
                            previous.uncaughtException(thread, error);
                        }
                    }
                });
    }

    public static void record(Context ctx, String where, Throwable error) {
        if (ctx == null || error == null) return;
        try {
            StringWriter sw = new StringWriter();
            error.printStackTrace(new PrintWriter(sw));
            // Cabecalho padrao (fonte crash da IDE, separada
            // do crash do app do projeto): data legivel +
            // id da execucao + onde. Antes era epoch cru.
            String text = LogFormat.dateStamp(
                    System.currentTimeMillis()) + " "
                    + LogFormat.tag(
                            LogFormat.newSessionId("crash"))
                    + " ide · " + where + "\n"
                    + sw.toString();
            if (text.length() > 12000) text = text.substring(0, 12000);
            Files.writeText(crashFile(ctx), text);
            Files.writeText(lastCrashFile(ctx), text);
        } catch (Throwable ignored) {}
    }

    /** Lê e apaga o relatório pendente (completo, para copiar). */
    public static String consumeReport(Context ctx) {
        try {
            File file = crashFile(ctx);
            if (!file.isFile() || file.length() == 0) return null;
            String text = Files.readText(file);
            file.delete();
            return text.trim().isEmpty() ? null : text.trim();
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Último erro registrado, sem apagar (para ver/copiar depois). */
    public static String lastReport(Context ctx) {
        try {
            File file = lastCrashFile(ctx);
            if (!file.isFile() || file.length() == 0) return null;
            String text = Files.readText(file).trim();
            return text.isEmpty() ? null : text;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Anti-loop: uma tela de crash a cada 8 segundos, no máximo. */
    private static boolean shouldShowCrashScreen(Context ctx) {
        try {
            File file = new File(ctx.getFilesDir(), "crash-launch.txt");
            long now = System.currentTimeMillis();
            if (file.isFile()) {
                long last = Long.parseLong(
                        Files.readText(file).trim());
                if (now - last < 8000) return false;
            }
            Files.writeText(file, String.valueOf(now));
            return true;
        } catch (Throwable ignored) {
            return true;
        }
    }

    /**
     * Abre a CrashActivity direto, no processo :crash dela.
     * O startActivity entrega o intent ao sistema na hora;
     * encerrar este processo em seguida não cancela a tela.
     */
    private static boolean launchCrashScreen(Context ctx) {
        try {
            android.content.Intent intent =
                    new android.content.Intent();
            intent.setClassName(ctx.getPackageName(),
                    "com.opus.ide.core.CrashActivity");
            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                    | android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK);
            ctx.startActivity(intent);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** True no processo :crash (a própria tela de crash). */
    private static boolean inCrashProcess(Context ctx) {
        try {
            String name = null;
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                name = android.app.Application.getProcessName();
            } else {
                android.app.ActivityManager am =
                        (android.app.ActivityManager) ctx.getSystemService(
                                Context.ACTIVITY_SERVICE);
                if (am != null) {
                    for (android.app.ActivityManager.RunningAppProcessInfo info
                            : am.getRunningAppProcesses()) {
                        if (info.pid == android.os.Process.myPid()) {
                            name = info.processName;
                            break;
                        }
                    }
                }
            }
            return name != null && name.endsWith(":crash");
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static File lastCrashFile(Context ctx) {
        return new File(ctx.getFilesDir(), "crash-last.txt");
    }

    private static File crashFile(Context ctx) {
        return new File(ctx.getFilesDir(), "crash.txt");
    }
}
