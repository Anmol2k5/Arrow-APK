package dev.arrow.apk;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.database.Cursor;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

/** User-operated full capture and review. Neither media bytes nor URIs cross the JS bridge. */
public final class AgentMediaActivity extends Activity {
    private static final int PERMISSION=100;
    private final AgentMediaPolicy gate = new AgentMediaPolicy();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable expire = () -> clear("Review expired. Previously saved or shared copies remain. Take or choose a new photo.");
    private TextView status;
    private ImageView image;
    private Button camera, front, rear, pick, save, share, discard;
    private int sequence=PERMISSION, pending;
    private boolean internalCameraPending;
    private final Runnable emergencyStop=()->{
        if(isDestroyed() || isFinishing())return;
        int code=pending; pending=0; internalCameraPending=false; busy=false;
        if(code!=0){gate.receive(code,SystemClock.elapsedRealtime());finishActivity(code);}
        clear("Stopped. Previously saved or shared copies remain."); finish();
    };
    private Uri output;
    private byte[] reviewed;
    private boolean busy, saved, resumed;
    private AlertDialog decisionDialog;
    private AgentMediaPolicy.ReviewedDecision decision;

    // The worker can outlive a window transition. An old preview/write must not
    // re-appear on a new screen or start publication after review was cleared.
    private final java.util.concurrent.atomic.AtomicInteger reviewEpoch=new java.util.concurrent.atomic.AtomicInteger();
    private long until;

