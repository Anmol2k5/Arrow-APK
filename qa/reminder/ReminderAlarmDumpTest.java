package dev.arrow.ci;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
public final class ReminderAlarmDumpTest {
    static final long NOW=1800000000000L, DELAY=170000000;
    static final String TAG="*walarm*:dev.arrow.apk.ORGANIZER_ALARM";
    static int checks;
    static byte[] join(byte[]... fields){ByteArrayOutputStream o=new ByteArrayOutputStream();for(byte[] f:fields)o.write(f,0,f.length);return o.toByteArray();}
    static byte[] n(long v){ByteArrayOutputStream o=new ByteArrayOutputStream();while((v&~127L)!=0){o.write((int)(v&127)|128);v>>>=7;}o.write((int)v);return o.toByteArray();}
    static byte[] f(int id,long v){return join(n(id*8L),n(v));}
    static byte[] block(int id,byte[] b){return join(n(id*8L+2),n(b.length),b);}
    static byte[] alarm(String tag,long delay,long type,long window){return join(block(1,tag.getBytes(StandardCharsets.UTF_8)), f(2,type),f(3,delay),f(4,window));}
    static byte[] root(byte[]... data){return join(f(1,NOW),f(2,12345),join(data));}
    static void test(boolean wanted,byte[] b,long expected){if(ReminderAlarmDump.matches(b,expected,NOW)!=wanted)throw new AssertionError("case "+checks);checks++;}
    static void bad(byte[] b){try{ReminderAlarmDump.matches(b,NOW+DELAY,NOW);}catch(IllegalArgumentException ok){checks++;return;}throw new AssertionError("malformed "+checks);}
    public static void main(String[] args){
        byte[] a=alarm(TAG,DELAY,0,300000),direct=block(42,a), batch=block(19,block(4,a)), other=block(42,alarm("other",DELAY,0,300000));
        test(true,root(direct),NOW+DELAY);test(true,root(batch),NOW+DELAY);test(false,root(direct),0);test(true,root(other),0);
        test(false,root(other),NOW+DELAY);test(false,root(direct,batch),NOW+DELAY);test(false,root(direct),NOW+DELAY+3600000);
        test(false,root(other,block(22,a)),0);test(false,root(other,block(20,a)),NOW+DELAY);test(false,root(block(42,alarm(TAG,DELAY,0,0))),NOW+DELAY);
        test(false,root(block(42,alarm(TAG,DELAY,2,300000))),NOW+DELAY);test(false,root(block(42,alarm(TAG,-DELAY,0,300000))),NOW+DELAY);
        test(true,root(other,block(38,a)),0);test(false,root(other,block(38,a)),NOW+DELAY);test(false,root(block(42,alarm(TAG+"-other",DELAY,0,300000))),NOW+DELAY);
        byte[] mono=root(block(42,alarm(TAG,DELAY,2,300000)));
        if(!ReminderAlarmDump.matches(mono,12345+DELAY,NOW,true))throw new AssertionError("elapsed alarm not recognized");checks++;
        if(ReminderAlarmDump.matches(mono,NOW+DELAY,NOW,true))throw new AssertionError("wall used instead of monotonic time");checks++;
        if(ReminderAlarmDump.matches(root(direct),12345+DELAY,NOW,true))throw new AssertionError("RTC accepted for timer");checks++;
        bad(new byte[0]);bad(new byte[]{(byte)0xff});bad(root());bad(Arrays.copyOf(root(direct),root(direct).length-1));
        bad(join(root(direct),new byte[]{0}));bad(join(root(direct),f(1,NOW-4*3600000)));
        System.out.println(checks+" active alarm service protobuf fixture assertions passed; no device execution");
    }
}
