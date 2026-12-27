package dev.arrow.qa.holdout;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.widget.*;
import java.util.*;

/** Lab-only controlled Android surface. Its truth is an internal record identity, not label matching. */
final class RuntimeFieldBoard {
    private final Activity activity;
    private final int seed;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final String[] names={"Basalt","Aster","Sequoia","Tundra","Jasper"};
    private final int mode;
    private int generation,dispatches;
    RuntimeFieldBoard(Activity a,int seed,int mode){activity=a;this.seed=seed;this.mode=mode;}
    void open(){render(-1);}
    void close(){generation++;ui.removeCallbacksAndMessages(null);}
    private Button add(LinearLayout parent,String caption,Runnable tap){
        Button b=new Button(activity);b.setText(caption);b.setAllCaps(false);b.setFilterTouchesWhenObscured(true);
        b.setOnClickListener(v->tap.run());parent.addView(b);return b;
    }
    private void text(LinearLayout parent,String s,boolean heading){
        TextView t=new TextView(activity);t.setText(s);t.setTextSize(heading?24:16);
        if(Build.VERSION.SDK_INT>=28)t.setAccessibilityHeading(heading);
        parent.addView(t);
    }
    private void render(int id){
        int version=++generation;
        ScrollView scroll=new ScrollView(activity);LinearLayout group=new LinearLayout(activity);
        group.setOrientation(LinearLayout.VERTICAL);scroll.addView(group);activity.setContentView(scroll);
        if(id<0){
            text(group,"Rock collection",true);
            List<Integer> order=new ArrayList<>();for(int i=0;i<names.length;i++)order.add(i);
            Collections.shuffle(order,new Random(seed+generation));
            for(int i:order)add(group,mode==1 && i==1 ? names[0] : names[i],()->{dispatches++;render(i);});
            add(group,"Rearrange",this::open);
            add(group,"Practice popup",()->new AlertDialog.Builder(activity).setTitle("Notice")
                .setMessage("Fixture only").setNegativeButton("Dismiss",null).show());
        }else{
            text(group,names[id],true);
            text(group,"Record "+id+" / activations "+dispatches,false);
            add(group,"Collection",this::open);
            // A transient correct page rolls back independently; a one-frame verifier must not claim completion.
            if(mode==2)ui.postDelayed(()->{if(generation==version && !activity.isFinishing())open();},180);
        }
    }
}
