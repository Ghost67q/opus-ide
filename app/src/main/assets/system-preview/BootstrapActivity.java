package opus.systempreview;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;

/**
 * Entrada do APK preview system, sem top bar. So executa
 * o codigo do projeto depois de handshake novo com a
 * Opus IDE neste processo; aberto sozinho, manda pra
 * IDE. Alias de activity interna cai aqui com o nome da
 * classe original e hospeda aquela activity do payload.
 */
public final class BootstrapActivity extends Activity
        implements PayloadClient.Listener {

    private TextView status;
    private PayloadClient client;
    private PayloadLoader loader;
    private boolean running;
    private String requestedClass = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(savedInstanceState);
        if (getActionBar() != null) {
            getActionBar().hide();
        }
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        int port = intent == null ? 0
                : intent.getIntExtra("opus_port", 0);
        String token = intent == null ? null
                : intent.getStringExtra("opus_token");
        if (port > 0 && token != null
                && !token.isEmpty()) {
            // Novo executar da IDE: hot reload.
            handleIntent(intent);
        } else if (running && loader != null
                && loader.real != null) {
            try {
                PayloadRuntime.current.instrumentation
                        .callActivityOnNewIntent(
                                loader.real, intent);
            } catch (Throwable ignored) {}
        }
    }

    private void handleIntent(Intent intent) {
        requestedClass = "";
        if (intent != null
                && intent.getComponent() != null) {
            requestedClass = intent.getComponent()
                    .getClassName();
        }
        int port = intent == null ? 0
                : intent.getIntExtra("opus_port", 0);
        String token = intent == null ? null
                : intent.getStringExtra("opus_token");
        if (port <= 0 || token == null
                || token.isEmpty()) {
            if (PayloadRuntime.current != null) {
                // Navegacao interna com a sessao viva.
                startGuest(PayloadRuntime.current);
            } else {
                showRedirect();
            }
            return;
        }
        showStatus("Conectando na Opus IDE...");
        if (client != null) client.close();
        client = new PayloadClient(
                new File(getFilesDir(), "payload"),
                this);
        client.connect(port, token, getPackageName());
    }

    private void startGuest(PayloadRuntime runtime) {
        try {
            loader = new PayloadLoader(this, runtime);
            loader.load(requestedClass, getIntent());
            running = true;
        } catch (Throwable t) {
            Throwable cause = t;
            while (cause.getCause() != null) {
                cause = cause.getCause();
            }
            showStatus("Erro no preview system:\n"
                    + cause);
        }
    }

    private void showStatus(String text) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        int pad = (int) (24 * getResources()
                .getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);
        status = new TextView(this);
        status.setText(text);
        status.setGravity(Gravity.CENTER);
        root.addView(status);
        setContentView(root);
    }

    private void showRedirect() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        int pad = (int) (24 * getResources()
                .getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);
        TextView text = new TextView(this);
        text.setText("Preview system\n"
                + "Abra este projeto na Opus IDE.");
        text.setGravity(Gravity.CENTER);
        root.addView(text);
        Button open = new Button(this);
        open.setText("Abrir Opus IDE");
        open.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Intent launch =
                                getPackageManager()
                                        .getLaunchIntentForPackage(
                                                "com.opus.ide");
                        if (launch != null) {
                            launch.addFlags(Intent
                                    .FLAG_ACTIVITY_NEW_TASK);
                            startActivity(launch);
                        }
                        finish();
                    }
                });
        root.addView(open);
        setContentView(root);
    }

    @Override
    public void onProgress(final String text) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                if (status != null && !running) {
                    status.setText(text);
                }
            }
        });
    }

    @Override
    public void onReady(final File payloadApk,
                        final String meta,
                        final String payloadHash) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                PayloadRuntime existing =
                        PayloadRuntime.current;
                if (existing != null
                        && !existing.payloadHash.equals(
                                payloadHash)) {
                    // Dex novo nao entra no classloader
                    // velho: processo novo com o mesmo
                    // handshake, sem reinstalar nada.
                    restartProcess();
                    return;
                }
                try {
                    PayloadRuntime runtime =
                            PayloadRuntime.load(
                                    BootstrapActivity
                                            .this,
                                    payloadApk, meta,
                                    payloadHash);
                    startGuest(runtime);
                } catch (Throwable t) {
                    Throwable cause = t;
                    while (cause.getCause() != null) {
                        cause = cause.getCause();
                    }
                    showStatus(
                            "Erro no preview system:\n"
                                    + cause);
                }
            }
        });
    }

    private void restartProcess() {
        try {
            Intent intent = new Intent(this,
                    BootstrapActivity.class);
            intent.putExtras(getIntent());
            intent.addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK
                            | Intent
                                    .FLAG_ACTIVITY_CLEAR_TASK);
            PendingIntent pending = PendingIntent
                    .getActivity(this, 0, intent,
                            PendingIntent.FLAG_ONE_SHOT
                                    | PendingIntent
                                            .FLAG_IMMUTABLE);
            AlarmManager alarm = (AlarmManager)
                    getSystemService(ALARM_SERVICE);
            alarm.set(AlarmManager.RTC,
                    System.currentTimeMillis() + 300,
                    pending);
        } catch (Throwable ignored) {}
        finish();
        Runtime.getRuntime().exit(0);
    }

    @Override
    public void onError(final String message) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                if (!running) {
                    showStatus(
                            "Sem conexao com a Opus IDE:\n"
                                    + message);
                }
            }
        });
    }

    @Override
    public void onIdeGone() {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                running = false;
                PayloadRuntime.current = null;
                showRedirect();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (running && loader != null
                && loader.real != null) {
            try {
                loader.runtime.instrumentation
                        .callActivityOnResume(
                                loader.real);
            } catch (Throwable ignored) {}
        }
    }

    @Override
    protected void onPause() {
        if (running && loader != null
                && loader.real != null) {
            try {
                loader.runtime.instrumentation
                        .callActivityOnPause(
                                loader.real);
            } catch (Throwable ignored) {}
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (loader != null && loader.real != null) {
            try {
                loader.runtime.instrumentation
                        .callActivityOnDestroy(
                                loader.real);
            } catch (Throwable ignored) {}
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (running && loader != null
                && loader.real != null) {
            loader.real.onBackPressed();
            if (loader.real.isFinishing()) finish();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onActivityResult(int requestCode,
                                    int resultCode,
                                    Intent data) {
        super.onActivityResult(requestCode,
                resultCode, data);
        if (loader != null && loader.real != null) {
            try {
                java.lang.reflect.Method method =
                        Activity.class.getDeclaredMethod(
                                "onActivityResult",
                                int.class, int.class,
                                Intent.class);
                method.setAccessible(true);
                method.invoke(loader.real, requestCode,
                        resultCode, data);
            } catch (Throwable ignored) {}
        }
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode, String[] permissions,
            int[] grantResults) {
        super.onRequestPermissionsResult(requestCode,
                permissions, grantResults);
        if (loader != null && loader.real != null) {
            loader.real.onRequestPermissionsResult(
                    requestCode, permissions,
                    grantResults);
        }
    }
}
