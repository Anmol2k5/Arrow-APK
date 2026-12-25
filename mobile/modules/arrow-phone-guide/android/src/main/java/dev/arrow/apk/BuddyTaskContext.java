package dev.arrow.apk;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Short-lived, in-memory evidence for one voice session. Never stores a UI node or tap. */
final class BuddyTaskContext {
    static final long TTL=60_000;
    private WakeCommand search;
    private int window=-1;
    private long at=-1;
    private boolean channel;
    private WakeCommand.Target previous;

    void clear(){
        search=null;
        window=-1;
        at=-1;
        channel=false;previous=null;
    }

    void verified(WakeCommand command,int visibleWindow,long now,boolean onChannel){
        clear();
        if(command==null||!supportsProof(command.target)||command.query.isEmpty()
                ||(onChannel&&command.target!=WakeCommand.Target.YOUTUBE)
                ||visibleWindow<0||now<0)return;
        search=command;
        window=visibleWindow;
        at=now;
        channel=onChannel;
    }

    // Only retain an origin after a separately reviewed transfer has verified actual
    // results in the destination. This is not a history of foreground applications.
    void verifiedTransfer(WakeCommand command,int visibleWindow,long now,WakeCommand.Target origin){
        verified(command,visibleWindow,now,false);
        if(search!=null&&supportsProof(origin)&&origin!=search.target)previous=origin;
    }
    static boolean previousRequested(String s){
        return s!=null&&s.matches("(?iu)(?:go back to|return to|open) (?:the )?(?:previous|last) (?:app|application)|(?:pichli app|pichhle app|previous app|last app|पिछली ऐप|पिछले ऐप) (?:kholo|खोलो|(?:par |pe )?wapas jao|(?:पर )?वापस जाओ)");
    }
    WakeCommand previousLaunch(int currentWindow,long now){
        if(!matches(currentWindow,now)||previous==null)return null;
        return WakeCommand.resolve("open "+previous.label,null,false);
    }

    static boolean supportsProof(WakeCommand.Target target){
        return target==WakeCommand.Target.YOUTUBE||target==WakeCommand.Target.MAPS||target==WakeCommand.Target.SPOTIFY;
    }

    WakeCommand.Target source(long now){return fresh(now)?search.target:null;}

    boolean fresh(long now){
        if(at<0||now<at||now-at>=TTL)clear();
        return search!=null;
    }

    boolean matches(int visibleWindow,long now){
        return fresh(now)&&window==visibleWindow;
    }

    String subject(long now){return source(now)==WakeCommand.Target.YOUTUBE?search.query:null;}
    String resultQuery(WakeCommand.Target app,int visibleWindow,long now){
        return (app==WakeCommand.Target.SPOTIFY||app==WakeCommand.Target.MAPS)&&matches(visibleWindow,now)&&search.target==app?search.query:null;
    }
    boolean onChannel(long now){return fresh(now)&&channel;}

    // Collapse a launch followed by a search in the same app into a single scoped intent.
    // Distinct app requests still go to BuddyRoute for their normal multi-app review.
    static WakeCommand combinedSearch(String phrase){
        String[] steps=phrase.split("(?iu)(?: *, *(?:(?:and )?then |aur |phir |फिर )?| +(?:(?:and )?then|(?:aur )?phir|(?:और )?फिर) +)",-1);
        if(steps.length!=2 || !WakeCommand.isSearchPhrase(steps[1]))return null;
        WakeCommand app=WakeCommand.resolve(steps[0],null,false);
        if(app==null||!app.query.isEmpty()||!WakeCommand.searchable(app.target))return null;
        WakeCommand query=WakeCommand.resolve(steps[1],app.target,false);
        return query!=null&&query.target==app.target&&!query.query.isEmpty()?query:null;
    }

    static WakeCommand videoSearch(String prefix,boolean inYoutube){
        WakeCommand search=WakeCommand.resolve(prefix,null,false);
        if(search==null&&inYoutube&&WakeCommand.isSearchPhrase(prefix))
            search=WakeCommand.resolve(prefix,WakeCommand.Target.YOUTUBE,false);
        if(search==null||search.target!=WakeCommand.Target.YOUTUBE||search.query.isEmpty()||
                BuddyRoute.compound(prefix)||search.query.matches("(?iu).*(?:^| )(?:and|aur|और|then|phir|फिर|stop|cancel)(?: |$).*"))
            return null;
        return search;
    }

    // The destination must be spoken explicitly. Never infer an app from arbitrary screen text.
    private static final Pattern SAME=Pattern.compile(
        "(?iu)(?:(?:now |ab |अब )?(?:search|find) (?:for )?(?:the same(?: thing)?|it|that|this) (?:on|in) (.+)|"+
        "(?:ab |अब )?(.+?) (?:par|pe|mein|में|पर) (?:bhi |भी )?(?:wahi|wohi|वही) (?:search karo|सर्च करो)|"+
        "(?:ab |अब )?(?:same(?: (?:cheez|chiz|thing))?|wahi(?: cheez)?|wohi(?: cheez)?|वही(?: चीज़?)?) (.+?) "+
        "(?:par|pe|mein|में|पर) (?:bhi |भी )?(?:search karo|सर्च करो|खोजो))");
    private static boolean validSpeech(String phrase){
        return phrase!=null && phrase.length()>0 && phrase.length()<=160 &&
            phrase.codePoints().noneMatch(c->Character.isISOControl(c)||Character.getType(c)==Character.FORMAT);
    }
    static boolean repeats(String phrase){return validSpeech(phrase)&&SAME.matcher(phrase).matches();}
    WakeCommand forward(String phrase,long now){
        return fresh(now)?transfer(phrase,search):null;
    }
    static WakeCommand transfer(String phrase,WakeCommand previous){
        if(!validSpeech(phrase))return null;
        Matcher match=SAME.matcher(phrase);
        if(!match.matches()||previous==null||!supportsProof(previous.target)||previous.query.isEmpty())return null;
        String app=match.group(1)!=null?match.group(1):match.group(2)!=null?match.group(2):match.group(3);
        WakeCommand target=WakeCommand.resolve("open "+app,null,false);
        if(target==null||!target.query.isEmpty())return null;
        return WakeCommand.search(target.target,previous.query);
    }
}
