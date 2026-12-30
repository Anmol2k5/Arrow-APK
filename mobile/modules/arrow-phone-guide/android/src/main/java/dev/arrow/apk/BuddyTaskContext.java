package dev.arrow.apk;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Short-lived, in-memory evidence for one voice session. Never stores a UI node or tap. */
final class BuddyTaskContext {
    static final long TTL=60_000;
    // Shared native Assist destination history is separate from Buddy's Readback.
    // A late verification may not resurrect a previous opt-in after privacy revocation.
    static final class DestinationMemory {
        private Object permit;
        synchronized void enable(boolean enabled){
            if(!enabled)permit=null;
            else if(permit==null)permit=new Object();
        }
        synchronized boolean enabled(){return permit!=null;}
        synchronized Object writer(){return permit;}
        synchronized boolean accepts(Object issued){return issued!=null&&issued==permit;}
        synchronized void forget(){permit=null;}
    }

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
    /** Read-only explanation of an unfinished, undispatched next objective. Never renews
     * its TTL, saves a grant, exposes the query, or asserts that the screen is still current. */
    String pendingRecap(TaskLedger.Question q,long stop,long now,TaskLedger.Presentation f){
        Continuation r=pendingContinuation;
        if(q==TaskLedger.Question.NONE||r==null||!r.waiting||!liveContinuation(r,stop,now))return null;
        if(q==TaskLedger.Question.WHY)return f.words("The next step was not attempted. No new result was verified.",
            "अगला चरण चलाया नहीं गया। कोई नया परिणाम सत्यापित नहीं हुआ।","Agla step try nahi hua. Koi naya result verify nahi hua.");
        String action=switch(r.kind){
            case PLACE->f.words("open the matching place","सही जगह खोलना","sahi jagah kholna");
            case ARTIST->f.words("open the matching artist","सही कलाकार खोलना","sahi artist kholna");
            case ALBUM->f.words("open the matching album","सही एल्बम खोलना","sahi album kholna");
            case LATEST_VIDEO->f.words("find the latest video on the verified channel","सत्यापित चैनल का नवीनतम वीडियो ढूँढना","verified channel ka latest video dhoondhna");
        };
        return f.words("Still unverified: ","अभी सत्यापित नहीं: ","Abhi verify nahi hua: ")+action+
            f.words(". A new review is required to continue.","। जारी रखने से पहले नई समीक्षा ज़रूरी है।",". Continue karne ke liye fresh review zaroori hai.");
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
        if(command==null||!supportsProof(command.target)||!WakeConversation.retainableQuery(command.query)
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

    /**
     * A read-only account of the last selected-app navigation. The writer is bound to the
     * original opted-in local Buddy and Stop generation. The API cannot accept a screen
     * label, query, element, tool call, user instruction or secret. It cannot resume or act.
     * Aggregate verified destinations come from NavigationJourney, NOT an API's dispatch.
     */
    static final class TaskLedger {
        enum Outcome { VERIFIED, PARTIAL, CLARIFY, LIMIT, SCOPE_CHANGED, PROVIDER, UNVERIFIED, TIMED_OUT, ENDED, FAILED }
        enum Question { NONE, SUMMARY, WHY, LEFT }
        static Question question(String raw){
            if(!validSpeech(raw))return Question.NONE;
            String text=WakeCommand.normalize(raw).toLowerCase(java.util.Locale.ROOT);
            return switch(text){
                case "what happened","what happened with the task","what did you verify","what did you finish",
                    "task status","kaam kahan tak hua","kya verify hua","काम कहाँ तक हुआ","क्या पूरा हुआ" -> Question.SUMMARY;
                case "why did it stop","why did the task stop","what went wrong","kyun ruka","kaam kyun ruka",
                    "क्यों रुका","काम क्यों रुका" -> Question.WHY;
                case "what is left","what's left","what remains","what is still pending","kya baaki hai",
                    "kya baki hai","क्या बाकी है","क्या रह गया" -> Question.LEFT;
                default -> Question.NONE;
            };
        }
        private Writer current;
        private Digest digest;
        private record Digest(Outcome outcome,int verified,int dispatched,int done,int total,long time,long stop){}
        void clear(){current=null;digest=null;}
        void expire(long now){
            if(digest!=null&&(now<digest.time||now-digest.time>=TTL))digest=null;
            if(current!=null&&(now<current.at||now-current.at>=90_000))current=null;
        }
        static final class Writer {
            private final TaskLedger owner;private final long at,stop;
            private Writer(TaskLedger owner,long at,long stop){this.owner=owner;this.at=at;this.stop=stop;}
            /** One terminal fact-set; budget, clock, Stop and lease replacement must agree. */
            boolean finish(Outcome result,int verified,int dispatched,int done,int total,long now,long stop){
                owner.expire(now);
                if(owner.current!=this)return false;
                owner.current=null;
                if(result==null||stop!=this.stop||verified<0||verified>24||dispatched<0||dispatched>24||
                    done<0||total<1||total>24||done>total||
                    ((result==Outcome.VERIFIED)!=(done==total))||(result==Outcome.PARTIAL&&done==0))return false;
                owner.digest=new Digest(result,verified,dispatched,done,total,now,stop);return true;
            }
        }
        Writer begin(long now,long stop){
            clear();
            if(now<0||stop<0)return null;
            return current=new Writer(this,now,stop);
        }
        static final class Presentation {
            enum Language { EN, HI, HINGLISH }
            enum Style { DEFAULT, BRIEF, STEPS, PLAIN }
            static final Presentation DEFAULT=new Presentation(Language.EN,Style.DEFAULT);
            final Language language;final Style style;
            private Presentation(Language l,Style s){language=l;style=s;}
            static Presentation parse(String locale,String manner){
                if(locale==null||manner==null)return null;
                Language l=switch(locale){case "", "english"->Language.EN;case "hindi"->Language.HI;case "hinglish"->Language.HINGLISH;default->null;};
                Style s=switch(manner){case ""->Style.DEFAULT;case "brief"->Style.BRIEF;case "step_by_step"->Style.STEPS;case "plain_language"->Style.PLAIN;default->null;};
                return l==null||s==null?null:new Presentation(l,s);
            }
            String words(String en,String hi,String hinglish){
                return language==Language.HI?hi:language==Language.HINGLISH?hinglish:en;
            }
        }
        String answer(Question q,long now,long stop){return answer(q,now,stop,Presentation.DEFAULT);}
        String answer(Question q,long now,long stop,Presentation format){
            if(q==Question.NONE)return null;
            expire(now);if(digest!=null&&digest.stop!=stop||current!=null&&current.stop!=stop)clear();
            if(digest==null)return current==null?
                format.words("No recent reviewed navigation outcome to recall.","हाल का कोई सत्यापित नेविगेशन परिणाम नहीं है।","Koi recent reviewed navigation result nahi hai."):
                format.words("No terminal receipt yet. Check the visible Phone Agent for current progress.","अभी अंतिम परिणाम नहीं मिला। प्रगति फ़ोन एजेंट में देखें।","Final result abhi nahi mila. Phone Agent mein progress dekho.");
            Digest d=digest;
            String progress=d.done+"/"+d.total+format.words(" destinations verified."," लक्ष्य सत्यापित।"," destinations verify hue.");
            String reason=switch(d.outcome){
                case VERIFIED -> format.words("The requested navigation was independently verified.","माँगे गए नेविगेशन की जाँच हो गई।","Requested navigation verify hua.");
                case PARTIAL -> format.words("A leg was verified; later destinations were not.","एक चरण सत्यापित हुआ; आगे के लक्ष्य सत्यापित नहीं हुए।","Ek step verify hua; baad ke destinations verify nahi hue.");
                case CLARIFY -> format.words("No unambiguous next step was established.","अगला चरण स्पष्ट नहीं था।","Agla step clear nahi tha.");
                case LIMIT -> format.words("The planning budget ended.","योजना की सीमा पूरी हो गई।","Planning ki limit poori ho gayi.");
                case SCOPE_CHANGED -> format.words("The reviewed scope changed.","समीक्षा का दायरा बदल गया।","Reviewed scope badal gaya.");
                case PROVIDER -> format.words("The selected reasoning provider was unavailable.","चुना हुआ एआई प्रदाता उपलब्ध नहीं था।","Selected AI provider uplabdh nahi tha.");
                case TIMED_OUT -> format.words("The time limit expired.","समय सीमा समाप्त हो गई।","Time limit khatam ho gayi.");
                case UNVERIFIED -> format.words("The resulting screen was not verified.","बाद की स्क्रीन सत्यापित नहीं हुई।","Result screen verify nahi hui.");
                case ENDED -> format.words("Navigation ended before a final verification receipt.","अंतिम जाँच से पहले नेविगेशन समाप्त हुआ।","Final verification se pehle navigation khatam hua.");
                case FAILED -> format.words("The goal could not be verified.","लक्ष्य सत्यापित नहीं हुआ।","Goal verify nahi hua.");
            };
            if(q==Question.WHY)return format.style==Presentation.Style.BRIEF?reason:reason+" "+progress;
            if(q==Question.LEFT)return d.total==d.done?format.words("Nothing remains in that verified navigation task.",
                "उस सत्यापित कार्य का कोई लक्ष्य बाकी नहीं।","Us verified task ka koi goal baaki nahi."):
                (d.total-d.done)+"/"+d.total+format.words(" destinations unverified. Nothing will be replayed.",
                " लक्ष्य सत्यापित नहीं। कोई चरण दोहराया नहीं जाएगा।"," destinations verify nahi hue. Koi step repeat nahi hoga.");
            if(format.style==Presentation.Style.BRIEF)return progress+" "+reason;
            if(format.style==Presentation.Style.PLAIN)return reason+" "+format.words("Goals I could check: ","जिन लक्ष्यों की पुष्टि हो सकी: ","Jitne goals confirm hue: ")+d.done+"/"+d.total+".";
            if(format.style==Presentation.Style.STEPS)return format.words("Sent","भेजे गए","Bheje")+": "+d.dispatched+
                " · "+format.words("Verified steps","सत्यापित चरण","Verified steps")+": "+d.verified+" · "+progress+" "+reason;
            String stats=format.language==Presentation.Language.EN?"Last leg: "+d.dispatched+(d.dispatched==1?" dispatch, ":" dispatches, ")+d.verified+(d.verified==1?" verified step.":" verified steps."):
                format.words("","अंतिम चरण","Last leg")+": "+format.words("","भेजे गए","sent")+" "+d.dispatched+", "+format.words("","सत्यापित","verified")+" "+d.verified+".";
            return progress+" "+stats+" "+reason;
        }
    }

    /** A history receipt is a description of a native observation, never an element ID,
     * authority to perform an action, transcript, screen title or durable search log.
     * Only an already validated user-supplied search may be retained. Per Buddy instance. */
    static final class Readback {
        enum Kind { APPLICATION, RESULTS, CHANNEL, PLAYING, PAUSED, ARTIST, ALBUM, PLACE }
        private static final class Ref {
            final Kind kind; final WakeCommand.Target app; final String userQuery; final long at; final int window;
            Ref(Kind k,WakeCommand.Target a,String q,long t){this(k,a,q,t,-1);}
            Ref(Kind k,WakeCommand.Target a,String q,long t,int w){kind=k;app=a;userQuery=q;at=t;window=w;}
        }
        final TaskLedger ledger=new TaskLedger();
        private Ref currentSearch, priorSearch, media, detail, currentApp, priorApp;
        // Never a string from the tree, never a target. Set only after per-item human
        // consent and an independent exact player match of words the user supplied.
        private String approvedTitle;private int titleWindow=-1;
        void forgetTitle(){approvedTitle=null;titleWindow=-1;}
        boolean titleWindowMatches(String phrase,int visibleWindow){
            String p=WakeCommand.normalize(phrase);
            if(MEDIA.matcher(p).matches())return approvedTitle==null||titleWindow==visibleWindow;
            Ref r=wordRef(p);
            return r==null||visibleWindow>=0&&r.window==visibleWindow;
        }
        void rememberMatchedTitle(String candidate,int window,int state,long now){
            forgetTitle();if(window<0||now<0||(state!=1&&state!=2)||!validTitle(candidate))return;
            media=new Ref(state==1?Kind.PLAYING:Kind.PAUSED,WakeCommand.Target.YOUTUBE,null,now);
            approvedTitle=candidate;titleWindow=window;
        }
        void clear(){clarification=null;ledger.clear();entities.clear();searches.clear();unidentified.clear();entityEpoch++;replayEpoch++;currentSearch=priorSearch=media=detail=currentApp=priorApp=null;forgetTitle();}
        private static Ref recent(Ref r,long now){return r!=null&&now>=r.at&&now-r.at<TTL?r:null;}
        void expire(long now){
            unidentified.values().removeIf(at->now<at||now-at>=TTL);
            entities.removeIf(e->now<e.at||now-e.at>=TTL);searches.removeIf(e->now<e.at||now-e.at>=TTL);ledger.expire(now);currentSearch=recent(currentSearch,now);priorSearch=recent(priorSearch,now);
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
        void search(WakeCommand c,boolean channel,long now){search(c,channel,-1,now);}
        void search(WakeCommand c,boolean channel,int window,long now){
            expire(now);
            if(c==null||!supportsProof(c.target)||WakeCommand.search(c.target,c.query)==null||now<0)return;
            if(!WakeConversation.retainableQuery(c.query)){clear();return;}
            entityEpoch++;forgetTitle();foreground(c.target,now);
            if(!channel){
                replayEpoch++; // even a freshly verified same query supersedes a pending review
                if(currentSearch!=null&&(!currentSearch.userQuery.equalsIgnoreCase(c.query)||currentSearch.app!=c.target))
                    priorSearch=currentSearch;
                currentSearch=new Ref(Kind.RESULTS,c.target,c.query,now,window);
                if(window>=0)recordSearch(new Entity(Kind.RESULTS,c.target,c.query,window,now));
                else searches.removeIf(e->e.app==c.target); // unknown provenance breaks chronology
                detail=null;
            }else if(c.target==WakeCommand.Target.YOUTUBE){
                detail=new Ref(Kind.CHANNEL,c.target,c.query,now,window);recordEntity(Kind.CHANNEL,c.target,c.query,window,now);
            }
        }
        void witnessed(Kind k,WakeCommand.Target app,String userQuery,long now){witnessed(k,app,userQuery,-1,now);}
        void witnessed(Kind k,WakeCommand.Target app,String userQuery,int window,long now){
            expire(now); if(now<0)return;
            boolean player=(k==Kind.PLAYING||k==Kind.PAUSED)&&app==WakeCommand.Target.YOUTUBE;
            boolean details=(k==Kind.ARTIST||k==Kind.ALBUM)&&app==WakeCommand.Target.SPOTIFY||
                    k==Kind.PLACE&&app==WakeCommand.Target.MAPS;
            if(!player&&!details)return;
            // Only associate a detail with words from a separately witnessed user search.
            // A player can be verified independently. A search does not prove the video's title.
            // Do not join an independently observed detail in window B to words
            // supplied for a search in window A, even inside the same package.
            String q=currentSearch!=null&&app==currentSearch.app&&currentSearch.window==window&&
                    currentSearch.userQuery.equalsIgnoreCase(userQuery)?currentSearch.userQuery:null;
            Ref ref=new Ref(k,app,q,now,window);
            if(player){forgetTitle();media=ref;}
            else if(q!=null){detail=ref;recordEntity(k,app,q,window,now);}
            else {
                // The current detail is real but not identified by verified user words.
                // "That artist" no longer means an older artist in the very same window.
                // Historical "latest verified artist" remains available after explicit review.
                detail=null;entityEpoch++;unidentified.put(k,now);
            }
        }
        /** Historical entity references are names the user supplied and the local verifier
         * matched, not screen contents or live element handles. A new disclosure of a name
         * requires its own labelled review in the verified source window. */
        private record Entity(Kind kind,WakeCommand.Target app,String words,int window,long at){}
        private final java.util.ArrayDeque<Entity> entities=new java.util.ArrayDeque<>(4);
        // Closed role enum and monotonic timestamp only; no contents from an unverified screen.
        private final java.util.EnumMap<Kind,Long> unidentified=new java.util.EnumMap<>(Kind.class);
        // Kept separate so verified searches never evict a verified artist/place/channel.
        // Maximum four recent scoped search receipts across all apps. Consecutive ASR repeats
        // coalesce per app and window; do NOT deduplicate older nonconsecutive events.
        private final java.util.ArrayDeque<Entity> searches=new java.util.ArrayDeque<>(4);
        private void recordSearch(Entity item){
            for(var it=searches.iterator();it.hasNext();){
                Entity newest=it.next();if(newest.app!=item.app)continue;
                if(newest.window==item.window&&newest.words.equalsIgnoreCase(item.words))it.remove();
                break;
            }
            if(searches.size()==4)searches.removeLast();
            searches.addFirst(item);
        }
        private static void put(java.util.ArrayDeque<Entity> list,Entity item){
            list.removeIf(e->e.kind==item.kind&&e.app==item.app&&e.words.equalsIgnoreCase(item.words));
            if(list.size()==4)list.removeLast();
            list.addFirst(item);
        }
        private long entityEpoch;
        private void recordEntity(Kind kind,WakeCommand.Target app,String words,int window,long now){
            if(window<0||!validSpeech(words)||WakeCommand.search(app,words)==null||
                !(kind==Kind.CHANNEL&&app==WakeCommand.Target.YOUTUBE||
                  kind==Kind.PLACE&&app==WakeCommand.Target.MAPS||
                  (kind==Kind.ARTIST||kind==Kind.ALBUM)&&app==WakeCommand.Target.SPOTIFY))return;
            entityEpoch++;
            unidentified.remove(kind);
            put(entities,new Entity(kind,app,words,window,now));
        }
        enum Order { UNIQUE,LATEST,PREVIOUS }
        record EntityRequest(Kind kind,Order order,WakeCommand.Target destination,WakeCommand.Target source,String beforeSubject){
            EntityRequest(Kind kind,Order order,WakeCommand.Target destination,WakeCommand.Target source){this(kind,order,destination,source,null);}
            EntityRequest(Kind kind,Order order,WakeCommand.Target destination){this(kind,order,destination,null);}
        }
        private static Kind entityType(String word){
            return switch(word){
                case "artist","kalakar","कलाकार" -> Kind.ARTIST;
                case "album","एल्बम","अल्बम" -> Kind.ALBUM;
                case "channel","चैनल" -> Kind.CHANNEL;
                case "place","jagah","जगह" -> Kind.PLACE;
                default -> null;
            };
        }
        private static final String ENTITY="(artist|album|channel|place|kalakar|jagah|कलाकार|एल्बम|अल्बम|चैनल|जगह)";
        private static final Pattern EN_ENTITY=Pattern.compile("(?iu)(?:search|find)(?: for)? (?:the |my )?(that|this|same|latest|last|previous|earlier) "+ENTITY+" (?:in|on) (.+)");
        private static final Pattern HI_ENTITY=Pattern.compile("(?iu)(?:ab |अब )?(wahi|usi|pichla|pichli|वही|उसी|पिछला|पिछली) "+ENTITY+" (.+?) (?:par|pe|mein|पर|में) (?:search karo|dhundo|सर्च करो|खोजो)");
        // Use explicitly named public app roles on both sides. The new query is NEVER taken
        // from an on-screen text field. App role + recency choose which verified receipt to
        // propose; the original screen/window and a fresh human review still gate disclosure.
        private static final Pattern QUERY_TRANSFER=Pattern.compile("(?iu)(?:search|find) (?:for )?(?:my |the )?(last|latest|previous|earlier) (.+?) (?:search|query) (?:on|in) (.+)");
        private static final Pattern HI_QUERY_TRANSFER=Pattern.compile("(?iu)(.+?) (?:ki|की) (latest|last|pichli|पिछली|आखिरी) (?:search|सर्च) (.+?) (?:pe|par|पर|में) (?:search karo|dhundo|सर्च करो|खोजो)");
        // A user can name a verified subject as a conversational anchor, instead of
        // guessing how many searches ago it was. Only the last four scoped receipts
        // already in RAM participate. No screen text, new retention, or target handle.
        private static final Pattern TRANSFER_BEFORE=Pattern.compile("(?iu)(?:find|search for) (?:my |the )?(.+?) (?:search|query) before (.+?) (?:on|in) (.+)");
        private static final Pattern ASK_BEFORE=Pattern.compile("(?iu)what did i search(?: for)? (?:on|in) (.+?) before (.+)");
        private static final Pattern HINDI_TRANSFER_BEFORE=Pattern.compile("(?iu)(.+?) (?:pe|par|पर|पे) (.+?) (?:se pehle|se pahle|से पहले) (?:wali|vaali|वाली) (?:search|सर्च|खोज) (.+?) (?:pe|par|पर|पे) (?:search karo|dhundo|सर्च करो|खोजो)");
        private static final Pattern HINDI_ASK_BEFORE=Pattern.compile("(?iu)(?:maine |मैंने )?(.+?) (?:pe|par|पर|पे) (.+?) (?:se pehle|se pahle|से पहले) (?:kya search kiya(?: tha)?|क्या सर्च किया(?: था)?|क्या खोजा(?: था)?)");
        private static EntityRequest before(String phrase,boolean transfer){
            Matcher m=(transfer?TRANSFER_BEFORE:ASK_BEFORE).matcher(phrase);
            if(!m.matches()){m=(transfer?HINDI_TRANSFER_BEFORE:HINDI_ASK_BEFORE).matcher(phrase);if(!m.matches())return null;}
            var app=namedApp(m.group(1));String subject=m.group(2);
            // Keep an invalid match in the read/review path; never execute literal
            // pronouns or send an invalid anchor to another app as a fallback query.
            boolean safe=WakeConversation.retainableQuery(subject)&&!BuddyRoute.compound(subject)&&!WakeConversation.stop(subject);
            return new EntityRequest(Kind.RESULTS,Order.PREVIOUS,transfer?namedApp(m.group(3)):null,safe?app:null,safe?subject:"");
        }
        private static WakeCommand.Target namedApp(String app){
            for(WakeCommand.Target t:WakeCommand.Target.values())if(WakeCommand.searchable(t))
                for(String name:t.names)if(name.equalsIgnoreCase(app))return t;
            return null;
        }
        static EntityRequest entityRequest(String raw){
            if(!validSpeech(raw)||BuddyRoute.compound(raw))return null;
            String p=WakeCommand.normalize(raw).toLowerCase(java.util.Locale.ROOT);
            var relative=before(p,true);if(relative!=null)return relative;
            Matcher qm=QUERY_TRANSFER.matcher(p);
            boolean english=qm.matches();
            if(!english)qm=HI_QUERY_TRANSFER.matcher(p);
            if(english||qm.matches()){
                String order=qm.group(english?1:2);
                var source=namedApp(qm.group(english?2:1));
                return new EntityRequest(Kind.RESULTS,switch(order){
                    case "last","latest","आखिरी" -> Order.LATEST;
                    default -> Order.PREVIOUS;
                },namedApp(qm.group(3)),source);
            }
            Matcher m=EN_ENTITY.matcher(p);if(!m.matches()){m=HI_ENTITY.matcher(p);if(!m.matches())return null;}
            Order o=switch(m.group(1)){
                case "last","latest" -> Order.LATEST;
                case "previous","earlier","pichla","pichli","पिछला","पिछली" -> Order.PREVIOUS;
                default -> Order.UNIQUE;
            };
            WakeCommand.Target destination=namedApp(m.group(3));
            // Return a recognized but unavailable request as well: never search some
            // other app for the LITERAL pronoun if the named destination was unsupported.
            return new EntityRequest(entityType(m.group(2)),o,destination);
        }
        // Holds only a typed request with public app enums. No names, target ids, coordinates,
        // grants, or an open microphone. The existing opted-in local voice owner decides
        // whether a second turn may start; selecting an order still requires a fresh review.
        private record Clarification(EntityRequest request,long turn,long stop,long at,long revision){}
        private Clarification clarification;
        boolean beginClarification(EntityRequest r,long turn,long stop,long now){
            clarification=null;
            if(turn<0||turn==Long.MAX_VALUE||stop<0||now<0||resolve(r,now).state!=Resolution.AMBIGUOUS)return false;
            clarification=new Clarification(r,turn,stop,now,entityEpoch);return true;
        }
        EntityRequest requestForTurn(String phrase,long turn,long stop,long now){
            var pending=clarification;clarification=null;
            var explicit=entityRequest(phrase);
            if(explicit!=null||pending==null)return explicit;
            Order selected=switch(WakeCommand.normalize(phrase).toLowerCase(java.util.Locale.ROOT)){
                case "latest","latest one","the latest one","most recent","sabse naya","सबसे नया","आखिरी वाला" -> Order.LATEST;
                case "previous","previous one","the previous one","earlier one","pichla wala","pichli wali","पिछला वाला","पिछली वाली" -> Order.PREVIOUS;
                default -> null;
            };
            if(selected==null)return null;
            // An expired reply is not reinterpreted as a new navigation instruction by
            // another router. Produces an unsupported request, never a destination.
            boolean live=turn==pending.turn+1 && stop==pending.stop && now>=pending.at&&now-pending.at<12_000 &&
                entityEpoch==pending.revision&&resolve(pending.request,now).state==Resolution.AMBIGUOUS;
            return new EntityRequest(pending.request.kind,selected,live?pending.request.destination:null,pending.request.source);
        }
        enum Resolution { OK,MISSING,AMBIGUOUS,UNSUPPORTED }
        record EntityResolution(Resolution state,WakeCommand.Target source,int sourceWindow){}
        private Entity selected(EntityRequest r){
            if(r.beforeSubject!=null){
                if(r.kind!=Kind.RESULTS||!supportsProof(r.source)||r.beforeSubject.isEmpty())return null;
                Entity anchor=null;
                for(Entity e:searches)if(e.app==r.source){
                    if(anchor!=null)return e.window==anchor.window?e:null;
                    if(e.words.equalsIgnoreCase(r.beforeSubject))anchor=e;
                }
                return null;
            }
            Entity first=null,second=null;
            for(Entity e:r.kind==Kind.RESULTS?searches:entities)if(e.kind==r.kind&&(r.source==null||r.source==e.app)){
                if(first==null)first=e;else if(r.kind!=Kind.RESULTS||!first.words.equalsIgnoreCase(e.words)){second=e;break;}
            }
            return switch(r.order){
                case PREVIOUS -> second;
                case LATEST -> first;
                case UNIQUE -> second==null?first:null;
            };
        }
        EntityResolution resolve(EntityRequest r,long now){
            expire(now);
            if(r==null||r.destination==null||r.kind==null||r.order==null||r.kind==Kind.RESULTS&&!supportsProof(r.source))
                return new EntityResolution(Resolution.UNSUPPORTED,null,-1);
            if(r.order==Order.UNIQUE&&unidentified.containsKey(r.kind))return new EntityResolution(Resolution.MISSING,null,-1);
            var e=selected(r);
            if(e==null){
                boolean ambiguous=r.order==Order.UNIQUE&&entities.stream().filter(x->x.kind==r.kind).count()>1;
                return new EntityResolution(ambiguous?Resolution.AMBIGUOUS:Resolution.MISSING,null,-1);
            }
            return new EntityResolution(Resolution.OK,e.app,e.window);
        }
        static final class EntityReview {
            private final Readback owner;private final Entity entity;private final EntityRequest request;
            final WakeCommand command;private final long epoch,at;private boolean used;
            EntityReview(Readback owner,Entity e,EntityRequest r,WakeCommand command,long epoch,long at){
                this.owner=owner;entity=e;request=r;this.command=command;this.epoch=epoch;this.at=at;
            }
        }
        EntityReview reviewEntity(EntityRequest r,WakeCommand.Target source,int window,long now){
            var result=resolve(r,now);
            if(result.state!=Resolution.OK||result.source!=source||window<0||result.sourceWindow!=window)return null;
            Entity e=selected(r);WakeCommand cmd=WakeCommand.search(r.destination,e.words);
            return cmd==null?null:new EntityReview(this,e,r,cmd,entityEpoch,now);
        }
        WakeCommand consumeEntity(EntityReview r,WakeCommand.Target source,int window,long now){
            expire(now);if(r==null||r.owner!=this||r.used)return null;
            r.used=true;
            if(r.epoch!=entityEpoch||now<r.at||now-r.at>=12_000||source!=r.entity.app||window!=r.entity.window||
                    selected(r.request)!=r.entity)return null;
            entityEpoch++;return r.command;
        }
        enum SearchKind { NONE, CURRENT, PREVIOUS }
        static SearchKind replayRequested(String phrase){
            String s=WakeCommand.normalize(phrase).toLowerCase(java.util.Locale.ROOT);
            // Route a corrected reference to a verified search receipt, never a literal
            // "previous search" query. Keep ordinary arbitrary names out of this grammar.
            s=s.replaceFirst("^(?:actually(?:[, ]+i meant)?|no[, ]+i meant|i meant|nahi[, ]+mera matlab|मेरा मतलब(?: था)?)[, :]+","")
                .replaceFirst("^(?:the|my) ","");
            return switch(s){
                case "last search again","last verified search","wahi wali search","वही वाली सर्च",
                     "repeat search","repeat my verified search","repeat my last verified search","same search","phir se","फिर से","phir se search karo","फिर से सर्च करो" -> SearchKind.CURRENT;
                case "no, use my previous search","nahi, meri pichli search","नहीं, मेरी पिछली सर्च","search before that","search before this","pichli wali search","पिछली वाली सर्च",
                    "previous search","repeat my previous search","repeat my previous verified search","pichli search","pichli search phir karo",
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
            if(ref==null||ref.app!=app||ref.userQuery==null||ref.window>=0&&window!=ref.window)return null;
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
        // Descriptive question; never a search, navigation proposal or execution receipt.
        private static final Pattern ASK_QUERY=Pattern.compile("(?iu)what was my (latest|last|earlier|previous) (.+?) (?:search|query)");
        private static final Pattern ASK_HI_QUERY=Pattern.compile("(?iu)(.+?) (?:ki|की) (last|latest|pichli|पिछली|आखिरी) (?:search|सर्च) (?:kya thi|क्या थी)");
        private static EntityRequest searchQuestion(String p){
            if(LAST.matcher(p).matches() || PRIOR.matcher(p).matches())return null;
            var relative=before(p,false);if(relative!=null)return relative;
            Matcher m=ASK_QUERY.matcher(p);boolean en=m.matches();
            if(!en){m=ASK_HI_QUERY.matcher(p);if(!m.matches())return null;}
            String order=m.group(en?1:2).toLowerCase(java.util.Locale.ROOT);
            return new EntityRequest(Kind.RESULTS,switch(order){
                case "last","latest","आखिरी" -> Order.LATEST;
                default -> Order.PREVIOUS;
            },null,namedApp(m.group(en?2:1)));
        }
        private Entity recalledSearch(EntityRequest r){return supportsProof(r.source)?selected(r):null;}
        private Ref wordRef(String p){
            var q=searchQuestion(p);
            if(q!=null){var e=recalledSearch(q);return e==null?null:new Ref(Kind.RESULTS,e.app,e.words,e.at,e.window);}
            return DETAIL.matcher(p).matches()?requestedDetail(p):PRIOR.matcher(p).matches()?priorSearch:LAST.matcher(p).matches()?currentSearch:null;
        }
        String wordOwner(String raw,long now){
            expire(now);String p=WakeCommand.normalize(raw);
            if(MEDIA.matcher(p).matches()&&approvedTitle!=null)return WakeCommand.Target.YOUTUBE.pkg;
            Ref r=wordRef(p);
            return r==null?null:r.app.pkg;
        }
        String answer(String raw,long now,boolean showUserWords){
            expire(now); String p=WakeCommand.normalize(raw);
            var q=searchQuestion(p);
            if(q!=null){
                var e=recalledSearch(q);
                return e==null?"No matching recent verified search for that app.":
                    "Verified "+e.app.label+" search"+(showUserWords?": "+e.words:".");
            }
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
        return s!=null && s.length()>=2 && s.length()<=64 && WakeConversation.retainableQuery(s) &&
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
        private final long epoch,ticket,opened; final WakeCommand source,replacement; final int window; private boolean spent;
        Correction(long epoch,long ticket,long now,WakeCommand source,WakeCommand r,int w){
            this.epoch=epoch;this.ticket=ticket;opened=now;this.source=source;replacement=r;window=w;
        }
    }
    private static final Pattern CORRECTION=Pattern.compile("(?iu)(?:(?:actually(?:[, ]+i meant)?|no[, ]+i meant|i meant|nahi[, ]+(?:mera matlab|maine kaha)|मेरा मतलब(?: था)?)\\s*[, :]+)(.{1,100})");
    private long correctionTicket;
    static boolean correctionRequested(String phrase){String p=WakeCommand.normalize(phrase);
        return CORRECTION.matcher(p).matches()&&revisedDestination(p)==null&&
            Readback.replayRequested(p)==Readback.SearchKind.NONE;}
    Correction correct(String phrase,int currentWindow,long now){
        long ticket=++correctionTicket; // a new correction supersedes even a pending invalid correction
        Matcher m=CORRECTION.matcher(WakeCommand.normalize(phrase));
        if(!matches(currentWindow,now)||!m.matches())return null;
        String q=m.group(1).trim();
        // An unresolved deictic reference is not literal replacement query text.
        // The caller can ask for actual words instead of searching for "the second one".
        if(Readback.replayRequested(phrase)!=Readback.SearchKind.NONE||
            q.matches("(?iu)(?:(?:the |that )?(?:first|second|third|other|previous|same|last|next)(?: one| result| video| tab| channel| search)?|it|that|this|something else|somewhere else|(?:pehla|pahla|doosra|dusra|doosri|dusri|teesra|pichla|wahi|woh|पहला|दूसरा|दूसरी|तीसरा|पिछला|पिछली|वही|वो)(?: wala| wali| वाला| वाली)?)"))return null;
        if(BuddyRoute.compound(q)||WakeCommand.resolve(q,null,false)!=null||WakeConversation.stop(q)||WakeConversation.pauseInput(q)||
            q.matches("(?iu).*(?:^| )(?:send|pay|delete|call|open|share|grant|buy|then|खोलो|भेजो|मिटाओ)(?: |$).*"))return null;
        WakeCommand r=WakeCommand.search(search.target,q);
        return r==null||!WakeConversation.retainableQuery(q)||r.query.equalsIgnoreCase(search.query)?null:new Correction(generation,ticket,now,search,r,currentWindow);
    }
    WakeCommand consume(Correction c,int liveWindow,long now){
        if(c==null||c.spent)return null;c.spent=true;
        return c.epoch==generation&&c.ticket==correctionTicket&&now>=c.opened&&now-c.opened<12_000&&matches(liveWindow,now)&&liveWindow==c.window&&search==c.source?c.replacement:null;
    }

    /** A process-only projection of an explicitly saved first-party preference.
     * The encrypted JS repository is canonical. No second disk store or learnt app inventory.
     * Loading never launches; a visible review must still be consumed exactly once. */
    static final class MusicPreference {
        static final MusicPreference active=new MusicPreference();
        static final long TTL=30*60_000L;
        private long epoch;private long loaded=-1;private long readAt=-1;private boolean reading;
        private WakeCommand.Target target;
        private TaskLedger.Presentation presentation=TaskLedger.Presentation.DEFAULT;
        synchronized void clear(){epoch++;loaded=-1;target=null;presentation=TaskLedger.Presentation.DEFAULT;reading=false;readAt=-1;}
        synchronized long begin(long now){clear();readAt=now;reading=now>=0;return epoch;}
        synchronized boolean load(long token,String value,long now){return load(token,value,"","",now);}
        synchronized boolean load(long token,String value,String locale,String style,long now){
            if(token!=epoch||!reading)return false;
            reading=false;
            if(now<readAt||now-readAt>=10_000)return false;
            var display=TaskLedger.Presentation.parse(locale,style);
            if(display==null||value==null||!value.isEmpty()&&!"spotify".equals(value)&&!"youtube".equals(value))return false;
            target="spotify".equals(value)?WakeCommand.Target.SPOTIFY:"youtube".equals(value)?WakeCommand.Target.YOUTUBE:null;
            presentation=display;loaded=now;return true;
        }
        synchronized TaskLedger.Presentation presentation(long now){
            if(!validProjection(now)){if(loaded>=0)clear();return TaskLedger.Presentation.DEFAULT;}
            return presentation;
        }
        private static final Pattern MUSIC=Pattern.compile("(?iu)(?:find|search(?: for)?) (.+?) (?:in|on) my (?:preferred )?music app|(?:search (?:my )?music(?: app)? for|find (?:a )?song (?:called|named)) (.+)|(?:mere music app (?:par|pe)|मेरे म्यूज़िक ऐप पर) (.+?) (?:search karo|सर्च करो)");
        private static final Pattern OPEN=Pattern.compile("(?iu)(?:open my (?:preferred )?music app|mera music app kholo|मेरा म्यूज़िक ऐप खोलो)");
        static boolean requested(String p){String clean=WakeCommand.normalize(p);return OPEN.matcher(clean).matches()||MUSIC.matcher(clean).matches();}
        static final class Proposal {
            private final MusicPreference owner;private final long epoch,at;private boolean spent;final WakeCommand command;
            private Proposal(MusicPreference o,long e,long n,WakeCommand c){owner=o;epoch=e;at=n;command=c;}
        }
        private boolean validProjection(long now){return loaded>=0&&now>=loaded&&now-loaded<TTL;}
        private boolean fresh(long now){return target!=null&&validProjection(now);}
        synchronized void expire(long ticket,long now){if(ticket==epoch && loaded>=0 && !validProjection(now))clear();}
        static boolean asksPreference(String phrase){
            String s=WakeCommand.normalize(phrase).toLowerCase(java.util.Locale.ROOT);
            return s.matches("(?:(?:what|which) is my (?:preferred|saved) music app|which music app did i (?:choose|save)|mera (?:preferred |saved )?music app (?:kya|kaunsa) hai|मेरा (?:पसंदीदा )?म्यूज़?िक ऐप कौन सा है)");
        }
        synchronized String recall(long now){
            if(!fresh(now)){if(loaded>=0&&!validProjection(now))clear();return "No current music preference is available to this Buddy.";}
            return "Your saved music app is "+target.label+".";
        }
        synchronized Proposal propose(String phrase,long now){
            if(!fresh(now)){if(!validProjection(now))clear();return null;}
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
    // Disambiguate “change my destination” from “replace my search words”. Only
    // an explicitly scoped search correction qualifies; a bare app name is ambiguous.
    private static final Pattern REVISE_APP=Pattern.compile("(?iu)(?:(?:actually|no)[, ]+)?(?:use|try) (.+?) (?:instead )?for (?:that|the same|my last) search(?: instead)?|(?:actually|no)[, ]+(?:(?:i meant )?search (?:in|on)) (.+?) instead|(?:nahi|नहीं)[, ]+(?:wahi|वही) (?:search|सर्च) (.+?) (?:pe|par|पर) (?:karo|करो)");
    private static String revisedDestination(String phrase){
        Matcher m=REVISE_APP.matcher(phrase);
        if(!m.matches())return null;
        return m.group(1)!=null?m.group(1):m.group(2)!=null?m.group(2):m.group(3);
    }
    // An unnamed destination is never the last app the device happened to display.
    // Only the origin of this verified cross-app search is eligible; a first search,
    // a manual app switch or an unrelated two-app history supplies no destination.
    private static final Pattern OTHER_APP=Pattern.compile("(?iu)(?:(?:do (?:the )?same|(?:search|find) (?:for )?(?:it|that|the same(?: thing)?)) (?:in|on) (?:the )?(?:other|previous) app|(?:ab )?(?:doosri|dusri|pichli) app (?:mein|pe|par) wahi (?:search karo|dhundo)|(?:अब )?(?:दूसरी|पिछली) ऐप (?:में|पर) वही (?:सर्च करो|खोजो))");
    static boolean repeats(String phrase){
        return validSpeech(phrase)&&(OTHER_APP.matcher(phrase).matches()||SAME.matcher(phrase).matches()||revisedDestination(phrase)!=null);
    }
    WakeCommand forward(String phrase,long now){
        if(!fresh(now)||!validSpeech(phrase))return null;
        if(OTHER_APP.matcher(phrase).matches())return previous==null?null:WakeCommand.search(previous,search.query);
        return transfer(phrase,search);
    }
    /** Single-use disclosure proposal. The user is shown the exact words/destination
     * before this ticket is consumed alongside the native window-departure fence. */
    static final class TransferReview {
        final WakeCommand command;
        private final BuddyTaskContext owner;
        private final long at,generation,serial;
        private final int window;
        private boolean spent;
        private TransferReview(BuddyTaskContext owner,WakeCommand command,long at,long generation,long serial,int window){
            this.owner=owner;this.command=command;this.at=at;this.generation=generation;this.serial=serial;this.window=window;
        }
    }
    private long transferSerial;
    TransferReview reviewTransfer(String phrase,int observedWindow,long now){
        long serial=++transferSerial;
        if(!matches(observedWindow,now))return null;
        WakeCommand cmd=forward(phrase,now);
        return cmd==null?null:new TransferReview(this,cmd,now,generation,serial,observedWindow);
    }
    WakeCommand consumeTransfer(TransferReview r,WakeCommand.Target liveApp,int liveWindow,long now){
        if(r==null||r.owner!=this||r.spent)return null;
        r.spent=true;
        if(r.serial!=transferSerial||r.generation!=generation||now<r.at||now-r.at>=12_000L||
            liveWindow!=r.window||!matches(liveWindow,now)||search.target!=liveApp)return null;
        return r.command;
    }
    static WakeCommand transfer(String phrase,WakeCommand previous){
        if(!validSpeech(phrase))return null;
        Matcher match=SAME.matcher(phrase);
        if(previous==null||!supportsProof(previous.target)||previous.query.isEmpty()||!WakeConversation.retainableQuery(previous.query))return null;
        String app=match.matches()?(match.group(1)!=null?match.group(1):match.group(2)!=null?match.group(2):match.group(3)):revisedDestination(phrase);
        if(app==null)return null;
        WakeCommand target=WakeCommand.resolve("open "+app,null,false);
        if(target==null||!target.query.isEmpty())return null;
        return WakeCommand.search(target.target,previous.query);
    }
}
