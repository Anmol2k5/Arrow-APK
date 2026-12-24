package dev.arrow.apk;

/** One-way preparation -> visible Buddy tap -> single current OS PiP/expanded viewer.
 * No package, transcript, scene content or window tree stored here. Main-thread owned. */
final class BuddyPipTicket {
    private long counter, id, issued, shown;
    private int window = -1;
    private boolean expanded;
    long stage(long now) { clear(); id=++counter;issued=now;return id; }
    boolean ready(long now) {return id!=0 && window<0 && now>=issued && now-issued<45000;}
    boolean launch(long now,int target) {
        if(!ready(now)||target<0)return false;
        window=target;shown=now;return true;
    }
    long id(){return id;}
    boolean current(long token,long now) {return token!=0&&id==token&&window>=0&&now>=shown&&now-shown<45000;}
    boolean target(long token,long now,int current){return !expanded&&current>=0&&window==current&&current(token,now);}
    boolean expand(long token,long now){if(!current(token,now))return false;expanded=true;return true;}
    boolean isExpanded(){return expanded;}
    void clear(){id=0;issued=0;shown=0;window=-1;expanded=false;}
}
