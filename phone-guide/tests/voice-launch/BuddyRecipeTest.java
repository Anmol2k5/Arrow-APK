package dev.arrow.apk;
import java.io.*;
public final class BuddyRecipeTest {
  private static void req(boolean ok){if(!ok)throw new AssertionError();}
  public static void main(String[] args)throws Exception{
    BuddyRecipes shelf=new BuddyRecipes();BuddyRecipes.Learning learner=new BuddyRecipes.Learning();
    WakeCommand c=WakeCommand.resolve("Open YouTube and search for physics lectures",null,false);
    learner.verified(c,100,1000);req(learner.pending(101)==null); // never auto-learn
    learner.arm(102);
    learner.verified(WakeCommand.resolve("Open camera",null,false),103,1000);
    req(learner.armed(104)&&learner.pending(104)==null);
    learner.verified(WakeCommand.resolve("Open Maps and search for cafes",null,false),105,1000);
    req(learner.armed(106));// package-only proof cannot certify a Maps query
    learner.verified(c,107,1000);req(!learner.armed(108)&&learner.pending(108).value.query.equals(c.query));
    req(learner.pending(120107)==null);
    learner.arm(200000);learner.verified(c,200001,2000);learner.clear();req(learner.pending(200002)==null);
    learner.arm(300);learner.verified(c,299,2000);req(!learner.armed(300)&&learner.pending(300)==null);
    learner.arm(300);learner.verified(c,301,2000);req(learner.pending(300)==null&&learner.pending(302)==null);
    for(String secret:new String[]{"8742","three four one two","आठ दो चार नौ"}){
      learner.arm(401);
      WakeCommand privateQuery=WakeCommand.search(WakeCommand.Target.YOUTUBE,secret);
      req(privateQuery!=null);learner.verified(privateQuery,402,2000);
      req(learner.pending(403)==null&&!learner.armed(403));
    }
    BuddyRecipes.Entry a=new BuddyRecipes.Entry("study mode",c,2000,true);
    shelf=shelf.add(a);req(shelf.spoken("study mode")==null);// Never shadow built-ins or act on partials
    req(shelf.spoken("run shortcut study mode").query.equals("physics lectures"));
    req(shelf.spoken("Hey Arrow, shortcut chalao Study Mode!").target==WakeCommand.Target.YOUTUBE);
    req(shelf.spoken("run shortcut study mode and send")==null);
    for(String bad:new String[]{"stop","otp","study\nm","\\example","",null,"x".repeat(32)})req(BuddyRecipes.name(bad)==null);
    BuddyRecipes.Replays replay=new BuddyRecipes.Replays();
    WakeCommand countdown=replay.select(shelf,"run shortcut study mode");
    req(countdown!=null&&replay.current(shelf,countdown)&&replay.current(null,c));
    req(!replay.current(shelf.replace(a,null),countdown));
    req(!replay.current(null,countdown));
    BuddyRecipes restored=BuddyRecipes.decode(shelf.encode());
    BuddyRecipes.Entry old=restored.find("study mode");req(old!=null&&old.verifiedAt==2000&&old.enabled);
    BuddyRecipes.Entry disabled=new BuddyRecipes.Entry("physics",c,2000,false);
    restored=restored.replace(old,disabled);req(restored.spoken("run shortcut study mode")==null);
    req(restored.spoken("run shortcut physics")==null);
    restored=restored.replace(disabled,null);req(restored.rows().isEmpty());
    req(BuddyRecipes.command("WHATSAPP","send anything")==null);
    req(BuddyRecipes.command("YOUTUBE","my OTP 12345")==null);
    req(BuddyRecipes.command("YOUTUBE","https://redirect")==null);
    req(BuddyRecipes.command("SOLAR_LESSON","")==null);
    req(WakeCommand.resolve("Draw a simple solar system and explain it",null,false).target==WakeCommand.Target.SOLAR_LESSON);
    for(byte[] b:new byte[][]{new byte[0],new byte[8193],new byte[]{65,82,82,49,9}}){
      try{BuddyRecipes.decode(b);throw new AssertionError();}catch(IOException expected){}
    }
    System.out.println("Opt-in Buddy semantic recipes: PASS (expiry, target binding, persistence, explicit replay, rename, disable, delete).");
  }
}
