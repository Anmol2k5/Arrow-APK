package dev.arrow.catalog;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

/** Offline measurement surface. Standard Android ListView generates all node
 * metadata and events. Do not fabricate accessibility events or scrolling delta. */
public final class ScrollStudyActivity extends Activity {
    private int density(int dp){return Math.round(dp * getResources().getDisplayMetrics().density);}
    private int resource(String name){
        int id=getResources().getIdentifier(name,"id",getPackageName());
        if(id==0)throw new IllegalStateException("Missing test resource: "+name);
        return id;
    }
    private final class Catalogue extends BaseAdapter {
        int version; final boolean named;
        Catalogue(boolean named){this.named=named;}
        public int getCount(){return 36;}
        public Object getItem(int pos){
            if(named && pos<4)return new String[]{"Photos","Videos","Explore","Music"}[pos];
            return "Fixture mineral "+(char)('A'+(pos+version)%26)+" "+(1+pos/26);
        }
        public long getItemId(int pos){return pos;}
        public View getView(int pos,View recycled,ViewGroup parent){
            TextView v=recycled instanceof TextView?(TextView)recycled:new TextView(ScrollStudyActivity.this);
            v.setId(resource("item"));v.setText((String)getItem(pos));v.setTextSize(18);
            v.setMinHeight(density(52));v.setGravity(android.view.Gravity.CENTER_VERTICAL);
            return v;
        }
    }
    private ListView pane(LinearLayout row,String id,boolean named){
        ListView list=new ListView(this);
        list.setId(resource(id));list.setAdapter(new Catalogue(named));
        row.addView(list,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,1f));
        return list;
    }
    private Button button(String label,Runnable callback){
        Button b=new Button(this);b.setAllCaps(false);b.setText(label);b.setOnClickListener(v->callback.run());return b;
    }
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        boolean split=getIntent().getBooleanExtra("dual_pane",false);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        LinearLayout panes=new LinearLayout(this);panes.setOrientation(LinearLayout.HORIZONTAL);
        ListView sample=pane(panes,"catalog_list",split);
        if(split)pane(panes,"library_list",true);
        // Moving by a single row leaves shared frames. A native ACTION_SCROLL_FORWARD
        // may instead jump an entire page; record that as unsupported if proof is absent.
        root.addView(button("Move one row",()->sample.smoothScrollBy(density(52),220)));
        root.addView(button("Reload items without scrolling",()->{
            Catalogue data=(Catalogue)sample.getAdapter();data.version++;data.notifyDataSetChanged();
        }));
        root.addView(panes,new LinearLayout.LayoutParams(-1,0,1f));setContentView(root);
    }
}
