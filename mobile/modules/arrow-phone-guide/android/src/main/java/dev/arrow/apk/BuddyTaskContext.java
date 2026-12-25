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
    // Volatile user-authored objective, never an Android grant, old action, or row identity.
    enum ContinuationKind {
        PLACE(WakeCommand.Target.MAPS),ARTIST(WakeCommand.Target.SPOTIFY),ALBUM(WakeCommand.Target.SPOTIFY),LATEST_VIDEO(WakeCommand.Target.YOUTUBE);
        final WakeCommand.Target target;
        ContinuationKind(WakeCommand.Target target){this.target=target;}
    }
    private static final class Continuation {
        final ContinuationKind kind; final WakeCommand source; final long owner,epoch,stop;
        final int window; boolean waiting;
        Continuation(ContinuationKind kind,WakeCommand source,long owner,long epoch,long stop,int window){
            this.kind=kind;this.source=source;this.owner=owner;this.epoch=epoch;this.stop=stop;this.window=window;
        }
    }
    private Continuation pendingContinuation;
    static boolean continuationRequested(String raw){
        String s=WakeCommand.normalize(raw).toLowerCase(java.util.Locale.ROOT).replaceFirst("^(?:arrow|ऐरो|एरो)[, ]+","");
        return s.matches("continue|continue this task|continue (?:where we (?:left off|stopped)|(?:the |my )?(?:previous|last) task)|resume (?:the |my )?(?:previous|last) task|wahi (?:kaam )?continue karo|jahan ruke the wahi se chalu karo|jahan ruke the wahi se continue karo|पिछला काम जारी रखो|जहाँ रुके थे वहीं से जारी रखो");
    }
    /** Only a verified typed parent goal and a not-yet-attempted next action
     * may stage this checkpoint. No unverified/unknown outcome qualifies. */
    boolean armContinuation(ContinuationKind kind,long owner,int observedWindow,long stop,long now){
        forgetContinuation();
        if(kind==null||owner<0||stop<0||!matches(observedWindow,now)||search.target!=kind.target||channel!=(kind==ContinuationKind.LATEST_VIDEO))return false;
        pendingContinuation=new Continuation(kind,search,owner,generation,stop,observedWindow);return true;
    }
    private boolean liveContinuation(Continuation r,long stop,long now){
        return r!=null&&r.stop==stop&&matches(r.window,now)&&r.source==search&&r.epoch==generation;
    }
    /** Called only on a read/review timeout or an unresolved exact result before
     * attempted dispatch. A later Continue is a new explicitly reviewed action. */
    boolean suspendContinuation(long owner,long stop,long now){
        var r=pendingContinuation;
        if(r==null||r.owner!=owner||r.waiting||!liveContinuation(r,stop,now)){forgetContinuation();return false;}
        r.waiting=true;return true;
    }
    void finishContinuation(long owner,long stop,long now){
        var r=pendingContinuation;
        if(r!=null&&(!liveContinuation(r,stop,now)||(r.owner==owner&&!r.waiting)))forgetContinuation();
    }
    void forgetContinuation(){pendingContinuation=null;}
    ContinuationKind continueContinuation(WakeCommand.Target foreground,int observedWindow,long newOwner,long stop,long now){
        var r=pendingContinuation;forgetContinuation();
        return r!=null&&r.waiting&&newOwner>r.owner&&r.kind.target==foreground&&r.window==observedWindow&&
            liveContinuation(r,stop,now)?r.kind:null;
    }

    void clear(){
        generation++;
        forgetContinuation();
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

    /** Pure review lease: only timing, current-window agreement and event category.
     * No event payload, content, titles, app list or geometry is retained. */
    static final class WindowReviewFence {
        private final long opened;
        private boolean ended;
        WindowReviewFence(long opened){this.opened=opened;}
        boolean alive(long now){return !ended&&opened>=0&&now>=opened&&now-opened<12_000;}
        void event(long now,boolean sameForeground,boolean appStateTransition,boolean arrowOverlay){
            if(!alive(now)||!sameForeground||(appStateTransition&&!arrowOverlay))ended=true;
        }
        boolean consume(long now,boolean sameForeground,boolean leaseCurrent){
            boolean permitted=alive(now)&&sameForeground&&leaseCurrent;ended=true;return permitted;
        }
    }

    /** App ownership is separate from a query or a descriptive history receipt.
     * Only separately verified, explicitly requested public launches are retained.
     * A return offer never contains a search, element, URL, screen title or intent. */
    static final class AppTrail {
        private static final long LAUNCH_TTL=10_000, REVIEW_TTL=12_000;
        private static final class AppRef {
            final WakeCommand.Target app; final int window; final long at;
            AppRef(WakeCommand.Target app,int window,long at){this.app=app;this.window=window;this.at=at;}
        }
        private AppRef current,previous;
        private WakeCommand.Target pending;
        private AppRef pendingOrigin;
        private long pendingAt,owner=-1,generation;
        static boolean supported(WakeCommand.Target app){return supportsProof(app)||app==WakeCommand.Target.CHROME;}
        void clear(){generation++;current=previous=pendingOrigin=null;pending=null;owner=-1;}
        void expire(long now){
            if(pending!=null && (now<pendingAt||now-pendingAt>=LAUNCH_TTL)){clear();return;}
            if(!fresh(current,now))current=null;
            if(!fresh(previous,now))previous=null;
            if(!fresh(pendingOrigin,now))pendingOrigin=null;
        }
        private static boolean fresh(AppRef r,long now){return r!=null&&now>=r.at&&now-r.at<TTL;}
        WakeCommand.Target source(long now){expire(now);return pending==null&&current!=null?current.app:null;}
        boolean matches(WakeCommand.Target app,int window,long now){return source(now)==app&&app!=null&&current.window==window;}
        void begin(WakeCommand.Target target,int originWindow,long ticket,long now){
            expire(now);
            // An unverified intermediate destination or manual app switch breaks the chain.
            if(pending!=null||current==null||current.window!=originWindow){current=previous=null;}
            if(!supported(target)||ticket<0||now<0){clear();return;}
            generation++;
            pending=target;pendingAt=now;owner=ticket;
            pendingOrigin=current==null?null:current.app!=target?current:previous;
            current=previous=null;
        }
        boolean verified(WakeCommand.Target target,int actualWindow,long ticket,long now){
            expire(now);
            if(pending!=target||owner!=ticket||actualWindow<0||!supported(target))return false;
            current=new AppRef(target,actualWindow,now);
            previous=fresh(pendingOrigin,now)&&pendingOrigin.app!=target?pendingOrigin:null;
            pending=null;pendingOrigin=null;owner=-1;generation++;return true;
        }
        void abandon(){if(pending!=null)clear();}
        static final class ReturnReview{
            private final AppTrail owner;
            private final AppRef source,previous;
            private final long generation,at;
            private boolean spent;
            final WakeCommand command;
            ReturnReview(AppTrail owner,AppRef source,AppRef previous,long generation,long at,WakeCommand command){
                this.owner=owner;this.source=source;this.previous=previous;this.generation=generation;this.at=at;this.command=command;
            }
            WakeCommand.Target origin(){return source.app;}
        }
        ReturnReview propose(int originWindow,long now){
            expire(now);
            if(pending!=null||current==null||previous==null||current.window!=originWindow)return null;
            WakeCommand cmd=WakeCommand.resolve("open "+previous.app.label,null,false);
            return cmd!=null&&cmd.target==previous.app&&cmd.query.isEmpty()?new ReturnReview(this,current,previous,generation,now,cmd):null;
        }
        WakeCommand consume(ReturnReview r,int liveWindow,long now){
            if(r==null||r.owner!=this||r.spent)return null;
            r.spent=true;expire(now);
            boolean valid=pending==null&&current==r.source&&previous==r.previous&&r.generation==generation&&
                current.window==liveWindow&&now>=r.at&&now-r.at<REVIEW_TTL;
            if(valid)generation++; // sibling reviews of this same app chain also become stale
            return valid?r.command:null;
        }
    }
    enum PrivacyRequest { NONE, FORGET, PRIVATE }
    static PrivacyRequest privacyRequest(String raw){
        String s=WakeCommand.normalize(raw).toLowerCase(java.util.Locale.ROOT);
        return switch(s){
            case "forget this conversation","forget this session","yeh conversation bhool jao","यह बातचीत भूल जाओ" -> PrivacyRequest.FORGET;
            case "start a private session","start private session","private session shuru karo","प्राइवेट सेशन शुरू करो" -> PrivacyRequest.PRIVATE;
            default -> PrivacyRequest.NONE;
        };
    }

    /** A history receipt is a description of a native observation, never an element ID,
     * authority to perform an action, transcript, screen title or durable search log.
     * Only an already validated user-supplied search may be retained. Per Buddy instance. */
    static final class Readback {
        enum Kind { APPLICATION, RESULTS, CHANNEL, PLAYING, PAUSED, ARTIST, ALBUM, PLACE }
        private static final class Ref {
            final Kind kind; final WakeCommand.Target app; final String userQuery; final long at;
            Ref(Kind k,WakeCommand.Target a,String q,long t){kind=k;app=a;userQuery=q;at=t;}
        }
        private Ref currentSearch, priorSearch, media, detail, currentApp, priorApp;
        // Never a string from the tree, never a target. Set only after per-item human
        // consent and an independent exact player match of words the user supplied.
        private String approvedTitle;private int titleWindow=-1;
        void forgetTitle(){approvedTitle=null;titleWindow=-1;}
        boolean titleWindowMatches(String phrase,int visibleWindow){
            return !MEDIA.matcher(WakeCommand.normalize(phrase)).matches()||approvedTitle==null||titleWindow==visibleWindow;
        }
        void rememberMatchedTitle(String candidate,int window,int state,long now){
            forgetTitle();if(window<0||now<0||(state!=1&&state!=2)||!validTitle(candidate))return;
            media=new Ref(state==1?Kind.PLAYING:Kind.PAUSED,WakeCommand.Target.YOUTUBE,null,now);
            approvedTitle=candidate;titleWindow=window;
        }
        void clear(){replayEpoch++;currentSearch=priorSearch=media=detail=currentApp=priorApp=null;forgetTitle();}
        private static Ref recent(Ref r,long now){return r!=null&&now>=r.at&&now-r.at<TTL?r:null;}
        void expire(long now){
            currentSearch=recent(currentSearch,now);priorSearch=recent(priorSearch,now);
            media=recent(media,now);if(media==null)forgetTitle();detail=recent(detail,now);
            currentApp=recent(currentApp,now);priorApp=recent(priorApp,now);
        }
        // Only previously approved public app roles have conversational labels. Unknown
        // installed apps, communication, contacts and settings never become retained names.
        void foreground(WakeCommand.Target app,long now){
            expire(now);
            if(now<0 || !supportsProof(app)&&app!=WakeCommand.Target.CHROME)return;
            if(currentApp!=null&&currentApp.app!=app)priorApp=currentApp;
            currentApp=new Ref(Kind.APPLICATION,app,null,now);
        }
        void search(WakeCommand c,boolean channel,long now){
            expire(now);
            if(c==null||!supportsProof(c.target)||WakeCommand.search(c.target,c.query)==null||now<0)return;
            forgetTitle();foreground(c.target,now);
            if(!channel){
                replayEpoch++; // even a freshly verified same query supersedes a pending review
                if(currentSearch!=null&&(!currentSearch.userQuery.equals(c.query)||currentSearch.app!=c.target))
                    priorSearch=currentSearch;
                currentSearch=new Ref(Kind.RESULTS,c.target,c.query,now);
                detail=null;
            }else if(c.target==WakeCommand.Target.YOUTUBE){
                detail=new Ref(Kind.CHANNEL,c.target,c.query,now);
            }
        }
        void witnessed(Kind k,WakeCommand.Target app,String userQuery,long now){
            expire(now); if(now<0)return;
            boolean player=(k==Kind.PLAYING||k==Kind.PAUSED)&&app==WakeCommand.Target.YOUTUBE;
            boolean details=(k==Kind.ARTIST||k==Kind.ALBUM)&&app==WakeCommand.Target.SPOTIFY||
                    k==Kind.PLACE&&app==WakeCommand.Target.MAPS;
            if(!player&&!details)return;
            // Only associate a detail with words from a separately witnessed user search.
            // A player can be verified independently. A search does not prove the video's title.
            String q=currentSearch!=null&&app==currentSearch.app&&currentSearch.userQuery.equals(userQuery)?userQuery:null;
            Ref ref=new Ref(k,app,q,now);
            if(player){forgetTitle();media=ref;}else if(q!=null)detail=ref;
        }
        enum SearchKind { NONE, CURRENT, PREVIOUS }
        static SearchKind replayRequested(String phrase){
            String s=WakeCommand.normalize(phrase).toLowerCase(java.util.Locale.ROOT);
            return switch(s){
                case "repeat search","repeat my verified search","repeat my last verified search","same search","phir se","फिर से","phir se search karo","फिर से सर्च करो" -> SearchKind.CURRENT;
                case "previous search","repeat my previous search","repeat my previous verified search","pichli search","pichli search phir karo",
                    "पिछली सर्च","पिछली सर्च फिर करो" -> SearchKind.PREVIOUS;
                default -> SearchKind.NONE;
            };
        }
        static final class ReplayReview {
            private final Readback owner;private final Ref ref;
            private final int window;private final long opened,epoch;
            private boolean spent;final WakeCommand command;final SearchKind kind;
            ReplayReview(Readback owner,Ref ref,int window,long opened,long epoch,WakeCommand command,SearchKind kind){
                this.owner=owner;this.ref=ref;this.window=window;this.opened=opened;this.epoch=epoch;this.command=command;this.kind=kind;
            }
        }
        private long replayEpoch;
        ReplayReview replay(SearchKind kind,WakeCommand.Target app,int window,long now){
            expire(now);
            if(kind==SearchKind.NONE||window<0||app==null)return null;
            Ref ref=kind==SearchKind.CURRENT?currentSearch:priorSearch;
            if(ref==null||ref.app!=app||ref.userQuery==null)return null;
            WakeCommand command=WakeCommand.search(app,ref.userQuery);
            return command!=null?new ReplayReview(this,ref,window,now,replayEpoch,command,kind):null;
        }
        WakeCommand consumeReplay(ReplayReview r,WakeCommand.Target app,int window,long now){
            if(r==null||r.owner!=this||r.spent)return null;
            r.spent=true;expire(now);
            Ref current=r.kind==SearchKind.CURRENT?currentSearch:priorSearch;
            if(r.epoch!=replayEpoch||current==null||current!=r.ref||app!=current.app||r.window!=window||
                now<r.opened||now-r.opened>=12_000)return null;
            replayEpoch++;
            return r.command;
        }
        private static final Pattern LAST_APP=Pattern.compile("(?iu)(?:what app (?:was i using|did i open)|which app did i (?:last )?open|maine kaunsi app kholi|मैंने कौन सी ऐप खोली)");
        private static final Pattern BEFORE_APP=Pattern.compile("(?iu)(?:which app did i use before (?:this|that)|what was my previous app|pichli app kaunsi thi|पिछली ऐप कौन सी थी)");
        private static final Pattern MEDIA=Pattern.compile("(?iu)(?:what (?:was i watching|did i watch|video was i watching)|main kya dekh raha tha|मैं क्या देख रहा था)");
        private static final Pattern PRIOR=Pattern.compile("(?iu)(?:what (?:was my previous search|did i search before that)|pichli search kya thi|पिछली सर्च क्या थी)");
        private static final Pattern LAST=Pattern.compile("(?iu)(?:what (?:was my last verified search|did i (?:last )?search(?: for)?)|last verified search|maine kya search kiya|मैंने क्या सर्च किया)");
        private static final Pattern DETAIL=Pattern.compile("(?iu)(?:which (?:channel|place|artist|album) did i open|which result did i open|maine kaunsa result khola|मैंने कौन सा रिज़ल्ट खोला)");
        private Ref requestedDetail(String phrase){
            if(detail==null)return null;
            for(Kind k:new Kind[]{Kind.CHANNEL,Kind.PLACE,Kind.ARTIST,Kind.ALBUM})
                if(phrase.toLowerCase(java.util.Locale.ROOT).startsWith("which "+k.name().toLowerCase(java.util.Locale.ROOT)+" "))
                    return detail.kind==k?detail:null;
            return detail; // Generic "which result" can accurately name the observed category.
        }
        String wordOwner(String raw,long now){
            expire(now);String p=WakeCommand.normalize(raw);
            if(MEDIA.matcher(p).matches()&&approvedTitle!=null)return WakeCommand.Target.YOUTUBE.pkg;
            Ref r=DETAIL.matcher(p).matches()?requestedDetail(p):PRIOR.matcher(p).matches()?priorSearch:LAST.matcher(p).matches()?currentSearch:null;
            return r==null?null:r.app.pkg;
        }
        String answer(String raw,long now,boolean showUserWords){
            expire(now); String p=WakeCommand.normalize(raw);
            boolean latest=LAST_APP.matcher(p).matches(),before=BEFORE_APP.matcher(p).matches();
            if(latest||before){
                Ref application=before?priorApp:currentApp;
                return application==null?"No recent verified app to recall.":
                    (before?"Previous verified app: ":"Last verified app: ")+application.app.label+".";
            }
            if(MEDIA.matcher(p).matches())return media==null?"No recent verified video playback.":
                "Last verified: YouTube player "+(media.kind==Kind.PAUSED?"paused.":"playing.")+
                (approvedTitle==null?" Video title not retained.":showUserWords?" Your matched title: "+approvedTitle:" Title hidden outside the reviewed YouTube window.");
            boolean previous=PRIOR.matcher(p).matches(),last=LAST.matcher(p).matches(),which=DETAIL.matcher(p).matches();
            if(!previous&&!last&&!which)return null;
            Ref r=which?requestedDetail(p):previous?priorSearch:currentSearch;
            if(r==null)return which?"No recent verified result opened.":"No recent verified search.";
            String label=which?r.kind.name().toLowerCase(java.util.Locale.ROOT):"search";
            return "Verified "+r.app.label+" "+label+(showUserWords&&r.userQuery!=null?": "+r.userQuery:".");
        }
    }

    /** Typed replacement: an exact user-supplied query in the same previously verified app.
     * Never inherits a tap/row/ID, or replays the original request. Single use even on rejection. */
    private long generation;
    private static final Pattern TITLE=Pattern.compile("(?iu)(?:check|remember) (?:this )?(?:youtube|video) title[: ]+(.{2,64})|(?:यह यूट्यूब शीर्षक (?:जाँचो|याद रखो))[: ]+(.{2,64})");
    static boolean validTitle(String s){
        return s!=null && s.length()>=2 && s.length()<=64 && WakeCommand.search(WakeCommand.Target.YOUTUBE,s)!=null &&
            !BuddyRoute.compound(s)&&!WakeConversation.stop(s)&&!s.matches("(?iu).*(?:^| )(?:send|pay|buy|delete|subscribe|share|call|otp|पासवर्ड|भेजो|खरीदो)(?: |$).*");
    }
    static boolean asksTitleCheck(String raw){String s=WakeCommand.normalize(raw).toLowerCase(java.util.Locale.ROOT);
        return s.matches("(?:(?:check|remember) (?:this )?(?:youtube|video) title|यह यूट्यूब शीर्षक (?:जाँचो|याद रखो))(?::| |$).*");
    }
    static String proposedTitle(String raw){if(!validSpeech(raw))return null;
        Matcher m=TITLE.matcher(WakeCommand.normalize(raw));if(!m.matches())return null;
        String s=m.group(1)==null?m.group(2):m.group(1);return validTitle(s)?s:null;
    }
    static boolean wantsToKeepTitle(String raw){
        String p=WakeCommand.normalize(raw);return p.toLowerCase(java.util.Locale.ROOT).startsWith("remember ")||p.startsWith("यह यूट्यूब शीर्षक याद रखो");
    }
    static boolean forgetTitleRequested(String raw){
        return WakeCommand.normalize(raw).matches("(?iu)forget (?:that|this|the) (?:youtube|video) title|यह वीडियो शीर्षक भूल जाओ");
    }

    static final class Correction {
        private final long epoch; final WakeCommand source,replacement; final int window; private boolean spent;
        Correction(long epoch,WakeCommand source,WakeCommand r,int w){this.epoch=epoch;this.source=source;replacement=r;window=w;}
    }
    private static final Pattern CORRECTION=Pattern.compile("(?iu)(?:(?:actually(?:[, ]+i meant)?|no[, ]+i meant|i meant|nahi[, ]+(?:mera matlab|maine kaha)|मेरा मतलब(?: था)?)\\s*[, :]+)(.{1,100})");
    static boolean correctionRequested(String phrase){return CORRECTION.matcher(WakeCommand.normalize(phrase)).matches();}
    Correction correct(String phrase,int currentWindow,long now){
        Matcher m=CORRECTION.matcher(WakeCommand.normalize(phrase));
        if(!matches(currentWindow,now)||!m.matches())return null;
        String q=m.group(1).trim();
        if(BuddyRoute.compound(q)||WakeCommand.resolve(q,null,false)!=null||WakeConversation.stop(q)||WakeConversation.pauseInput(q)||
            q.matches("(?iu).*(?:^| )(?:send|pay|delete|call|open|share|grant|buy|then|खोलो|भेजो|मिटाओ)(?: |$).*"))return null;
        WakeCommand r=WakeCommand.search(search.target,q);
        return r==null||r.query.equalsIgnoreCase(search.query)?null:new Correction(generation,search,r,currentWindow);
    }
    WakeCommand consume(Correction c,int liveWindow,long now){
        if(c==null||c.spent)return null;c.spent=true;
        return c.epoch==generation&&matches(liveWindow,now)&&liveWindow==c.window&&search==c.source?c.replacement:null;
    }

    /** A process-only projection of an explicitly saved first-party preference.
     * The encrypted JS repository is canonical. No second disk store or learnt app inventory.
     * Loading never launches; a visible review must still be consumed exactly once. */
    static final class MusicPreference {
        static final MusicPreference active=new MusicPreference();
        static final long TTL=30*60_000L;
        private long epoch;private long loaded=-1;private long readAt=-1;private boolean reading;
        private WakeCommand.Target target;
        synchronized void clear(){epoch++;loaded=-1;target=null;reading=false;readAt=-1;}
        synchronized long begin(long now){clear();readAt=now;reading=now>=0;return epoch;}
        synchronized boolean load(long token,String value,long now){
            if(token!=epoch||!reading)return false;
            reading=false;
            if(now<readAt||now-readAt>=10_000)return false;
            if("spotify".equals(value))target=WakeCommand.Target.SPOTIFY;
            else if("youtube".equals(value))target=WakeCommand.Target.YOUTUBE;
            else return value!=null&&value.isEmpty(); // memory off/unknown fails closed
            loaded=now;return true;
        }
        private static final Pattern MUSIC=Pattern.compile("(?iu)(?:find|search(?: for)?) (.+?) (?:in|on) my (?:preferred )?music app|(?:search (?:my )?music(?: app)? for|find (?:a )?song (?:called|named)) (.+)|(?:mere music app (?:par|pe)|मेरे म्यूज़िक ऐप पर) (.+?) (?:search karo|सर्च करो)");
        private static final Pattern OPEN=Pattern.compile("(?iu)(?:open my (?:preferred )?music app|mera music app kholo|मेरा म्यूज़िक ऐप खोलो)");
        static boolean requested(String p){String clean=WakeCommand.normalize(p);return OPEN.matcher(clean).matches()||MUSIC.matcher(clean).matches();}
        static final class Proposal {
            private final MusicPreference owner;private final long epoch,at;private boolean spent;final WakeCommand command;
            private Proposal(MusicPreference o,long e,long n,WakeCommand c){owner=o;epoch=e;at=n;command=c;}
        }
        private boolean fresh(long now){return target!=null&&loaded>=0&&now>=loaded&&now-loaded<TTL;}
        synchronized void expire(long ticket,long now){if(ticket==epoch && loaded>=0 && !fresh(now))clear();}
        static boolean asksPreference(String phrase){
            String s=WakeCommand.normalize(phrase).toLowerCase(java.util.Locale.ROOT);
            return s.matches("(?:(?:what|which) is my (?:preferred|saved) music app|which music app did i (?:choose|save)|mera (?:preferred |saved )?music app (?:kya|kaunsa) hai|मेरा (?:पसंदीदा )?म्यूज़?िक ऐप कौन सा है)");
        }
        synchronized String recall(long now){
            if(!fresh(now)){if(loaded>=0)clear();return "No current music preference is available to this Buddy.";}
            return "Your saved music app is "+target.label+".";
        }
        synchronized Proposal propose(String phrase,long now){
            if(!fresh(now)){clear();return null;}
            String p=WakeCommand.normalize(phrase);WakeCommand c;
            if(OPEN.matcher(p).matches())c=WakeCommand.resolve("open "+target.label,null,false);
            else{
                Matcher m=MUSIC.matcher(p);if(!m.matches())return null;
                String q=m.group(1)!=null?m.group(1):m.group(2)!=null?m.group(2):m.group(3);
                if(BuddyRoute.compound(q)||WakeConversation.stop(q)||WakeCommand.resolve(q,null,false)!=null)return null;
                c=WakeCommand.search(target,q);
            }
            return c==null?null:new Proposal(this,epoch,now,c);
        }
        synchronized WakeCommand consume(Proposal p,long now){
            if(p==null||p.owner!=this||p.spent)return null;p.spent=true;
            return fresh(now)&&p.epoch==epoch&&now>=p.at&&now-p.at<12_000&&p.command.target==target?p.command:null;
        }
    }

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
