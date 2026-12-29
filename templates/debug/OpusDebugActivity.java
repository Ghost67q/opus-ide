package opus.debug;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Dialog de crash no tema da Opus IDE (sÃ³ em Debug). */
public class OpusDebugActivity extends Activity {

    private int dp(int value) {
        return (int) (value * getResources()
                .getDisplayMetrics().density + 0.5f);
    }

    private GradientDrawable bg(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        String extra = getIntent() == null ? null
                : getIntent().getStringExtra("report");
        if (extra == null || extra.isEmpty()) {
            try {
                java.io.File file = new java.io.File(
                        getExternalFilesDir(null),
                        "opus-debug/crash-last.txt");
                java.io.FileInputStream in =
                        new java.io.FileInputStream(file);
                byte[] data = new byte[(int) file.length()];
                int read = in.read(data);
                in.close();
                extra = new String(data, 0, Math.max(0, read),
                        "UTF-8");
            } catch (Throwable ignored) {}
        }
        final String report = extra == null ? "Sem detalhes." : extra;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.BOTTOM);
        root.setPadding(dp(12), dp(12), dp(12), dp(12));
        root.setBackgroundColor(0x66000000);
        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp(20), dp(16), dp(20), dp(20));
        sheet.setBackground(bg({{color0}}, 28));
        TextView title = new TextView(this);
        title.setText("O aplicativo fechou (debug)");
        title.setTextColor({{color1}});
        title.setTextSize(19);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        sheet.addView(title);
        TextView subtitle = new TextView(this);
        subtitle.setText("A Opus IDE registrou o erro. "
                + "Copie e corrija, ou abra o Logger do projeto.");
        subtitle.setTextColor({{color2}});
        subtitle.setTextSize(14);
        subtitle.setPadding(0, dp(6), 0, dp(12));
        sheet.addView(subtitle);
        ScrollView scroll = new ScrollView(this);
        TextView error = new TextView(this);
        error.setText(report);
        error.setTextColor({{color2}});
        error.setTextSize(11.5f);
        error.setTypeface(Typeface.MONOSPACE);
        error.setTextIsSelectable(true);
        error.setPadding(dp(12), dp(12), dp(12), dp(12));
        error.setBackground(bg({{color3}}, 16));
        scroll.addView(error);
        int maxHeight = (int) (getResources()
                .getDisplayMetrics().heightPixels * 0.45f);
        sheet.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, maxHeight));
        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setPadding(0, dp(16), 0, 0);
        Button close = new Button(this);
        close.setText("Fechar");
        close.setTextColor({{color1}});
        close.setBackground(bg({{color3}}, 14));
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        buttons.addView(close, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button copy = new Button(this);
        copy.setText("Copiar erros");
        copy.setTextColor({{color5}});
        copy.setBackground(bg({{color4}}, 14));
        copy.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                ClipboardManager clipboard = (ClipboardManager)
                        getSystemService(Context.CLIPBOARD_SERVICE);
                clipboard.setPrimaryClip(ClipData.newPlainText(
                        "Opus Debug", report));
                copy.setText("Erros copiados");
            }
        });
        LinearLayout.LayoutParams copyParams =
                new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        copyParams.leftMargin = dp(10);
        buttons.addView(copy, copyParams);
        sheet.addView(buttons);
        root.addView(sheet, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        setContentView(root);
    }
}
