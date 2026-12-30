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
  coverage();
  System.out.println((n+2)+" navigation Stop-only recognition scenarios passed (host).");
 }
 static void coverage(){
   var c=new BuddyNavStop.Coverage(100,4,9,true);
   assert !c.consent(false)&&c.consent(true);
   assert c.acquire(99,4,9)==null&&c.acquire(100,3,9)==null&&c.acquire(100,4,8)==null;
   var first=c.acquire(100,4,9);assert first!=null&&c.acquire(101,4,9)==null;
   first.ready(101,4,9);assert c.end(first,true,8100,4,9);
   assert c.acquire(8699,4,9)==null;
   var second=c.acquire(8700,4,9);assert second!=null;
   assert !c.end(first,true,8710,4,9); // delayed callbacks cannot close a newer owner
   second.ready(8720,4,9);assert second.finish("बस करो",8900,4,9);
   assert !c.end(second,true,9000,4,9);assert !c.current(9000,4,9);
   for(int kind=0;kind<8;kind++){
     var lease=new BuddyNavStop.Coverage(10,1,3,kind!=0);var r=lease.acquire(10,1,3);
     if(kind!=1)r.ready(20,1,3);
     if(kind==2)r.speech(100,1,3);
     if(kind==3)lease.close();
     assert !lease.end(r,kind!=4,kind==5?100:kind==6?90_010:3000,kind==7?2:1,3);
     assert lease.acquire(4000,1,3)==null;
   }
   var max=new BuddyNavStop.Coverage(0,1,1,true);int count=0;
   for(long t=0;t<40_000;t+=1600){
     var w=max.acquire(t,1,1);if(w==null)break;
     w.ready(t,1,1);count++;max.end(w,true,t+1000,1,1);
   }
   assert count==BuddyNavStop.Coverage.MAX_WINDOWS;
   var hard=new BuddyNavStop.Coverage(50,1,1,true);
   assert !hard.current(90_050,1,1)&&hard.acquire(90_050,1,1)==null;
   System.out.println("PASS navigation-long Stop: old grant unchanged, explicit opt-in, post-eight-second Stop, epoch fences, mic gap, no rearm after speech/error/revocation, wall and request budgets.");
 }
}
