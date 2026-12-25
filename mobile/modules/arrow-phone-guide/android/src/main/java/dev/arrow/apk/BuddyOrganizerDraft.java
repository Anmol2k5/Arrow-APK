package dev.arrow.apk;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Ephemeral, local recognizer only. A draft cannot save a note or set an alarm. */
final class BuddyOrganizerDraft {
    private BuddyOrganizerDraft() {}
    private static final int FLAGS=Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE;
    private static final Pattern NOTE=Pattern.compile("^(?:take a note|make a note|note down|remember this note|note likho|नोट लिखो|नोट बनाओ)\\s+(.+)$",FLAGS);
    private static final Pattern REMIND=Pattern.compile("^(?:remind me|set a reminder)\\s+(today|tomorrow)\\s+at\\s+([0-9०-९]{1,2}(?::[0-9०-९]{2})?)\\s*(am|pm|a\\.m\\.|p\\.m\\.)?\\s+to\\s+(.+)$",FLAGS);
    private static final Pattern HINDI=Pattern.compile("^(?:mujhe |मुझे )?(aaj|kal|आज|कल) (subah|shaam|sham|raat|सुबह|शाम|रात) ([0-9०-९]{1,2}(?::[0-9०-९]{2})?) (?:baje|बजे) (.+?) (?:yaad dilana|yaad dilao|याद दिलाना|याद दिलाओ)$",FLAGS);
    private static final Pattern PRIVATE=Pattern.compile("(?iu)(?<![\\p{L}\\p{M}])(?:pass(?:word|code)|pin|otp|cvv|token|secret|api[ _-]?key|private key|verification code|पासवर्ड|पासकोड|पिन|ओटीपी|कोड|गुप्त)(?![\\p{L}\\p{M}])|(?:[0-9०-९][\\s-]?){5}|(?:sk-|gh[pousr]_|github_pat_|AIza)[a-zA-Z0-9_-]{8,}");
    private static final Pattern UNSAFE=Pattern.compile("[\\p{Cc}\\p{Cf}\\p{Cs}]");
    static boolean requested(String raw){
        if(raw==null||raw.length()>500)return false;
        String t=raw.trim().toLowerCase(Locale.ROOT);
        return t.matches("(?:take a note|make a note|note down|remember this note|note likho|नोट लिखो|नोट बनाओ|remind me|set a reminder)(?:\\s.*|$)")||
            t.matches("(?:mujhe |मुझे )?(?:aaj|kal|आज|कल) .* (?:yaad dilana|yaad dilao|याद दिलाना|याद दिलाओ)[.!।]?");
    }
    static final class Draft{
        final String kind,title,due,time;
        private Draft(String k,String t,String day,String at){kind=k;title=t;due=day;time=at;}
    }
    private static String title(String text){
        String value=text.trim();
        return value.length()>0&&value.length()<=100&&!PRIVATE.matcher(value).find()&&!UNSAFE.matcher(value).find()?value:null;
    }
    static Draft parse(String raw,ZonedDateTime now){
        if(raw==null||raw.length()>240||now==null||UNSAFE.matcher(raw).find())return null;
        String text=raw.trim().replaceAll("[.!।]+$","").replaceAll(" +"," ");
        Matcher note=NOTE.matcher(text);if(note.matches()){
            String value=title(note.group(1));return value==null?null:new Draft("note",value,"","");
        }
        Matcher en=REMIND.matcher(text),hi=HINDI.matcher(text);
        String day,time,period,subject;
        if(en.matches()){day=en.group(1);time=en.group(2);period=en.group(3);subject=en.group(4);}
        else if(hi.matches()){day=hi.group(1);time=hi.group(3);period=hi.group(2);subject=hi.group(4);}
        else return null;
        String value=title(subject);if(value==null)return null;
        StringBuilder ascii=new StringBuilder();
        for(char c:time.toCharArray())ascii.append(c==':'?':':(char)('0'+Character.digit(c,10)));
        String[] parts=ascii.toString().split(":");int h=Integer.parseInt(parts[0]),m=parts.length==2?Integer.parseInt(parts[1]):0;
        if(period!=null){
            String p=period.replace(".","").toLowerCase(Locale.ROOT);
            if(h<1||h>12)return null;
            // Hindi "raat 12" is midnight, not noon. Refuse ambiguous night hours.
            if(p.equals("raat")||p.equals("रात")){if(h<6&&h!=12)return null;h=h==12?0:h+12;}
            else if(p.equals("subah")||p.equals("सुबह")){if(h==12)return null;}
            else {boolean pm=!(p.equals("am"));h=h%12+(pm?12:0);}
        }else if(parts.length!=2||parts[0].length()!=2)return null;
        if(h<0||h>23||m<0||m>59)return null;
        LocalDate due=now.toLocalDate().plusDays(day.matches("(?iu)tomorrow|kal|कल")?1:0);
        LocalDateTime local=due.atTime(LocalTime.of(h,m));List<ZoneOffset> offsets=now.getZone().getRules().getValidOffsets(local);
        if(offsets.size()!=1||!local.toInstant(offsets.get(0)).isAfter(now.toInstant()))return null;
        return new Draft("reminder",value,due.toString(),String.format(Locale.ROOT,"%02d:%02d",h,m));
    }

    static final long TTL=30_000;
    private static Draft pending;
    private static long offeredAt;
    static synchronized void offer(Draft draft,long now){pending=draft;offeredAt=now;}
    static synchronized boolean available(long now){if(pending!=null&&(now<offeredAt||now-offeredAt>=TTL))clear();return pending!=null;}
    static synchronized Draft take(long now){Draft out=available(now)?pending:null;clear();return out;}
    static synchronized void clear(){pending=null;offeredAt=0;}
}
