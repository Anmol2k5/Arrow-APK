package dev.arrow.apk;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;

/** Pure scheduling rules; timestamps are wall-clock instants, with a fixed reviewed timezone. */
@SuppressWarnings("NewApi") // Android bridge supports API 26+; pure host policy uses Java 17.
public final class ReminderSchedulePolicy {
    public static final long MAX_AHEAD = 366L * 24 * 60 * 60 * 1000;
    public static final long MISSED_GRACE = 24L * 60 * 60 * 1000;
    private ReminderSchedulePolicy() {}
    public static boolean validId(String id) {
        return id != null && id.matches("[1-9][0-9]{0,15}") && Long.parseLong(id) <= 9007199254740991L;
    }
    public static boolean validRepeat(String repeat) {
        return "once".equals(repeat) || "daily".equals(repeat) || "weekly".equals(repeat);
    }
    public static boolean validStart(long now, long at, String zone, String repeat) {
        if (now < 0 || at <= now || at - now > MAX_AHEAD || !validRepeat(repeat)) return false;
        try { return zone != null && zone.length() <= 80 && ZoneId.of(zone) != null; }
        catch (RuntimeException e) { return false; }
    }
    public static boolean validTimerSeconds(int seconds){return seconds>=1&&seconds<=7200;}
    public static long timerRemaining(long elapsedEnd,long elapsedNow,int scheduledBoot,int currentBoot){
        if(scheduledBoot<0||scheduledBoot!=currentBoot||elapsedEnd<0||elapsedNow<0)return -1;
        return Math.max(0,elapsedEnd-elapsedNow);
    }
    /** Next occurrence after now, preserving reviewed time of day in the original timezone.
     *  Gaps use the standard timezone transition (shift forward); overlaps use earlier offset.
     */
    public static long next(long original, long now, String zone, String repeat) {
        if (!"daily".equals(repeat) && !"weekly".equals(repeat)) return -1;
        if (original <= 0 || now < original) return original;
        ZoneId z = ZoneId.of(zone);
        ZonedDateTime anchor = Instant.ofEpochMilli(original).atZone(z);
        LocalDate first = anchor.toLocalDate(); LocalTime time = anchor.toLocalTime();
        LocalDate current = Instant.ofEpochMilli(now).atZone(z).toLocalDate();
        long step = "weekly".equals(repeat) ? 7 : 1;
        long elapsed = Math.max(0, ChronoUnit.DAYS.between(first, current));
        long offset = (elapsed / step) * step;
        long candidate = first.plusDays(offset).atTime(time).atZone(z).toInstant().toEpochMilli();
        if (candidate <= now) candidate = first.plusDays(offset + step).atTime(time).atZone(z).toInstant().toEpochMilli();
        return candidate;
    }
}
