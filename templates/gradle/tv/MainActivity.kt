package {{package}}

import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/** Aplicativo de televisÃ£o: navegaÃ§Ã£o por controle
 *  remoto (D-pad), cartÃµes grandes e focÃ¡veis.
 *  Bibliotecas Leanback ja estao no app/build.gradle. */
class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B0F14"))
            setPadding(64, 48, 64, 48)
        }
        root.addView(TextView(this).apply {
            text = "{{nameJava}}"
            setTextColor(Color.WHITE)
            textSize = 34f
        })
        root.addView(TextView(this).apply {
            text = "Use as setas do controle para navegar"
            setTextColor(Color.parseColor("#A7B0BE"))
            textSize = 18f
        })
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 40, 0, 40)
        }
        listOf("Filmes", "SÃ©ries", "MÃºsica", "Jogos", "ConfiguraÃ§Ãµes")
            .forEach { row.addView(card(it)) }
        root.addView(HorizontalScrollView(this).apply { addView(row) })
        setContentView(root)
    }

    private fun card(label: String): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 22f
            gravity = Gravity.CENTER
            isFocusable = true
            isClickable = true
            setBackgroundColor(Color.parseColor("#1C1C1E"))
            layoutParams = LinearLayout.LayoutParams(320, 180).apply {
                setMargins(0, 0, 24, 0)
            }
            setOnFocusChangeListener { _, focused ->
                setBackgroundColor(Color.parseColor(
                    if (focused) "#6E56CF" else "#1C1C1E"))
                animate().scaleX(if (focused) 1.08f else 1f)
                    .scaleY(if (focused) 1.08f else 1f)
                    .setDuration(150)
            }
        }
    }
}
