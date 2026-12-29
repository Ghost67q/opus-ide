package {{package}};

import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;

/** Aplicativo de televisÃ£o: navegaÃ§Ã£o por controle
 *  remoto (D-pad), cartÃµes grandes e focÃ¡veis.
 *  Bibliotecas Leanback ja estao no app/build.gradle. */
public class MainActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0B0F14"));
        root.setPadding(64, 48, 64, 48);

        TextView title = new TextView(this);
        title.setText("{{nameJava}}");
        title.setTextColor(Color.WHITE);
        title.setTextSize(34);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Use as setas do controle para navegar");
        subtitle.setTextColor(Color.parseColor("#A7B0BE"));
        subtitle.setTextSize(18);
        root.addView(subtitle);

        HorizontalScrollView scroll = new HorizontalScrollView(this);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, 40, 0, 40);
        String[] items = {"Filmes", "SÃ©ries", "MÃºsica", "Jogos", "ConfiguraÃ§Ãµes"};
        for (String item : items) {
            row.addView(card(item));
        }
        scroll.addView(row);
        root.addView(scroll);
        setContentView(root);{{extra}}
    }

    private TextView card(final String label) {
        final TextView card = new TextView(this);
        card.setText(label);
        card.setTextColor(Color.WHITE);
        card.setTextSize(22);
        card.setGravity(Gravity.CENTER);
        card.setFocusable(true);
        card.setClickable(true);
        card.setBackgroundColor(Color.parseColor("#1C1C1E"));
        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(320, 180);
        params.setMargins(0, 0, 24, 0);
        card.setLayoutParams(params);
        card.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean focused) {
                card.setBackgroundColor(Color.parseColor(
                        focused ? "#6E56CF" : "#1C1C1E"));
                card.animate().scaleX(focused ? 1.08f : 1f)
                        .scaleY(focused ? 1.08f : 1f).setDuration(150);
            }
        });
        return card;
    }
}
