package dev.arrow.apk.drawing;

import android.content.*;
import android.graphics.*;
import android.hardware.display.DisplayManager;
import android.os.*;
import android.view.*;
import android.widget.*;
import dev.arrow.apk.ArrowIslandSessions;
import dev.arrow.apk.BuddyScenePip;
import org.json.*;
import java.util.*;

/** An explicitly staged, non-modal, opaque Arrow-owned card. No outside-touch listeners,
 * screen capture, media/mic transport, background service, arbitrary-app access or data collection. */
final class UniversalFloatingCard implements BuddyScenePip.Presenter {
    private String scene; private Context context; private WindowManager wm; private WindowManager.LayoutParams lp;
    private LinearLayout root, tools; private TextView caption; private UniversalSurface model;
    private Button fold, captions; private String picked="",state="Waiting for model";
    private UniversalCardGeometry shape; private int insetX,insetY; private boolean large,collapsed,showCaption,attached,registered,disposed;
    private long token; private final Handler main=new Handler(Looper.getMainLooper());
    private final Map<String,String> names=new HashMap<>();
    private final BroadcastReceiver lock=new BroadcastReceiver(){public void onReceive(Context c, Intent i){stop();}};
    private boolean scoped(){return !disposed && BuddyScenePip.validInteractive(context,token);}
    private final Runnable guard=new Runnable(){public void run(){
        if(!scoped()||!bounds(false)){stop();return;}
        main.postDelayed(this,450);
    }};
    UniversalFloatingCard(String json){scene=json;}
    public boolean interactive(){return true;}
    public void launch(Context owner,long lease){
        if(disposed||token!=0||scene==null)throw new IllegalStateException("closed");
        token=lease;
        DisplayManager dm=owner.getSystemService(DisplayManager.class);
        Display display=dm==null?null:dm.getDisplay(Display.DEFAULT_DISPLAY);
        if(display==null)throw new IllegalStateException("display");
        context=owner.getApplicationContext().createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,null);
        if(!scoped())throw new IllegalStateException("watch window changed");
        wm=context.getSystemService(WindowManager.class);
        if(wm==null || !bounds(true))throw new IllegalStateException("small display");
        try{
            JSONArray rows=new JSONObject(scene).getJSONArray("nodes");
            if(rows.length()>512)throw new IllegalArgumentException("scene budget");
            for(int i=0;i<rows.length();i++){JSONObject row=rows.getJSONObject(i);String label=row.optString("name","");if(label.length()<=96)names.put(row.getString("id"),label);}
        }catch(JSONException e){throw new IllegalArgumentException("invalid scene",e);}
        root=new LinearLayout(context){
            @Override public boolean dispatchTouchEvent(android.view.MotionEvent e){
                int f=e.getFlags();if((f&(MotionEvent.FLAG_WINDOW_IS_OBSCURED|MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED))!=0)return false;
                if(e.getActionMasked()==MotionEvent.ACTION_DOWN&&!scoped()){main.post(UniversalFloatingCard.this::stop);return false;}
                return super.dispatchTouchEvent(e);
            }
        };
        root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(Color.rgb(19,22,34));
        LinearLayout header=new LinearLayout(context);root.addView(header,-1,shape.button);
        TextView handle=new TextView(context);handle.setText("↕ Arrow 3D");handle.setTextColor(Color.WHITE);handle.setGravity(Gravity.CENTER);
        handle.setContentDescription("Move Arrow 3D. Drag or tap to change corner");handle.setClickable(true);
        header.addView(handle,new LinearLayout.LayoutParams(0,-1,1));
        handle.setOnClickListener(v->{shape.move(shape.left<shape.w/2?shape.w:0,shape.top<shape.h/2?shape.h:0);position();});
        handle.setOnTouchListener(new View.OnTouchListener(){float startX,startY;int oldX,oldY;boolean dragged;
            public boolean onTouch(View v,MotionEvent e){
                if(disposed)return false;
                switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN:startX=e.getRawX();startY=e.getRawY();oldX=shape.left;oldY=shape.top;dragged=false;return true;
                case MotionEvent.ACTION_MOVE:int dx=Math.round(e.getRawX()-startX),dy=Math.round(e.getRawY()-startY);
                    if(dragged||Math.hypot(dx,dy)>ViewConfiguration.get(context).getScaledTouchSlop()){
                        dragged=true;shape.move(oldX+dx,oldY+dy);position();
                    }return true;
                case MotionEvent.ACTION_UP:if(!dragged)v.performClick();return true;
                default:return true;
                }
            }
        });
        fold=button(header,"Hide",()->resize(!collapsed,large));button(header,"Close",this::stop);
        model=new UniversalSurface(context);model.setExportable(false);
        root.addView(model,new LinearLayout.LayoutParams(-1,0,1));
        tools=new LinearLayout(context);root.addView(tools,-1,shape.button);
        button(tools,"Size",()->resize(false,!large));captions=button(tools,"Labels",()->{showCaption=!showCaption;displayLabel();});
        button(tools,"Stop all",()->{if(!disposed){ArrowIslandSessions.stopAll();stop();}});
        caption=new TextView(context);caption.setSingleLine(true);caption.setTextColor(Color.WHITE);caption.setPadding(shape.dp(8),0,0,0);root.addView(caption);
        model.setListener(new UniversalSurface.Listener(){
            public void onStatus(String s){state=s.equals("ready")?"3D ready":s.equals("software")?"Software view":s;displayLabel();}
            public void onPick(String id){if(!scoped()||!names.containsKey(id)){if(!disposed&&!scoped())stop();return;}
                picked=id;model.setState("{\"highlight\":["+JSONObject.quote(id)+"],\"reducedMotion\":"+!android.animation.ValueAnimator.areAnimatorsEnabled()+"}");showCaption=true;displayLabel();}
        });
        lp=new WindowManager.LayoutParams(shape.width,shape.height,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_SECURE|WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL|WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.OPAQUE);
        lp.gravity=Gravity.TOP|Gravity.LEFT;lp.setTitle("Arrow 3D model");lp.x=insetX+shape.left;lp.y=insetY+shape.top;
        context.registerReceiver(lock,new IntentFilter(Intent.ACTION_SCREEN_OFF),Context.RECEIVER_NOT_EXPORTED);registered=true;
        if(!scoped())throw new IllegalStateException("authorization expired");
        wm.addView(root,lp);attached=true;displayLabel();model.setScene(scene);scene=null;main.post(guard);
    }
    /** Rotation/inset changes close the session rather than leave controls offscreen. */
    private boolean bounds(boolean initial){
        try{
            WindowMetrics m=wm.getCurrentWindowMetrics();Rect r=m.getBounds();
            Insets i=m.getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            int w=r.width()-i.left-i.right,h=r.height()-i.top-i.bottom;
            if(!initial)return shape!=null&&shape.w==w&&shape.h==h&&insetX==i.left&&insetY==i.top;
            shape=new UniversalCardGeometry(w,h,context.getResources().getDisplayMetrics().density);insetX=i.left;insetY=i.top;return true;
        }catch(RuntimeException unsupported){return false;}
    }
    private Button button(LinearLayout row,String text,Runnable action){
        Button b=new Button(context);b.setAllCaps(false);b.setText(text);b.setTextSize(13);b.setMinWidth(shape.dp(48));b.setMinimumWidth(shape.dp(48));
        b.setPadding(shape.dp(5),0,shape.dp(5),0);b.setFilterTouchesWhenObscured(true);b.setOnClickListener(v->{if(scoped())action.run();else stop();});
        row.addView(b,new LinearLayout.LayoutParams(-2,shape.button));return b;
    }
    private void resize(boolean small,boolean big){
        collapsed=small;large=big;shape.resize(small,big);fold.setText(small?"Show":"Hide");
        model.setVisibility(small?View.GONE:View.VISIBLE);tools.setVisibility(small?View.GONE:View.VISIBLE);
        displayLabel();position();
    }
    private void position(){
        if(disposed||!attached)return;lp.x=insetX+shape.left;lp.y=insetY+shape.top;lp.width=shape.width;lp.height=shape.height;
        try{wm.updateViewLayout(root,lp);}catch(RuntimeException lost){stop();}
    }
    private void displayLabel(){if(disposed||caption==null)return;
        caption.setText(picked.isEmpty()?state:names.get(picked));caption.setVisibility(!collapsed&&showCaption?View.VISIBLE:View.GONE);}
    private void stop(){BuddyScenePip.stop(token);close();}
    public void close(){
        if(disposed)return;disposed=true;main.removeCallbacksAndMessages(null);scene=null;names.clear();
        if(registered){try{context.unregisterReceiver(lock);}catch(RuntimeException ignored){}registered=false;}
        if(model!=null){model.setListener(null);model.release();model=null;}
        if(attached){try{wm.removeViewImmediate(root);}catch(RuntimeException ignored){}attached=false;}
        root=null;context=null;wm=null;
    }
}
