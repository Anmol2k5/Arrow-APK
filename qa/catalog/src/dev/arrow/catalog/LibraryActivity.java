package dev.arrow.catalog;

import android.app.Activity;
import android.os.Bundle;
import android.widget.*;

/** Offline synthetic data, isolated from the Arrow application. */
public final class LibraryActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        Button browse=new Button(this);
        browse.setText("Browse books");
        browse.setAllCaps(false);
        browse.setOnClickListener(v -> catalog());
        setContentView(browse);
    }
    private void catalog() {
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(30,120,30,120);
        EditText search=new EditText(this);
        search.setHint("Search");
        search.setSingleLine(true);
        search.setShowSoftInputOnFocus(false);
        root.addView(search,-1,-2);
        ScrollView scroll=new ScrollView(this);
        LinearLayout rows=new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        for(int i=1;i<=65;i++){
            TextView row=new TextView(this);
            row.setText("Moon Atlas · Chapter "+i);
            row.setTextSize(22);
            row.setPadding(12,48,12,48);
            rows.addView(row,-1,-2);
        }
        scroll.addView(rows);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1f));
        setContentView(root);
    }
}
