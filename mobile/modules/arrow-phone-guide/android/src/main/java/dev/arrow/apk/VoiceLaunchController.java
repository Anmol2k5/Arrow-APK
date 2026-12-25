package dev.arrow.apk;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * User-selected foreground Android handoffs only. This component cannot tap, type, capture,
 * record or observe the receiving app. No model, credentials, network, accessibility or storage.
 * All mutating entry points run on the UI thread.
 */
public final class VoiceLaunchController {
  public interface PickResult { void done(Map<String,String> value); }
  private static final int SYSTEM_DEFAULT=PackageManager.MATCH_DEFAULT_ONLY | PackageManager.MATCH_SYSTEM_ONLY;
  private final Handler main=new Handler(Looper.getMainLooper());
  private final VoiceLaunchPolicy.Selection<Selection> selection=new VoiceLaunchPolicy.Selection<>();
  private final VoiceLaunchPolicy.Selection<Selection> shareSelection=new VoiceLaunchPolicy.Selection<>(VoiceLaunchPolicy.SHARE);
  private final VoiceLaunchPolicy.Tickets<Plan> tickets=new VoiceLaunchPolicy.Tickets<>();
  private final ExecutorService pickerThread=Executors.newSingleThreadExecutor();
  private AlertDialog dialog; private Future<?> work; private PickResult callback;
  private int generation; private ViewTreeObserver observer;
  private ViewTreeObserver.OnWindowFocusChangeListener focus; private Runnable timeout;

