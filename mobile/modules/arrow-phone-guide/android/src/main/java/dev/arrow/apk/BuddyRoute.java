package dev.arrow.apk;

import java.util.*;

/** Ephemeral, reviewed launch/search sequence. Never accepts packages, URIs or gestures. */
final class BuddyRoute {
    static final long COUNTDOWN_MS=5000L;
    static boolean dispatchTime(long started,long now){
        return started>=0 && now>=started && now-started>=COUNTDOWN_MS && now-started<=COUNTDOWN_MS+1200L;
    }
    private static final String THEN="(?iu) *,? *(?:\\b(?:and +)?then\\b|\\b(?:aur +)?phir\\b|(?:और +)?फिर) +";
    private static final String RUN="(?iu)^(?:run plan|plan chalao|प्लान चलाओ)[, ]+";
    private final List<WakeCommand> steps;
    final boolean voiceRun,spoken;
    private BuddyRoute(List<WakeCommand> steps,boolean voiceRun,boolean spoken){this.spoken=spoken;this.voiceRun=voiceRun;this.steps=new ArrayList<>(steps);}
    int size(){return steps.size();}
    WakeCommand step(int i){return steps.get(i);}
    // A verified spoken plan can leave exactly the same minimal context as a
    // sequence of separate reviewed searches. Never turn an unrelated step,
    // a relay proposal, or a plain app launch into an implicit return target.
    WakeCommand.Target priorSearchAt(int i){
        if(!spoken||i<=0||i>=steps.size())return null;
        WakeCommand previous=steps.get(i-1),current=steps.get(i);
        return !current.query.isEmpty() && current.query.equals(previous.query)
            && BuddyTaskContext.supportsProof(previous.target) && BuddyTaskContext.supportsProof(current.target)
            ? previous.target : null;
    }
    static String[] clauses(String text){return WakeCommand.normalize(text).split(THEN,-1);}
    // A simple conjunction belongs to this grammar only when the second clause
    // explicitly names a tab. Leave search, media and other compound routes intact.
    static String[] launchClauses(String text){
        String[] steps=clauses(text);
        if(steps.length!=1)return steps;
        String[] pair=steps[0].split("(?iu) +(?:and|aur|और) +",-1);
        return pair.length==2 ? pair : steps;
    }
    static boolean compound(String text){
        return text!=null && text.split(THEN,-1).length>1;
    }
    static BuddyRoute spoken(String text){
        String normalized=WakeCommand.normalize(text);
        String clean=normalized.replaceFirst(RUN,"");
        String[] parts=clean.split(THEN,-1);
        if(parts.length<2||parts.length>3)return null;
        List<WakeCommand> commands=new ArrayList<>();
        boolean inherited=false;
        for(String part:parts){
            if(BuddyTaskContext.repeats(part)){
                if(commands.isEmpty())return null;
                commands.add(BuddyTaskContext.transfer(part,commands.get(commands.size()-1)));
                inherited=true;
            }else commands.add(WakeCommand.resolve(part,null,false));
        }
        // Always show the expanded words and require a tap for cross-app reuse.
        return validate(commands,!inherited&&!normalized.equals(clean),true);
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
        return validate(commands,false,false);
    }
    private static BuddyRoute validate(List<WakeCommand> commands,boolean run,boolean spoken){
        EnumSet<WakeCommand.Target> seen=EnumSet.noneOf(WakeCommand.Target.class);
        for(int i=0;i<commands.size();i++){
            WakeCommand c=commands.get(i);
            if(c==null||!WakeCommand.searchable(c.target)||!seen.add(c.target)||c.query.length()>38)return null;
            // Browser results cannot be certified from foreground metadata.
            if(!c.query.isEmpty() && i+1<commands.size() && c.target==WakeCommand.Target.CHROME)return null;
        }
        return new BuddyRoute(commands,run,spoken);
    }
    String preview(){
        StringBuilder text=new StringBuilder();
        for(WakeCommand c:steps)text.append(c.preview()).append('\n');
        if(steps.stream().anyMatch(c->!c.query.isEmpty()&&c.target!=WakeCommand.Target.CHROME))
            text.append("Check visible results locally\n");
        return text.append(voiceRun?"Starts in "+COUNTDOWN_MS/1000+"s · tap to cancel":"Tap to run · face cancels").toString();
    }
    // Explicit destinations, a reviewed saved shortcut or Arrow's visible YouTube topic
    // prompt do not depend on conversational memory. Do not treat a query narrowed with
    // "now in Hindi", "same search" or "previous search" as an explicit destination.
    static boolean usesSearchContext(WakeCommand selected,String heard,boolean topic,boolean saved){
        return selected!=null && !selected.query.isEmpty() && !topic && !saved &&
            WakeCommand.resolve(heard,null,false)==null;
    }
    static WakeCommand foregroundSearch(String phrase,String pkg){
        if(pkg==null||!WakeCommand.isSearchPhrase(phrase)||WakeCommand.resolve(phrase,null,false)!=null)return null;
        for(WakeCommand.Target target:WakeCommand.Target.values()){
            if(pkg.equals(target.pkg)&&WakeCommand.searchable(target))
                return WakeCommand.resolve(phrase,target,false);
        }
        return null;
    }
    enum SearchGate { EXPLICIT, REVIEW, CURRENT_WINDOW, CANCEL }
    static SearchGate searchGate(boolean contextual,boolean verification,int window){
        if(!contextual)return SearchGate.EXPLICIT;
        if(!verification)return SearchGate.REVIEW;
        return window>=0?SearchGate.CURRENT_WINDOW:SearchGate.CANCEL;
    }
    enum Outcome { WAIT, RECHECK, VERIFIED, UNVERIFIED, END }
    /** One dispatch, bounded re-observation. No retry can resend the intent. */
    static final class Watch {
        final WakeCommand command;
        private final long sent;
        private int window=-1;
        private long stableSince, resultSince=-1;
        private boolean retried,ended;
        Watch(WakeCommand command,long sent){this.command=command;this.sent=sent;}
        boolean listed(){
            return !command.query.isEmpty() && (command.target==WakeCommand.Target.SPOTIFY ||
                    command.target==WakeCommand.Target.MAPS);
        }
        // A list checker consumes its two-observation proof exactly once. Start it
        // after window arrival, so its one MATCH cannot precede window stability.
        boolean canProbe(long now,int id){
            return listed()&&!ended&&id>=0&&window==id&&now-stableSince>=500&&
                now>=sent&&now-sent<12000&&(retried||now-sent<5500);
        }
        Outcome sample(long now,int id,boolean result){
            if(ended||now<sent||now-sent>=12000){ended=true;return Outcome.END;}
            if(now-sent>=5500&&!retried || window>=0 && window!=id){
                if(retried){ended=true;return Outcome.END;}
                retried=true;
                window=-1; resultSince=-1;
                return Outcome.RECHECK;
            }
            if(id<0)return Outcome.WAIT;
            if(window!=id){window=id;stableSince=now;resultSince=result?now:-1;return Outcome.WAIT;}
            if(!result)resultSince=-1;
            else if(resultSince<0)resultSince=now;
            if(now-stableSince<500)return Outcome.WAIT;
            if(command.query.isEmpty() || (listed() && result) ||
                    (command.target==WakeCommand.Target.YOUTUBE && resultSince>=0 && now-resultSince>=300)){
                ended=true;return Outcome.VERIFIED;
            }
            if(command.target==WakeCommand.Target.CHROME){ended=true;return Outcome.UNVERIFIED;}
            return Outcome.WAIT;
        }
    }
}
