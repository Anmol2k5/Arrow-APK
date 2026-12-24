package dev.arrow.apk.drawing;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.*;
import android.util.Rational;
import android.view.*;
import android.widget.*;
import dev.arrow.apk.BuddyScenePip;
import java.lang.ref.WeakReference;

/** User-confirmed Android PiP, not an accessibility overlay/remote view. No screen capture. */
public final class UniversalPipActivity extends Activity {
    private static Request current;
    public static final class Request implements BuddyScenePip.Presenter {
        private String scene; private long ticket;
        private WeakReference<UniversalPipActivity> view=new WeakReference<>(null);
        public Request(String json){scene=json;}
        @Override public void launch(Context c,long token){
            if(scene==null || current!=null || Build.VERSION.SDK_INT<34)throw new IllegalStateException();
            ticket=token;current=this;
            // makeLaunchIntoPip from a Service does NOT pin on AOSP (no source Activity).
            // This private Activity enters PiP from its own focused, visible confirmation button.
            c.startActivity(new Intent(c,UniversalPipActivity.class).putExtra("lease",token)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS));
        }
        @Override public void close(){
            scene=null;ticket=0;if(current==this)current=null;
            UniversalPipActivity a=view.get();view.clear();
            if(a!=null)a.disposeAndFinish();
        }
    }
    private LinearLayout layout,controls,consent;
    private UniversalSurface model;
    private String pending;
    private final Handler main=new Handler(Looper.getMainLooper());
    private long token,enterDeadline;
    private boolean entering,expanded,wasFloating,disposed,registered,playing;
    private final Runnable guard=new Runnable(){public void run(){
        if(disposed)return;
        if(!BuddyScenePip.admitted(UniversalPipActivity.this,token)){stop();return;}
        if(entering){
            if(isInPictureInPictureMode() && BuddyScenePip.valid(UniversalPipActivity.this,token)){
                wasFloating=true;entering=false;String scene=pending;pending=null;
                if(scene==null){stop();return;}
                model.setScene(scene);
            }else if(SystemClock.elapsedRealtime()>=enterDeadline){stop();return;}
            else{main.postDelayed(this,90);return;}
        }else if(wasFloating && ((!isInPictureInPictureMode()&&!expanded)||!BuddyScenePip.valid(UniversalPipActivity.this,token))){
            stop();return;
        }
        main.postDelayed(this,450);
    }};
    private final BroadcastReceiver lock=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){stop();}};
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        getWindow().setBackgroundDrawableResource(android.R.color.black);
        token=getIntent().getLongExtra("lease",0L);Request req=current;
        if(saved!=null||req==null||token==0||req.ticket!=token||req.scene==null||
           req.view.get()!=null||Build.VERSION.SDK_INT<34||!BuddyScenePip.admitted(this,token)){disposeAndFinish();return;}
        req.view=new WeakReference<>(this);pending=req.scene;req.scene=null;
        layout=new LinearLayout(this);layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(Color.rgb(12,18,28));setContentView(layout);
        consent=new LinearLayout(this);consent.setOrientation(LinearLayout.VERTICAL);consent.setGravity(Gravity.CENTER);consent.setPadding(24,24,24,24);
        layout.addView(consent,new LinearLayout.LayoutParams(-1,-1));
        TextView info=new TextView(this);info.setTextColor(Color.WHITE);info.setTextSize(18);
        info.setText("Arrow 3D • Float this model for up to 45 seconds. Android controls the window. Expand it to rotate or edit the view. If the original YouTube player is no longer visible, it closes.");consent.addView(info);
        Button go=new Button(this);go.setText("Float over video");consent.addView(go);go.setOnClickListener(v->enter());
        Button cancel=new Button(this);cancel.setText("Cancel");cancel.setOnClickListener(v->stop());consent.addView(cancel);
        try{registerReceiver(lock,new IntentFilter(Intent.ACTION_SCREEN_OFF),Context.RECEIVER_NOT_EXPORTED);registered=true;}
        catch(RuntimeException denied){stop();return;}
        main.post(guard);
    }
    private void enter(){
        if(disposed||entering||wasFloating||!hasWindowFocus()||!BuddyScenePip.admitted(this,token)){stop();return;}
        consent.setVisibility(View.GONE);
        model=new UniversalSurface(this);model.setContentDescription("Arrow interactive 3D model");
        layout.addView(model,new LinearLayout.LayoutParams(-1,0,1));
        model.setState("{\"playing\":false,\"reducedMotion\":"+!android.animation.ValueAnimator.areAnimatorsEnabled()+"}");
        controls=new LinearLayout(this);controls.setGravity(Gravity.CENTER);
        Button spin=new Button(this);spin.setText("Animate");spin.setOnClickListener(v->{
            if(!expanded||!hasWindowFocus()||disposed)return;playing=!playing;
            model.setState("{\"playing\":"+playing+",\"reducedMotion\":"+!android.animation.ValueAnimator.areAnimatorsEnabled()+"}");
            spin.setText(playing?"Pause":"Animate");
        });controls.addView(spin);
        Button close=new Button(this);close.setText("Close model");close.setOnClickListener(v->stop());controls.addView(close);
        controls.setVisibility(View.GONE);layout.addView(controls);
        entering=true;enterDeadline=SystemClock.elapsedRealtime()+2300;
        PictureInPictureParams params=new PictureInPictureParams.Builder().setAspectRatio(new Rational(4,3))
            .setTitle("Arrow · 3D model").setAutoEnterEnabled(false).setSeamlessResizeEnabled(true).build();
        try{if(!enterPictureInPictureMode(params)){stop();return;}}
        catch(RuntimeException denied){stop();return;}
        main.removeCallbacks(guard);main.post(guard);
    }
    @Override public void onPictureInPictureModeChanged(boolean floating,Configuration c){
        super.onPictureInPictureModeChanged(floating,c);if(disposed||controls==null)return;
        if(floating){controls.setVisibility(View.GONE);return;}
        if(wasFloating){
            // An OS expansion is not consent to return to PiP later.
            main.removeCallbacks(guard);main.postDelayed(()->{if(!expanded)stop();},700);
        }
    }
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);if(disposed||!wasFloating||isInPictureInPictureMode())return;
        if(!focused){if(expanded)stop();return;}
        if(!BuddyScenePip.expand(this,token)){stop();return;}
        expanded=true;if(controls!=null)controls.setVisibility(View.VISIBLE);
        main.removeCallbacks(guard);main.post(guard);
    }
    private void stop(){BuddyScenePip.stop(token);disposeAndFinish();}
    private void dispose(){
        if(disposed)return;disposed=true;pending=null;main.removeCallbacksAndMessages(null);
        if(registered){unregisterReceiver(lock);registered=false;}
        if(model!=null){model.setVisibility(View.GONE);model.release();model=null;}
        if(layout!=null)layout.removeAllViews();
    }
    private void disposeAndFinish(){dispose();if(!isFinishing())finishAndRemoveTask();}
    @Override protected void onStop(){super.onStop();stop();}
    @Override protected void onDestroy(){dispose();BuddyScenePip.stop(token);super.onDestroy();}
}
