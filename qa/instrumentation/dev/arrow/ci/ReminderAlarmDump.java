package dev.arrow.ci;

import java.nio.charset.StandardCharsets;

/**
 * Narrow decoder for the public AOSP Android 14/15 AlarmManagerServiceDumpProto.
 * Only used on an empty controlled AVD. We never log or retain other apps' tags,
 * history, or PendingIntent payloads. Unknown fields are skipped without decoding.
 * Source schema: frameworks/base/core/proto/android/server/alarm/alarmmanagerservice.proto
 */
final class ReminderAlarmDump {
    static final int LIMIT = 4 * 1024 * 1024;
    private static final byte[] TAG = "*walarm*:dev.arrow.apk.ORGANIZER_ALARM".getBytes(StandardCharsets.US_ASCII);
    private long wall, elapsed, relative;
    private int matches, scheduledRecords;
    private boolean invalidMatch;
    private int expectedType;

    static boolean matches(byte[] bytes, long expected, long now) {
        return matches(bytes, expected, now, false);
    }
    static boolean matches(byte[] bytes, long expected, long now, boolean timer) {
        if (bytes.length == 0 || bytes.length > LIMIT) throw bad();
        ReminderAlarmDump result = new ReminderAlarmDump();
        result.expectedType=timer?2:0;
        Cursor r = new Cursor(bytes, 0, bytes.length);
        while (r.more()) {
            int k = r.key();
            if (k == 8) result.wall = r.number();
            else if (k == 16) result.elapsed = r.number();
            else if (k == 42*8+2) result.alarm(r.block(), true);
            else if (k == 19*8+2) {
                Cursor b = r.block();
                while (b.more()) {int f = b.key(); if (f == 4*8+2) result.alarm(b.block(), true); else b.skip(f);}
            } else if (k == 20*8+2 || k == 22*8+2 || k == 24*8+2) result.alarm(r.block(), false);
            else r.skip(k);
        }
        if (result.scheduledRecords == 0 || result.elapsed <= 0 || result.wall < now-60000 || result.wall > now+60000) throw bad();
        if (result.invalidMatch) return false;
        if (expected == 0) return result.matches == 0;
        long delta = expected-(timer?result.elapsed:result.wall);
        return result.matches == 1 && delta > 0 && result.relative >= delta-60000 && result.relative <= delta+60000;
    }
    private void alarm(Cursor r, boolean active) {
        boolean tag=false; long type=0, delay=0, window=0;
        while (r.more()) {
            int k=r.key();
            if (k == 10) tag=r.block().equalsTag();
            else if (k==16) type=r.number();
            else if (k==24) delay=r.number();
            else if (k==32) window=r.number();
            else r.skip(k);
        }
        if (active) scheduledRecords++;
        if (tag) {matches++; relative=delay; if (!active || type!=expectedType || delay<=0 || window<=0) invalidMatch=true;}
    }
    private static IllegalArgumentException bad(){return new IllegalArgumentException("Unsupported or invalid Android alarm evidence");}
    private static final class Cursor {
        final byte[] a; final int end; int pos;
        Cursor(byte[] a,int pos,int end){this.a=a; this.pos=pos; this.end=end;}
        boolean more(){return pos<end;}
        long number(){
            long n=0;
            for(int shift=0; shift<=63 && pos<end; shift+=7){
                int b=a[pos++]&255;
                if(shift==63 && b>1) throw bad();
                n|=(long)(b&127)<<shift;
                if((b&128)==0)return n;
            }
            throw bad();
        }
        int key(){long k=number(); if(k<8||k>Integer.MAX_VALUE)throw bad();return (int)k;}
        Cursor block(){long n=number(); if(n<0||n>end-pos)throw bad();int start=pos;pos+=(int)n;return new Cursor(a,start,pos);}
        boolean equalsTag(){if(end-pos!=TAG.length)return false; for(int i=0;i<TAG.length;i++)if(a[pos+i]!=TAG[i])return false;return true;}
        void skip(int k){
            switch(k&7){
                case 0: number(); return;
                case 1: if(end-pos<8)throw bad();pos+=8;return;
                case 2: block();return;
                case 5: if(end-pos<4)throw bad();pos+=4;return;
                default: throw bad();
            }
        }
    }
}
