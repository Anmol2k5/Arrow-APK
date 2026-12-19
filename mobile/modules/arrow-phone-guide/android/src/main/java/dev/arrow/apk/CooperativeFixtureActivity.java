package dev.arrow.apk;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Private, user-visible broker for a single, cooperative, synthetic package.
 * Neither side receives the device's screen, credentials, private user data or arbitrary commands.
 * Android's demo/test signer is not a production trust boundary. */
public final class CooperativeFixtureActivity extends Activity {
    private static final String TARGET="com.arrowcompanion.fixture";
    private static final ComponentName DEST=new ComponentName(TARGET,TARGET+".SessionActivity");
    private static final int CODE=7104;
    private static String current, currentMode, outcome="idle";
    private static long expires;
    private static int verified;
    private static final long TTL=150_000;
    private String nonce;
    private boolean handedOff,ended;
    private TextView state;
    // Accessed exclusively on the main looper; never written to disk.
    static void open(Activity host,String mode){
        if(!"guide".equals(mode) && !"agent".equals(mode))throw new IllegalArgumentException("Unknown fixture mode.");
        if(!host.hasWindowFocus() || host.isFinishing() || host.isDestroyed())throw new IllegalStateException("Return to Arrow first.");
        current=UUID.randomUUID().toString();currentMode=mode;outcome="running";verified=0;expires=now()+TTL;
        try{host.startActivity(new Intent(host,CooperativeFixtureActivity.class).putExtra("nonce",current));}
        catch(RuntimeException e){outcome="failed";throw new IllegalStateException("Could not start the local review.");}
    }
    static Map<String,Object> result(){
        if("running".equals(outcome) && now()>=expires){outcome="cancelled";verified=0;}
        Map<String,Object> m=new HashMap<>();m.put("mode",currentMode);m.put("outcome",outcome);m.put("verifiedSteps",verified);return m;
    }
    private static long now(){return SystemClock.elapsedRealtime();}
    private boolean currentSession(){return nonce!=null && nonce.equals(current) && "running".equals(outcome) && now()<expires;}
    private void done(String value,int count){
        ended=true;
        if(nonce!=null && nonce.equals(current) && "running".equals(outcome)){
            outcome=now()<expires?value:"cancelled";verified=now()<expires?count:0;
        }
    }
    private boolean installedAndMatched(){
        try{
            PackageManager pm=getPackageManager();
            ActivityInfo info=pm.getActivityInfo(DEST,0);
            return DEST.getPackageName().equals(info.packageName) && DEST.getClassName().equals(info.name) &&
                info.exported && info.enabled && info.applicationInfo.enabled &&
                pm.checkSignatures(getPackageName(),TARGET)==PackageManager.SIGNATURE_MATCH;
        }catch(PackageManager.NameNotFoundException | SecurityException e){return false;}
    }
    @Override public void onCreate(Bundle previous){
        super.onCreate(previous);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        nonce=getIntent().getStringExtra("nonce");
        if(previous!=null || !currentSession()){done("cancelled",0);finish();return;}
        LinearLayout layout=new LinearLayout(this);layout.setOrientation(LinearLayout.VERTICAL);int p=(int)(20*getResources().getDisplayMetrics().density);
        layout.setPadding(p,p,p,p);setContentView(layout);
        layout.setOnApplyWindowInsetsListener((v,in)->{layout.setPadding(p+in.getSystemWindowInsetLeft(),p+in.getSystemWindowInsetTop(),p+in.getSystemWindowInsetRight(),p+in.getSystemWindowInsetBottom());return in;});
        TextView title=new TextView(this);title.setTextSize(23);title.setText("Review test fixture handoff");layout.addView(title);
        state=new TextView(this);state.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);state.setTextSize(16);layout.addView(state);
        boolean available=installedAndMatched();
        state.setText(available?("guide".equals(currentMode)?"Guide: point to a synthetic control. No taps will be performed.":
            "Agent: find two synthetic controls and review each tap in the separate test app. Results are checked after each screen change."):
            "The matching Arrow test fixture is not installed. No other app will be opened.");
        Button open=new Button(this);open.setText("Open test fixture");open.setAllCaps(false);open.setEnabled(available);open.setFilterTouchesWhenObscured(true);
        open.setOnClickListener(v->{if(!currentSession() || !hasWindowFocus() || handedOff || !installedAndMatched()){done("failed",0);finish();return;}
            handedOff=true;open.setEnabled(false);
            try{startActivityForResult(new Intent().setComponent(DEST).putExtra("nonce",nonce).putExtra("mode",currentMode),CODE);}
            catch(ActivityNotFoundException | SecurityException e){done("failed",0);finish();}
        });layout.addView(open);
        Button close=new Button(this);close.setText("Return to Arrow");close.setAllCaps(false);close.setOnClickListener(v->{done(available?"cancelled":"failed",0);finish();});layout.addView(close);
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(code!=CODE)return;
        if(!currentSession() || !handedOff || result!=RESULT_OK || data==null){done("cancelled",0);finish();return;}
        try{
            String value=data.getStringExtra("outcome");int count=data.getIntExtra("verifiedSteps",-1);
            CooperativeReceipt safe=CooperativeReceipt.accept(currentMode,nonce,data.getStringExtra("nonce"),
                installedAndMatched(),value,count);
            done(safe.outcome,safe.steps);
        }catch(RuntimeException e){done("failed",0);}
        finish();
    }
    @Override public void onPause(){if(!ended && !handedOff && !isFinishing()){done("cancelled",0);finish();}super.onPause();}
    @Override public void onDestroy(){if(!ended)done("cancelled",0);super.onDestroy();}
}
