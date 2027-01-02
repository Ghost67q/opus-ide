package {{package}}

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.TextView

class MainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val text = TextView(this).apply {
            text = "Olá!, {{nameJava}}!"
            gravity = Gravity.CENTER
            textSize = 22f
        }

        setContentView(text)
    }
}
