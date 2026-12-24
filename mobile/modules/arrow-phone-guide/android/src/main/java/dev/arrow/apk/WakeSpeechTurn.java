package dev.arrow.apk;

/** Main-thread-only gate for one recognizer request. Only speech callbacks with the current
 * service turn's epoch can advance; both terminal outcomes are single-use. No transcript stored. */
final class WakeSpeechTurn {
    private enum State { STARTING, LISTENING, TRANSCRIBING, TERMINAL }
    private final long ticket;
    private State state=State.STARTING;
    WakeSpeechTurn(long ticket){this.ticket=ticket;}
    boolean waiting(long current){return current==ticket && state==State.STARTING;}
    boolean listening(long current){return current==ticket && state==State.LISTENING;}
    boolean ready(long current){
        if(!waiting(current))return false;
        state=State.LISTENING;return true;
    }
    boolean end(long current){
        if(!listening(current))return false;
        state=State.TRANSCRIBING;return true;
    }
    boolean result(long current){
        if(current!=ticket || (state!=State.LISTENING && state!=State.TRANSCRIBING))return false;
        state=State.TERMINAL;return true;
    }
    boolean fail(long current){
        if(current!=ticket || state==State.TERMINAL)return false;
        state=State.TERMINAL;return true;
    }
}
