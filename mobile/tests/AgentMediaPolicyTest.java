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
        assert AgentMediaPolicy.knownEntry("capture") && AgentMediaPolicy.knownEntry("front-camera") && AgentMediaPolicy.knownEntry("review") && AgentMediaPolicy.knownEntry("pick");
        assert !AgentMediaPolicy.knownEntry(null) && !AgentMediaPolicy.knownEntry("send") && !AgentMediaPolicy.knownEntry("save");
        AgentMediaPolicy.FrontCapture view=new AgentMediaPolicy.FrontCapture(100);
        assert !view.shutter(100) && !view.claimImage(110) && !view.previewFrame(99);
        assert view.previewFrame(150) && !view.previewFrame(151) && !view.claimImage(151);
        assert view.shutter(160) && !view.shutter(170) && !view.complete(171);
        assert view.claimImage(172) && !view.claimImage(173);
        assert view.complete(180) && !view.live(181) && !view.complete(182);
        view=new AgentMediaPolicy.FrontCapture(200);
        assert view.previewFrame(201) && view.shutter(202) && !view.claimImage(8202);
        view=new AgentMediaPolicy.FrontCapture(300);
        assert view.previewFrame(301) && view.shutter(302) && view.claimImage(303);
        view.stop();
        assert !view.live(304) && !view.complete(305) && !view.shutter(306);
        view=new AgentMediaPolicy.FrontCapture(400);
        assert view.previewFrame(401) && !view.shutter(90_400);
        view=new AgentMediaPolicy.FrontCapture(500);
        assert view.previewFrame(501) && view.shutter(90_499) && view.remaining(90_499)==1 && !view.claimImage(90_500);
        assert AgentMediaPolicy.frontJpegRotation(270,0)==270 && AgentMediaPolicy.frontJpegRotation(270,90)==0;
        assert AgentMediaPolicy.frontJpegRotation(270,270)==180 && AgentMediaPolicy.frontJpegRotation(0,180)==180;
        int[] portrait=AgentMediaPolicy.fitFrontPreview(640,480,320,500,270,0);
        int[] landscape=AgentMediaPolicy.fitFrontPreview(640,480,500,320,270,90);
        assert portrait[0]==320 && portrait[1]==426;
        assert landscape[0]==426 && landscape[1]==320;
        byte[] copy = new byte[32771];
        for(int i=0;i<copy.length;i++) copy[i]=(byte)i;
        assert AgentMediaPolicy.matchesCopy(new ByteArrayInputStream(copy),copy);
        assert !AgentMediaPolicy.matchesCopy(new ByteArrayInputStream(copy,0,copy.length-1),copy);
        assert !AgentMediaPolicy.matchesCopy(new ByteArrayInputStream(java.util.Arrays.copyOf(copy,copy.length+1)),copy);
        byte[] wrong=copy.clone();wrong[32769]^=1;
        assert !AgentMediaPolicy.matchesCopy(new ByteArrayInputStream(wrong),copy);
        assert !AgentMediaPolicy.matchesCopy(null,copy);
        assert !AgentMediaPolicy.matchesCopy(new ByteArrayInputStream(new byte[0]),new byte[0]);
        System.out.println("Media request freshness, front-camera one-shot lifecycle and decode limits passed");
    }
}
