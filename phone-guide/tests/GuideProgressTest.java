package dev.arrow.phone;

import static dev.arrow.phone.GuideProgress.Advance.*;
import static dev.arrow.phone.GuideProgress.ImportResult.*;

final class GuideProgressTest {
 static final String A="a".repeat(64), B="b".repeat(64), C="c".repeat(64);
 static void same(Object actual,Object expected){if(!actual.equals(expected))throw new AssertionError(actual+" != "+expected);}
 public static void main(String[] args){
  GuideProgress x=new GuideProgress();
  for(GuideProgress.Recipe recipe:GuideProgress.Recipe.values()){
   x.start(recipe,10);same(x.advance(11),WAITING);
   long old=x.beginImport(12), fresh=x.beginImport(13);
   same(x.finishImport(old,A,14),STALE);same(x.finishImport(fresh,A,14),ACCEPTED);
   same(x.finishImport(fresh,C,15),STALE);same(x.advance(16),NEXT);
   same(x.finishImport(x.beginImport(17),A,18),REPEATED);same(x.advance(19),WAITING);
   same(x.finishImport(x.beginImport(20),"bad",21),INVALID);
   same(x.finishImport(x.beginImport(22),B,23),ACCEPTED);
   x.discard();same(x.advance(24),WAITING);
   same(x.finishImport(x.beginImport(25),C,26),ACCEPTED);
   if(recipe.steps.length>2)same(x.advance(27),NEXT);
   long interrupted=x.beginImport(28);x.stop();
   same(x.finishImport(interrupted,C,29),STALE);same(x.advance(30),STOPPED);
   x.start(recipe,40);
   same(x.finishImport(x.beginImport(41),A,42),ACCEPTED);same(x.advance(43),NEXT);
   same(x.finishImport(x.beginImport(44),B,45),ACCEPTED);
   if(recipe.steps.length>2){
    same(x.advance(46),NEXT);
    same(x.finishImport(x.beginImport(47),C,48),ACCEPTED);same(x.advance(49),DONE);
   }else same(x.advance(46),DONE);
   same(x.advance(50),STOPPED);
   x.start(recipe,100);long until=x.beginImport(101);
   same(x.finishImport(until,A,100+GuideProgress.STEP_MS),STALE);
   same(x.advance(100+GuideProgress.STEP_MS),STOPPED);
   x.start(recipe,200);same(x.advance(199),EXPIRED);
  }
  System.out.println("Guide progress: all recipes, manual verification, distinct photos, stale and canceled imports, expiry passed.");
 }
}