  private static IllegalStateException unavailable() { return new IllegalStateException("No eligible foreground destination. Preview again."); }
  private static boolean foreground(Activity a) {return a!=null&&!a.isDestroyed()&&!a.isFinishing()&&a.hasWindowFocus();}
  private static boolean alive(Activity a) {return a!=null&&!a.isDestroyed()&&!a.isFinishing();}
  private static Intent textSend() {return new Intent(Intent.ACTION_SEND).setType("text/plain");}
  private static Intent launcher() {return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);}
  private static final class Choice {
    final String label,pkg; final ComponentName component;
    Choice(String label,ActivityInfo i) {this.label=label;pkg=i.packageName;component=new ComponentName(pkg,i.name);}
    @Override public String toString() {return label+"\n"+pkg;}
  }
  private static final class Selection {
    final Choice choice; final String packageStamp;
    Selection(Choice choice,String stamp) {this.choice=choice;packageStamp=stamp;}
  }
  private static final class Plan {
    final String target,label,subjectPackage,stamp,query;final Intent intent;
    Plan(String target,String label,String pkg,Intent intent,String stamp,String query) {
      this.target=target;this.label=label;subjectPackage=pkg;this.intent=intent;this.stamp=stamp;this.query=query;
    }
    boolean same(Plan p) {return intent.filterEquals(p.intent)&&subjectPackage.equals(p.subjectPackage)
        &&label.equals(p.label)&&stamp.equals(p.stamp)&&java.util.Objects.equals(query,p.query);}
  }
  private static boolean eligible(android.content.Context a,ActivityInfo i,boolean system) {
    return i!=null && i.exported && i.enabled && i.applicationInfo.enabled &&
        (!system || (i.applicationInfo.flags & (ApplicationInfo.FLAG_SYSTEM|ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0)
        && (i.permission==null||i.permission.isEmpty()||a.checkSelfPermission(i.permission)==PackageManager.PERMISSION_GRANTED);
  }
  private static List<Choice> list(android.content.Context a,Intent intent,int flags,boolean system) {
    Map<ComponentName,Choice> out=new LinkedHashMap<>();PackageManager pm=a.getPackageManager();
    for(ResolveInfo r:pm.queryIntentActivities(intent,flags)) {
      if(Thread.currentThread().isInterrupted()) break;
      ActivityInfo i=r.activityInfo;
      if(!eligible(a,i,system) || a.getPackageName().equals(i.packageName) ||
          intent.getPackage()!=null&&!intent.getPackage().equals(i.packageName)) continue;
      String label="";
      try {label=VoiceLaunchPolicy.cleanLabel(r.loadLabel(pm));}
      catch(RuntimeException staleLabel) {/* A missing OEM label must not hide unrelated launchers. */}
      Choice c=new Choice(label.isEmpty()?i.packageName:label,i);out.put(c.component,c);
    }
    return new ArrayList<>(out.values());
  }
  private static Choice resolveSystem(android.content.Context a,Intent intent) {
    List<Choice> eligible=list(a,intent,SYSTEM_DEFAULT,true);
    if(eligible.size()==1)return eligible.get(0);
    ResolveInfo resolved=a.getPackageManager().resolveActivity(intent,PackageManager.MATCH_DEFAULT_ONLY);
    if(resolved!=null && resolved.activityInfo!=null) for(Choice c:eligible)
      if(c.pkg.equals(resolved.activityInfo.packageName) && c.component.getClassName().equals(resolved.activityInfo.name))return c;
    throw unavailable();
  }
  private static String stamp(Activity a,String pkg) {
    try {android.content.pm.PackageInfo i=a.getPackageManager().getPackageInfo(pkg,0);
      return pkg+":"+i.firstInstallTime+":"+i.lastUpdateTime+":"+i.applicationInfo.uid;
    } catch(PackageManager.NameNotFoundException e) {throw unavailable();}
  }
  // Resolve against fixed packages or exported system destinations only.
  static Intent buddyIntent(android.content.Context owner,WakeCommand command){
    PackageManager pm=owner.getPackageManager();
    String pkg=command.target.pkg;
    Intent action;
    if (!command.query.isEmpty()) {
      // Never turn a failed search into a successful-looking generic launch. Query is data, not a URI.
      if (WakeCommand.search(command.target,command.query)==null || pkg==null) return null;
      Uri uri;
      boolean system=false;
      switch(command.target) {
        case YOUTUBE:
          if(!officialYouTube(pm))return null;
          uri=Uri.parse(VoiceLaunchPolicy.youtubeURL(command.query));break;
        case CHROME:
          system=true;uri=Uri.parse(VoiceLaunchPolicy.chromeURL(command.query));break;
        case MAPS:
          // Implicit geo intents can open an arbitrary map chooser: bind to a trusted system Maps package.
          system=true;uri=Uri.parse("geo:0,0?q="+Uri.encode(command.query));break;
        case SPOTIFY:
          // Package name alone is not proof of identity. Only send words to a verified App Link handler.
          if (Build.VERSION.SDK_INT<31) return null;
          try {
            android.content.pm.verify.domain.DomainVerificationManager manager=owner.getSystemService(
              android.content.pm.verify.domain.DomainVerificationManager.class);
            android.content.pm.verify.domain.DomainVerificationUserState state=manager==null?null:manager.getDomainVerificationUserState(pkg);
            if(state==null || !state.isLinkHandlingAllowed() || !Integer.valueOf(
                android.content.pm.verify.domain.DomainVerificationUserState.DOMAIN_STATE_VERIFIED
              ).equals(state.getHostToStateMap().get("open.spotify.com")))return null;
          } catch(PackageManager.NameNotFoundException|SecurityException stale){return null;}
          uri=new Uri.Builder().scheme("https").authority("open.spotify.com").appendPath("search").appendPath(command.query).build();break;
        default:return null;
      }
      Intent view=new Intent(Intent.ACTION_VIEW,uri).setPackage(pkg);
      if("https".equals(uri.getScheme()))view.addCategory(Intent.CATEGORY_BROWSABLE);
      List<Choice> options=list(owner,view,PackageManager.MATCH_DEFAULT_ONLY,system);
      if(options.size()!=1)return null;
      return view.setComponent(options.get(0).component);
    }
    switch(command.target){
      case SOLAR_LESSON: {
        Intent own=pm.getLaunchIntentForPackage(owner.getPackageName());
        if(own==null||own.getComponent()==null||!owner.getPackageName().equals(own.getComponent().getPackageName()))return null;
        return new Intent(Intent.ACTION_VIEW,Uri.parse("arrow://lesson/solar-system")).setComponent(own.getComponent())
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
      }
      case CAMERA: action=new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA);break;
      case SETTINGS: action=new Intent(Settings.ACTION_SETTINGS);break;
      case WIFI: action=new Intent(Settings.ACTION_WIFI_SETTINGS);break;
      case BLUETOOTH: action=new Intent(Settings.ACTION_BLUETOOTH_SETTINGS);break;
      case DISPLAY: action=new Intent(Settings.ACTION_DISPLAY_SETTINGS);break;
      case BATTERY: action=new Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS);break;
      case CALCULATOR:
        for(String name:new String[]{"com.google.android.calculator","com.android.calculator2"}){
          Intent open=pm.getLaunchIntentForPackage(name);
          if(open!=null)return open;
        }
        return null;
      case YOUTUBE:
        if(!officialYouTube(pm))return null;
        return pm.getLaunchIntentForPackage(pkg);
      default:return pkg==null?null:pm.getLaunchIntentForPackage(pkg);
    }
    return action.setComponent(resolveSystem(owner,action).component);
  }
  // Explicit endpoints only: no location permission, current position, arbitrary URL
  // or dir_action=navigate. Re-resolve a unique installed trusted Maps handler.
  static Intent buddyDirectionsIntent(android.content.Context owner,String origin,String destination) {
    String route=DeviceAppMatch.INSTANCE.routeUrl(origin,destination);
    if(route==null)return null;
    String pkg=WakeCommand.Target.MAPS.pkg;
    Intent view=new Intent(Intent.ACTION_VIEW,Uri.parse(route)).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(pkg);
    List<Choice> options=list(owner,view,PackageManager.MATCH_DEFAULT_ONLY,true);
    if(options.size()!=1 || !pkg.equals(options.get(0).pkg))return null;
    return view.setComponent(options.get(0).component);
  }
  static boolean officialYouTube(PackageManager pm) {
    try {
      android.content.pm.Signature[] signers;
      if(Build.VERSION.SDK_INT>=28) {
        android.content.pm.PackageInfo info=pm.getPackageInfo(VoiceLaunchPolicy.YOUTUBE,PackageManager.GET_SIGNING_CERTIFICATES);
        if(info.signingInfo==null)return false;
        signers=info.signingInfo.getApkContentsSigners();
      } else {
        @SuppressWarnings("deprecation") android.content.pm.Signature[] legacy=
          pm.getPackageInfo(VoiceLaunchPolicy.YOUTUBE,PackageManager.GET_SIGNATURES).signatures;
        signers=legacy;
      }
      if(signers==null || signers.length==0)return false;
      for(android.content.pm.Signature signer:signers) {
        if(signer==null)return false;
        byte[] digest=MessageDigest.getInstance("SHA-256").digest(signer.toByteArray());
        StringBuilder sha=new StringBuilder(64);
        for(byte b:digest){sha.append(Character.forDigit((b&255)>>>4,16)).append(Character.forDigit(b&15,16));}
        if(!VoiceLaunchPolicy.youtubeSigner(sha.toString()))return false;
      }
      return true;
    } catch(PackageManager.NameNotFoundException|NoSuchAlgorithmException|SecurityException e) {return false;}
  }
  private Plan resolve(Activity a,String target,String query) {
    if(!foreground(a) || target==null || target.length()>64)throw unavailable();
    Intent i;Choice c;String label;String subject;
    Selection saved=selection.get(target);
    if(target.startsWith(VoiceLaunchPolicy.SHARE)) {
      Selection recipient=shareSelection.get(target);
      if(!VoiceLaunchPolicy.isShareText(query)||recipient==null)throw unavailable();
      Choice picked=recipient.choice;
      if(!recipient.packageStamp.equals(stamp(a,picked.pkg)))throw unavailable();
      i=textSend().setPackage(picked.pkg);
      c=null;
      for(Choice candidate:list(a,i,PackageManager.MATCH_DEFAULT_ONLY,false)) {
        if(candidate.component.equals(picked.component)&&candidate.label.equals(picked.label))c=candidate;
      }
      if(c==null)throw unavailable();
      i.putExtra(Intent.EXTRA_TEXT,query); // No ClipData, streams, URI grants, recipient IDs or implied confirmation.
      label=c.label;subject=c.pkg;
    } else if ("maps_search".equals(target) || "spotify_search".equals(target)) {
      WakeCommand.Target dest="maps_search".equals(target)?WakeCommand.Target.MAPS:WakeCommand.Target.SPOTIFY;
      WakeCommand command=WakeCommand.search(dest,query);
      if(command==null)throw unavailable();
      i=buddyIntent(a,command);
      if(i==null || i.getComponent()==null || !dest.pkg.equals(i.getComponent().getPackageName()))throw unavailable();
      label="maps_search".equals(target)?"Google Maps search":"Spotify search";subject=dest.pkg;
      return new Plan(target,label,subject,i,stamp(a,subject),query);
    } else if("chrome-search".equals(target)) {
      // Resolve only Chrome installed as a system app or a verified update to one.
      Uri uri=Uri.parse(VoiceLaunchPolicy.chromeURL(query));
      i=new Intent(Intent.ACTION_VIEW,uri).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(VoiceLaunchPolicy.CHROME);
      c=resolveSystem(a,i);
      if(!VoiceLaunchPolicy.CHROME.equals(c.pkg))throw unavailable();
      label="Chrome search";subject=c.pkg;
    } else if("youtube-search".equals(target)) {
      // Validate before resolving. Never accept a URL, host, package or action from JS.
      Uri uri=Uri.parse(VoiceLaunchPolicy.youtubeURL(query));
      if(!officialYouTube(a.getPackageManager()))throw unavailable();
      i=new Intent(Intent.ACTION_VIEW,uri).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(VoiceLaunchPolicy.YOUTUBE);
      List<Choice> handlers=list(a,i,PackageManager.MATCH_DEFAULT_ONLY,false);
      if(handlers.size()!=1)throw unavailable();c=handlers.get(0);
      if(!VoiceLaunchPolicy.YOUTUBE.equals(c.pkg))throw unavailable();
      label="YouTube search";subject=c.pkg;
    } else if(saved!=null) {
      Choice selected=saved.choice;
      // Selection must not silently transfer to a replaced or updated installation.
      if(!saved.packageStamp.equals(stamp(a,selected.pkg)))throw unavailable();
      Choice exact=null;
      for(Choice current:list(a,launcher().setPackage(selected.pkg),0,false))
        if(current.component.equals(selected.component)&&current.label.equals(selected.label))exact=current;
      if(exact==null)throw unavailable();
      subject=selected.pkg;
      if(target.startsWith(VoiceLaunchPolicy.INFO)) {
        i=new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package",subject,null));
        c=resolveSystem(a,i);label="App info: "+selected.label;
      } else { c=exact;i=launcher();label=selected.label; }
    } else if(VoiceLaunchPolicy.fixed(target)) {
      if("youtube".equals(target)||"calculator".equals(target)) {
        String[] pkgs="youtube".equals(target)?new String[]{"com.google.android.youtube"}:
          new String[]{"com.google.android.calculator","com.android.calculator2"};
        List<Choice> options=new ArrayList<>();for(String pkg:pkgs)options.addAll(list(a,launcher().setPackage(pkg),0,false));
        if(options.size()!=1)throw unavailable();c=options.get(0);i=launcher();
        label="youtube".equals(target)?"YouTube":"Calculator";
      } else {
        switch(target) {
          case "settings": i=new Intent(Settings.ACTION_SETTINGS); label="Settings"; break;
          case "bluetooth-settings": i=new Intent(Settings.ACTION_BLUETOOTH_SETTINGS); label="Bluetooth settings"; break;
          case "wifi-settings": i=new Intent(Settings.ACTION_WIFI_SETTINGS); label="Wi-Fi settings"; break;
          case "display-settings": i=new Intent(Settings.ACTION_DISPLAY_SETTINGS); label="Display settings"; break;
          case "battery-settings": i=new Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS); label="Battery saver settings"; break;
          case "camera": i=new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA); label="Camera"; break;
          case "video-camera": i=new Intent(MediaStore.INTENT_ACTION_VIDEO_CAMERA); label="Video camera"; break;
          default: throw unavailable();
        }
        c=resolveSystem(a,i);
      }
      subject=c.pkg;
    } else throw unavailable();
    i.setComponent(c.component);
    // Bind both the app whose info is requested and the receiving Settings component/version.
    String versions=stamp(a,subject)+(subject.equals(c.pkg)?"":";"+stamp(a,c.pkg));
    return new Plan(target,label,subject,i,versions,query);
  }
  // Local picker handles only. Revalidate the same component and installation at launch.
  Intent takeAgentTarget(Activity a,String target) {
    if(target==null || !target.startsWith(VoiceLaunchPolicy.PICKED) || selection.get(target)==null)
      throw unavailable();
    Plan plan=resolve(a,target,null);
    clear();
    if(!foreground(a))throw unavailable();
    return plan.intent;
  }
  public Map<String,String> preview(Activity a,String target) {
    return issue(a,target,null);
  }
  public Map<String,String> previewShare(Activity a,String target,String text) {
    if(target==null||!target.startsWith(VoiceLaunchPolicy.SHARE))throw unavailable();
    return issue(a,target,text);
  }
  public Map<String,String> previewPublicSearch(Activity a,String kind,String query) {
    if(!"maps_search".equals(kind) && !"spotify_search".equals(kind))throw unavailable();
    return issue(a,kind,query);
  }
  public Map<String,String> previewChromeSearch(Activity a,String query) {
    return issue(a,"chrome-search",query);
  }
  public Map<String,String> previewSearch(Activity a,String query) {
    return issue(a,"youtube-search",query);
  }
  private Map<String,String> issue(Activity a,String target,String query) {
    invalidate();Plan p=resolve(a,target,query);if(!foreground(a))throw unavailable();
    observer=a.getWindow().getDecorView().getViewTreeObserver();
    if(!observer.isAlive())throw unavailable();
    String token=tickets.issue(p,a,SystemClock.elapsedRealtime());
    focus=hasFocus->{if(!hasFocus && tickets.matches(token))invalidate();};
    observer.addOnWindowFocusChangeListener(focus);
    timeout=()->cancel(token);main.postDelayed(timeout,VoiceLaunchPolicy.PREVIEW_MS);
    Map<String,String> out=new HashMap<>();out.put("token",token);out.put("label",p.label);
    out.put("packageName",p.subjectPackage);if(p.query!=null)out.put(target.startsWith(VoiceLaunchPolicy.SHARE)?"text":"query",p.query);return out;
  }
  public void cancel(String token) {if(tickets.matches(token))invalidate();}
  private void invalidate() {
    tickets.clear();
    if(observer!=null && observer.isAlive() && focus!=null)observer.removeOnWindowFocusChangeListener(focus);
    if(timeout!=null)main.removeCallbacks(timeout);observer=null;focus=null;timeout=null;
  }
  public boolean confirm(Activity a,String token) {
    if(!tickets.matches(token))return false;
    Plan p=tickets.take(token,a,SystemClock.elapsedRealtime());invalidate();
    if(p==null || !foreground(a))return false;
    try {Plan now=resolve(a,p.target,p.query);if(!p.same(now)||!foreground(a))return false;
      a.startActivity(now.intent);return true;
    } catch(RuntimeException e) {return false;}
  }
  /** Opening the chooser neither selects a default nor opens an app. The app list never crosses JS. */
  public void pick(Activity a,PickResult result) {pick(a,false,"",result);}
  public void pickShare(Activity a,PickResult result) {pick(a,true,"",result);}
  public void findApp(Activity a,String name,PickResult result) {
    if(!VoiceLaunchPolicy.appFilter(name)){result.done(null);return;}
    pick(a,false,name,result);
  }
  private void pick(Activity a,boolean share,String name,PickResult result) {
    stop();if(!foreground(a)){result.done(null);return;}
    callback=result;final int current=++generation;
    work=pickerThread.submit(()->{
      List<Choice> values;
      try {values=list(a,share?textSend():launcher(),share?PackageManager.MATCH_DEFAULT_ONLY:0,false);
        values.sort(Comparator.comparing((Choice c)->c.label,String.CASE_INSENSITIVE_ORDER).thenComparing(c->c.pkg).thenComparing(c->c.component.getClassName()));
      } catch(RuntimeException e){main.post(()->{if(current==generation)finish(null);});return;}
      main.post(()->{if(current!=generation)return;
        if(!foreground(a)||values.isEmpty()){finish(null);return;}
        try{show(a,share,values,name);}catch(RuntimeException e){finish(null);}
      });
    });
  }
  private void show(Activity a,boolean share,List<Choice> choices,String name) {
    LinearLayout body=new LinearLayout(a);body.setOrientation(LinearLayout.VERTICAL);
    EditText filter=new EditText(a);filter.setSingleLine();filter.setHint("Search by app or package");
    filter.setSaveEnabled(false);
    if(Build.VERSION.SDK_INT>=26)filter.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
    ListView list=new ListView(a);
    list.setFilterTouchesWhenObscured(true);
    body.addView(filter);
    TextView empty=new TextView(a);
    empty.setText("No matching app. Edit the name or cancel.");
    body.addView(empty);
    list.setEmptyView(empty);
    body.addView(list);
    ArrayAdapter<Choice> adapter=new ArrayAdapter<Choice>(a,android.R.layout.simple_list_item_2,android.R.id.text1,new ArrayList<>(choices)) {
      @Override public View getView(int position,View row,ViewGroup parent) {
        View v=super.getView(position,row,parent);Choice item=getItem(position);
        TextView title=v.findViewById(android.R.id.text1),identity=v.findViewById(android.R.id.text2);
        title.setText(item.label);
        // Keep the OS-supplied identity visually separate from an untrusted label (incl. RTL).
        identity.setTextDirection(View.TEXT_DIRECTION_LTR);
        identity.setText(item.pkg);
        return v;
      }
    };
    list.setAdapter(adapter);
    filter.addTextChangedListener(new TextWatcher() {
      public void beforeTextChanged(CharSequence s,int start,int count,int after){}
      public void afterTextChanged(Editable e){}
      public void onTextChanged(CharSequence s,int start,int before,int count) {
        String q=s.toString().trim().toLowerCase(Locale.ROOT);adapter.setNotifyOnChange(false);adapter.clear();
        for(Choice c:choices)if(c.label.toLowerCase(Locale.ROOT).contains(q)||c.pkg.toLowerCase(Locale.ROOT).contains(q))adapter.add(c);
        adapter.notifyDataSetChanged();
        // Scroll only this local picker. A match never counts as the user's selection.
        int exact=-1;
        for(int i=0;i<adapter.getCount();i++){
          if(adapter.getItem(i).label.equalsIgnoreCase(q)){
            if(exact>=0){exact=-1;break;}
            exact=i;
          }
        }
        list.setSelectionFromTop(Math.max(0,exact),0);
      }
    });
    dialog=new AlertDialog.Builder(a).setTitle(share?"Choose an app to receive your text":"Choose an app for Arrow").setView(body).setNegativeButton("Cancel",(d,w)->finish(null)).create();
    AlertDialog showing=dialog;
    showing.setOnDismissListener(d->{if(dialog==showing)finish(null);});
    list.setOnItemClickListener((v,row,pos,id)->{
      if(dialog!=showing||!showing.isShowing()||!alive(a)||showing.getWindow()==null||!showing.getWindow().getDecorView().hasWindowFocus())return;
      Choice c=adapter.getItem(pos);if(c==null)return;
      String packageStamp;
      try{packageStamp=stamp(a,c.pkg);}catch(RuntimeException stale){finish(null);return;}
      Map<String,String> selected=new HashMap<>();selected.put("id",(share?shareSelection:selection).set(new Selection(c,packageStamp)));selected.put("label",c.label);selected.put("packageName",c.pkg);
      finish(selected);
    });
    if(!name.isEmpty()){
      filter.setText(name);
      filter.setSelection(name.length());
      showing.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    }
    showing.show();
  }
  private void finish(Map<String,String> chosen) {
    generation++;if(work!=null)work.cancel(true);work=null;
    AlertDialog d=dialog;dialog=null;PickResult cb=callback;callback=null;
    try{if(d!=null && d.isShowing())d.dismiss();}
    catch(IllegalArgumentException windowAlreadyRemoved){/* Activity rotated/died before cleanup. */}
    finally{if(cb!=null)cb.done(chosen);}
  }
  public void stop(){invalidate();finish(null);}
  public void clear(){stop();selection.clear();shareSelection.clear();}
  public void destroy(){clear();pickerThread.shutdownNow();}
}
