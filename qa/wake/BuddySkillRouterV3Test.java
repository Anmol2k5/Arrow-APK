package dev.arrow.apk;
public final class BuddySkillRouterV3Test{
  public static void main(String[] args){
    BuddySkillRouter.Request draw=BuddySkillRouter.creative("draw a car");
    assert draw.skill==BuddySkillRouter.Skill.DRAW && draw.input.equals("car");
    var lesson=BuddySkillRouter.creative("teach me about y = -3x^2 + 4x - 2");
    assert lesson.skill==BuddySkillRouter.Skill.TEACH && lesson.input.equals("y = -3x^2 + 4x - 2");
    assert BuddySkillRouter.creative("RC charging samjhao").skill==BuddySkillRouter.Skill.TEACH;
    assert BuddySkillRouter.creative("make a 3d aeroplane").skill==BuddySkillRouter.Skill.THREE_D;
    assert BuddySkillRouter.direct("remind me tomorrow at 8 am to read",true).skill==BuddySkillRouter.Skill.ORGANIZER;
    assert BuddySkillRouter.direct("open my previous 3d project",false)==null;
    assert BuddySkillRouter.direct("open my previous 3d project",true).skill==BuddySkillRouter.Skill.SAVED_SCENE;
    for(String s:new String[]{"draw otp 123456","draw this video","draw car then send it","draw <script>","draw car\nnow","tap search","open a different app"})
      assert BuddySkillRouter.creative(s)==null:s;
    var prior=BuddySkillRouter.creative("Explain the previous part in Hindi");
    assert prior.skill==BuddySkillRouter.Skill.EXCERPT && prior.input.equals("previous-hi");
    assert BuddySkillRouter.creative("what did he just say?").input.equals("current-en");
    assert BuddySkillRouter.creative("इस वीडियो का पिछला हिस्सा समझाओ").input.equals("previous-hi");
    var note=BuddySkillRouter.direct("Find my note about calculus",true);
    assert note.skill==BuddySkillRouter.Skill.NOTE_LOOKUP && note.input.equals("calculus");
    assert BuddySkillRouter.direct("mere notes me project ideas dhundo",true).input.equals("project ideas");
    assert BuddySkillRouter.direct("मेरे नोट्स में प्रोजेक्ट खोजो",true).input.equals("प्रोजेक्ट");
    for(String phrase:new String[]{"Search my notes for password 123456", "Find my notes about all", "Find my note about calculus then send it","Find my note about https://example.com",
         "Find my note about", "Find my note about last","Find my previous note", "show me my notes containing token"}) {
      assert BuddySkillRouter.noteRequested(phrase):phrase;
      assert BuddySkillRouter.direct(phrase,true)==null:phrase;
    }
    assert BuddySkillRouter.direct("Find my note about calculus",false)==null;
    String unseen="Could a visual help with comet trails?";
    var match=BuddySkillRouter.match(unseen,true,false);
    assert match.skill==BuddySkillRouter.Skill.MATCH && match.input.equals(unseen);
    assert BuddySkillRouter.match(unseen,false,false)==null;
    assert BuddySkillRouter.match(unseen,true,true)==null;
    for(String unsafe:new String[]{"my bank account","forward email","example.net","delete the drawing","use OTP 12345","send my password","x\u202Eyz"})
      assert BuddySkillRouter.match(unsafe,true,false)==null:unsafe;
    // A registered model cannot plan without a screen scope. In this situation
    // only genuinely creative-looking requests may offer the local review.
    for(String subject:new String[]{"Could a visual help with comet trails?", "Maybe an illustration of fluid dynamics?",
        "Mujhe refraction ka ek diagram chahiye", "क्या प्रकाश का आरेख मिल सकता है?", "A 3d representation of a fruit"}) {
      var alternative=BuddySkillRouter.matchCreativeAlternative(subject,true,false);
      assert alternative!=null && alternative.skill==BuddySkillRouter.Skill.MATCH && alternative.input.equals(subject):subject;
      assert BuddySkillRouter.matchCreativeAlternative(subject,false,false)==null:subject;
      assert BuddySkillRouter.matchCreativeAlternative(subject,true,true)==null:subject;
    }
    for(String subject:new String[]{"Acme Video", "Graph", "Diagram", "Graph Editor", "Do not make a diagram", "Can we go somewhere?", "Open my diagram", "Find a graph in Files",
        "Search diagrams on YouTube", "WhatsApp kholo", "Mujhe diagram wali app kholo", "Sketch app chalao",
        "गैलरी में चित्र खोजो", "Draw a diagram then upload it", "Need an account diagram", "Need a password graph"}) {
      assert BuddySkillRouter.matchCreativeAlternative(subject,true,false)==null:subject;
    }
    var k="0123456789abcdef0123456789abcdef";
    assert BuddySkillRouter.stage(match,0,1,k).equals(k) && BuddySkillRouter.take(k,1,1,true)==match;
    assert BuddySkillRouter.stage(note,0,1,k).equals(k) && BuddySkillRouter.take(k,1,1,true)==note;
    assert BuddySkillRouter.stage(prior,0,1,k).equals(k) && BuddySkillRouter.take(k,1,1,true)==prior;
    assert BuddySkillRouter.stage(draw,100,1,k).equals(k);
    assert BuddySkillRouter.take("bad",110,1,true)==null;
    assert BuddySkillRouter.take(k,112,1,true)==draw && BuddySkillRouter.take(k,113,1,true)==null;
    BuddySkillRouter.stage(draw,100,1,k);assert BuddySkillRouter.take(k,112,2,true)==null;
    BuddySkillRouter.stage(draw,100,1,k);assert BuddySkillRouter.take(k,30100,1,true)==null;
    BuddySkillRouter.stage(draw,100,1,k);assert BuddySkillRouter.take(k,120,1,false)==null;
    BuddySkillRouter.stage(draw,100,1,k);BuddySkillRouter.clear();assert BuddySkillRouter.take(k,121,1,true)==null;
    System.out.println("Buddy voice skill intent, exact scope, expiry, Stop and one-use follow-through passed.");
  }
}
