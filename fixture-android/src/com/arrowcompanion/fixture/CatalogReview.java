package com.arrowcompanion.fixture;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Rect;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A cooperating app owns these widgets. Only its synthetic catalog is searchable. */
final class CatalogReview {
    private final Dialog dialog;
    private final EditText field;
    private final ScrollView viewport;
    private final LinearLayout rows;
    private final TextView status;
    private final Button approve;
    private final String target;
    private final long expires;
    private boolean entered;

    CatalogReview(Activity activity,String target,long sessionEnd) {
        this.target=target;
        expires=Math.min(sessionEnd,SystemClock.elapsedRealtime()+30000);
        dialog=new Dialog(activity);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout panel=new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        int unit=Math.round(16*activity.getResources().getDisplayMetrics().density);
        panel.setPadding(unit,unit,unit,unit);
        status=new TextView(activity);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setText("Enter “"+target+"” in the practice catalog? Only this temporary field changes.");
        panel.addView(status);
        field=new EditText(activity);
        field.setHint("Catalog search");
        field.setSaveEnabled(false);
        field.setFocusable(false);
        field.setSingleLine(true);
        if(Build.VERSION.SDK_INT>=26)field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        panel.addView(field);
        viewport=new ScrollView(activity);
        rows=new LinearLayout(activity);
        rows.setOrientation(LinearLayout.VERTICAL);
        List<String> names=new ArrayList<>();
        for(int i=1;i<=16;i++)names.add("Sample "+i);
        Collections.shuffle(names);
        names.add(9+(int)(Math.random()*7),target);
        for(String name:names){
            TextView row=new TextView(activity);
            row.setText(name);
            row.setMinHeight(3*unit);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            rows.addView(row);
        }
        viewport.addView(rows);
        panel.addView(viewport,-1,7*unit);
        approve=new Button(activity);
        approve.setAllCaps(false);
        approve.setFilterTouchesWhenObscured(true);
        approve.setText("Approve catalog entry");
        approve.setOnClickListener(v->act());
        panel.addView(approve);
        Button close=new Button(activity);
        close.setText("Close catalog");
        close.setAllCaps(false);
        close.setOnClickListener(v->dialog.dismiss());
        panel.addView(close);
        dialog.setContentView(panel);
        dialog.setOnDismissListener(d->field.setText(""));
        dialog.show();
        panel.postDelayed(()->dialog.dismiss(),Math.max(0,expires-SystemClock.elapsedRealtime()));
    }

    private boolean live(){
        return dialog.isShowing() && dialog.getWindow().getDecorView().hasWindowFocus()
            && SystemClock.elapsedRealtime()<expires;
    }

    private TextView match(){
        TextView found=null;
        for(int i=0;i<rows.getChildCount();i++){
            TextView row=(TextView)rows.getChildAt(i);
            if(!target.contentEquals(row.getText()))continue;
            if(found!=null)return null;
            found=row;
        }
        return found;
    }

    private void act(){
        if(!live() || !approve.isEnabled())return;
        approve.setEnabled(false);
        if(!entered) {
            if(field.length()!=0 || !field.getGlobalVisibleRect(new Rect())){dialog.dismiss();return;}
            field.setText(target);
            field.postOnAnimation(()->{
                if(!live() || !target.contentEquals(field.getText()) || match()==null){dialog.dismiss();return;}
                entered=true;
                status.setText("Entry verified. Scroll to the matching practice row?");
                approve.setText("Approve catalog scroll");
                approve.setEnabled(true);
            });
            return;
        }
        TextView row=match();
        if(row==null || !target.contentEquals(field.getText())){dialog.dismiss();return;}
        int old=viewport.getScrollY();
        viewport.scrollTo(0,row.getTop());
        viewport.postOnAnimation(()->{
            Rect box=new Rect(),clip=new Rect();
            if(!live() || match()!=row || !target.contentEquals(field.getText())
                || !viewport.getGlobalVisibleRect(clip) || !row.getGlobalVisibleRect(box)
                || box.height()!=row.getHeight() || !clip.contains(box)){
                dialog.dismiss();return;
            }
            row.setBackgroundColor(0xffacdccc);
            status.setText(old==viewport.getScrollY()?"Matching row already visible.":"Scroll verified. Matching row visible.");
            approve.setVisibility(View.GONE);
        });
    }

    void close(){dialog.dismiss();}
}
