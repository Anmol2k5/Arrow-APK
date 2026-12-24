package dev.arrow.apk;
public class BuddyPipTicketTest {
 public static void main(String[]args){
   BuddyPipTicket t=new BuddyPipTicket();long a=t.stage(10);
   assert !t.launch(9,4);assert !t.launch(45010,4);assert !t.current(a,20);
   long b=t.stage(100);assert !t.launch(110,-1);assert t.launch(120,72);assert !t.launch(121,72);
   assert t.target(b,121,72)&&!t.target(a,121,72)&&!t.target(b,121,73)&&!t.target(b,121,-1);
   assert !t.current(b,119)&&!t.current(b,45120);assert !t.expand(a,122);
   assert t.expand(b,122)&&t.isExpanded()&&!t.target(b,123,72);
   t.clear();assert !t.current(b,124)&&!t.isExpanded();System.out.println("PASS one-shot, window-bound, time-limited scene PiP handoff");
 }
}
