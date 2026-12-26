package dev.arrow.phone;
import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import dev.arrow.apk.ArrowIslandSessions;
import java.util.List;
import java.util.concurrent.Executors;

/** Visible, one-frame-at-a-time local video study; no MediaProjection, audio, storage or remote access. */
public final class VideoStudyActivity extends Activity {
 private final Handler main=new Handler(Looper.getMainLooper());
 private final java.util.concurrent.ExecutorService worker=Executors.newSingleThreadExecutor();
 private final Runnable expire=()->{wipe(true);note("Selection expired. Choose the video again.");};
 private final Runnable stop=()->main.post(()->{wipe(true);setResult(RESULT_CANCELED);finish();});
 private Uri file; private Bitmap shown; private long selectionUntil,revision,stamp=-1,stopEpoch; private boolean choosing,busy;
 private EditText time; private TextView note; private ImageView preview; private LinearLayout lines; private ScrollView scroll;
 private int dp(int v){return Math.round(v*getResources().getDisplayMetrics().density);}
 private void note(String s){if(note!=null)note.setText(s);}
 private boolean front(){KeyguardManager k=getSystemService(KeyguardManager.class);return !isFinishing()&&!isDestroyed()&&
    hasWindowFocus()&&k!=null&&!k.isDeviceLocked()&&stopEpoch==ArrowIslandSessions.stopEpoch();}
 private boolean live(long generation){return front()&&file!=null&&revision==generation&&SystemClock.elapsedRealtime()<selectionUntil;}
 private void clearFrame(){revision++;stamp=-1;if(lines!=null)lines.removeAllViews();if(preview!=null)preview.setImageDrawable(null);
   if(shown!=null){shown.recycle();shown=null;}}
 private void wipe(boolean forget){clearFrame();if(forget){file=null;selectionUntil=0;main.removeCallbacks(expire);if(time!=null&&time.length()>0)time.setText("");}}
 private TextView text(LinearLayout v,String s){TextView t=new TextView(this);t.setText(s);t.setPadding(0,dp(5),0,dp(5));v.addView(t);return t;}
 private Button button(LinearLayout v,String label,Runnable action){Button b=new Button(this);b.setText(label);b.setAllCaps(false);v.addView(b);
   b.setOnClickListener(x->{if(front())action.run();});return b;}
 @Override protected void onCreate(Bundle state){super.onCreate(state);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
   setResult(RESULT_CANCELED);stopEpoch=ArrowIslandSessions.stopEpoch();ArrowIslandSessions.addStopListener(stop);
   scroll=new ScrollView(this);LinearLayout body=new LinearLayout(this);body.setPadding(dp(16),dp(12),dp(16),dp(12));body.setOrientation(1);
   if(android.os.Build.VERSION.SDK_INT>=26)body.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
   if(android.os.Build.VERSION.SDK_INT>=34)body.setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES);
   scroll.addView(body);setContentView(scroll);setTitle("Study a local video");
   text(body,"Choose your own local MP4 or WebM, then request one still near a time. Nothing is recorded, played, saved or uploaded.");
   button(body,"Choose local video",this::choose);
   time=new EditText(this);time.setSingleLine();time.setHint("Minute:second, e.g. 1:23.500");time.setContentDescription("Requested video time");
   time.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(16)});time.setSaveEnabled(false);time.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);body.addView(time);
   time.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int count,int after){}
     public void onTextChanged(CharSequence s,int st,int before,int count){clearFrame();}public void afterTextChanged(Editable e){}});
   button(body,"Preview one frame at this time",this::decode);
   note=text(body,"Choose a local file to begin. No file is read until you request a preview.");
   note.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);preview=new ImageView(this);preview.setAdjustViewBounds(true);
   preview.setContentDescription("Selected local video still");body.addView(preview,new LinearLayout.LayoutParams(-1,-2));
   button(body,"Read printed text locally · English",()->ocr(false));button(body,"Read printed text locally · हिन्दी",()->ocr(true));
   lines=new LinearLayout(this);lines.setOrientation(1);body.addView(lines);button(body,"Stop and return to Arrow",()->{wipe(true);finish();});
 }
 private void choose(){if(choosing||busy)return;wipe(true);
   Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/*")
     .putExtra(Intent.EXTRA_LOCAL_ONLY,true).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,false)
     .putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"video/mp4","video/webm"});
   var matches=getPackageManager().queryIntentActivities(i,android.content.pm.PackageManager.MATCH_DEFAULT_ONLY|android.content.pm.PackageManager.MATCH_SYSTEM_ONLY);
   var files=matches.stream().map(m->m.activityInfo).filter(a->a!=null&&a.exported&&a.enabled&&
      (a.packageName.equals("com.android.documentsui")||a.packageName.equals("com.google.android.documentsui"))).findFirst();
   if(files.isEmpty()){note("The verified Android Files picker is unavailable.");return;}
   i.setClassName(files.get().packageName,files.get().name);
   choosing=true;try{startActivityForResult(i,801);}catch(RuntimeException ex){choosing=false;note("Local Files is unavailable.");}
 }
 @Override protected void onActivityResult(int req,int result,Intent i){super.onActivityResult(req,result,i);if(req!=801||!choosing)return;
   choosing=false;wipe(true);if(result!=RESULT_OK||i==null||i.getClipData()!=null||i.getData()==null){note("Selection canceled.");return;}
   try{if(!LocalVideoDecoder.localDocument(this,i.getData()))throw new IllegalArgumentException();
    file=i.getData();selectionUntil=SystemClock.elapsedRealtime()+300_000;main.postDelayed(expire,300_000);
    note("File selected. Enter an observed time and tap Preview.");}
   catch(RuntimeException ex){note("Choose one video from the device's Files or Downloads provider.");}
 }
 private void decode(){if(busy){note("Wait for the current local read.");return;}
   long t=VideoFrameRules.timeMs(time.getText().toString());
   if(file==null||SystemClock.elapsedRealtime()>=selectionUntil){wipe(true);note("Select a local video first.");return;}
   if(t<0){note("Enter a valid time below two hours, for example 1:23.500.");return;}
   clearFrame();final long gen=revision;final Uri selected=file;busy=true;note("Reading one nearby still locally…");
   worker.execute(()->{Bitmap bitmap=null;try{bitmap=LocalVideoDecoder.read(getApplicationContext(),selected,t);}
     catch(Exception|OutOfMemoryError ex){/* no media paths, metadata, decoder messages or text in logs */}final Bitmap ready=bitmap;
     main.post(()->{busy=false;if(!live(gen)){if(ready!=null)ready.recycle();return;}
       if(ready==null){note("No still decoded. Check the time, format (clear local MP4/WebM), size (128 MiB) and duration (two hours).");return;}
       shown=ready;stamp=t;preview.setImageBitmap(shown);note("Preview near "+VideoFrameRules.display(t)+". Exact frame time is not reported. Read printed text if you choose; this is not a transcript.");});});
 }
 private void ocr(boolean hindi){if(busy||shown==null||!live(revision))return;
   final LocalOcrEngine reader;final Bitmap owned;
   try{reader=LocalOcrFactory.create();if(reader==null||(hindi&&!reader.supportsDevanagari())){note("This build does not include that offline reader.");return;}
     owned=shown.copy(Bitmap.Config.ARGB_8888,false);if(owned==null)throw new IllegalStateException();}
   catch(RuntimeException|OutOfMemoryError ex){note("Local text reader unavailable.");return;}
   final long gen=revision,t=stamp;lines.removeAllViews();busy=true;note("Checking one approved frame locally…");
   try{reader.recognize(owned,hindi,reading->{try{
     if(!live(gen)||stamp!=t)return;
     List<String> choices=reading==null?List.of():VideoFrameRules.lines(reading.text(),reading.lines(),owned.getWidth(),owned.getHeight());
     if(choices.isEmpty()){note("No eligible printed text. Private, incomplete or unsupported text is not returned.");return;}
     note("Check the exact OCR line before selecting it. Only the line you tap and its requested time return to your lesson draft.");
     for(String s:choices)button(lines,s,()->{if(live(gen)&&stamp==t){setResult(RESULT_OK,new Intent().putExtra("line",s).putExtra("requestedMs",t));wipe(true);finish();}});
    }finally{owned.recycle();busy=false;}});
   }catch(RuntimeException|OutOfMemoryError ex){owned.recycle();busy=false;note("On-device text recognition failed.");}
 }
 @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(!focus&&!choosing&&file!=null){wipe(true);note("Focus lost. Choose the video again.");}}
 @Override protected void onStop(){super.onStop();if(!choosing)wipe(true);}
 @Override protected void onDestroy(){ArrowIslandSessions.removeStopListener(stop);main.removeCallbacks(expire);wipe(true);worker.shutdownNow();super.onDestroy();}
}
