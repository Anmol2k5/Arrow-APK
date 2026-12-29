package dev.arrow.qa.holdout;
import android.app.*;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.util.*;

/** Standalone permissionless fixture. No content providers, IPC, network, device control or private data. */
public final class BoardActivity extends Activity {
    private final Handler timer=new Handler(Looper.getMainLooper());
    private Board board;
    private RuntimeFieldBoard v12;
    private LinearLayout body;
    private final List<Runnable> pending=new ArrayList<Runnable>();
    public void onCreate(Bundle saved){
        super.onCreate(saved);
        board=new Board(BuildSeed.SEED);
        if ("dev.arrow.qa.holdout.LIVE_TABS".equals(getIntent().getAction())) renderTabs();
        else if ("dev.arrow.qa.holdout.RUNTIME_V12".equals(getIntent().getAction())){
            v12=new RuntimeFieldBoard(this,BuildSeed.SEED,getIntent().getIntExtra("variation",0));v12.open();
        }else render();
    }
    /** Test-only public tabs. No account, saved state, IPC, network or private input.
     * Selection and number of activations are independent view state readable by the test oracle. */
    private void renderTabs(){
        LinearLayout outer=stack();outer.setPadding(dp(12),dp(24),dp(12),dp(16));setContentView(outer);
        text(outer,"Practice tabs",20);
        TabWidget strip=new TabWidget(this);strip.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        strip.setStripEnabled(false);strip.setOrientation(LinearLayout.VERTICAL);outer.addView(strip);
        // The canonical trial fixture is LTR regardless of user's display locale.
        strip.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        List<String> labels=new ArrayList<String>(Arrays.asList("Books","Overview","Details","Albums"));
        Collections.shuffle(labels,new Random(BuildSeed.SEED));
        TextView outcome=text(outer,"Fixture start",16);final int[] dispatches={0};
        final List<Button> members=new ArrayList<Button>();
        // Set our listener *after* TabWidget.addView() registers its internal click listener.
        for(final String label:labels){
            final Button button=new Button(this);button.setText(label);button.setAllCaps(false);
            button.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);button.setFilterTouchesWhenObscured(true);
            strip.addView(button,new LinearLayout.LayoutParams(-1,dp(52)));
            members.add(button);button.setOnClickListener(v->{
                for(Button existing:members)existing.setSelected(existing==button);
                outcome.setText("Fixture settled: "+(++dispatches[0])+" / "+label);
            });
        }
        for(int j=0;j<members.size();j++)members.get(j).setSelected(j==0);
    }
    private int dp(int x){ return Math.round(x*getResources().getDisplayMetrics().density); }
    private TextView text(LinearLayout parent,String s,int size){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);parent.addView(t);return t;
    }
    private Button add(LinearLayout parent,String title,Runnable r){
        Button b=new Button(this);b.setText(title);b.setAllCaps(false);b.setFilterTouchesWhenObscured(true);
        b.setOnClickListener(v->r.run());parent.addView(b);return b;
    }
    private LinearLayout stack(){LinearLayout s=new LinearLayout(this);s.setOrientation(LinearLayout.VERTICAL);return s;}
    private void delayed(Runnable r){
        int rev=board.revision();text(body,"Loading",14);
        Runnable run=new Runnable(){public void run(){
            pending.remove(this);if(!isFinishing()&&!isDestroyed()&&board.revision()==rev)r.run();
        }};
        pending.add(run);timer.postDelayed(run,160+BuildSeed.SEED%431);
    }
    private void render(){
        for(Runnable r:pending)timer.removeCallbacks(r);pending.clear();
        LinearLayout outer=stack();outer.setPadding(dp(14),dp(16),dp(14),dp(12));setContentView(outer);
        outer.setOnApplyWindowInsetsListener((v,in)->{outer.setPadding(dp(14)+in.getSystemWindowInsetLeft(),dp(16)+in.getSystemWindowInsetTop(),dp(14)+in.getSystemWindowInsetRight(),dp(12)+in.getSystemWindowInsetBottom());return in;});
        text(outer,"Field log • synthetic application",18);
        ScrollView scroll=new ScrollView(this);outer.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        body=stack();scroll.addView(body);
        int levels=1+(BuildSeed.SEED+board.revision())%3;
        for(int i=0;i<levels;i++){LinearLayout pane=stack();body.addView(pane);body=pane;}
        if(board.surface()==Board.Surface.LIBRARY){
            text(body,board.navTitle(),22);
            add(body,board.searchTitle(),()->{board.openEntry();render();});
        } else if(board.surface()==Board.Surface.ENTRY){
            text(body,"Find a field record",22);
            EditText edit=new EditText(this);edit.setSingleLine(true);edit.setInputType(InputType.TYPE_CLASS_TEXT);
            edit.setHint(board.searchTitle());edit.setImeOptions(EditorInfo.IME_ACTION_SEARCH);body.addView(edit);
            Runnable submit=()->{String q=edit.getText().toString().trim();if(q.length()>0 && q.length()<=48)
                delayed(()->{board.search(q);render();});};
            edit.setOnEditorActionListener((v,action,event)->{if(action!=EditorInfo.IME_ACTION_SEARCH)return false;submit.run();return true;});
            add(body,"Find",submit);
        } else if(board.surface()==Board.Surface.RESULTS){
            text(body,"Results",22);List<String> items=board.cards();
            if(items.isEmpty())text(body,"No matching records",17);
            for(String s:items)add(body,s,()->{if(board.select(s))render();});
        } else {
            text(body,board.selected(),24);text(body,"Field record details",18);
        }
        add(outer,"Change layout",()->{board.rearrange();render();});
        add(outer,"Practice dialog",()->new AlertDialog.Builder(this).setTitle("Fixture pause")
            .setMessage("No action will be taken.").setNegativeButton("Dismiss",null).show());
    }
    @Override public void onBackPressed(){
        if(board.surface()==Board.Surface.LIBRARY)super.onBackPressed();else{board.back();render();}
    }
    @Override public void onDestroy(){if(v12!=null)v12.close();for(Runnable r:pending)timer.removeCallbacks(r);pending.clear();super.onDestroy();}
}
