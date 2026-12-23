package dev.arrow.apk;

import android.app.*;
import android.content.*;
import android.os.*;
import android.text.*;
import android.util.AtomicFile;
import android.view.*;
import android.widget.EditText;
import android.widget.Toast;
import java.io.*;
import java.text.DateFormat;
import java.util.*;
import java.util.concurrent.*;

/** Explicit settings-only learning. No automatic history, exported provider, network or backup.
 * Disk work is serialized away from the UI thread. A saved row is never itself an execution ticket. */
public final class BuddyShortcutShelf {
    private static final ExecutorService io=Executors.newSingleThreadExecutor(r->{
        Thread t=new Thread(r,"Arrow-shortcuts");t.setDaemon(true);return t;});
    private static final Handler main=new Handler(Looper.getMainLooper());
    private static final BuddyRecipes.Learning learn=new BuddyRecipes.Learning(); // main thread only
    private static final BuddyRecipes.Replays replays=new BuddyRecipes.Replays(); // main thread only
    private static volatile BuddyRecipes shelf;
    private static volatile boolean bad;
    private static AtomicFile file(Context c){return new AtomicFile(new File(c.getNoBackupFilesDir(),"buddy-recipes-v1"));}
    private static void load(Context c) {
        if(shelf!=null||bad)return;
        AtomicFile f=file(c);
        try(InputStream in=f.openRead();ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
            byte[] block=new byte[1024];int n;
            while((n=in.read(block))!=-1){if(bytes.size()+n>BuddyRecipes.BYTES)throw new IOException();bytes.write(block,0,n);}
            shelf=BuddyRecipes.decode(bytes.toByteArray());
        }catch(FileNotFoundException absent){shelf=new BuddyRecipes();}
        catch(IOException|RuntimeException invalid){bad=true;}
    }
    static void warm(Context c){Context app=c.getApplicationContext();io.execute(()->load(app));}
    static void verified(Context ignored,WakeCommand command){
        learn.verified(command,SystemClock.elapsedRealtime(),System.currentTimeMillis());
    }
    static void forgetPending(){learn.clear();}
    static WakeCommand spoken(Context ignored,String words){
        return bad?null:replays.select(shelf,words);
    }

    static boolean current(WakeCommand command){return replays.current(bad?null:shelf,command);}

