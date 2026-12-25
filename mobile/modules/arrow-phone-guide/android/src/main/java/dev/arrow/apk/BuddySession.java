package dev.arrow.apk;

import java.util.Locale;
import java.util.UUID;

/** Voice-owned, main-thread boundary. No executor reference or persisted speech.
 * Adapted from Freedive's bounded FollowUpVoice stages (MIT, Larry Wang 2026). */
final class BuddySession {
    enum State { IDLE, LISTENING, THINKING, EXECUTING, AWAITING_CONFIRMATION, SUCCESS, ERROR, STOPPED }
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

    BuddySession(Events events) { this.events = events; }

    long listen() {
        if (paused || state == State.STOPPED) return -1;
        state = State.LISTENING;
        return ++turn;
    }

    boolean submit(long ticket, String words) {
        if (ticket != turn || state != State.LISTENING || words == null || words.trim().isEmpty()) return false;
        state = State.THINKING;
        events.onVoiceCommand(id, words);
        return true;
    }

    boolean update(String session, long ticket, State next) {
        if (!id.equals(session) || ticket != turn || paused || state == State.STOPPED
                || state == State.IDLE || state == State.SUCCESS || state == State.ERROR) return false;
        state = next;
        return true;
    }

    void confirm(boolean approved) {
        if (state != State.AWAITING_CONFIRMATION) return;
        state = approved ? State.THINKING : State.IDLE;
        events.onConfirmation(id, approved);
    }

    void finishTurn() {
        if (state != State.STOPPED) {
            ++turn;
            state = State.IDLE;
        }
    }

    void cancel() {
        if (state == State.STOPPED || state == State.IDLE) return;
        ++turn;
        state = State.IDLE;
        events.onCancel(id);
    }

    void pause() {
        if (paused || state == State.STOPPED) return;
        cancel();
        paused = true;
        events.onPause(id);
    }

    void resume() {
        if (!paused || state == State.STOPPED) return;
        paused = false;
        events.onResume(id);
    }

    void stop() {
        cancel();
        state = State.STOPPED;
    }

    static int timeout(int seconds) {
        return (seconds == 8 || seconds == 20 ? seconds : 12) * 1000;
    }

    /** Transport backoff alone is not microphone authorization. A reported competing
     * microphone or audio-focus owner requires a fresh tap even before any transcript. */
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
