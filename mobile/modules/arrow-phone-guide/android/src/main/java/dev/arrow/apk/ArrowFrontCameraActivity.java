package dev.arrow.apk;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.ImageFormat;
import android.hardware.camera2.*;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Size;
import android.view.*;
import android.widget.*;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Visible, local front/rear preview. Only the shutter button can capture one image. */
public final class ArrowFrontCameraActivity extends Activity implements SurfaceHolder.Callback {
    static final String RESULT_MESSAGE = "arrow-camera-status";
    private static final long OPEN_TIMEOUT_MS = 12_000L;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final AgentMediaPolicy.LensCapture ticket =
        new AgentMediaPolicy.LensCapture(SystemClock.elapsedRealtime());
    private final Runnable stop = () -> cancel(lensName()+" stopped; nothing saved.");
    private final Runnable timeout = () -> cancel(lensName()+" timed out. Open it again or choose a photo.");
    private SurfaceView preview;
    private FrameLayout frame;
    private TextView status;
    private Button shutter, switchLens;
    private boolean rear;
    private CameraDevice awaitingClose;
    private Uri output;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private ImageReader jpeg;
    private Size previewSize;
    private int sensorDegrees;
    private boolean opening, configuring, resumed, seenFocus;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        rear=getIntent().getBooleanExtra("rear-lens",false);
        output=getIntent().getParcelableExtra("photo-output");
        if(state!=null || !validLocalOutput() || !allowed()){
            cancel(lensName()+" was not started. Open it again from Camera & photos.");
            return;
        }
        ArrowIslandSessions.addStopListener(stop);
        LinearLayout body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);
        body.setPadding(pad,pad,pad,pad);
        body.setOnApplyWindowInsetsListener((v,i)->{
            body.setPadding(pad+i.getSystemWindowInsetLeft(),pad+i.getSystemWindowInsetTop(),
                pad+i.getSystemWindowInsetRight(),pad+i.getSystemWindowInsetBottom());
            return i;
        });
        status=new TextView(this);
        status.setTextSize(17);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setText(lensName()+" is opening…");
        body.addView(status,-1,-2);
        frame=new FrameLayout(this);
        frame.setBackgroundColor(Color.BLACK);
        preview=new SurfaceView(this);
        frame.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(previewSize!=null)fitPreview(previewSize);
        });
        preview.setContentDescription(lensName()+" preview");
        frame.addView(preview,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        body.addView(frame,new LinearLayout.LayoutParams(-1,0,1));
        switchLens=new Button(this);
        switchLens.setAllCaps(false);
        switchLens.setFilterTouchesWhenObscured(true);
        switchLens.setOnTouchListener((view,event)->
            (event.getFlags() & MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED)!=0);
        switchLens.setEnabled(false);
        switchLens.setText(switchLabel());
        switchLens.setOnClickListener(v->switchCamera());
        body.addView(switchLens,-1,-2);
        shutter=new Button(this);
        shutter.setText("Take photo");
        shutter.setAllCaps(false);
        shutter.setFilterTouchesWhenObscured(true);
        shutter.setOnTouchListener((view,event)->
            (event.getFlags() & MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED)!=0);
        shutter.setEnabled(false);
        shutter.setOnClickListener(v->snap());
        body.addView(shutter,-1,-2);
        Button cancel=new Button(this);
        cancel.setText("Cancel camera");
        cancel.setAllCaps(false);
        cancel.setOnClickListener(v->this.cancel(lensName()+" canceled; nothing saved."));
        body.addView(cancel,-1,-2);
        preview.getHolder().addCallback(this);
        setContentView(body);
        main.postDelayed(timeout,OPEN_TIMEOUT_MS);
    }

    private String lensName(){return rear?"Rear camera":"Front camera";}
    private String switchLabel(){return rear?"Switch to front camera":"Switch to rear camera";}
    private void switchCamera(){
        if(!active() || camera==null || session==null || !ticket.switchLens(SystemClock.elapsedRealtime())) return;
        shutter.setEnabled(false);
        switchLens.setEnabled(false);
        rear=!rear;
        status.setText(lensName()+" is opening…");
        preview.setContentDescription(lensName()+" preview");
        switchLens.setText(switchLabel());
        // Wait for the old device to release the shared camera resource. A late
        // preview callback from that lens must never re-arm the shutter.
        awaitingClose=camera;
        closeCamera();
        main.postDelayed(timeout,Math.min(OPEN_TIMEOUT_MS,ticket.remaining(SystemClock.elapsedRealtime())));
    }

    private boolean validLocalOutput() {
        return output!=null && "content".equals(output.getScheme()) &&
            (getPackageName()+".agentmedia").equals(output.getAuthority()) && output.getPathSegments().size()==1;
    }
    private boolean allowed() {
        KeyguardManager key=getSystemService(KeyguardManager.class);
        PowerManager power=getSystemService(PowerManager.class);
        return checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED &&
            key!=null && !key.isKeyguardLocked() && power!=null && power.isInteractive();
    }
    private boolean active() {
        return resumed && hasWindowFocus() && allowed() && !isFinishing() && !isDestroyed() &&
            ticket.live(SystemClock.elapsedRealtime());
    }
    @Override protected void onResume(){super.onResume();resumed=true;maybeOpen();}
    @Override public void onWindowFocusChanged(boolean focus){
        super.onWindowFocusChanged(focus);
        if(focus){seenFocus=true;maybeOpen();}
        else if(seenFocus && !isFinishing()) cancel(lensName()+" closed when Arrow lost focus.");
    }
    @Override public void surfaceCreated(SurfaceHolder holder){maybeOpen();}
    @Override public void surfaceChanged(SurfaceHolder holder,int format,int width,int height){maybeOpen();maybeConfigure();}
    @Override public void surfaceDestroyed(SurfaceHolder holder){if(opening && !isFinishing()) cancel(lensName()+" preview closed.");}

    @SuppressLint("MissingPermission")
    private void maybeOpen(){
        if(opening || awaitingClose!=null || preview==null || !preview.getHolder().getSurface().isValid() || !active()) return;
        opening=true;
        final int epoch=ticket.lensEpoch();
        int requested=rear?CameraCharacteristics.LENS_FACING_BACK:CameraCharacteristics.LENS_FACING_FRONT;
        int alternate=rear?CameraCharacteristics.LENS_FACING_FRONT:CameraCharacteristics.LENS_FACING_BACK;
        try{
            CameraManager manager=getSystemService(CameraManager.class);
            if(manager==null) throw new IllegalStateException();
            String[] ids=manager.getCameraIdList();
            boolean hasAlternate=false;
            for(String id:ids){
                Integer facing=manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
                if(facing!=null && facing==alternate){hasAlternate=true;break;}
            }
            switchLens.setVisibility(hasAlternate?View.VISIBLE:View.GONE);
            for(String id:ids){
                CameraCharacteristics c=manager.getCameraCharacteristics(id);
                Integer facing=c.get(CameraCharacteristics.LENS_FACING);
                if(facing==null || facing!=requested) continue;
                StreamConfigurationMap streams=c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                if(streams==null) continue;
                Size photo=bounded(streams.getOutputSizes(ImageFormat.JPEG),AgentMediaPolicy.SIDE,null);
                Size view=bounded(streams.getOutputSizes(SurfaceHolder.class),1280,photo);
                Integer degrees=c.get(CameraCharacteristics.SENSOR_ORIENTATION);
                if(photo==null || view==null || degrees==null) continue;
                sensorDegrees=degrees;previewSize=view;
                preview.getHolder().setFixedSize(view.getWidth(),view.getHeight());
                fitPreview(view);
                jpeg=ImageReader.newInstance(photo.getWidth(),photo.getHeight(),ImageFormat.JPEG,2);
                jpeg.setOnImageAvailableListener(this::imageReady,main);
                manager.openCamera(id,new CameraDevice.StateCallback(){
                    @Override public void onOpened(CameraDevice opened){
                        if(!active()){opened.close();cancel(lensName()+" no longer in focus.");return;}
                        camera=opened;
                        maybeConfigure();
                    }
                    @Override public void onClosed(CameraDevice device){
                        if(device!=awaitingClose)return;
                        awaitingClose=null;
                        opening=false;
                        if(active())maybeOpen();
                    }
                    @Override public void onDisconnected(CameraDevice device){
                        device.close();
                        if(epoch==ticket.lensEpoch())cancel(lensName()+" disconnected.");
                    }
                    @Override public void onError(CameraDevice device,int error){
                        device.close();
                        if(epoch==ticket.lensEpoch())cancel(lensName()+" is busy or unavailable.");
                    }
                },main);
                return;
            }
            cancel(lensName()+" unavailable. Select another lens or choose one photo.");
        }catch(CameraAccessException | RuntimeException error){cancel(lensName()+" could not open.");}
    }
    private static Size bounded(Size[] sizes,int side,Size ratio){
        if(sizes==null) return null;
        Size best=null;
        long score=-1;
        for(Size s:sizes){
            if(s.getWidth()<=0 || s.getHeight()<=0 || Math.max(s.getWidth(),s.getHeight())>side) continue;
            long area=(long)s.getWidth()*s.getHeight();
            // Prefer the still aspect ratio when comparably sized streams exist.
            long candidate=area;
            if(ratio!=null && (long)s.getWidth()*ratio.getHeight()==(long)s.getHeight()*ratio.getWidth())
                candidate+=2L*side*side;
            if(candidate>score){best=s;score=candidate;}
        }
        return best;
    }
    private int displayDegrees(){
        Display display=preview.getDisplay();
        int rotation=display==null?Surface.ROTATION_0:display.getRotation();
        if(rotation==Surface.ROTATION_90) return 90;
        if(rotation==Surface.ROTATION_180) return 180;
        return rotation==Surface.ROTATION_270?270:0;
    }
    private void fitPreview(Size buffer){
        if(frame.getWidth()==0 || frame.getHeight()==0) return;
        int[] size=AgentMediaPolicy.fitPreview(buffer.getWidth(),buffer.getHeight(),
            frame.getWidth(),frame.getHeight(),sensorDegrees,displayDegrees());
        FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)preview.getLayoutParams();
        if(p.width!=size[0] || p.height!=size[1]){
            p.width=size[0];p.height=size[1];preview.setLayoutParams(p);
        }
    }
    private void maybeConfigure(){
        if(configuring || camera==null || jpeg==null || previewSize==null || !active()) return;
        SurfaceHolder holder=preview.getHolder();
        android.graphics.Rect actual=holder.getSurfaceFrame();
        if(!holder.getSurface().isValid() || actual.width()!=previewSize.getWidth() ||
            actual.height()!=previewSize.getHeight()) return;
        configuring=true;
        final int epoch=ticket.lensEpoch();
        try{
            Surface live=holder.getSurface();
            camera.createCaptureSession(java.util.Arrays.asList(live,jpeg.getSurface()),
                new CameraCaptureSession.StateCallback(){
                    @Override public void onConfigured(CameraCaptureSession configured){
                        if(epoch!=ticket.lensEpoch()){configured.close();return;}
                        if(!active()){configured.close();cancel(lensName()+" preview closed.");return;}
                        session=configured;
                        try{
                            CaptureRequest.Builder request=camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                            request.addTarget(live);
                            configured.setRepeatingRequest(request.build(),new CameraCaptureSession.CaptureCallback(){
                                @Override public void onCaptureCompleted(CameraCaptureSession s,CaptureRequest r,TotalCaptureResult result){
                                    if(s==session && active() && ticket.previewFrame(epoch,SystemClock.elapsedRealtime())){
                                        switchLens.setEnabled(true);
                                        status.setText(lensName()+" is live. Tap Take photo to review one image.");
                                        shutter.setEnabled(true);
                                        main.removeCallbacks(timeout);
                                        main.postDelayed(timeout,ticket.remaining(SystemClock.elapsedRealtime()));
                                    }
                                }
                            },main);
                        }catch(CameraAccessException | RuntimeException error){cancel(lensName()+" preview could not start.");}
                    }
                    @Override public void onConfigureFailed(CameraCaptureSession failed){
                        failed.close();
                        if(epoch==ticket.lensEpoch())cancel(lensName()+" cannot preview and capture together.");
                    }
                },main);
        }catch(CameraAccessException | RuntimeException error){cancel(lensName()+" preview could not start.");}
    }
    private void snap(){
        if(!active() || camera==null || session==null || jpeg==null ||
            !ticket.shutter(SystemClock.elapsedRealtime())) return;
        shutter.setEnabled(false);
        switchLens.setEnabled(false);
        status.setText("Capturing one photo…");
        main.removeCallbacks(timeout);
        main.postDelayed(timeout,ticket.remaining(SystemClock.elapsedRealtime()));
        try{
            CaptureRequest.Builder request=camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            request.addTarget(jpeg.getSurface());
            request.set(CaptureRequest.JPEG_ORIENTATION,AgentMediaPolicy.jpegRotation(rear,sensorDegrees,displayDegrees()));
            session.capture(request.build(),new CameraCaptureSession.CaptureCallback(){
                @Override public void onCaptureFailed(CameraCaptureSession s,CaptureRequest r,CaptureFailure f){
                    cancel(lensName()+" could not capture a photo.");
                }
            },main);
        }catch(CameraAccessException | RuntimeException error){cancel(lensName()+" could not capture a photo.");}
    }
    private void imageReady(ImageReader reader){
        if(reader!=jpeg)return;
        try(Image img=reader.acquireNextImage()){
            if(img==null || !active() || !ticket.claimImage(SystemClock.elapsedRealtime())) return;
            ByteBuffer plane=img.getPlanes()[0].getBuffer();
            if(plane.remaining()<4 || plane.remaining()>AgentMediaPolicy.LIMIT) throw new IOException();
            byte[] bytes=new byte[plane.remaining()];
            plane.get(bytes);
            if((bytes[0]&255)!=0xFF || (bytes[1]&255)!=0xD8) throw new IOException();
            io.execute(()->{
                try {
                    try(OutputStream writer=getContentResolver().openOutputStream(output,"w")){
                        if(writer==null || Thread.currentThread().isInterrupted()) throw new IOException();
                        writer.write(bytes);
                    }
                    if(!AgentMediaPolicy.matchesCopy(getContentResolver().openInputStream(output),bytes))
                        throw new IOException();
                }catch(IOException | RuntimeException failed){
                    main.post(()->cancel(lensName()+" output could not be verified."));
                    return;
                }
                main.post(()->{
                    if(!active() || !ticket.complete(SystemClock.elapsedRealtime())){
                        cancel(lensName()+" review expired.");return;
                    }
                    closeCamera();
                    setResult(RESULT_OK);
                    finish();
                });
            });
        }catch(IOException | RuntimeException | OutOfMemoryError error){cancel(lensName()+" output could not be verified.");}
    }
    private void closeCamera(){
        main.removeCallbacks(timeout);
        previewSize=null; configuring=false;
        CameraCaptureSession closingSession=session; session=null;
        CameraDevice closingCamera=camera; camera=null;
        ImageReader closingReader=jpeg; jpeg=null;
        if(closingSession!=null)try{closingSession.close();}catch(RuntimeException ignored){}
        if(closingCamera!=null)try{closingCamera.close();}catch(RuntimeException ignored){}
        if(closingReader!=null)try{closingReader.close();}catch(RuntimeException ignored){}
    }
    private void cancel(String reason){
        if(isFinishing() || isDestroyed()) return;
        ticket.stop();
        awaitingClose=null;
        closeCamera();
        setResult(RESULT_CANCELED,new Intent().putExtra(RESULT_MESSAGE,reason));
        finish();
    }
    @Override protected void onPause(){
        resumed=false;
        if(!isFinishing()) cancel(lensName()+" closed when Arrow went into the background.");
        else closeCamera();
        super.onPause();
    }
    @Override protected void onDestroy(){
        ArrowIslandSessions.removeStopListener(stop);
        ticket.stop(); closeCamera(); io.shutdownNow();
        super.onDestroy();
    }
}
