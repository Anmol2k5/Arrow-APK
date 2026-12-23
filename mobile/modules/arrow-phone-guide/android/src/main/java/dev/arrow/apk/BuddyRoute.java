package dev.arrow.apk;

import java.util.*;

/** Ephemeral, reviewed launch/search sequence. Never accepts packages, URIs or gestures. */
final class BuddyRoute {
    private static final String THEN="(?iu) *,? *(?:\\b(?:and +)?then\\b|\\b(?:aur +)?phir\\b|(?:और +)?फिर) +";
    private static final String RUN="(?iu)^(?:run plan|plan chalao|प्लान चलाओ)[, ]+";
    private final List<WakeCommand> steps;
    final boolean voiceRun;
    private BuddyRoute(List<WakeCommand> steps,boolean voiceRun){this.voiceRun=voiceRun;this.steps=new ArrayList<>(steps);}
    int size(){return steps.size();}
    WakeCommand step(int i){return steps.get(i);}
    static boolean compound(String text){
        return text!=null && text.split(THEN,-1).length>1;
    }
    static BuddyRoute spoken(String text){
        String normalized=WakeCommand.normalize(text);
        String clean=normalized.replaceFirst(RUN,"");
        String[] parts=clean.split(THEN,-1);
        if(parts.length<2||parts.length>3)return null;
        List<WakeCommand> commands=new ArrayList<>();
        for(String part:parts)commands.add(WakeCommand.resolve(part,null,false));
        return validate(commands,!normalized.equals(clean));
    }
    static BuddyRoute proposed(List<String> rows){
        if(rows==null||rows.size()<2||rows.size()>3)return null;
        List<WakeCommand> commands=new ArrayList<>();
        for(String row:rows){
            if(row==null||row.length()>65)return null;
            int split=row.indexOf(':');
            if(split<=0)return null;
            WakeCommand.Target target;
            try{target=WakeCommand.Target.valueOf(row.substring(0,split));}
            catch(IllegalArgumentException invalid){return null;}
            if(!WakeCommand.searchable(target))return null;
            String q=row.substring(split+1);
            commands.add(q.isEmpty()?WakeCommand.resolve("open "+target.label,null,false):WakeCommand.search(target,q));
        }
        return validate(commands,false);
    }
    private static BuddyRoute validate(List<WakeCommand> commands,boolean run){
        EnumSet<WakeCommand.Target> seen=EnumSet.noneOf(WakeCommand.Target.class);
        for(int i=0;i<commands.size();i++){
            WakeCommand c=commands.get(i);
            if(c==null||!WakeCommand.searchable(c.target)||!seen.add(c.target)||c.query.length()>38)return null;
            // Browser results cannot be certified from foreground metadata.
            if(!c.query.isEmpty() && i+1<commands.size() && c.target==WakeCommand.Target.CHROME)return null;
        }
        return new BuddyRoute(commands,run);
    }
    String preview(){
        StringBuilder text=new StringBuilder();
        for(WakeCommand c:steps)text.append(c.preview()).append('\n');
        if(steps.stream().anyMatch(c->!c.query.isEmpty()&&c.target!=WakeCommand.Target.CHROME))
            text.append("Check visible results locally\n");
        return text.append(voiceRun?"Starts in 5s · tap to cancel":"Tap to run · face cancels").toString();
    }
    enum Outcome { WAIT, RECHECK, VERIFIED, UNVERIFIED, END }
    /** One dispatch, bounded re-observation. No retry can resend the intent. */
    static final class Watch {
        final WakeCommand command;
        private final long sent;
        private int window=-1;
        private long stableSince;
        private boolean retried,ended;
        Watch(WakeCommand command,long sent){this.command=command;this.sent=sent;}
        Outcome sample(long now,int id,boolean result){
            if(ended||now<sent||now-sent>=12000){ended=true;return Outcome.END;}
            if(now-sent>=5500&&!retried || window>=0 && window!=id){
                if(retried){ended=true;return Outcome.END;}
                retried=true;
                window=-1;
                return Outcome.RECHECK;
            }
            if(id<0)return Outcome.WAIT;
            if(window!=id){window=id;stableSince=now;return Outcome.WAIT;}
            if(now-stableSince<500)return Outcome.WAIT;
            if(command.query.isEmpty()||command.target!=WakeCommand.Target.CHROME&&result){
                ended=true;return Outcome.VERIFIED;
            }
            if(command.target==WakeCommand.Target.CHROME){ended=true;return Outcome.UNVERIFIED;}
            return Outcome.WAIT;
        }
    }
}
