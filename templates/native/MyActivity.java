package {{package}};

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.TextView;

public class MyActivity extends Activity {

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        TextView text = new TextView(this);
        text.setText(NativeBridge.hello());
        text.setTextSize(22);
        text.setGravity(Gravity.CENTER);
        setContentView(text);
    }
}
