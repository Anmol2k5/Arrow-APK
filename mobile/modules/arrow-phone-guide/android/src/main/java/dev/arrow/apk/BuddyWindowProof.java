package dev.arrow.apk;

/** Bounded local package verification. Never interpret a dispatch as success or store screen text. */
final class BuddyWindowProof {
    private final long sent;
    private int lastWindow = -1;
    private long since;
    private boolean complete;
    boolean completed(){return complete;}
    BuddyWindowProof(long sent){this.sent=sent;}
    boolean expired(long now){return sent < 0 || now < sent || now - sent >= 4_000;}
    boolean sample(long now,int window){
        if(complete)return false;
        if(expired(now) || window < 0){lastWindow=-1;return false;}
        if(window!=lastWindow || now<since){lastWindow=window;since=now;return false;}
        if(now-since<300)return false;
        complete=true;return true;
    }
}
