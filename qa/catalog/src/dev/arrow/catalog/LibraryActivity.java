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
        if (getIntent().getBooleanExtra("detail_fixture", false)) {
            publicList(getIntent().getBooleanExtra("duplicate_results", false));return;
        }
        if (getIntent().getBooleanExtra("vision_fixture", false)) { visionFixture(); return; }
        if (getIntent().getBooleanExtra("brain_fixture", false) &&
                (state == null || !state.getBoolean("catalog_open"))) brainMenu(false);
        else openLobby(false);
    }
    // Disposable QA surface. All text and role metadata are synthetic. Nothing
    // records, shares or sends input to a third-party application.
    private void visionFixture() {
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        ProgressBar loading=new ProgressBar(this);
        loading.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        loading.setStateDescription("Loading results");
        root.addView(loading,96,96);
        TextView tab=new TextView(this) {
            @Override public CharSequence getAccessibilityClassName(){return "android.app.ActionBar$Tab";}
        };
        tab.setText("Videos");tab.setSelected(true);tab.setTextSize(22);
        tab.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        root.addView(tab,-1,-2);
        ScrollView pane=new ScrollView(this);
        LinearLayout rows=new LinearLayout(this);rows.setOrientation(LinearLayout.VERTICAL);
        for(int i=1;i<=22;i++){TextView row=new TextView(this);row.setText("Fixture item");rows.addView(row,-1,180);}
        pane.addView(rows);root.addView(pane,new LinearLayout.LayoutParams(-1,0,1f));
        setContentView(root);
    }
    // Virtual accessibility metadata as exposed by a custom-rendered product UI. All
    // Views, dispatches and transitions are real. This package is NOT Spotify or Maps.
    private void semantic(android.view.View v,String id,boolean isList,int row) {
        v.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        v.setAccessibilityDelegate(new android.view.View.AccessibilityDelegate(){
            @Override public void onInitializeAccessibilityNodeInfo(android.view.View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host,info);
                info.setViewIdResourceName(getPackageName()+":id/"+id);
                if(isList)info.setCollectionInfo(android.view.accessibility.AccessibilityNodeInfo.CollectionInfo.obtain(2,1,false));
                if(row>=0)info.setCollectionItemInfo(android.view.accessibility.AccessibilityNodeInfo.CollectionItemInfo.obtain(row,1,0,1,false));
            }
        });
    }
    private void publicList(boolean duplicate) {
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        root.setFocusableInTouchMode(true);
        EditText query=new EditText(this);query.setSingleLine();query.setHint("Search");query.setText("Example Venue");
        semantic(query,"search_query",false,-1);root.addView(query,-1,-2);
        LinearLayout list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);
        list.setContentDescription("Search results");semantic(list,"results",true,-1);
        root.addView(list,-1,-2);
        for(int i=0;i<2;i++){
            final String name=(i==0 || duplicate)?"Example Venue":"Other Venue";
            LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.VERTICAL);
            semantic(row,"place_result",false,i);list.addView(row,-1,-2);
            Button open=button(name,()->publicDetail(name));semantic(open,"result_title",false,-1);row.addView(open,-1,-2);
            TextView kind=new TextView(this);kind.setText("Place");semantic(kind,"result_kind",false,-1);row.addView(kind,-1,-2);
        }
        setContentView(root);root.requestFocus();
    }
    private void publicDetail(String name) {
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        TextView title=new TextView(this);title.setText(name);semantic(title,"place_title",false,-1);root.addView(title,-1,-2);
        TextView detail=new TextView(this);detail.setText("Public exhibit overview");semantic(detail,"place_overview",false,-1);root.addView(detail,-1,-2);
        setContentView(root);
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