    public static void open(Activity host) { open(host, "review"); }
    public static void open(Activity host, String entry) {
        if (!AgentMediaPolicy.knownEntry(entry)) throw new IllegalArgumentException("Unknown photo entry.");
        if (Build.VERSION.SDK_INT < 29 || !host.hasWindowFocus() || host.isFinishing() || host.isDestroyed())
            throw new IllegalStateException("Open Arrow on Android 10 or newer.");
        host.startActivity(new Intent(host,AgentMediaActivity.class).putExtra("photo-entry",entry));
    }
    private boolean unlocked(){
        android.app.KeyguardManager key=getSystemService(android.app.KeyguardManager.class);
        android.os.PowerManager power=getSystemService(android.os.PowerManager.class);
        return key!=null && !key.isKeyguardLocked() && power!=null && power.isInteractive();
    }
    private boolean ready(){return unlocked() && !isFinishing() && !isDestroyed() && hasWindowFocus() && !busy && pending==0;}
    private int dp(int n){return Math.round(n * getResources().getDisplayMetrics().density);}
    private Button button(LinearLayout panel,String label,Runnable action) {
        Button b=new Button(this);
        b.setText(label); b.setAllCaps(false); b.setFilterTouchesWhenObscured(true);
        b.setOnClickListener(v->{if(ready()) action.run();});
        panel.addView(b,-1,-2);
        return b;
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        ScrollView page=new ScrollView(this);
        int pad=dp(20);
        page.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(pad+i.getSystemWindowInsetLeft(),pad+i.getSystemWindowInsetTop(),
                pad+i.getSystemWindowInsetRight(),pad+i.getSystemWindowInsetBottom());
            return i;
        });
        LinearLayout panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        page.addView(panel); setContentView(page);
        TextView title=new TextView(this);
        title.setText("Camera & photos");title.setTextSize(24);title.setTypeface(Typeface.DEFAULT_BOLD);
        panel.addView(title);
        TextView detail=new TextView(this);
        detail.setText("Use Android’s camera, Arrow’s front or rear camera, or choose one image. Review a JPEG copy up to 2048 pixels per side. Arrow removes original metadata. The external camera app may keep its own copy.");
        panel.addView(detail);
        camera=button(panel,"Open camera",()->choose("capture"));
        front=button(panel,"Open front camera",()->choose("front-camera"));
        rear=button(panel,"Open rear camera",()->choose("rear-camera"));
        pick=button(panel,"Choose one photo",()->choose("pick"));
        status=new TextView(this); status.setTextSize(16);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        panel.addView(status);
        image=new ImageView(this);image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setContentDescription("JPEG copy for review");
        panel.addView(image,-1,dp(260));
        save=button(panel,"Save a copy",()->confirm(false));
        share=button(panel,"Share a copy",()->confirm(true));
        discard=button(panel,"Discard preview",()->clear("Preview removed. Saved or previously shared copies remain."));
        Button close=button(panel,"Back to Arrow",this::finish);
        close.setOnClickListener(v->finish());
        String entry=getIntent().getStringExtra("photo-entry");
        String hint="capture".equals(entry)?"To take a photo, tap Open camera, then use the camera shutter.":
            "front-camera".equals(entry)?"To use the front lens, tap Open front camera, then Take photo. Nothing is saved until review.":
            "rear-camera".equals(entry)?"To use the rear lens, tap Open rear camera, then Take photo. Nothing is saved until review.":
            "pick".equals(entry)?"To select a photo, tap Choose one photo. Nothing will be shared automatically.":
            "Nothing selected.";
        clear(state==null?hint:"Review cleared. Please select again.");
        ArrowIslandSessions.addStopListener(emergencyStop);
    }
    private void update(String text) {
        boolean has=reviewed!=null;
        image.setVisibility(has?View.VISIBLE:View.GONE);
        for(Button b:new Button[]{save,share,discard}) b.setVisibility(has?View.VISIBLE:View.GONE);
        camera.setEnabled(!busy && !has);
        front.setEnabled(!busy && !has);
        rear.setEnabled(!busy && !has);
        pick.setEnabled(!busy && !has);
        save.setEnabled(!busy && !saved);
        share.setEnabled(!busy);
        discard.setEnabled(!busy);
        status.setText(text);
    }
    private void clear(String message){
        reviewEpoch.incrementAndGet();
        closeDecision();
        main.removeCallbacks(expire);
        AgentMediaProvider.discard(this,output);
        output=null;
        reviewed=null;
        saved=false;busy=false;
        image.setImageDrawable(null);
        update(message);
    }
    private boolean cameraDeclared(){
        try {
            String[] permissions=getPackageManager().getPackageInfo(getPackageName(),PackageManager.GET_PERMISSIONS).requestedPermissions;
            return permissions!=null && java.util.Arrays.asList(permissions).contains(Manifest.permission.CAMERA);
        } catch(PackageManager.NameNotFoundException e){return false;}
    }
    private void choose(String source){
        if(reviewed!=null || sequence>=65000) return;
        boolean rearCamera="rear-camera".equals(source);
        boolean builtInCamera=rearCamera || "front-camera".equals(source);
        boolean capture=builtInCamera || "capture".equals(source);
        if(capture && (builtInCamera || cameraDeclared()) && checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{Manifest.permission.CAMERA},PERMISSION);
            return;
        }
        int code=++sequence;
        try{
            Intent intent;
            if(capture){
                output=AgentMediaProvider.create(this,null);
                if(builtInCamera) intent=new Intent(this,ArrowFrontCameraActivity.class).putExtra("photo-output",output)
                    .putExtra("rear-lens",rearCamera);
                else intent=new Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                    .putExtra(MediaStore.EXTRA_OUTPUT,output)
                    .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                if(!builtInCamera)intent.setClipData(ClipData.newRawUri("Camera output",output));
            }else{
                intent=Build.VERSION.SDK_INT>=33 ? new Intent(MediaStore.ACTION_PICK_IMAGES) :
                    new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("image/*");
            }
            if(!gate.begin(code,SystemClock.elapsedRealtime()))throw new IllegalStateException();
            pending=code;internalCameraPending=builtInCamera;
            startActivityForResult(intent,code);
        }catch(Exception failed){
            gate.receive(code,SystemClock.elapsedRealtime());
            pending=0;internalCameraPending=false;
            clear("Android could not open that app. Check permissions or select another source.");
        }
    }
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] grants){
        super.onRequestPermissionsResult(code,names,grants);
        if(code==PERMISSION) update(grants.length>0 && grants[0]==PackageManager.PERMISSION_GRANTED?
            "Camera permission granted. Tap the camera button again when ready.":"Camera permission is off. You can still choose a photo.");
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(pending==0 || code!=pending)return;
        pending=0;
        boolean internal=internalCameraPending;internalCameraPending=false;
        boolean timely=gate.receive(code,SystemClock.elapsedRealtime());
        if(!timely || result!=RESULT_OK || !unlocked()){
            // Only the private Arrow activity is allowed to supply a status, not the system picker/camera.
            String reason=internal && timely && data!=null ? data.getStringExtra(ArrowFrontCameraActivity.RESULT_MESSAGE) : null;
            clear(reason==null?"Canceled or expired. Nothing was saved by Arrow.":reason);return;
        }
        final int epoch=reviewEpoch.get();
        final Uri cameraUri=output, selected=data==null?null:data.getData();
        busy=true;
        update("Checking the image…");
        worker.execute(()->{
            try{
                InputStream input;
                if(cameraUri!=null)input=AgentMediaProvider.consume(this,cameraUri);
                else{
                    if(selected==null || !"content".equals(selected.getScheme()) ||
                        selected.getAuthority()==null || selected.getAuthority().contains("@") ||
                        selected.getAuthority().startsWith(getPackageName()+"."))throw new IOException();
                    ProviderInfo source=getPackageManager().resolveContentProvider(selected.getAuthority(),0);
                    if(source!=null && source.applicationInfo.uid==getApplicationInfo().uid)throw new IOException();
                    input=getContentResolver().openInputStream(selected);
                }
                byte[] bytes=reviewCopy(AgentMediaPolicy.read(input));
                Bitmap preview=BitmapFactory.decodeByteArray(bytes,0,bytes.length);
                if(preview==null)throw new IOException();
                main.post(()->{
                    if(epoch!=reviewEpoch.get()||isDestroyed()||isFinishing()||!unlocked()){preview.recycle();return;}
                    output=null; busy=false;
                    reviewed=bytes;
                    image.setImageBitmap(preview);
                    until=SystemClock.elapsedRealtime()+AgentMediaPolicy.REVIEW_MS;
                    main.postDelayed(expire,AgentMediaPolicy.REVIEW_MS);
                    update("Review this "+preview.getWidth()+" × "+preview.getHeight()+" JPEG. Preview expires in three minutes.");
                });
            }catch(Exception | OutOfMemoryError failed){
                main.post(()->{if(epoch==reviewEpoch.get()&&!isDestroyed()&&!isFinishing()){busy=false;clear("Could not verify this photo. Choose a smaller still image up to 24 MB.");}});
            }
        });
    }
    private static byte[] reviewCopy(byte[] source) throws IOException {
        Bitmap bitmap=ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(source)),(decoder,info,src)->{
            if(info.isAnimated())throw new IllegalArgumentException();
            try{
                int[] size=AgentMediaPolicy.target(info.getSize().getWidth(),info.getSize().getHeight());
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                decoder.setTargetSize(size[0],size[1]);
            }catch(IOException e){throw new IllegalArgumentException();}
        });
        try{
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            if(!bitmap.compress(Bitmap.CompressFormat.JPEG,92,out))throw new IOException();
            return out.toByteArray();
        }finally{bitmap.recycle();}
    }
    private void closeDecision(){
        AgentMediaPolicy.ReviewedDecision d=decision;
        decision=null;
        if(d!=null)d.cancel();
        AlertDialog dialog=decisionDialog;
        decisionDialog=null;
        if(dialog!=null)dialog.dismiss();
    }
    private void confirm(boolean sharing){
        byte[] copy=reviewed;
        long now=SystemClock.elapsedRealtime();
        if(copy==null || !ready() || !resumed || decisionDialog!=null || (!sharing && saved))return;
        if(now>=until){clear("Review expired.");return;}
        final int epoch=reviewEpoch.get();
        final long stopEpoch=ArrowIslandSessions.stopEpoch();
        AgentMediaPolicy.ReviewedDecision ticket=new AgentMediaPolicy.ReviewedDecision(epoch,stopEpoch,now,until);
        AlertDialog d=new AlertDialog.Builder(this)
            .setTitle(sharing?"Open the Android share sheet?":"Save this JPEG to Pictures/Arrow?")
            .setMessage(sharing?"The app you choose receives the reviewed image and may send or store it immediately.":"This copy will be visible to gallery apps and may be backed up by your photo service.")
            .setNegativeButton("Cancel",null)
            .setNeutralButton("Stop Arrow",(dialog,id)->ArrowIslandSessions.stopAll())
            .setPositiveButton(sharing?"Choose recipient":"Save JPEG",(dialog,id)->{
                AlertDialog active=decisionDialog;
                boolean focused=active!=null && active==dialog && active.isShowing() &&
                    active.getWindow()!=null && active.getWindow().getDecorView().hasWindowFocus();
                boolean valid=ticket.claim(reviewEpoch.get(),ArrowIslandSessions.stopEpoch(),SystemClock.elapsedRealtime(),
                    focused && decision==ticket && copy==reviewed && resumed && unlocked() &&
                    !isFinishing() && !isDestroyed() && !busy && (sharing || !saved));
                if(valid){if(sharing)handoff(copy);else saveCopy(copy,epoch,stopEpoch);}
            }).create();
        decision=ticket;decisionDialog=d;
        d.setOnDismissListener(dialog->{
            ticket.cancel();
            if(decisionDialog==dialog){decision=null;decisionDialog=null;}
        });
        d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        d.show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setFilterTouchesWhenObscured(true);
        d.getButton(AlertDialog.BUTTON_NEUTRAL).setFilterTouchesWhenObscured(true);
    }
    private void handoff(byte[] copy){
        Uri uri=null;
        try{
            uri=AgentMediaProvider.create(this,copy);
            Intent send=new Intent(Intent.ACTION_SEND).setType("image/jpeg")
                .putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            send.setClipData(ClipData.newRawUri("Reviewed photo",uri));
            startActivity(Intent.createChooser(send,"Share reviewed photo"));
            update("Share sheet opened. Delivery cannot be verified. The temporary link expires in three minutes.");
        }catch(Exception failed){
            AgentMediaProvider.discard(this,uri);
            update("Could not open the share sheet.");
        }
    }
    private void removeUnpublished(ContentResolver resolver,Uri destination){
        // These rows were created by this reviewed request, never user-owned input.
        // Called only before publication or when the publish operation was never attempted.
        if(destination!=null)try{resolver.delete(destination,null,null);}catch(RuntimeException ignored){}
    }
    private boolean stillSaving(int epoch,long stopEpoch,byte[] copy){
        return epoch==reviewEpoch.get() && stopEpoch==ArrowIslandSessions.stopEpoch() &&
            resumed && hasWindowFocus() && busy && reviewed==copy && unlocked() &&
            !isDestroyed() && !isFinishing() && SystemClock.elapsedRealtime()<until;
    }
    private void saveCopy(byte[] copy,int epoch,long stopEpoch){
        busy=true; update("Preparing a private pending copy…");
        AgentMediaPolicy.PublicationDecision publication=new AgentMediaPolicy.PublicationDecision(epoch,stopEpoch,SystemClock.elapsedRealtime(),until);
        worker.execute(()->{
            ContentResolver resolver=getContentResolver();
            Uri destination=null;
            try{
                if(epoch!=reviewEpoch.get() || stopEpoch!=ArrowIslandSessions.stopEpoch() || !unlocked())throw new IOException();
                ContentValues values=new ContentValues();
                values.put(MediaStore.Images.Media.DISPLAY_NAME,"Arrow-"+System.currentTimeMillis()+".jpg");
                values.put(MediaStore.Images.Media.MIME_TYPE,"image/jpeg");
                values.put(MediaStore.Images.Media.RELATIVE_PATH,Environment.DIRECTORY_PICTURES+"/Arrow");
                values.put(MediaStore.Images.Media.IS_PENDING,1);
                destination=resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values);
                if(destination==null)throw new IOException();
                try(OutputStream out=resolver.openOutputStream(destination,"w")){out.write(copy);}
                if(!AgentMediaPolicy.matchesCopy(resolver.openInputStream(destination),copy))throw new IOException();
                Uri staged=destination;
                // The final visibility change and foreground/Stop lifecycle callbacks all
                // run on Android's main queue. No worker may publish after review is cleared.
                if(!main.post(()->publishPrepared(resolver,staged,copy,epoch,stopEpoch,publication,true)))throw new IOException();
            }catch(Exception failed){
                removeUnpublished(resolver,destination);
                main.post(()->{if(epoch==reviewEpoch.get()&&!isDestroyed()){busy=false;update("No saved copy verified; pending image discarded.");}});
            }
        });
    }
    private void publishPrepared(ContentResolver resolver,Uri destination,byte[] copy,int epoch,long stopEpoch,
        AgentMediaPolicy.PublicationDecision publication,boolean waitForDialogFocus){
        // First the native positive callback, then a byte-identical staged file,
        // then fresh foreground authority. No user-facing success before reread.
        // A small synthetic JPEG may stage faster than Android restores the
        // Activity's focus after dismissing its confirmation dialog. Wait once
        // for that transition, but never for a backgrounded or cancelled review.
        if(waitForDialogFocus && !hasWindowFocus() && resumed && epoch==reviewEpoch.get() &&
            stopEpoch==ArrowIslandSessions.stopEpoch() && !isDestroyed() && !isFinishing()){
            if(main.postDelayed(()->publishPrepared(resolver,destination,copy,epoch,stopEpoch,publication,false),300))return;
        }
        AgentMediaPolicy.PublicationDecision.Outcome outcome=publication.settle(
            reviewEpoch.get(),ArrowIslandSessions.stopEpoch(),SystemClock.elapsedRealtime(),stillSaving(epoch,stopEpoch,copy));
        if(outcome==AgentMediaPolicy.PublicationDecision.Outcome.ALREADY_SETTLED)return;
        if(outcome==AgentMediaPolicy.PublicationDecision.Outcome.DISCARD_PENDING){
            removeUnpublished(resolver,destination);
            if(epoch==reviewEpoch.get()&&!isDestroyed()){
                busy=false;update("Save cancelled before publication; pending image discarded.");
            }
            return;
        }
        try{
            ContentValues values=new ContentValues();
            values.put(MediaStore.Images.Media.IS_PENDING,0);
            if(resolver.update(destination,values,null,null)!=1)throw new IOException();
        }catch(Exception uncertain){
            // Android may complete an update before reporting an error. Never blindly
            // retry or delete a possibly published photo. The user can inspect Gallery.
            busy=false;saved=true;
            update("Publication outcome uncertain. Check Pictures/Arrow for the copy. Arrow will not retry.");
            return;
        }
        try{
            worker.execute(()->{
                boolean verified=false;
                try(Cursor row=resolver.query(destination,
                    new String[]{MediaStore.Images.Media.IS_PENDING,MediaStore.Images.Media.MIME_TYPE},null,null,null)){
                    verified=row!=null && row.moveToFirst() && row.getInt(0)==0 &&
                        "image/jpeg".equalsIgnoreCase(row.getString(1)) && !row.moveToNext() &&
                        AgentMediaPolicy.matchesCopy(resolver.openInputStream(destination),copy);
                }catch(Exception ignored){ /* Publication attempted; never delete or retry blindly. */ }
                final boolean exact=verified;
                main.post(()->{
                    if(epoch!=reviewEpoch.get() || isDestroyed() || isFinishing())return;
                    busy=false;saved=true;
                    update(exact?"Verified and saved in Pictures/Arrow.":
                        "A copy was published but its final readback could not be verified. Check Pictures/Arrow.");
                });
            });
        }catch(java.util.concurrent.RejectedExecutionException stopped){
            busy=false;saved=true;
            update("Publication accepted. Readback stopped; check Pictures/Arrow.");
        }
    }
    @Override protected void onResume(){
        super.onResume();
        resumed=true;
    }
    @Override protected void onPause(){
        resumed=false;
        // Pausing during save or share invalidates a review, even if the
        // Activity returns before onStop. Solicited capture/picker results have
        // their independent one-use gate and survive the required transition.
        if(pending==0 && reviewed!=null)clear("Review closed. Previously saved or shared copies remain.");
        else closeDecision();
        super.onPause();
    }
    @Override protected void onStop(){
        // Returning a solicited camera/picker result is handled by the separate
        // one-use request ticket. A review already on screen never survives blur.
        if(pending==0 && image!=null){busy=false;clear("Review closed. Choose again to continue.");}
        super.onStop();
    }
    @Override protected void onDestroy(){
        ArrowIslandSessions.removeStopListener(emergencyStop);
        reviewEpoch.incrementAndGet();
        closeDecision();
        main.removeCallbacks(expire);
        worker.shutdownNow();
        AgentMediaProvider.discard(this,output);
        reviewed=null;
        super.onDestroy();
    }
}
