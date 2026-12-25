package dev.arrow.apk;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;

/** All-day editor proposal only; dates represent calendar days in UTC, not scheduled alarms. */
final class CalendarReminderPolicy {
    private static final Pattern UNSAFE=Pattern.compile(
        "[\\p{Cc}\\p{Cf}\\p{Cs}\\p{Zl}\\p{Zp}]|@|://|\\b(?:sk-|gh[pousr]_|bearer )|(?:\\p{Nd}[ -]?){5,}|\\b(?:otp|password|passcode|cvv|pin code|api key|access token|recovery code|verification code)\\b|पासवर्ड|ओटीपी|पिन कोड",Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE);
    static final class Draft {
        final String title,day;
        final long start,end;
        Draft(String title,String day,long start,long end){this.title=title;this.day=day;this.start=start;this.end=end;}
    }
    static Draft draft(String title,String day) {
        if(title==null || title.trim().isEmpty() || title.length()>100 || !title.equals(title.trim()) ||
            UNSAFE.matcher(title).find() || day==null || !day.matches("20[0-9]{2}-[0-9]{2}-[0-9]{2}"))return null;
        try{
            LocalDate date=LocalDate.parse(day);
            return new Draft(title,day,date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
                date.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli());
        }catch(DateTimeParseException invalid){return null;}
    }
}
