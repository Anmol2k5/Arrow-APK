package com.arrowcompanion.fixture;

import java.util.ArrayList;

/** Only fake recipients and example messages. A simulated outbox is process-memory in this dialog. */
final class PracticeDraft {
    enum Stage { COMPOSING, REVIEW, CONFIRMED, DISCARDED, SIMULATED }
    static final String[] RECIPIENTS={"Demo teammate","Demo study group"};
    static final String[] MESSAGES={"Practice meeting at noon.","Practice draft: notes are ready."};
    private Stage stage=Stage.COMPOSING;
    private String who,text;
    private int revision;
    private final ArrayList<String> localOutbox=new ArrayList<>();
    Stage stage(){return stage;}
    int revision(){return revision;}
    int outboxSize(){return localOutbox.size();}
    String recipient(){return who;}
    String message(){return text;}
    private boolean compose(){return stage==Stage.COMPOSING;}
    void recipientAt(int n){if(compose() && n>=0 && n<RECIPIENTS.length){who=RECIPIENTS[n];revision++;}}
    void messageAt(int n){if(compose() && n>=0 && n<MESSAGES.length){text=MESSAGES[n];revision++;}}
    boolean preview(){if(!compose()||who==null||text==null)return false;stage=Stage.REVIEW;revision++;return true;}
    boolean confirmRecipient(int rev){if(stage!=Stage.REVIEW||rev!=revision)return false;stage=Stage.CONFIRMED;revision++;return true;}
    boolean simulate(int rev){
        if(stage!=Stage.CONFIRMED||rev!=revision||who==null||text==null||!localOutbox.isEmpty())return false;
        localOutbox.add(who+" | "+text);who=text=null;stage=Stage.SIMULATED;revision++;return true;
    }
    void discard(){
        if(stage!=Stage.COMPOSING && stage!=Stage.REVIEW && stage!=Stage.CONFIRMED)return;
        who=text=null;stage=Stage.DISCARDED;revision++;
    }
}
