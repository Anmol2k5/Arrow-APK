package com.arrowcompanion.fixture;

import android.app.Activity;
import android.app.Dialog;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
/** A synthetic test inside the fixture's own identity. Never sends an intent or reads contacts. */
final class DraftPracticeDialog {
    private final Activity owner;
    private final Dialog dialog;
    private final LinearLayout box;
    private final PracticeDraft draft=new PracticeDraft();

    private DraftPracticeDialog(Activity a){
        owner=a;dialog=new Dialog(a);dialog.setTitle("Practice message draft");
        ScrollView scroll=new ScrollView(a);box=new LinearLayout(a);box.setOrientation(LinearLayout.VERTICAL);
        int p=(int)(14*a.getResources().getDisplayMetrics().density);box.setPadding(p,p,p,p);
        scroll.addView(box);dialog.setContentView(scroll);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.setOnCancelListener(d->draft.discard());dialog.setOnDismissListener(d->draft.discard());
        render();dialog.show();
    }
    static void open(Activity owner){if(owner.hasWindowFocus()&&!owner.isFinishing())new DraftPracticeDialog(owner);}
    private void text(String value){TextView v=new TextView(owner);v.setText(value);v.setTextSize(16);box.addView(v);}
    private void button(String label,boolean enabled,Runnable user){
        Button b=new Button(owner);b.setAllCaps(false);b.setText(label);b.setEnabled(enabled);
        b.setFilterTouchesWhenObscured(true);
        b.setOnClickListener(v->{if(dialog.isShowing()&&dialog.getWindow().getDecorView().hasWindowFocus())user.run();});box.addView(b);
    }
    private void render(){
        box.removeAllViews();
        text("Test only: fake contacts and a temporary outbox. Nothing leaves this fixture.");
        final int cycle=draft.revision();
        switch(draft.stage()){
        case COMPOSING:
            text("Choose a practice recipient and sample message.");
            for(int n=0;n<PracticeDraft.RECIPIENTS.length;n++){final int i=n;
                button(PracticeDraft.RECIPIENTS[n],!PracticeDraft.RECIPIENTS[n].equals(draft.recipient()),()->{draft.recipientAt(i);render();});}
            for(int n=0;n<PracticeDraft.MESSAGES.length;n++){final int i=n;
                button(PracticeDraft.MESSAGES[n],!PracticeDraft.MESSAGES[n].equals(draft.message()),()->{draft.messageAt(i);render();});}
            button("Review practice draft",draft.recipient()!=null&&draft.message()!=null,()->{draft.preview();render();});break;
        case REVIEW:
        case CONFIRMED:
            text("Recipient: "+draft.recipient());text("Draft: "+draft.message());
            if(draft.stage()==PracticeDraft.Stage.REVIEW)
                button("Confirm practice recipient",true,()->{draft.confirmRecipient(cycle);render();});
            else button("Add to simulated outbox",true,()->{draft.simulate(cycle);render();});
            break;
        case DISCARDED:text("Draft discarded. Nothing was sent.");break;
        case SIMULATED:text("Saved in this temporary test outbox only. No message was sent.");break;
        }
        text("Simulated outbox: "+draft.outboxSize());
        if(draft.stage()==PracticeDraft.Stage.COMPOSING||draft.stage()==PracticeDraft.Stage.REVIEW||draft.stage()==PracticeDraft.Stage.CONFIRMED)
            button("Discard practice draft",true,()->{draft.discard();render();});
        else button("Return to fixture",true,dialog::dismiss);
    }
}
