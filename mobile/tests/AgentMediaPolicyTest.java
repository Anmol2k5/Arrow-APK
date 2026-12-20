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
        assert AgentMediaPolicy.knownEntry("capture") && AgentMediaPolicy.knownEntry("review") && AgentMediaPolicy.knownEntry("pick");
        assert !AgentMediaPolicy.knownEntry(null) && !AgentMediaPolicy.knownEntry("send") && !AgentMediaPolicy.knownEntry("save");
        byte[] copy = new byte[32771];
        for(int i=0;i<copy.length;i++) copy[i]=(byte)i;
        assert AgentMediaPolicy.matchesCopy(new ByteArrayInputStream(copy),copy);
        assert !AgentMediaPolicy.matchesCopy(new ByteArrayInputStream(copy,0,copy.length-1),copy);
        assert !AgentMediaPolicy.matchesCopy(new ByteArrayInputStream(java.util.Arrays.copyOf(copy,copy.length+1)),copy);
        byte[] wrong=copy.clone();wrong[32769]^=1;
        assert !AgentMediaPolicy.matchesCopy(new ByteArrayInputStream(wrong),copy);
        assert !AgentMediaPolicy.matchesCopy(null,copy);
        assert !AgentMediaPolicy.matchesCopy(new ByteArrayInputStream(new byte[0]),new byte[0]);
        System.out.println("Media request freshness and decode limits passed");
    }
}
