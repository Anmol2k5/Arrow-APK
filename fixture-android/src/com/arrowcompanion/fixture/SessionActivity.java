package com.arrowcompanion.fixture;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.widget.*;
import java.util.*;

/**
 * A separate test application with its OWN dynamic content. No global observation service,
 * URI/deep-link input, network, IPC listener, shared storage or arbitrary action dispatch.
 * A new foreground session is required each time.
 */
public final class SessionActivity extends Activity {
    private static final String CALLER="com.arrowcompanion.apk";
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Random random=new Random();
    private final String[] names={"Amber","Violet","Cobalt","Teal","Silver","Jade","Copper","Ruby"};
    private final String[] titles={"Fixture catalog","Selected fixture card","Fixture details visible"};
    private String id, mode, goal;
    private boolean ended, dispatching, verifying;
    private int scene;
    private long generation,deadline;
    private ObservationGate gate;
    private LinearLayout body, content;
    private TextView heading,status,hint;
    private Button confirm,find;
    private final ArrayList<Button> rows=new ArrayList<>();
    private Button picked;
    private CatalogReview catalog;

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        setResult(RESULT_CANCELED);
        String caller=getCallingPackage();
        if (state!=null || !CALLER.equals(caller) || getPackageManager().checkSignatures(CALLER,getPackageName())!=PackageManager.SIGNATURE_MATCH) {finish();return;}
        Intent input=getIntent();
        try { id=input.getStringExtra("nonce"); mode=input.getStringExtra("mode"); }catch(RuntimeException e){finish();return;}
        if(id==null || !id.matches("[0-9a-f-]{36}") || !("guide".equals(mode)||"agent".equals(mode))){finish();return;}
        windowSecure(); getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE); gate=new ObservationGate("agent".equals(mode));
        deadline=now()+120_000;
        LinearLayout root=column();root.setPadding(dp(14),dp(12),dp(14),dp(12));setContentView(root);
        root.setOnApplyWindowInsetsListener((v,in)->{
            root.setPadding(dp(14)+in.getSystemWindowInsetLeft(),dp(12)+in.getSystemWindowInsetTop(),dp(14)+in.getSystemWindowInsetRight(),dp(12)+in.getSystemWindowInsetBottom()); return in;});
        root.addView(label("Arrow • Separate test application",19));
        hint=label("",15);root.addView(hint);
        ScrollView scroll=new ScrollView(this);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        body=column();scroll.addView(body);status=label("",15);status.setLines(2);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);root.addView(status);
        find=button("Find target",()->findTarget());root.addView(find);
        confirm=button("agent".equals(mode)?"Confirm one tap":"Finish guide",()->approve());root.addView(confirm);
        root.addView(button("Stop session",()->end("cancelled")));
        render(0);
        status.setText("Find the named control. Nothing is selected or executed yet.");
        main.postDelayed(()->end("cancelled"),120_000);
    }
    private void windowSecure(){getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);}
    private int dp(int v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private long now(){return SystemClock.elapsedRealtime();}
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private TextView label(String s,int size){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);return t;}
    private Button button(String s,Runnable r){Button b=new Button(this);b.setAllCaps(false);b.setFilterTouchesWhenObscured(true);b.setText(s);b.setOnClickListener(v->r.run());return b;}
    private boolean live(){return !ended && !isFinishing() && !isDestroyed() && hasWindowFocus() && now()<deadline;}
    private void render(int next){
        scene=next;generation++;picked=null;rows.clear();body.removeAllViews();confirm.setEnabled(false);
        heading=label(titles[next],22);body.addView(heading);
        if(next==2){hint.setText("The destination is visible. Arrow still needs fresh verification.");return;}
        String prefix=next==0?"Open ":"Inspect ";
        ArrayList<String> pool=new ArrayList<>(Arrays.asList(names));Collections.shuffle(pool,random);
        goal=prefix+pool.get(0);
        hint.setText(("guide".equals(mode)?"Guide only. Point to: ":"Review one step. Requested control: ")+goal);
        content=column();body.addView(content);
        List<String> options=new ArrayList<>(pool.subList(0,3));Collections.shuffle(options,random);
        for(String name:options){
            String title=prefix+name;Button b=new Button(this);b.setAllCaps(false);b.setText(title);
            b.setFilterTouchesWhenObscured(true);
            b.setOnClickListener(v->{
                if(dispatching && v==picked && title.equals(goal)){render(scene+1);}
                else if(!verifying && "guide".equals(mode) && live() && picked==v && gate.chooseManual(observe(),rows.indexOf(v),now())){
                    // The user tapped the highlighted row, not the assistant. No performClick dispatch.
                    int destination=scene+1;verifying=true;render(destination);verifyAfterLayout(destination,true);
                }
                else { gate.invalidate();unmark();status.setText("Manual selection is not an approved Arrow action."); }
            });
            rows.add(b);content.addView(b);
        }
        body.addView(button("Change layout",()->{
            if(!live() || verifying)return;
            gate.invalidate();render(scene);status.setText("Layout changed. Review the new target.");
        }));
        if(scene==0)body.addView(button("Practice a message draft",()->{
            if(!live() || verifying)return;gate.invalidate();unmark();DraftPracticeDialog.open(this);
        }));
        if(scene==0 && "agent".equals(mode))body.addView(button("Review catalog search",()->{
            if(!live() || verifying)return;
            gate.invalidate();unmark();
            if(catalog!=null)catalog.close();
            catalog=new CatalogReview(this,goal,deadline);
        }));
        body.addView(label("Synthetic private field (never observed or returned)",12));
        EditText privateField=new EditText(this);privateField.setSingleLine(true);
        privateField.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        privateField.setSaveEnabled(false);privateField.setHint("Synthetic fixture only");
        if(android.os.Build.VERSION.SDK_INT>=26)privateField.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        body.addView(privateField);
    }
    private static boolean visible(View v, Rect r){
        return v!=null && v.isShown() && v.isAttachedToWindow() && v.getAlpha()>0f &&
          v.getGlobalVisibleRect(r) && r.width()>0 && r.height()>0;
    }
    private ObservationGate.Frame observe(){
        if(!live() || !visible(heading,new Rect()))return null;
        // Only trusted synthetic public buttons in the bounded scene. No editable labels,
        // content descriptions, outside windows, private data, or hidden descendants.
        List<ObservationGate.Node> out=new ArrayList<>();
        if(scene<2)for(int i=0;i<content.getChildCount();i++){
            View v=content.getChildAt(i);
            if(!(v instanceof Button)||!rows.contains(v)||!v.isEnabled()||!v.isClickable())continue;
            Rect r=new Rect();if(!visible(v,r))continue;
            out.add(new ObservationGate.Node(((Button)v).getText().toString(),i,r.left,r.top,r.right,r.bottom));
        }
        View root=getWindow().getDecorView();
        return new ObservationGate.Frame(scene,getWindowManager().getDefaultDisplay().getRotation(),
            root.getWidth(),root.getHeight(),generation,out);
    }
    private void unmark(){
        if(picked!=null)picked.setBackgroundTintList(null);
        picked=null;if(confirm!=null)confirm.setEnabled(false);
    }
    private void findTarget(){
        if(!live()||verifying||scene>=2)return;
        unmark();
        ObservationGate.Node n=gate.find(observe(),goal,now());
        if(n==null){status.setText("No unique visible target. Adjust the view and retry.");return;}
        picked=rows.get(n.slot);
        picked.setBackgroundTintList(ColorStateList.valueOf(0xFFACDCCE));
        confirm.setEnabled(true);
        status.setText("guide".equals(mode)?"Highlighted: "+goal+". Tap it yourself, or finish the guide.":"Highlighted: "+goal+". No tap made.");
    }
    private void approve(){
        if(!live()||verifying)return;
        if(scene==2){
            if(gate.verified()==2 && "agent".equals(mode))end("verified");
            else if(gate.guideProgress()==2 && "guide".equals(mode))end("guided");
            return;
        }
        if("guide".equals(mode)){
            if(gate.finishGuide(observe(),now()))end("guided");else stale();return;
        }
        ObservationGate.Node n=gate.confirm(observe(),now());
        if(n==null || n.slot>=rows.size() || rows.get(n.slot)!=picked){stale();return;}
        int destination=scene+1;
        verifying=true;dispatching=true;boolean accepted;
        try {accepted=picked.performClick();}catch(RuntimeException ex){accepted=false;}finally{dispatching=false;}
        if(!accepted){end("failed");return;}
        verifyAfterLayout(destination,false);
    }
    private void verifyAfterLayout(final int destination,final boolean manual){
        final TextView witness=heading;
        final long token=generation;
        final ViewTreeObserver.OnPreDrawListener check=new ViewTreeObserver.OnPreDrawListener(){
            public boolean onPreDraw(){
                if(witness.getViewTreeObserver().isAlive())witness.getViewTreeObserver().removeOnPreDrawListener(this);
                if(!verifying || ended)return true;
                boolean visible=witness==heading && generation==token && visible(heading,new Rect()) &&
                    titles[destination].contentEquals(heading.getText());
                ObservationGate.Frame frame=observe();
                boolean ok=manual?gate.verifyManual(frame,visible?destination:-1):gate.verify(frame,visible?destination:-1);
                verifying=false;
                if(!ok){end("failed");return true;}
                status.setText(manual?("You opened step "+gate.guideProgress()+" of 2. No Arrow tap."):"Verified step "+gate.verified()+" of 2");
                if((manual?gate.guideProgress():gate.verified())==2){
                    find.setEnabled(false);confirm.setText(manual?"Finish guide":"Return result");confirm.setEnabled(true);
                    hint.setText(manual?"You navigated both screens yourself.":"Both requested destination screens were observed.");
                }
                return true;
            }
        };
        witness.getViewTreeObserver().addOnPreDrawListener(check);witness.invalidate();
        main.postDelayed(()->{if(verifying && !ended && generation==token)end("failed");},1500);
    }
    private void stale(){gate.invalidate();unmark();status.setText("Target changed or expired. Nothing tapped.");}
    private void end(String result){
        if(ended||gate==null)return;
        if(catalog!=null)catalog.close();
        int count=gate.verified();ended=true;gate.stop();main.removeCallbacksAndMessages(null);
        setResult(RESULT_OK,new Intent().putExtra("nonce",id).putExtra("outcome",result).putExtra("verifiedSteps",count));finish();
    }
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(!focused && !ended && gate!=null){
            if(verifying){end("failed");return;}
            if(picked!=null)stale();
        }
    }
    @Override public void onPause(){if(!ended && gate!=null && !isFinishing())end("cancelled");super.onPause();}
    @Override public void onDestroy(){main.removeCallbacksAndMessages(null);if(gate!=null)gate.stop();super.onDestroy();}
}
