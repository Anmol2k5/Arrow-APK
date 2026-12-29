package dev.arrow.apk;
final class ReviewedVoiceGoalTest{
 public static void main(String[] x){
  String a="0123456789abcdef0123456789abcdef",b="f".repeat(32);
  ReviewedVoiceGoal g=new ReviewedVoiceGoal();
  g.open(a,1,10);assert g.current(a,1,11);assert !g.stage(b,"Scroll",1,11);
  assert g.stage(a,"  दूसरी टैब खोलो  ",1,100);assert !g.stage(a,"overwrite",1,101);
  assert g.take(b,1,102)==null;assert "दूसरी टैब खोलो".equals(g.take(a,1,103));assert g.take(a,1,104)==null;
  for(String privateText:new String[]{""," ","PIN","१२३४","password xx","ab@domain","Zoom\u202E password","x".repeat(401)}){
   g.open(a,1,0);assert !g.stage(a,privateText,1,2);assert g.take(a,1,3)==null;
  }
  g.open(a,1,100);assert !g.stage(a,"go back",2,101);assert !g.stage(a,"go back",1,99);
  assert !g.stage(a,"go back",1,100+ReviewedVoiceGoal.OWNER_MS);
  g.open(a,1,100);assert g.stage(a,"go back",1,111);assert g.take(a,2,112)==null;
  g.open(a,1,100);assert g.stage(a,"go back",1,111);assert g.take(a,1,111+ReviewedVoiceGoal.TEXT_MS)==null;
  g.open(a,1,100);assert g.stage(a,"go back",1,111);g.open(b,1,112);g.drop(a);assert g.take(a,1,113)==null;assert g.current(b,1,113);
  g.drop(b);assert !g.current(b,1,114);g.open("spoofed",1,0);assert !g.current("spoofed",1,1);
  System.out.println("Reviewed live speech draft: owner, privacy, timeout, Stop and single-use assertions passed (host).");
 }
}
