package dev.arrow.apk;

import java.time.ZonedDateTime;
import java.util.*;

/** Chronological synthetic utterances at the real speech-result/skill/receipt boundary.
 * Not an ASR or Android input fixture. The test host explicitly supplies a selected app/window,
 * user tap/renewal and controlled screen data. It does not fabricate OS success receipts. */
public final class LongDialogueCheck {
    enum Kind { ROUTED, CLARIFY, LOCAL_ANSWER, DRAFT_ONLY, HANDOFF_ONLY, LIST_WITNESS, STALE_BLOCKED, STOPPED }
    record Outcome(Kind evidence, WakeCommand request){}
    interface Trial {Outcome at(String transcript);}
    static void need(boolean b){if(!b)throw new AssertionError("controlled dialogue contract failed");}
    static Outcome out(Kind k){return new Outcome(k,null);}
    final WakeConversation conversation=new WakeConversation();final BuddyTaskContext memory=new BuddyTaskContext();
    final List<Long> times=new ArrayList<>();final EnumMap<Kind,Integer> counts=new EnumMap<>(Kind.class);
    final List<String> submitted=new ArrayList<>();
    final BuddySession owner=new BuddySession(new BuddySession.Events(){
        @Override public void onVoiceCommand(String id,String transcript){submitted.add(transcript);}
    });
    long now=1100;int renewals, duplicateRejections, references, turns;
    void heard(String text,Trial resolver){
        if(!conversation.active(now)){conversation.start(now);renewals++;}
        long tic=owner.listen();need(tic>=0);int before=submitted.size();long t=System.nanoTime();
        need(owner.submit(tic,text));need(!owner.submit(tic,text));duplicateRejections++;
        need(submitted.size()==before+1);Outcome result=resolver.at(submitted.get(before));
        times.add(System.nanoTime()-t);turns++;counts.merge(result.evidence,1,Integer::sum);
        if(result.evidence!=Kind.STOPPED){conversation.advance(result.request,now);owner.finishTurn();}
        now+=1500;
    }
    static void proveList(WakeCommand c,long now){
        // Uses a real postcondition checker also called from native list observation.
        var first=AgentV14RecoveryTestKt.routeListPage(c.target.pkg,now+350,c.query);
        var check=new AgentSearchResultCheck(c.target.pkg,1,first.getFrame(),c.query,now);
        need(check.sample(first,now+350)==AgentSearchResultCheck.Result.WAIT);
        var next=AgentV14RecoveryTestKt.routeListPage(c.target.pkg,now+720,c.query);
        need(check.sample(next,now+720)==AgentSearchResultCheck.Result.MATCH);
        need(check.sample(next,now+750)==AgentSearchResultCheck.Result.UNVERIFIED);
    }
    static final class View implements BuddySceneCue.Viewer {
        String id,scope,code;int deliveries;
        public boolean visible(){return true;}
        public void deliver(String scope,String id,BuddySceneCue.Cue cue){this.scope=scope;this.id=id;code=cue.name();deliveries++;}
    }
    final View viewer=new View();
    Outcome cue(String text,BuddySceneCue.Cue expected){
        var c=BuddySceneCue.parse(text);need(c==expected);var t=BuddySceneCue.begin(now);int before=viewer.deliveries;
        need(BuddySceneCue.submit(t,c,now+1));need(!BuddySceneCue.submit(t,c,now+2));need(viewer.deliveries==before+1);
        need(BuddySceneCue.consume(viewer.scope,viewer.id,viewer.code,now+3));need(!BuddySceneCue.consume(viewer.scope,viewer.id,viewer.code,now+4));
        references++;return out(Kind.HANDOFF_ONLY); // no claim that a model was rendered
    }
    Outcome creative(String text,BuddySkillRouter.Skill expected){
        var r=BuddySkillRouter.creative(text);need(r!=null && r.skill==expected);
        if(expected==BuddySkillRouter.Skill.THREE_D){need(r.input.equals("make|airplane"));return out(Kind.ROUTED);}
        final String nonce="e793116fdb7a4118b228fe18be13ab01";
        need(nonce.equals(BuddySkillRouter.stage(r,now,2,nonce)));
        need(BuddySkillRouter.take(nonce,now+2,2,true)==r);
        need(BuddySkillRouter.take(nonce,now+2,2,true)==null);return out(Kind.HANDOFF_ONLY);
    }
    void trace(){
        WakeCommand.TopicPrompt[] prompt={null};
        heard("Spotify kholo",s->{var c=conversation.resolve(s,false);need(c!=null&&c.target==WakeCommand.Target.SPOTIFY&&c.query.isEmpty());return new Outcome(Kind.ROUTED,c);});
        heard("search Spotify",s->{prompt[0]=WakeCommand.incompleteSearch(s,now);need(prompt[0]!=null);return out(Kind.CLARIFY);});
        heard("Orbital Morning",s->{var c=prompt[0].answer(s,now);need(c!=null&&c.query.equals(s)&&prompt[0].answer(s,now)==null);
            proveList(c,now);memory.verified(c,1,now+720,false);references++;return new Outcome(Kind.LIST_WITNESS,c);});
        heard("what did I search for",s->{need(conversation.answer(s).contains("Orbital Morning"));references++;return out(Kind.LOCAL_ANSWER);});
        heard("ab same Maps pe search karo",s->{var c=memory.forward(s,now);need(c!=null&&c.target==WakeCommand.Target.MAPS&&c.query.equals("Orbital Morning")&&memory.matches(1,now));
            proveList(c,now);memory.verifiedTransfer(c,1,now+720,WakeCommand.Target.SPOTIFY);references++;return new Outcome(Kind.LIST_WITNESS,c);});
        heard("previous app par wapas jao",s->{need(BuddyTaskContext.previousRequested(s));need(memory.previousLaunch(99,now)==null);
            var c=memory.previousLaunch(1,now);need(c!=null&&c.target==WakeCommand.Target.SPOTIFY&&c.query.isEmpty());references++;return new Outcome(Kind.ROUTED,c);});
        // A real user renewal starts the next voice burst. Never revive actionable refs automatically.
        memory.clear();
        heard("ab wahi Spotify pe search karo",s->{need(BuddyTaskContext.repeats(s)&&memory.forward(s,now)==null);return out(Kind.STALE_BLOCKED);});
        heard("Make a 3D aeroplane",s->creative(s,BuddySkillRouter.Skill.THREE_D));
        BuddySceneCue.register("synthetic-revision-a",viewer);
        heard("make it blue",s->cue(s,BuddySceneCue.Cue.BLUE));
        heard("इंजन दिखाओ",s->cue(s,BuddySceneCue.Cue.FOCUS_ENGINE));
        heard("explain how it works",s->cue(s,BuddySceneCue.Cue.LESSON));
        heard("undo the edit",s->cue(s,BuddySceneCue.Cue.UNDO));
        heard("rotate it",s->{var t=BuddySceneCue.begin(now);var c=BuddySceneCue.parse(s);need(c!=null);
            BuddySceneCue.register("synthetic-revision-b",viewer);need(!BuddySceneCue.submit(t,c,now+1));return out(Kind.STALE_BLOCKED);});
        BuddySceneCue.clear();
        heard("Draw a bicycle",s->creative(s,BuddySkillRouter.Skill.DRAW));
        heard("teach me about tidal forces",s->creative(s,BuddySkillRouter.Skill.TEACH));
        heard("Take a note check the sample",s->{var r=BuddySkillRouter.direct(s,true);need(r!=null&&r.skill==BuddySkillRouter.Skill.ORGANIZER);
            var d=BuddyOrganizerDraft.parse(s,ZonedDateTime.parse("2026-12-25T09:00:00+05:30[Asia/Kolkata]"));
            need(d!=null&&d.kind.equals("note"));BuddyOrganizerDraft.offer(d,now);need(BuddyOrganizerDraft.take(now+100)==d);return out(Kind.DRAFT_ONLY);});
        heard("Remind me tomorrow at 8 AM to finish the sample",s->{var r=BuddySkillRouter.direct(s,true);need(r!=null&&r.skill==BuddySkillRouter.Skill.ORGANIZER);
            var d=BuddyOrganizerDraft.parse(s,ZonedDateTime.parse("2026-12-25T09:00:00+05:30[Asia/Kolkata]"));
            need(d!=null&&d.due.equals("2026-12-26")&&d.time.equals("08:00"));return out(Kind.DRAFT_ONLY);});
        heard("रुक जा",s->{need(WakeConversation.stop(s));owner.stop();memory.clear();BuddySkillRouter.clear();BuddyOrganizerDraft.clear();conversation.clear();
            need(owner.listen()==-1);return out(Kind.STOPPED);});
        Collections.sort(times);int n=times.size();need(n==18 && submitted.size()==18 && renewals>=2);
        System.out.printf(Locale.ROOT,"DIALOGUE turns=%d explicit_session_starts=%d reference_resolutions=%d duplicate_ASR_callbacks_rejected=%d evidence=%s host_validation_us_p50=%.1f host_validation_us_p95=%.1f%n",
            n,renewals,references,duplicateRejections,counts,times.get((n-1)/2)/1000.,times.get((int)Math.ceil(n*.95)-1)/1000.);
        System.out.println("Scope: scripted controlled transcript/real production policy and receipts; no OS dispatch or provider transport supplied. No external task completion, provider latency, battery, microphone or GPU inference.");
    }
    public static void main(String[] argv){new LongDialogueCheck().trace();}
}
