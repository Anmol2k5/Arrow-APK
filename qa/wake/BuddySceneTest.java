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
        assert "attention".equals(BuddyScene.title("Transformers for LLMs | Attention explained"));
        assert "power".equals(BuddyScene.title("Electrical engineering - step-up transformer"));
        for(String bad:new String[]{"Transformers","AI & electrical transformers","Top 10 movies","A transformer trailer"})
            assert BuddyScene.title(bad)==null;
        BuddyScene.offer("make|airplane",100);
        assert "make|airplane".equals(BuddyScene.take(101));
        assert BuddyScene.take(102)==null;
        BuddyScene.offer("old",1);
        assert BuddyScene.take(15001)==null;
        BuddyScene.offer("cancel",10);
        BuddyScene.clear();
        assert BuddyScene.take(11)==null;
        System.out.println("PASS Buddy 3D commands, context boundaries and one-time handoff");
    }
}
