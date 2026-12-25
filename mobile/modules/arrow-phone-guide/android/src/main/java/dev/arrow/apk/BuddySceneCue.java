package dev.arrow.apk;

import java.util.Locale;

/** One foreground viewer, one fixed command per final recognition. No transcript, intent or
 * screen content crosses this interface. Main-thread only, including consumption by Expo. */
final class BuddySceneCue {
    enum Cue { EXPLODE, ASSEMBLE, BLUE, RED, ROTATE, METAL, FOCUS_ENGINE, FOCUS_LEFT_ENGINE,
        FOCUS_RIGHT_ENGINE, UNDO, REDO, ANIMATE, PAUSE, LESSON, HINDI, NEXT, PREVIOUS }
    interface Viewer { boolean visible(); void deliver(String stamp,String id,Cue cue); }
    static final class Turn {
        final Object owner;final long epoch,started;boolean finalUsed;
        Turn(Object o,long e,long n){owner=o;epoch=e;started=n;}
    }
    private static Viewer viewer;
    private static String stamp,receipt;
    private static Cue offered;
    private static long generation,serial,offeredAt;
    static void register(String id,Viewer v){
        if(v==null||id==null||!id.matches("[a-zA-Z0-9_-]{1,80}"))return;
        clear();viewer=v;stamp=id;
    }
    static void remove(String id){if(id!=null&&id.equals(stamp))clear();}
    static void clear(){viewer=null;stamp=null;cancel();}
    static void cancel(){generation++;receipt=null;offered=null;}
    private static boolean visible(){
        try{return viewer!=null&&viewer.visible();}catch(RuntimeException revoked){return false;}
    }
    static Turn begin(long now){return now>=0&&visible()?new Turn(viewer,generation,now):null;}
    static boolean submit(Turn t,Cue c,long now){
        if(t==null||t.finalUsed)return false;
        t.finalUsed=true;
        if(c==null||viewer!=t.owner||generation!=t.epoch||now<t.started||
                now-t.started>=30_000||!visible())return false;
        offeredAt=now;offered=c;receipt="cue-"+(++serial);
        try{viewer.deliver(stamp,receipt,c);return true;}catch(RuntimeException revoked){cancel();return false;}
    }
    static boolean consume(String scope,String id,String code,long now){
        if(receipt==null||!receipt.equals(id)||stamp==null||!stamp.equals(scope)||offered==null||!offered.name().equals(code))return false;
        boolean current=now>=offeredAt&&now-offeredAt<2_500&&visible();cancel();return current;
    }
    static Cue parse(String raw){
        if(raw==null||raw.length()>100||raw.codePoints().anyMatch(c->Character.isISOControl(c)||Character.getType(c)==Character.FORMAT))return null;
        String s=raw.trim().toLowerCase(Locale.ROOT).replaceFirst("^(?:hey arrow|हे एरो)[, ]+","").replaceFirst("[.!?।]+$","").trim().replaceAll(" +"," ");
        return switch(s){
            case "separate its parts","separate the parts","explode the model","parts alag karo","पुर्जे अलग करो" -> Cue.EXPLODE;
            case "put everything back","put the model back together","reassemble the model","parts jodo","पुर्जे जोड़ो" -> Cue.ASSEMBLE;
            case "make that part blue","make it blue","isko neela karo","इसे नीला करो" -> Cue.BLUE;
            case "make that part red","make it red","isko lal karo","इसे लाल करो" -> Cue.RED;
            case "rotate it","rotate this part","ise ghumao","इसे घुमाओ" -> Cue.ROTATE;
            case "make it metallic","make that part metal","isko metallic karo" -> Cue.METAL;
            case "show the engine","focus the engine","engine dikhao","इंजन दिखाओ" -> Cue.FOCUS_ENGINE;
            case "show the left engine","focus left engine","left engine dikhao" -> Cue.FOCUS_LEFT_ENGINE;
            case "show the right engine","focus right engine","right engine dikhao" -> Cue.FOCUS_RIGHT_ENGINE;
            case "undo that edit","undo the edit","undo","पिछला बदलाव हटाओ" -> Cue.UNDO;
            case "redo that edit","redo the edit","redo" -> Cue.REDO;
            case "animate the model","play the animation","animation chalao","एनिमेशन चलाओ" -> Cue.ANIMATE;
            case "pause the animation","pause the lesson","animation roko","एनिमेशन रोको" -> Cue.PAUSE;
            case "explain how it works","explain this model","start the lesson","इसे समझाओ" -> Cue.LESSON;
            case "explain it in hindi","explain in hindi","hindi mein samjhao","हिंदी में समझाओ" -> Cue.HINDI;
            case "next lesson step","next step","agla kadam","अगला कदम" -> Cue.NEXT;
            case "previous lesson step","previous step","pichla kadam","पिछला कदम" -> Cue.PREVIOUS;
            default -> null;
        };
    }
}
