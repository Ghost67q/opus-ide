package {{package}};

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.TextView;

public class MyActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        TextView text = new TextView(this);
        text.setText({{message}});
        text.setGravity(Gravity.CENTER);
        text.setTextSize(22);
        setContentView(text);
    }
}
