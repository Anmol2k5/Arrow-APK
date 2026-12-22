package dev.arrow.cursor;

import android.app.Activity;
import android.content.*;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.SpeechRecognizer;
import android.widget.*;

public class Setup extends Activity {
    private LinearLayout body;
    private TextView status;

    private TextView text(String message, int size) {
        TextView view = new TextView(this);
        view.setTextSize(size);
        view.setText(message);
        view.setPadding(0, 22, 0, 22);
        body.addView(view);
        return view;
    }

    private void button(String label, Runnable action) {
        Button view = new Button(this);
        view.setText(label);
        view.setAllCaps(false);
        view.setFilterTouchesWhenObscured(true);
        view.setOnClickListener(v -> action.run());
        body.addView(view);
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView page = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(56, 120, 56, 120);
        page.addView(body);
        setContentView(page);
        text("↖   Voice cursor", 30);
        text("Accessibility lets Arrow tap and swipe across apps. On-device English speech runs only during a session. Nearby voices can issue commands. Stop before sensitive tasks.", 17);
        status = text("", 16);
        button("Open Accessibility settings", () -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        button("Start voice cursor", this::begin);
        button("Stop", () -> stopService(new Intent(this, Listening.class)));
        text("Say “open WhatsApp”, “open camera”, “left”, “up a little”, “center”, “scroll down”, “back” or “home”. Aim at a button, say “click”, then “confirm” within 8 seconds. Say “stop” to finish.", 17);
    }

    @Override protected void onResume() {
        super.onResume();
        status.setText(Pointer.current == null ? "Enable Arrow Voice Cursor in Accessibility, then return here." : "Pointer permission enabled");
    }

    private void begin() {
        if (Pointer.current == null) { status.setText("Enable Arrow Voice Cursor in Accessibility first."); return; }
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
            status.setText("On-device speech is unavailable. Check your English speech pack."); return;
        }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != 0) {
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 1);
            status.setText("After granting microphone access, tap Start again."); return;
        }
        try {
            startForegroundService(new Intent(this, Listening.class));
            moveTaskToBack(true);
        } catch (RuntimeException e) { status.setText("Could not start the microphone session."); }
    }
}
