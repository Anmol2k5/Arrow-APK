package dev.arrow.cursor;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;
import android.speech.*;
import android.widget.Toast;
import java.util.ArrayList;

public class Listening extends Service implements RecognitionListener {
    private final Handler main = new Handler(Looper.getMainLooper());
    private SpeechRecognizer mic;
    private Pointer pointer;
    private int failures;
    private boolean live;
    private final Runnable timeout = () -> end("Voice session ended");
    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { end("Voice cursor off"); }
    };
    @Override public IBinder onBind(Intent i) { return null; }
    @Override public void onCreate() {
        super.onCreate();
        registerReceiver(screen, new IntentFilter(Intent.ACTION_SCREEN_OFF), RECEIVER_NOT_EXPORTED);
    }
    @Override public int onStartCommand(Intent i, int flags, int startId) {
        if (i != null && "stop".equals(i.getAction())) { live = false; stopSelf(); return START_NOT_STICKY; }
        if (live) return START_NOT_STICKY;
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("voice","Voice cursor",NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this,0,new Intent(this,Listening.class).setAction("stop"),
            PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(this,"voice")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentTitle("Voice cursor listening")
            .setContentText("Tap to stop").setContentIntent(stop).setOngoing(true).build();
        try {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            pointer = Pointer.current;
            if (pointer == null) { end("Enable the cursor first"); return START_NOT_STICKY; }
            mic = SpeechRecognizer.createOnDeviceSpeechRecognizer(this);
            mic.setRecognitionListener(this);
            live = true;
            pointer.show();
            main.postDelayed(timeout, 120000);
            main.postDelayed(this::listen, 600);
        } catch (RuntimeException e) { end("Voice cursor could not start"); }
        return START_NOT_STICKY;
    }
    private boolean ready() {
        return live && Pointer.current == pointer && getSystemService(PowerManager.class).isInteractive()
            && !getSystemService(KeyguardManager.class).isKeyguardLocked();
    }
    private void listen() {
        if (!ready()) { stopSelf(); return; }
        try {
            mic.startListening(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE,"en-IN")
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true));
        } catch (RuntimeException e) { end("Check offline English speech support"); }
    }
    private void end(String message) {
        live = false;
        Toast.makeText(this,message,Toast.LENGTH_SHORT).show();
        stopSelf();
    }
    @Override public void onResults(Bundle bundle) {
        if (!ready()) { stopSelf(); return; }
        failures = 0;
        ArrayList<String> words = bundle.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (words != null && !words.isEmpty()) pointer.handle(words.get(0));
        main.postDelayed(this::listen, 400);
    }
    @Override public void onError(int code) {
        if (!live) return;
        if (code == SpeechRecognizer.ERROR_NO_MATCH || code == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
            (code == SpeechRecognizer.ERROR_RECOGNIZER_BUSY && ++failures < 3)) {
            main.postDelayed(this::listen, 600);
        } else end("Speech unavailable. Check the offline English (India) language pack.");
    }
    @Override public void onDestroy() {
        live = false;
        main.removeCallbacksAndMessages(null);
        unregisterReceiver(screen);
        if (mic != null) mic.destroy();
        if (pointer != null) pointer.hide();
        super.onDestroy();
    }
    public void onReadyForSpeech(Bundle b) {}
    public void onBeginningOfSpeech() {}
    public void onRmsChanged(float f) {}
    public void onBufferReceived(byte[] bytes) {}
    public void onEndOfSpeech() {}
    public void onPartialResults(Bundle b) {}
    public void onEvent(int i, Bundle b) {}
}