    private interface Edit {BuddyRecipes apply(BuddyRecipes current);}
    private static void change(Activity a,Edit edit){
        Context ctx=a.getApplicationContext();
        io.execute(()->{
            String error=null;
            try{
                load(ctx);
                if(shelf==null||bad)throw new IOException();
                BuddyRecipes next=edit.apply(shelf);byte[] data=next.encode();
                AtomicFile f=file(ctx);FileOutputStream out=f.startWrite();
                try{out.write(data);f.finishWrite(out);}
                catch(IOException|RuntimeException e){f.failWrite(out);throw e;}
                shelf=next;
            }catch(IllegalArgumentException|IllegalStateException conflict){error=conflict.getMessage();}
            catch(IOException|RuntimeException unavailable){error="Could not update local shortcuts.";}
            final String message=error;
            main.post(()->{if(alive(a)){if(message!=null)toast(a,message);else toast(a,"Saved on this phone.");manage(a);}});
        });
    }
    private static boolean alive(Activity a){return a!=null&&!a.isFinishing()&&!a.isDestroyed()&&a.hasWindowFocus()
        && !a.getSystemService(KeyguardManager.class).isDeviceLocked();}
    private static void toast(Activity a,String message){Toast.makeText(a,message,Toast.LENGTH_SHORT).show();}
    private static void show(Activity a,AlertDialog.Builder builder){
        if(!alive(a))return;
        AlertDialog d=builder.create();
        Window w=d.getWindow();if(w!=null){w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            w.getDecorView().setFilterTouchesWhenObscured(true);}
        d.setOnShowListener(ignored->{for(int which:new int[]{-1,-2,-3}){
            View b=d.getButton(which);if(b!=null)b.setFilterTouchesWhenObscured(true);}
            if(d.getListView()!=null)d.getListView().setFilterTouchesWhenObscured(true);
        });
        d.show();
    }
    private static void later(Activity a,Runnable r){later(a,r,0);}
    private static void later(Activity a,Runnable r,int tries){
        if(a.isDestroyed()||a.isFinishing())return;
        main.postDelayed(()->{if(alive(a))r.run();else if(tries<8)later(a,r,tries+1);},30);
    }
    public static boolean manage(Activity a){
        if(!alive(a))return false;
        Context ctx=a.getApplicationContext();io.execute(()->{load(ctx);main.post(()->menu(a));});return true;
    }
    private static void menu(Activity a){
        if(!alive(a))return;
        if(bad||shelf==null){
            show(a,new AlertDialog.Builder(a).setTitle("Saved shortcuts are unreadable")
                .setMessage("Erase only Arrow's saved Buddy shortcuts on this phone?")
                .setNegativeButton("Keep",null).setPositiveButton("Erase shortcuts",(d,w)->{
                    Context c=a.getApplicationContext();io.execute(()->{
                        AtomicFile f=file(c);f.delete();if(!f.getBaseFile().exists()){bad=false;shelf=new BuddyRecipes();}
                    });
                }));return;
        }
        long now=SystemClock.elapsedRealtime();
        BuddyRecipes.Entry pending=learn.pending(now);boolean armed=learn.armed(now);
        List<BuddyRecipes.Entry> rows=new ArrayList<>(shelf.rows());
        List<String> labels=new ArrayList<>();
        labels.add(pending!=null?"Review & name verified command":armed?"Cancel learning this command":"Learn next verified command");
        for(BuddyRecipes.Entry e:rows)labels.add(e.name+(e.enabled?"":" (disabled)"));
        show(a,new AlertDialog.Builder(a).setTitle("Buddy voice shortcuts")
            .setItems(labels.toArray(new String[0]),(d,index)->later(a,()->{
                if(index==0){
                    if(pending!=null)editName(a,pending,true);
                    else if(armed){learn.clear();toast(a,"Learning cancelled.");}
                    else show(a,new AlertDialog.Builder(a).setTitle("Learn one verified command?")
                      .setMessage("Enable Buddy's local result check, then open an app or search YouTube within two minutes. Only the next verified command will be held temporarily. Return here to review it before saving.")
                      .setPositiveButton("Learn next",(v,w)->{learn.arm(SystemClock.elapsedRealtime());toast(a,"Learning for two minutes.");})
                      .setNegativeButton("Cancel",null));
                }else if(index<=rows.size())options(a,rows.get(index-1));
            })).setNegativeButton("Done",null));
    }
    private static void editName(Activity a,BuddyRecipes.Entry entry,boolean adding){
        EditText name=new EditText(a);name.setSingleLine(true);name.setHint("Study mode");
        name.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        name.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(30)});
        if(!adding)name.setText(entry.name);
        show(a,new AlertDialog.Builder(a).setTitle(adding?"Save verified shortcut":"Rename shortcut")
            .setMessage("Command: "+entry.value.preview()+"\nName and these words will stay on this phone. Say “run shortcut” followed by its name.")
            .setView(name).setNegativeButton("Cancel",null).setPositiveButton("Save",(v,w)->{
                String alias=BuddyRecipes.name(name.getText().toString());
                if(alias==null){toast(a,"Choose 1–30 letters and spaces; avoid command or private words.");return;}
                if(adding && learn.pending(SystemClock.elapsedRealtime())!=entry){toast(a,"Verified command expired.");return;}
                BuddyRecipes.Entry named=new BuddyRecipes.Entry(alias,entry.value,entry.verifiedAt,adding||entry.enabled);
                if(adding)learn.clear();
                change(a,s->adding?s.add(named):s.replace(entry,named));
            }));
    }
    private static void options(Activity a,BuddyRecipes.Entry e){
        show(a,new AlertDialog.Builder(a).setTitle(e.name)
          .setMessage(e.value.preview()+"\nVerified when learned: "+DateFormat.getDateTimeInstance().format(new Date(e.verifiedAt))
            +"\n"+(e.enabled?"Say “run shortcut "+e.name+"” to preview and run.":"Disabled. Buddy won't run this shortcut."))
          .setNegativeButton("Rename",(v,w)->later(a,()->editName(a,e,false)))
          .setNeutralButton(e.enabled?"Disable":"Enable",(v,w)->change(a,s->s.replace(e,
            new BuddyRecipes.Entry(e.name,e.value,e.verifiedAt,!e.enabled))))
          .setPositiveButton("Delete…",(v,w)->later(a,()->show(a,new AlertDialog.Builder(a)
             .setTitle("Delete “"+e.name+"”?").setNegativeButton("Keep",null)
             .setPositiveButton("Delete",(d,i)->change(a,s->s.replace(e,null)))))));
    }
    private BuddyShortcutShelf(){}
}
