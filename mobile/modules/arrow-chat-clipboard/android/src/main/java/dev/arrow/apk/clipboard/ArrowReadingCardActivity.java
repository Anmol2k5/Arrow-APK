package dev.arrow.apk.clipboard;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Standard user-opened, resizable Android Activity; no overlay, service, capture or other app inspection. */
public final class ArrowReadingCardActivity extends Activity {
  private static final String TICKET = "arrow.readingSession";
  private static final ReadingCardSession session = new ReadingCardSession();
  private final Handler main = new Handler(Looper.getMainLooper());
  private String ticket;
  private TextView answer;
  private boolean started;
  private final Runnable expire = () -> end();

  public static void openFrom(Activity source, String selected) {
    if (source == null || !source.hasWindowFocus() || source.isFinishing() || source.isDestroyed() || locked(source)) {
      throw new IllegalStateException("Open Arrow before showing a reading card.");
    }
    String token=session.open(selected, SystemClock.elapsedRealtime());
    // Also releases the answer if Android never creates or resumes the Activity.
    new Handler(Looper.getMainLooper()).postDelayed(() -> session.close(token), ReadingCardSession.LIFETIME);
    try {
      Intent intent=new Intent(source, ArrowReadingCardActivity.class).putExtra(TICKET,token);
      intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
      source.startActivity(intent);
    } catch (RuntimeException e) { session.close(token); throw new IllegalStateException("Unable to open the reading card."); }
  }

  private static boolean locked(Context c) {
    KeyguardManager manager=c.getSystemService(KeyguardManager.class);
    return manager==null || manager.isDeviceLocked();
  }
  @Override protected void onCreate(Bundle state) {
    super.onCreate(null); // Never restore a text view or other saved user data.
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    if (Build.VERSION.SDK_INT>=33) setRecentsScreenshotEnabled(false);
    ticket=getIntent().getStringExtra(TICKET);
    if (locked(this) || session.read(ticket,SystemClock.elapsedRealtime())==null) { end(); return; }
    setTitle("Arrow reading card");
    LinearLayout panel=new LinearLayout(this); panel.setOrientation(LinearLayout.VERTICAL);
    // Let the platform apply safe insets, including on modern edge-to-edge SDK targets.
    panel.setOnApplyWindowInsetsListener((v,insets)->{
      int pad=dp(16);
      if (Build.VERSION.SDK_INT>=30) {
        android.graphics.Insets safe=insets.getInsets(android.view.WindowInsets.Type.systemBars()|android.view.WindowInsets.Type.displayCutout());
        v.setPadding(pad+safe.left,pad+safe.top,pad+safe.right,pad+safe.bottom);
      } else v.setPadding(pad+insets.getSystemWindowInsetLeft(),pad+insets.getSystemWindowInsetTop(),
        pad+insets.getSystemWindowInsetRight(),pad+insets.getSystemWindowInsetBottom());
      return insets;
    });
    panel.setSaveEnabled(false); panel.setSaveFromParentEnabled(false);
    if (Build.VERSION.SDK_INT>=26) panel.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
    if (Build.VERSION.SDK_INT>=29) panel.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
    // In a short split-screen pane, let the header/help scroll together with the answer so the close
    // action remains reachable at large font scales. Width is measured by Android, never screen pixels.
    ScrollView scroll=new ScrollView(this); scroll.setSaveEnabled(false);
    LinearLayout content=new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL); content.setSaveEnabled(false);
    scroll.addView(content); panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
    TextView title=new TextView(this); title.setText("Arrow reading card"); title.setTextSize(22);
    if (Build.VERSION.SDK_INT>=28) title.setAccessibilityHeading(true);
    content.addView(title);
    TextView help=new TextView(this); help.setText("This card closes after 5 minutes. To read alongside another app, choose Split screen in your device’s recent apps if available."); help.setTextSize(14);
    content.addView(help);
    answer=new TextView(this); answer.setSaveEnabled(false); answer.setTextSize(18); answer.setPadding(0,dp(12),0,dp(12));
    // Deliberately not linkified, selectable, or rendered as HTML; no external handoff.
    content.addView(answer);
    Button close=new Button(this); close.setText("Close and clear card"); close.setOnClickListener(v->end()); panel.addView(close);
    setContentView(panel);
  }
  private int dp(int n) { return Math.round(n*getResources().getDisplayMetrics().density); }
  @Override protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent); session.close(ticket); setIntent(intent); ticket=intent.getStringExtra(TICKET); display();
  }
  @Override public void onConfigurationChanged(Configuration next) {
    super.onConfigurationChanged(next);
    getWindow().getDecorView().requestApplyInsets();
    if (started && !isFinishing()) display(); // reuse the same deadline; resizing never grants another five minutes.
  }
  @Override protected void onStart(){ super.onStart(); started=true; if (!isFinishing()) display(); }
  @Override protected void onStop(){ started=false; if (answer!=null) answer.setText(""); super.onStop(); }
  @Override protected void onResume(){ super.onResume(); if (!isFinishing()) display(); }
  @Override protected void onSaveInstanceState(Bundle state) { /* No view or user data saved. */ }
  @Override protected void onDestroy(){ main.removeCallbacks(expire); if (isFinishing()) session.close(ticket); super.onDestroy(); }
  private void display(){
    long now=SystemClock.elapsedRealtime(); String content=session.read(ticket,now);
    if (answer==null || content==null || locked(this)) { end(); return; }
    answer.setText(content); main.removeCallbacks(expire);
    main.postDelayed(expire,session.remaining(ticket,now));
  }
  private void end(){
    main.removeCallbacks(expire); session.close(ticket);
    if(answer!=null) answer.setText("");
    if(!isFinishing()) finishAndRemoveTask();
  }
}
