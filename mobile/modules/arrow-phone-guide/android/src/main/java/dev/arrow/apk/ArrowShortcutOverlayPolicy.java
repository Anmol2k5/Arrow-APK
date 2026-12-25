package dev.arrow.apk;

/** The window lease is temporary and monotonic; never restore it after process/task death. */
public final class ArrowShortcutOverlayPolicy {
    static final long MAX_MS = 10 * 60_000L;

    static String remaining(long start, long now) {
        long seconds = Math.max(0, MAX_MS - Math.max(0, now - start) + 999) / 1000;
        return seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
    }

    static boolean valid(long start, long now, boolean granted, boolean interactive, boolean locked) {
        return granted && interactive && !locked && start >= 0 && now >= start && now - start < MAX_MS;
    }

    static boolean mayShow(long start, long now, boolean granted, boolean interactive,
                           boolean locked, boolean arrowVisible) {
        return valid(start, now, granted, interactive, locked) && !arrowVisible;
    }
    /** One in-process first-party destination, bound to the exact Stop epoch
     * and monotonic expiry. The bridge captures version before waiting for
     * its own Activity focus; an older waiter cannot consume a newer route. */
    static final class DestinationHandoff {
        private long version=0, offered=-1, ownerEpoch=-1;
        private String destination;
        synchronized void offer(String route,long now,long epoch) {
            clear();
            if(now<0||epoch<0||!("Ask".equals(route)||"Control".equals(route)||
                    "Draw".equals(route)||"Explain".equals(route)))return;
            destination=route;offered=now;ownerEpoch=epoch;
        }
        synchronized void clear(){destination=null;offered=-1;ownerEpoch=-1;version++;}
        private boolean current(long now,long epoch){
            return destination!=null&&epoch==ownerEpoch&&now>=offered&&now-offered<10_000L;
        }
        synchronized long pending(long now,long epoch){
            if(!current(now,epoch)){clear();return -1;}
            return version;
        }
        synchronized String take(long ticket,long now,long epoch,boolean focused){
            if(ticket!=version)return null;
            String result=focused&&current(now,epoch)?destination:null;
            clear();return result;
        }
        synchronized void discard(long ticket){if(ticket==version)clear();}
    }
}
