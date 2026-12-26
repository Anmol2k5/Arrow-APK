package dev.arrow.ci;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import android.view.accessibility.AccessibilityNodeInfo;

/** A named synthetic AVD and generated two-scene silent movie only. Never select other files. */
final class VideoStudyCheck {
 private static final String PKG="com.arrowcompanion.apk",FILE="Arrow-QA-silent-frame-study.mp4";
 static void run(Instrumentation ins,Context app)throws Exception{
   if(!PKG.equals(app.getPackageName())||!android.os.Build.FINGERPRINT.contains("sdk_gphone"))throw new AssertionError("AVD_ONLY");
   Activity a=ins.startActivitySync(new Intent().setClassName(PKG,"dev.arrow.phone.VideoStudyActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
   try{
     await(ins,a,"Choose local video",false);click(ins,a,"Choose local video");chooseFixture(ins);
     await(ins,a,"File selected.",true);
     for(int i=0;i<2;i++){
       final String stamp=i==0?"0:01":"0:03";
       ins.runOnMainSync(new Runnable(){public void run(){EditText e=edit(a.getWindow().getDecorView());if(e==null)throw new AssertionError("NO_TIME_FIELD");e.setText(stamp);}});
       click(ins,a,"Preview one frame at this time");await(ins,a,"Preview near "+stamp+".000.",true);
       final boolean red=i==0;boolean[] pixels={false};
       ins.runOnMainSync(new Runnable(){public void run(){ImageView v=image(a.getWindow().getDecorView());if(v==null||!(v.getDrawable() instanceof BitmapDrawable))return;
         Bitmap b=((BitmapDrawable)v.getDrawable()).getBitmap();int color=b.getPixel(b.getWidth()/16,b.getHeight()/10);
         pixels[0]=red?Color.red(color)>180&&Color.blue(color)<60:Color.blue(color)>180&&Color.red(color)<60;
       }});
       if(!pixels[0])throw new AssertionError("WRONG_DECODED_FRAME");
     }
     click(ins,a,"Read printed text locally · English");await(ins,a,"MAGNET MOVES",false);
     click(ins,a,"MAGNET MOVES");
     long end=SystemClock.elapsedRealtime()+4000;while(!a.isFinishing()&&SystemClock.elapsedRealtime()<end)SystemClock.sleep(80);
     if(!a.isFinishing())throw new AssertionError("LINE_HANDOFF_DID_NOT_FINISH");
   }finally{ins.runOnMainSync(new Runnable(){public void run(){a.finish();}});}
 }
 private static View labelled(View v,String s,boolean prefix){
   if(v instanceof TextView){String t=String.valueOf(((TextView)v).getText());if(prefix?t.startsWith(s):t.equals(s))return v;}
   if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){View n=labelled(g.getChildAt(i),s,prefix);if(n!=null)return n;}}return null;
 }
 private static EditText edit(View v){if(v instanceof EditText)return (EditText)v;if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){EditText n=edit(g.getChildAt(i));if(n!=null)return n;}}return null;}
 private static ImageView image(View v){if(v instanceof ImageView&&((ImageView)v).getDrawable() instanceof BitmapDrawable && "Selected local video still".contentEquals(v.getContentDescription()==null?"":v.getContentDescription()))return (ImageView)v;
   if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){ImageView n=image(g.getChildAt(i));if(n!=null)return n;}}return null;}
 private static void await(Instrumentation i,Activity a,String s,boolean pref){long end=SystemClock.elapsedRealtime()+22000;
   while(SystemClock.elapsedRealtime()<end){boolean[] ok={false};i.runOnMainSync(new Runnable(){public void run(){ok[0]=a.hasWindowFocus()&&labelled(a.getWindow().getDecorView(),s,pref)!=null;}});if(ok[0])return;SystemClock.sleep(120);}throw new AssertionError("FRAME_UI_RECEIPT_MISSING: "+s);}
 private static void click(Instrumentation i,Activity a,String s){boolean[] ok={false};i.runOnMainSync(new Runnable(){public void run(){View v=labelled(a.getWindow().getDecorView(),s,false);ok[0]=a.hasWindowFocus()&&v!=null&&v.performClick();}});if(!ok[0])throw new AssertionError("FRAME_CONTROL_MISSING");}
 private static AccessibilityNodeInfo exact(AccessibilityNodeInfo n,String s,int d){if(n==null||d>18)return null;if(n.isVisibleToUser()&&(s.contentEquals(n.getText()==null?"":n.getText())||s.contentEquals(n.getContentDescription()==null?"":n.getContentDescription())))return n;
   for(int j=0;j<n.getChildCount();j++){AccessibilityNodeInfo f=exact(n.getChild(j),s,d+1);if(f!=null)return f;}return null;}
 private static boolean tap(AccessibilityNodeInfo n){for(int j=0;n!=null&&j++<5;n=n.getParent()){if(n.isClickable()&&n.isVisibleToUser()&&n.performAction(AccessibilityNodeInfo.ACTION_CLICK))return true;}return false;}
 private static void chooseFixture(Instrumentation i){boolean drawer=false,entered=false;long end=SystemClock.elapsedRealtime()+20000;
   while(SystemClock.elapsedRealtime()<end){AccessibilityNodeInfo r=i.getUiAutomation().getRootInActiveWindow();String p=r==null?"":String.valueOf(r.getPackageName());
     if("com.android.documentsui".equals(p)||"com.google.android.documentsui".equals(p)){
       if(tap(exact(r,FILE,0)))return;
       if(!drawer){AccessibilityNodeInfo n=exact(r,"Show roots",0);if(n==null)n=exact(r,"Show navigation drawer",0);if(tap(n)){drawer=true;SystemClock.sleep(300);continue;}}
       if(drawer&&!entered&&tap(exact(r,"Downloads",0))){entered=true;SystemClock.sleep(350);continue;}
     }SystemClock.sleep(120);}throw new AssertionError("CONTROLLED_LOCAL_MP4_NOT_FOUND");
 }
}
