package dev.arrow.apk;

import android.content.Context;
import android.media.AudioManager;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.os.Build;
import java.util.concurrent.atomic.AtomicBoolean;

/** Single process owner for enrollment and KWS. Close is idempotent and unblocks read. */
final class WakeMic implements AutoCloseable {
  private static boolean reserved;
  private static Object external;
  static synchronized boolean isBusy(){return reserved||external!=null;}
  static synchronized boolean claimExternal(Object owner){
    if(owner==null||reserved||(external!=null&&external!=owner))return false;
    external=owner;return true;
  }
  static synchronized void releaseExternal(Object owner){if(owner!=null&&external==owner)external=null;}
  private final AudioRecord audio;
  private final AcousticEchoCanceler aec;
  private final boolean bluetoothOnly;
  private final AtomicBoolean closed=new AtomicBoolean();
  static synchronized WakeMic openOwned(Context c,Object owner){
    if(owner==null||external!=owner)throw new IllegalStateException("Expired voice turn");
    external=null;
    return open(c,96000);
  }
  static synchronized WakeMic open(Context c){return open(c,3200);}
  private static WakeMic open(Context c,int bufferBytes){
    if(reserved||external!=null)throw new IllegalStateException("Mic already in use");
    int min=AudioRecord.getMinBufferSize(WakeAcoustic.RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
    if(min<=0)throw new IllegalStateException("No supported input");
    AudioRecord record=new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,WakeAcoustic.RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(min,bufferBytes));
    AcousticEchoCanceler echo=null;boolean bt=c.getSharedPreferences("wake-local",0).getBoolean("bluetoothOnly",false);
    try{
      if(record.getState()!=AudioRecord.STATE_INITIALIZED)throw new IllegalStateException("Cannot initialize");
      if(bt){AudioManager am=c.getSystemService(AudioManager.class);AudioDeviceInfo target=null;
        if(am!=null)for(AudioDeviceInfo device:am.getDevices(AudioManager.GET_DEVICES_INPUTS))if(bluetooth(device)){target=device;break;}
        if(target==null||!record.setPreferredDevice(target))throw new IllegalStateException("No Bluetooth microphone available");
      }
      if(AcousticEchoCanceler.isAvailable()){try{echo=AcousticEchoCanceler.create(record.getAudioSessionId());if(echo!=null)echo.setEnabled(true);}catch(RuntimeException ignored){}}
      record.startRecording();if(record.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IllegalStateException("Mic not recording");
      if(bt&&!bluetooth(record.getRoutedDevice()))throw new IllegalStateException("Bluetooth microphone not active");
      reserved=true;return new WakeMic(record,echo,bt);
    }catch(RuntimeException e){if(echo!=null)echo.release();record.release();throw e;}
  }
  private static boolean bluetooth(AudioDeviceInfo d){return d!=null&&(d.getType()==AudioDeviceInfo.TYPE_BLUETOOTH_SCO||d.getType()==AudioDeviceInfo.TYPE_BLE_HEADSET);}
  private WakeMic(AudioRecord record,AcousticEchoCanceler echo,boolean bt){audio=record;aec=echo;bluetoothOnly=bt;}
  static final class LostRecorder extends RuntimeException {}
  boolean block(short[] dst){
    int p=0;while(p<dst.length&&!closed.get()){int n=audio.read(dst,p,dst.length-p,AudioRecord.READ_BLOCKING);
      if(n==AudioRecord.ERROR_DEAD_OBJECT&&!closed.get())throw new LostRecorder();
      if(n<=0)return false;
      p+=n;}
    return !closed.get()&&p==dst.length&&(!bluetoothOnly||bluetooth(audio.getRoutedDevice()));
  }
  boolean silenced(){
    if(Build.VERSION.SDK_INT<29)return false;
    android.media.AudioRecordingConfiguration config=audio.getActiveRecordingConfiguration();return config!=null&&config.isClientSilenced();
  }
  @Override public void close(){if(!closed.compareAndSet(false,true))return;
    try{audio.stop();}catch(RuntimeException ignored){}finally{
      try{if(aec!=null)aec.release();}finally{try{audio.release();}finally{synchronized(WakeMic.class){reserved=false;}}}
    }
  }
}
