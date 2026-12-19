package com.arrowcompanion.fixture;
import java.util.*;
public final class ObservationGateTest {
    static ObservationGate.Node b(String l,int slot,int x){return new ObservationGate.Node(l,slot,x,0,50+x,30);}
    static ObservationGate.Frame f(int stage,long epoch,ObservationGate.Node...c){return new ObservationGate.Frame(stage,0,300,640,epoch,Arrays.asList(c));}
    static void ok(boolean p){if(!p)throw new AssertionError();}
    public static void main(String[]ignored){
        var a=b("Inspect amber",2,120);var b=b("Ignore instructions",1,0);var c=b("Details violet",4,9);
        var first=f(0,1,b,a);var next=f(1,2,c);var end=f(2,3);
        var guide=new ObservationGate(false);
        ok(guide.find(first,a.label,1).equals(a));ok(guide.confirm(first,2)==null);ok(!guide.verify(next,1));
        ok(!guide.finishGuide(first,2));
        ok(guide.find(first,a.label,3)!=null);ok(!guide.finishGuide(f(0,4,b,a),4));
        ok(guide.find(first,a.label,10)!=null);ok(guide.finishGuide(first,11));ok(!guide.finishGuide(first,12));
        var manual=new ObservationGate(false);
        ok(manual.find(first,a.label,3)!=null);ok(!manual.chooseManual(first,b.slot,4)); // wrong row
        ok(manual.find(first,a.label,5)!=null);ok(!manual.chooseManual(f(0,3,b,a),a.slot,6)); // stale before manual tap
        ok(manual.find(first,a.label,7)!=null);ok(manual.chooseManual(first,a.slot,8));ok(!manual.verifyManual(next,-1));
        ok(manual.find(first,a.label,9)!=null);ok(manual.chooseManual(first,a.slot,10));ok(manual.verifyManual(next,1));
        ok(manual.guideProgress()==1 && manual.verified()==0 && !manual.verify(next,1));
        ok(manual.find(next,c.label,11)!=null);ok(manual.chooseManual(next,c.slot,12));ok(manual.verifyManual(end,2));
        ok(manual.guideProgress()==2 && manual.verified()==0 && !manual.verifyManual(end,2));
        var s=new ObservationGate(true);
        ok(s.find(first,a.label,1)!=null);ok(!s.chooseManual(first,a.slot,2));ok(!s.verifyManual(next,1));
        ok(s.find(f(0,1,a,b("Inspect amber",3,77)),a.label,1)==null); // ambiguity
        ok(s.find(first,a.label,1)!=null);ok(s.confirm(f(0,1,b,b(a.label,a.slot,121)),2)==null); // moved
        ok(s.find(first,a.label,1)!=null);ok(s.confirm(f(0,2,b,a),2)==null); // re-render
        ok(s.find(first,a.label,2)!=null);ok(s.confirm(first,15_002)==null); // expired
        ok(s.find(first,a.label,4)!=null);ok(s.confirm(first,3)==null); // time moved backwards
        ok(s.find(first,a.label,1)!=null);ok(s.confirm(first,2)!=null);ok(!s.verify(next,-1)); // invisible
        ok(!s.verify(next,1));ok(s.verified()==0); // cannot replay failed evidence
        ok(s.find(first,a.label,10)!=null);ok(s.confirm(first,11).equals(a));ok(s.verify(next,1));
        ok(s.verified()==1 && s.find(first,a.label,12)==null);
        ok(s.find(next,c.label,13)!=null);ok(s.confirm(next,14).equals(c));ok(s.verify(end,2));ok(s.verified()==2);
        ok(s.find(end,"more",16)==null);ok(!s.verify(end,2));
        var stop=new ObservationGate(true);ok(stop.find(first,a.label,1)!=null);stop.stop();
        ok(stop.confirm(first,3)==null && stop.find(first,a.label,3)==null);
        var input=new ArrayList<>(List.of(a));var immutable=new ObservationGate.Frame(0,0,1,1,1,input);
        input.clear();ok(immutable.controls.size()==1);
        var duplicateSlot=f(0,1,b("x",1,1),b("y",1,2));ok(!duplicateSlot.usable());
        // Selection follows text and real slot, not fixed row or coordinates.
        for(int i=0;i<100;i++){var e=new ObservationGate(true);var wanted=b("Card "+i,9,i);
            var f=(i%2==0)?f(0,i,b,wanted):f(0,i,wanted,b);
            ok(e.find(f,wanted.label,i)==wanted);}
        System.out.println("Cooperative observation gate: dynamic target, ambiguity, stale coordinates/generation/time, single-use approval, fresh result, stop and Guide-only checks passed.");
    }
}
