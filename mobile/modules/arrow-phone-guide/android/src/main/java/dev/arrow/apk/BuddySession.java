package dev.arrow.apk;

import java.util.Locale;
import java.util.UUID;

/** Voice-owned, main-thread boundary. No executor reference or persisted speech.
 * Adapted from Freedive's bounded FollowUpVoice stages (MIT, Larry Wang 2026). */
final class BuddySession {
    enum State { IDLE, LISTENING, THINKING, EXECUTING, AWAITING_CONFIRMATION, RESULT, SUCCESS, ERROR, STOPPED }
    interface Events {
        default void onVoiceCommand(String sessionId, String transcript) {}
        default void onCancel(String sessionId) {}
        default void onPause(String sessionId) {}
        default void onResume(String sessionId) {}
        default void onConfirmation(String sessionId, boolean approved) {}
    }

    final String id = UUID.randomUUID().toString();
    private final Events events;
    private long turn;
    private State state = State.IDLE;
    private boolean paused;
    static final class Review {
        final long turn, offeredAt;
        private Review(long turn,long offeredAt){this.turn=turn;this.offeredAt=offeredAt;}
    }
    private Review review;
    private static final long REVIEW_READY_MS=650, REVIEW_TTL_MS=12000;
    // Main-thread observers may synchronously reenter. Fence a close before notifying.
    private boolean closing;

    BuddySession(Events events) { this.events = events; }

    long listen() {
        if (paused || closing || !(state == State.IDLE || state == State.SUCCESS || state == State.RESULT || state == State.ERROR)) return -1;
        state = State.LISTENING;
        return ++turn;
    }

    /** A visible external route offer is a new reviewed task, never simulated ASR. */
    long beginReviewedRequest(){
        if(paused||closing||!(state==State.IDLE||state==State.SUCCESS||state==State.RESULT||state==State.ERROR))return -1;
        state=State.THINKING;
        return ++turn;
    }

    /** Explicit local missing-topic follow-up, not a second concurrent command.
     * The caller already reviewed the mic turn or holds opt-in conversation authority. */
    long listenClarification(long previous) {
        if (paused || closing || previous != turn || state != State.THINKING) return -1;
        state = State.LISTENING;
        return ++turn;
    }

    boolean submit(long ticket, String words) {
        if (ticket != turn || state != State.LISTENING || words == null || words.trim().isEmpty()) return false;
        state = State.THINKING;
        events.onVoiceCommand(id, words);
        return true;
    }

    private boolean owns(String session,long ticket){
        return id.equals(session)&&ticket==turn&&!paused&&!closing;
    }

    boolean update(String session, long ticket, State next) {
        if(!owns(session,ticket)||!(state==State.THINKING||state==State.EXECUTING)||
            !(next==State.EXECUTING||next==State.RESULT||next==State.SUCCESS||next==State.ERROR))return false;
        // A progress callback cannot restart speech on the captured ASR ticket,
        // bypass a displayed review, or reactivate an idle/cancelled owner.
        state=next;
        return true;
    }

    /** Dispatches, explanations and clarification are valid follow-up turns but not successes.
     * The execution path supplies the observed flag; captions are never evidence. */
    boolean result(String session,long ticket,boolean independentlyObserved){
        return update(session,ticket,independentlyObserved?State.SUCCESS:State.RESULT);
    }

    Review beginReview(String session,long ticket,long now){
        if(!owns(session,ticket)||now<0||!(state==State.THINKING||state==State.EXECUTING))return null;
        state=State.AWAITING_CONFIRMATION;
        review=new Review(turn,now);
        return review;
    }

    /** This one-use receipt grants no device action and never renews a task/session. */
    static final class MicContinuation {
        private final long created;
        private String fingerprint;
        MicContinuation(long created,String fingerprint){this.created=created;this.fingerprint=fingerprint;}
        boolean consume(long now,java.util.function.Supplier<String> readPublicWindow){
            String expected=fingerprint;
            fingerprint=null;
            if(created<0 || now<created || now-created>=3500 || expected==null || expected.isEmpty() ||
                    readPublicWindow==null)return false; // Dead lease cannot even request a second screen read.
            try{return expected.equals(readPublicWindow.get());}
            catch(RuntimeException revoked){return false;}
        }
    }

    Review currentReview(){return ownsReview(review)?review:null;}
    boolean waitingForReview(){return state==State.AWAITING_CONFIRMATION;}

    boolean ownsReview(Review offered){
        return !paused&&!closing&&state==State.AWAITING_CONFIRMATION&&offered!=null&&
            review==offered&&offered.turn==turn;
    }

    boolean reviewReady(Review offered,long now){
        return ownsReview(offered)&&now>=offered.offeredAt&&
            now-offered.offeredAt>=REVIEW_READY_MS&&now-offered.offeredAt<REVIEW_TTL_MS;
    }

    boolean confirm(Review offered,long now) {
        if(!reviewReady(offered,now))return false;
        // Consume before notification. Same-turn sequential cards still need
        // distinct receipts; stale UI callbacks cannot approve a newer card.
        review=null;
        state=State.THINKING;
        events.onConfirmation(id,true);
        return owns(id,offered.turn)&&state==State.THINKING&&review==null;
    }

    void finishTurn() {
        if (state != State.STOPPED) {
            ++turn;
            review=null;
            state = State.IDLE;
        }
    }

    void cancel() {
        if (state == State.STOPPED || state == State.IDLE) return;
        ++turn;
        review=null;
        state = State.IDLE;
        boolean outer = closing;
        closing = true;
        try { events.onCancel(id); } finally { closing = outer; }
    }

    void pause() {
        if (paused || state == State.STOPPED) return;
        boolean outer = closing;
        closing = true;
        paused = true;
        try {
            cancel();
            if (state != State.STOPPED) events.onPause(id);
        } finally { closing = outer; }
    }

    void resume() {
        if (!paused || closing || state == State.STOPPED) return;
        paused = false;
        events.onResume(id);
    }

    void stop() {
        if (state == State.STOPPED) return;
        boolean active = state != State.IDLE;
        ++turn;
        review=null;
        state = State.STOPPED;
        // Even if the observer throws, listens, resumes, or calls Stop again,
        // the old ticket and the entire stopped owner are already inert.
        if (active) events.onCancel(id);
    }

    static int timeout(int seconds) {
        return (seconds == 8 || seconds == 20 ? seconds : 12) * 1000;
    }

    /** Transport backoff alone is not microphone authorization. A reported competing
     * microphone or audio-focus owner requires a fresh tap even before any transcript. */
    static boolean micNeedsUser(int code){
        return code==3 || code==8 || code==9 || code==11; // AUDIO, BUSY, PERMISSION, SERVER_DISCONNECTED
    }
    static int recognizerRetry(int attempt,boolean local,boolean speechOrReady,int error){
        return error==11&&!speechOrReady?retry(attempt,local,false,error):-1;
    }

    static int retry(int attempt, boolean local, boolean heardSpeech, int error) {
        // Android AUDIO, BUSY, SERVER_DISCONNECTED. Never replay a captured command.
        if (!local || heardSpeech || (error != 3 && error != 8 && error != 11)) return -1;
        return attempt == 0 ? 750 : attempt == 1 ? 2000 : -1;
    }

    static boolean cancelWord(String words) {
        return words != null && words.trim().toLowerCase(Locale.ROOT)
            .matches("(?:cancel|cancel that|never mind|cancel karo|रद्द करो|कैंसल करो|कैंसल)[.!?।]?");
    }
}
