package dev.arrow.apk;
final class BuddyNavigationStopTest {
 public static void main(String[] args){
  String[] stop={"stop","Arrow stop","cancel","ruk ja","बस करो"};
  int n=0;
  for(String word:stop){var w=new BuddyNavStop(100,1,2); w.ready(101,1,2);
   if(!w.finish(word,400,1,2))throw new AssertionError(word);if(w.finish(word,401,1,2))throw new AssertionError("duplicate");n++;}
  for(String word:new String[]{null,"go","approve","send now","don't stop","stop then open Maps"}){
   var w=new BuddyNavStop(100,1,2);w.ready(101,1,2);assert !w.finish(word,104,1,2);assert !w.current(105,1,2);n++;}
  for(long[] t:new long[][]{{99,1,2},{8100,1,2},{102,2,2},{102,1,3}}){
   var w=new BuddyNavStop(100,1,2);w.ready(100,1,2);assert !w.finish("stop",t[0],t[1],t[2]);n++;}
  var first=new BuddyNavStop(100,1,2);assert !first.finish("stop",100,1,2);
  var closed=new BuddyNavStop(100,1,2);closed.ready(101,1,2);closed.close();assert !closed.finish("stop",102,1,2);
  System.out.println((n+2)+" navigation Stop-only recognition scenarios passed (host).");
 }
}
