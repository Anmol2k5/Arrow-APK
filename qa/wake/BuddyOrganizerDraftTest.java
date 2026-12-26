package dev.arrow.apk;
import java.time.ZonedDateTime;
public final class BuddyOrganizerDraftTest{
    static final ZonedDateTime NOW=ZonedDateTime.parse("2026-12-25T09:30:00+05:30[Asia/Kolkata]");
    static BuddyOrganizerDraft.Draft parse(String s){return BuddyOrganizerDraft.parse(s,NOW);}
    static void yes(boolean value){if(!value)throw new AssertionError();}
    static void expect(String input,String kind,String title,String date,String time){
        yes(BuddyOrganizerDraft.requested(input));
        BuddyOrganizerDraft.Draft d=parse(input);
        yes(d!=null&&kind.equals(d.kind)&&title.equals(d.title)&&date.equals(d.due)&&time.equals(d.time));
    }
    public static void main(String[] args){
        expect("Take a note Bring slides.","note","Bring slides","","");
        expect("नोट लिखो दस्तावेज़ लाना","note","दस्तावेज़ लाना","","");
        expect("Remind me tomorrow at 8 AM to call Rahul","reminder","call Rahul","2026-12-26","08:00");
        expect("Remind me today at 12 p.m. to drink water.","reminder","drink water","2026-12-25","12:00");
        expect("Remind me tomorrow at 12 am to read","reminder","read","2026-12-26","00:00");
        expect("Set a reminder today at 22:09 to charge phone","reminder","charge phone","2026-12-25","22:09");
        expect("mujhe kal subah 8 baje Rahul ko call karna yaad dilana","reminder","Rahul ko call karna","2026-12-26","08:00");
        expect("मुझे आज शाम ६:३५ बजे दस्तावेज़ भेजना याद दिलाना।","reminder","दस्तावेज़ भेजना","2026-12-25","18:35");
        for(String bad:new String[]{"take a note","take a note my password is mycat","note down 12345","take a note pin 4321",
            "take a note test\ninjected","take a note abc\u202Edef","remind me at 7 to play","remind me tomorrow at 8 to play",
            "remind me today at 9 am to call","remind me tomorrow at 16 pm to call","remind me tomorrow at 9:61 pm to call",
            "मुझे कल रात ३ बजे उठना याद दिलाना","send this message","take a note "+"a".repeat(101)})yes(parse(bad)==null);
        yes(!BuddyOrganizerDraft.requested("search for how to take a note"));
        yes(BuddyOrganizerDraft.parse("remind me tomorrow at 02:30 to exercise",ZonedDateTime.parse("2026-03-07T12:00:00-05:00[America/New_York]"))==null);
        yes(BuddyOrganizerDraft.parse("remind me tomorrow at 01:30 to exercise",ZonedDateTime.parse("2026-10-31T12:00:00-04:00[America/New_York]"))==null);
        BuddyOrganizerDraft.Draft n=parse("note down draft");
        BuddyOrganizerDraft.offer(n,600);yes(BuddyOrganizerDraft.available(610));yes(BuddyOrganizerDraft.take(610)==n);yes(BuddyOrganizerDraft.take(611)==null);
        BuddyOrganizerDraft.offer(n,600);yes(BuddyOrganizerDraft.take(599)==null);
        BuddyOrganizerDraft.offer(n,600);yes(BuddyOrganizerDraft.take(600+BuddyOrganizerDraft.TTL)==null);
        BuddyOrganizerDraft.offer(n,600);BuddyOrganizerDraft.clear();yes(!BuddyOrganizerDraft.available(610));
        System.out.println("Organizer voice drafts: bilingual note, time, DST, privacy, expiry, cancellation and replay passed");
    }
}
