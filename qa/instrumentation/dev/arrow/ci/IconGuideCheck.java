package dev.arrow.ci;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.OutputStream;

/** A synthetic test PNG enters through Android's real image-sharing intent, with no capture permission. */
public final class IconGuideCheck {
    private IconGuideCheck() {}
    public static void verify(Instrumentation i,Context target) throws Exception {
        ContentValues v=new ContentValues();
        v.put(MediaStore.Images.Media.DISPLAY_NAME,"arrow-ci-icon-"+System.nanoTime()+".png");
        v.put(MediaStore.Images.Media.MIME_TYPE,"image/png");
        v.put(MediaStore.Images.Media.IS_PENDING,1);
        Uri uri=target.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,v);
        if(uri==null)throw new AssertionError("Could not create synthetic icon");
        Activity guide=null;
        try {
            Bitmap b=Bitmap.createBitmap(96,96,Bitmap.Config.ARGB_8888);
            try(OutputStream out=target.getContentResolver().openOutputStream(uri)){
                if(out==null)throw new AssertionError("No synthetic output stream");
                Canvas c=new Canvas(b);c.drawColor(Color.WHITE);Paint p=new Paint();p.setColor(Color.BLACK);
                c.drawRect(41,20,55,76,p);c.drawRect(20,41,76,55,p);
                if(!b.compress(Bitmap.CompressFormat.PNG,100,out))throw new AssertionError("Could not encode PNG");
            }finally{b.recycle();}
            v.clear();v.put(MediaStore.Images.Media.IS_PENDING,0);target.getContentResolver().update(uri,v,null,null);
            Intent in=new Intent(Intent.ACTION_SEND).setClassName(target.getPackageName(),"dev.arrow.phone.MainActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    .setType("image/png").putExtra(Intent.EXTRA_STREAM,uri);
            guide=i.startActivitySync(in); final Activity a=guide;
            waitFor(i,new Condition(){public boolean ready(){return a.hasWindowFocus()&&shown(a,"Tap the control you want",true);}});
            i.runOnMainSync(new Runnable(){public void run(){
                View start=require(a,"Identify this icon on my phone");
                if(start.isEnabled())throw new AssertionError("Offered recognition before crop selection");
                press(a,"Draw a smaller crop");
                View preview=find(a.getWindow().getDecorView(),"Screenshot. Tap a visible control to select it.",false);
                if(preview==null||preview.getWidth()<1||preview.getHeight()<1)throw new AssertionError("Missing image preview");
                preview.requestRectangleOnScreen(new Rect(0,0,preview.getWidth(),preview.getHeight()),true);
                float side=Math.min(preview.getWidth(),preview.getHeight());
                float x=(preview.getWidth()-side)/2f, y=(preview.getHeight()-side)/2f;
                tap(preview,x+side*.1f,y+side*.1f);tap(preview,x+side*.9f,y+side*.9f);
                press(a,"Identify this icon on my phone");
            }});
            waitFor(i,new Condition(){public boolean ready(){return shown(a,"Possible add symbol",true);}});
            i.runOnMainSync(new Runnable(){public void run(){press(a,"Clear screenshot");}});
            waitFor(i,new Condition(){public boolean ready(){return shown(a,"Screenshot cleared.",true)&&!shown(a,"Possible add symbol",true);}});
        }finally{
            if(guide!=null){final Activity a=guide;i.runOnMainSync(new Runnable(){public void run(){a.finish();}});}
            target.getContentResolver().delete(uri,null,null); // only the test's own new row
        }
    }
    private interface Condition{boolean ready();}
    private static void waitFor(Instrumentation i,Condition c) {
        long end=SystemClock.elapsedRealtime()+20000;
        while(SystemClock.elapsedRealtime()<end){
            final boolean[] yes={false};i.runOnMainSync(new Runnable(){public void run(){yes[0]=c.ready();}});
            if(yes[0])return; SystemClock.sleep(100);
        }
        throw new AssertionError("Phone Guide icon workflow did not reach the expected state");
    }
    private static View require(Activity a,String text){
        View v=find(a.getWindow().getDecorView(),text,false);
        if(v==null)throw new AssertionError("Missing control: "+text);return v;
    }
    private static void press(Activity a,String text){
        View v=require(a,text);v.requestRectangleOnScreen(new Rect(0,0,v.getWidth(),v.getHeight()),true);
        if(!v.isEnabled()||!v.performClick())throw new AssertionError("Unable to activate "+text);
    }
    private static boolean shown(Activity a,String text,boolean starts){
        return find(a.getWindow().getDecorView(),text,starts)!=null;
    }
    private static View find(View v,String label,boolean starts){
        if(!v.isShown())return null;
        String desc=String.valueOf(v.getContentDescription()),text=v instanceof TextView?String.valueOf(((TextView)v).getText()):"";
        if(starts?(text.startsWith(label)||desc.startsWith(label)):(label.equals(text)||label.equals(desc)))return v;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;for(int j=0;j<g.getChildCount();j++){View r=find(g.getChildAt(j),label,starts);if(r!=null)return r;}
        }
        return null;
    }
    private static void tap(View v,float x,float y){
        long t=SystemClock.uptimeMillis();
        for(int kind:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
            MotionEvent e=MotionEvent.obtain(t,t+kind,kind,x,y,0);
            try{v.dispatchTouchEvent(e);}finally{e.recycle();}
        }
    }
}
