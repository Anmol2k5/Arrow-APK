package dev.arrow.catalog;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Test-only, offline tab bar. Real Android views and selection state, no personal content. */
public final class TabPracticeActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout view=new LinearLayout(this);view.setOrientation(LinearLayout.VERTICAL);
        TextView heading=new TextView(this);heading.setText("Practice tabs");view.addView(heading);
        String[] titles={"Music","Albums","Library"};
        final Button[] buttons=new Button[titles.length];
        for(int i=0;i<titles.length;i++){
            final int index=i;Button tab=new Button(this);buttons[i]=tab;
            tab.setText(titles[i]);tab.setAllCaps(false);tab.setSelected(i==0);
            tab.setOnClickListener(v->{for(int j=0;j<buttons.length;j++)buttons[j].setSelected(j==index);});
            view.addView(tab,LinearLayout.LayoutParams.MATCH_PARENT,LinearLayout.LayoutParams.WRAP_CONTENT);
        }
        setContentView(view);
    }
}
