package dev.arrow.apk;
import java.io.*;

public class AgentMediaPolicyTest {
    public static void main(String[] args) throws IOException {
        AgentMediaPolicy p=new AgentMediaPolicy();
        assert p.begin(4,0) && !p.begin(5,1) && !p.receive(3,2) && p.receive(4,3) && !p.receive(4,4);
        assert p.begin(5,10) && !p.receive(5,10+AgentMediaPolicy.REVIEW_MS);
        assert AgentMediaPolicy.target(4096,2048)[1]==1024;
        try { AgentMediaPolicy.target(20000,20000); throw new AssertionError(); } catch(IOException expected){}
        try { AgentMediaPolicy.read(new ByteArrayInputStream(new byte[0])); throw new AssertionError(); } catch(IOException expected){}
        assert AgentMediaPolicy.read(new ByteArrayInputStream(new byte[]{1,2})).length==2;
        assert AgentMediaPolicy.knownEntry("capture") && AgentMediaPolicy.knownEntry("rear-camera") && AgentMediaPolicy.knownEntry("front-camera") && AgentMediaPolicy.knownEntry("review") && AgentMediaPolicy.knownEntry("pick");
        assert !AgentMediaPolicy.knownEntry(null) && !AgentMediaPolicy.knownEntry("send") && !AgentMediaPolicy.knownEntry("save");
        AgentMediaPolicy.LensCapture view=new AgentMediaPolicy.LensCapture(100);
        assert !view.shutter(100) && !view.claimImage(110) && !view.previewFrame(0,99);
        assert view.previewFrame(0,150) && !view.previewFrame(0,151) && !view.claimImage(151);
        assert view.shutter(160) && !view.shutter(170) && !view.complete(171);
        assert view.claimImage(172) && !view.claimImage(173);
        assert view.complete(180) && !view.live(181) && !view.complete(182);
        view=new AgentMediaPolicy.LensCapture(200);
        assert view.previewFrame(0,201) && view.shutter(202) && !view.claimImage(8202);
        view=new AgentMediaPolicy.LensCapture(300);
        assert view.previewFrame(0,301) && view.shutter(302) && view.claimImage(303);
        view.stop();
        assert !view.live(304) && !view.complete(305) && !view.shutter(306);
        view=new AgentMediaPolicy.LensCapture(400);
        assert view.previewFrame(0,401) && !view.shutter(90_400);
        view=new AgentMediaPolicy.LensCapture(500);
        assert view.previewFrame(0,501) && view.shutter(90_499) && view.remaining(90_499)==1 && !view.claimImage(90_500);
        assert AgentMediaPolicy.jpegRotation(false,270,0)==270 && AgentMediaPolicy.jpegRotation(false,270,90)==0;
        assert AgentMediaPolicy.jpegRotation(false,270,270)==180 && AgentMediaPolicy.jpegRotation(false,0,180)==180;
        assert AgentMediaPolicy.jpegRotation(true,90,90)==0 && AgentMediaPolicy.jpegRotation(true,90,270)==180;
        assert AgentMediaPolicy.jpegRotation(true,90,180)==270;
        view=new AgentMediaPolicy.LensCapture(100);
        assert !view.switchLens(105) && view.previewFrame(0,110);
        assert view.switchLens(120) && view.lensEpoch()==1 && !view.switchLens(121);
        assert !view.shutter(123) && !view.previewFrame(0,124) && !view.claimImage(125);
        assert view.previewFrame(1,126) && view.switchLens(127) && !view.previewFrame(1,128);
        assert view.previewFrame(2,129) && view.shutter(130) && !view.switchLens(131);
        assert view.claimImage(132) && view.complete(133) && !view.switchLens(134);
        view=new AgentMediaPolicy.LensCapture(0);
        assert view.previewFrame(0,100) && view.switchLens(89_999) && view.remaining(89_999)==1;
        assert !view.previewFrame(1,90_000);
        view=new AgentMediaPolicy.LensCapture(100);
        assert view.previewFrame(0,110) && view.switchLens(120);
        view.stop();
        assert !view.previewFrame(1,121) && !view.shutter(122);
        int[] portrait=AgentMediaPolicy.fitPreview(640,480,320,500,270,0);
        int[] landscape=AgentMediaPolicy.fitPreview(640,480,500,320,270,90);
        assert portrait[0]==320 && portrait[1]==426;
        assert landscape[0]==426 && landscape[1]==320;
        AgentMediaPolicy.ReviewedDecision decision=new AgentMediaPolicy.ReviewedDecision(2,9,100,500);
        assert decision.claim(2,9,110,true) && !decision.claim(2,9,111,true);
        // No stale Save or Share callback can revive the previous approval.
        for(int reason=0;reason<5;reason++){
            decision=new AgentMediaPolicy.ReviewedDecision(2,9,100,500);
            int revision=reason==0?3:2;
            long stop=reason==1?10:9;
            long clock=reason==2?500:reason==3?99:110;
            assert !decision.claim(revision,stop,clock,reason!=4);
            assert !decision.claim(2,9,200,true);
        }
        decision=new AgentMediaPolicy.ReviewedDecision(2,9,100,500);
        decision.cancel();
        assert !decision.claim(2,9,110,true);
        // The native dialog review and final pending-row publication use
        // different one-use tickets: Stop between the two disarms publication.
        AgentMediaPolicy.ReviewedDecision prompt=new AgentMediaPolicy.ReviewedDecision(4,19,200,600);
        assert prompt.claim(4,19,201,true);
        AgentMediaPolicy.PublicationDecision publish=new AgentMediaPolicy.PublicationDecision(4,19,201,600);
        assert publish.settle(5,20,250,true)==AgentMediaPolicy.PublicationDecision.Outcome.DISCARD_PENDING;
        assert publish.settle(4,19,251,true)==AgentMediaPolicy.PublicationDecision.Outcome.ALREADY_SETTLED;
        publish=new AgentMediaPolicy.PublicationDecision(4,19,201,600);
        assert publish.settle(4,19,250,true)==AgentMediaPolicy.PublicationDecision.Outcome.PUBLISH;
        // A duplicate or stale callback after successful publication cannot
        // discard that row or reinterpret its prior successful operation.
        assert publish.settle(5,20,251,false)==AgentMediaPolicy.PublicationDecision.Outcome.ALREADY_SETTLED;
        byte[] copy = new byte[32771];
        for(int i=0;i<copy.length;i++) copy[i]=(byte)i;
        assert AgentMediaPolicy.matchesCopy(new ByteArrayInputStream(copy),copy);
        assert !AgentMediaPolicy.matchesCopy(new ByteArrayInputStream(copy,0,copy.length-1),copy);
        assert !AgentMediaPolicy.matchesCopy(new ByteArrayInputStream(java.util.Arrays.copyOf(copy,copy.length+1)),copy);
        byte[] wrong=copy.clone();wrong[32769]^=1;
        assert !AgentMediaPolicy.matchesCopy(new ByteArrayInputStream(wrong),copy);
        assert !AgentMediaPolicy.matchesCopy(null,copy);
        assert !AgentMediaPolicy.matchesCopy(new ByteArrayInputStream(new byte[0]),new byte[0]);
        System.out.println("Media request freshness, dual-lens switching, one-shot lifecycle and decode limits passed");
    }
}
