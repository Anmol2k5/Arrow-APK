package dev.arrow.catalog;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.app.AlertDialog;
import android.widget.*;

/** Offline synthetic data, isolated from the Arrow application. */
public final class LibraryActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (getIntent().getBooleanExtra("brain_fixture", false) &&
                (state == null || !state.getBoolean("catalog_open"))) brainMenu(false);
        else openLobby(false);
    }
    private Button button(String text, Runnable onClick) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(v -> onClick.run());
        return b;
    }
    // Separate offline fixture screen: both goal steps are actual Android button clicks.
    // Duplicate Menu deliberately leads to a different destination; neither may be guessed.
    private void brainMenu(boolean ambiguous) {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        view.addView(button("Menu", this::brainVideos));
        if (ambiguous) view.addView(button("Menu", () -> {
            TextView wrong = new TextView(this);
            wrong.setText("Wrong fixture destination");
            setContentView(wrong);
        }));
        view.addView(button("Switch layout", () -> brainMenu(!ambiguous)));
        setContentView(view);
    }
    private void brainVideos() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        Button videos = button("Videos", () -> {});
        videos.setOnClickListener(v -> videos.setSelected(true));
        view.addView(videos);
        view.addView(button("Open sample catalog", () -> openLobby(false)));
        setContentView(view);
    }

    // Rotation recreates this Activity with the original brain_fixture launch intent.
    // Keep the completed handoff to the catalog across that recreation.
    private boolean catalogOpen;
    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("catalog_open", catalogOpen);
    }

    private void openLobby(boolean duplicate) {
        catalogOpen = true;
        LinearLayout lobby = new LinearLayout(this);
        lobby.setOrientation(LinearLayout.VERTICAL);
        lobby.setPadding(30, 120, 30, 120);
        lobby.addView(button("Browse books", () -> {
            TextView loading = new TextView(this);
            loading.setText("Catalog loading");
            setContentView(loading);
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                if (!isFinishing() && !isDestroyed() && loading.isAttachedToWindow()) catalog();
            }, 740);
        }));
        if (duplicate) lobby.addView(button("Browse books", () -> {
            TextView wrong = new TextView(this);
            wrong.setText("Wrong fixture destination");
            setContentView(wrong);
        }));
        lobby.addView(button("Switch layout", () -> openLobby(!duplicate)));
        lobby.addView(button("Show account screen", () -> {
            EditText password = new EditText(this);
            password.setHint("Password");
            password.setInputType(android.text.InputType.TYPE_CLASS_TEXT |
                    android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
            password.setShowSoftInputOnFocus(false);
            AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Fixture account screen")
                    .setView(password).setNegativeButton("Dismiss", null).create();
            dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setAllCaps(false));
            dialog.show();
        }));
        // Read-only guidance fixture. Arrow may point here; no reviewed task
        // may activate this control. No real download is performed.
        lobby.addView(button("Download", () -> { throw new AssertionError("guide-only Download was activated"); }));
        setContentView(lobby);
    }
    private void catalog() {
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(30,120,30,120);
        EditText search=new EditText(this);
        search.setHint("Search");
        search.setSingleLine(true);
        search.setShowSoftInputOnFocus(false);
        root.addView(search,-1,-2);
        ScrollView scroll=new ScrollView(this);
        LinearLayout rows=new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        for(int i=1;i<=65;i++){
            TextView row=new TextView(this);
            row.setText("Moon Atlas · Chapter "+i);
            row.setTextSize(22);
            row.setPadding(12,48,12,48);
            rows.addView(row,-1,-2);
        }
        scroll.addView(rows);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1f));
        setContentView(root);
    }
}
