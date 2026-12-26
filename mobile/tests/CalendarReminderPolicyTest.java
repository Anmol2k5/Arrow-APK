package dev.arrow.apk;
import java.time.Instant;
public final class CalendarReminderPolicyTest {
    public static void main(String[] args) {
        CalendarReminderPolicy.Draft draft=CalendarReminderPolicy.draft("Submit project","2028-02-29");
        assert draft!=null && Instant.ofEpochMilli(draft.start).toString().equals("2028-02-29T00:00:00Z");
        assert Instant.ofEpochMilli(draft.end).toString().equals("2028-03-01T00:00:00Z");
        for(String day:new String[]{null,"2026-02-29","2026-2-1","2026-13-01","2026-01-32","2026-01-01 UTC","1999-01-01"})
            assert CalendarReminderPolicy.draft("Study",day)==null;
        for(String title:new String[]{null,""," lead","Password ABC","OTP 123","Read https://test.com","secret\u202e","123 456","ओटीपी"})
            assert CalendarReminderPolicy.draft(title,"2026-12-25")==null;
        assert CalendarReminderPolicy.draft("प्रोजेक्ट जमा करो","2026-12-25")!=null;
        System.out.println("Calendar draft: strict title and calendar day; leap date UTC midnight, exclusive end and unsafe text passed.");
    }
}
