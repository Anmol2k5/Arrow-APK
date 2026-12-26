package dev.arrow.apk;

public final class BuddySceneTest {
    public static void main(String[] args) {
        for(String voice:new String[]{"Hey Arrow, make a 3D aeroplane.","draw a three dimensional plane","3 d airplane banao","show me a 3D model of an aircraft"})
            assert "make|airplane".equals(BuddyScene.parse(voice)):voice;
        for(String voice:new String[]{"explain me in 3D","Explain this video in three D","isko 3D mein samjhao"})
            assert "context".equals(BuddyScene.parse(voice)):voice;
        assert "explain|attention".equals(BuddyScene.parse("explain AI transformers in 3D"));
        assert "explain|power".equals(BuddyScene.parse("explain electrical transformer in 3D"));
        assert "clarify".equals(BuddyScene.parse("explain transformers in 3D"));
        assert "draft|castle".equals(BuddyScene.parse("make a 3d castle"));
        for(String bad:new String[]{"open YouTube","explain this","make a 3d plane then open camera","make a 3d password","make 3d https://example.org","stop"})
            assert BuddyScene.parse(bad)==null:bad;
        String[][] natural={
            {"Ek 3D aeroplane banao","make|airplane"},{"एक ३डी हवाई जहाज बनाओ","make|airplane"},
            {"Create a realistic jet engine","make|jetEngine"},{"Show me a human heart","make|heart"},
            {"Make a solar system","make|solar"},{"Show me how a car engine works","explain|fourStroke"},
            {"electric motor 3D mein dikhao","make|motor"},{"Explain electromagnetic induction in 3D","explain|power"},
            {"Show me vector addition","make|vectors"},{"Explain refraction of light","explain|refraction"},{"Explain a methane molecule","explain|molecule"},
            {"Isko 3D mein samjhao","context"},{"3d wind-powered water pump banao","draft|wind-powered water pump"},
        };
        String[][] labs={
            {"Explain an AC generator","generator"},{"पवन चक्की समझाओ","windTurbine"},
            {"Explain a simple circuit","circuit"},{"जल अणु समझाओ","water"},
            {"Explain magnetic induction","induction"},{"Explain meshing gears","gears"},
            {"उत्तोलक समझाओ","lever"},{"Explain an inclined plane","inclinedPlane"},
            {"चरखी समझाओ","pulley"},{"Explain aircraft control surfaces","flightControls"},
            {"छह सरल मशीनें समझाओ","simpleMachines"},
        };
        for(String[] row:labs)assert ("explain|"+row[1]).equals(BuddyScene.parse(row[0])):row[0];
        for(String[] row:natural)assert row[1].equals(BuddyScene.parse(row[0])):row[0]+" -> "+BuddyScene.parse(row[0]);
        for(String bad:new String[]{"show my files","send a model","make a 3D otp 12436","build a 3d hill aur open photos",
          "make a 3D pin code","make a 3D test@example.org","show me settings","current video title","make 3D sk-example-secret-thing","make 3D 4 1 2 3 4"})assert BuddyScene.parse(bad)==null:bad;
        assert "attention".equals(BuddyScene.title("Transformers for LLMs | Attention explained"));
        assert "power".equals(BuddyScene.title("Electrical engineering - step-up transformer"));
        for(String bad:new String[]{"Transformers","AI & electrical transformers","Top 10 movies","A transformer trailer"})
            assert BuddyScene.title(bad)==null;
        String[][] titleTopics={{"Jet engine compressor and turbine explained","jetEngine"},{"How an aircraft generates lift","airplane"},
            {"Compression in a four-stroke engine","fourStroke"},{"Human heart anatomy: blood flow","heart"},
            {"Solar system planets and their orbits","solar"},{"The rotor and stator in electric motors","motor"}};
        for(String[] row:titleTopics)assert row[1].equals(BuddyScene.title(row[0])):row[0];
        for(String bad:new String[]{"Solar system","Human heart lyrics","Electric motor gameplay explained",
            "Jet engine thrust and aircraft lift","Official music video: solar system planets"})assert BuddyScene.title(bad)==null:bad;
        String[][] hindiTopics={
          {"सौरमंडल में ग्रहों की कक्षाएँ","solar"},{"लोलक का आवर्तकाल","pendulum"},
          {"जेट इंजन का कंप्रेसर कैसे काम करता है?","jetEngine"},{"एआई ट्रांसफॉर्मर में अटेंशन","attention"},
          {"Electrical ट्रांसफॉर्मर की कुंडली","power"},{"मानव हृदय के कक्ष और रक्त प्रवाह","heart"},
          {"प्रकाश का अपवर्तन: स्नेल का नियम","refraction"},{"electric motor का रोटर","motor"},
          {"सदिश योग से परिणामी कैसे निकालें","vectors"},{"विमान के पंख और लिफ्ट","airplane"},
          {"चार स्ट्रोक इंजन का पिस्टन","fourStroke"},{"परवलय की स्पर्शरेखा","parabola"},
          {"साइन तरंग की आवृत्ति","wave"},{"क्रिस्टल जालक की एकक कोशिका","lattice"},
          {"मीथेन में बंध कोण","molecule"},{"काठी पृष्ठ की वक्रता","surface"}};
        for(String[] row:hindiTopics)assert row[1].equals(BuddyScene.title(row[0])):row[0];
        for(String unclear:new String[]{"सौर मंडल","प्रकाश का अपवर्तन गीत","ट्रांसफॉर्मर का ट्रेलर",
          "सौरमंडल ग्रह और लोलक का आवर्तकाल","एआई और विद्युत ट्रांसफॉर्मर","सौरमंडल ग्रहण",
          "The solar system\nplanets"})assert BuddyScene.title(unclear)==null:unclear;
        for(String text:new String[]{"open my previous 3d project and highlight its right engine","load project named counterweight","mera pichla 3d model kholo","पिछला 3डी मॉडल खोलो"})
          {assert ("library|"+text).equals(BuddyScene.project(text,true)):text;assert BuddyScene.project(text,false)==null:"provider transcript accepted";}
        for(String bad:new String[]{"open my previous 3d project and send a message","open project named my otp 883311","open my previous 3d project then delete it","open project named me@example.com"})assert BuddyScene.project(bad,true)==null:bad;
        BuddyScene.offer("library|open my previous 3d project",88);assert BuddyScene.take(15088)==null;
        BuddyScene.offer("make|airplane",100);
        assert "make|airplane".equals(BuddyScene.take(101));
        assert BuddyScene.take(102)==null;
        BuddyScene.offer("old",1);
        assert BuddyScene.take(15001)==null;
        BuddyScene.offer("cancel",10);
        BuddyScene.clear();
        assert BuddyScene.take(11)==null;
        // A late first-Activity callback is not allowed to consume the second
        // user's staged scene after waiting for focus.
        BuddyScene.offer("make|airplane",100);
        long oldVersion=BuddyScene.pendingVersion(100);
        BuddyScene.offer("make|motor",120);
        assert BuddyScene.takeIf(oldVersion,121)==null;
        long newer=BuddyScene.pendingVersion(121);
        assert "make|motor".equals(BuddyScene.takeIf(newer,122));
        assert BuddyScene.takeIf(newer,123)==null;
        var focus=new OwnAppReceiptFocus(100,9);
        assert focus.state(100,9,true,true,false,false)==OwnAppReceiptFocus.State.WAIT;
        assert focus.state(150,9,true,true,true,false)==OwnAppReceiptFocus.State.READY;
        assert focus.state(150,10,true,true,true,false)==OwnAppReceiptFocus.State.REJECT;
        assert focus.state(150,9,false,true,true,false)==OwnAppReceiptFocus.State.REJECT;
        assert focus.state(150,9,true,false,true,false)==OwnAppReceiptFocus.State.REJECT;
        assert focus.state(150,9,true,true,true,true)==OwnAppReceiptFocus.State.REJECT;
        assert focus.state(700,9,true,true,true,false)==OwnAppReceiptFocus.State.REJECT;
        assert focus.state(90,9,true,true,true,false)==OwnAppReceiptFocus.State.REJECT;

        System.out.println("PASS Buddy 3D commands, context boundaries and one-time handoff");
    }
}
