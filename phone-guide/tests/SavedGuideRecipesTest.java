package dev.arrow.phone;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;

public final class SavedGuideRecipesTest {
 public static void main(String[] args) throws Exception{
  Path home=Files.createTempDirectory("arrow-saved-recipes");
  Path record=home.resolve("saved");
  GuideProgress.Recipe a=GuideProgress.Recipe.BLUETOOTH,b=GuideProgress.Recipe.BATTERY;
  GuideProgress.Recipe c=GuideProgress.Recipe.DISPLAY,d=GuideProgress.Recipe.CLOCK_TIMER;
  try{
   SavedGuideRecipes first=new SavedGuideRecipes(record);
   assert first.load().isEmpty()&&!Files.exists(record);
   first.set(a,true);first.set(a,true);
   assert new SavedGuideRecipes(record).load().equals(EnumSet.of(a));
   first.set(b,true);
   assert new SavedGuideRecipes(record).load().equals(EnumSet.of(a,b))&&Files.size(record)==1;
   first.set(a,false);
   assert new SavedGuideRecipes(record).load().equals(EnumSet.of(b));
   first.set(b,false);
   assert first.load().isEmpty()&&!Files.exists(record);
   // Upgrading the existing one-byte v1 store preserves both pre-existing bits.
   Files.write(record,new byte[]{3});
   assert first.load().equals(EnumSet.of(a,b));
   first.set(c,true);
   assert new SavedGuideRecipes(record).load().equals(EnumSet.of(a,b,c));
   assert Files.readAllBytes(record)[0]==7&&Files.size(record)==1;
   first.set(c,false);
   assert first.load().equals(EnumSet.of(a,b))&&Files.readAllBytes(record)[0]==3;
   // The previous three-guide store also upgrades without moving or reusing bits.
   Files.write(record,new byte[]{7});
   first.set(d,true);
   assert new SavedGuideRecipes(record).load().equals(EnumSet.of(a,b,c,d));
   assert Files.readAllBytes(record)[0]==15&&Files.size(record)==1;
   first.set(d,false);
   assert first.load().equals(EnumSet.of(a,b,c))&&Files.readAllBytes(record)[0]==7;
   Files.write(record,new byte[]{16});
   try{first.load();throw new AssertionError("Unknown recipe bit was accepted");}
   catch(IOException expected){}
   Files.write(record,new byte[]{1,2});
   try{first.load();throw new AssertionError("Malformed state was accepted");}
   catch(IOException expected){}
   first.clear();
   assert first.load().isEmpty()&&!Files.exists(record);
  }finally{Files.deleteIfExists(record);Files.delete(home);}
  System.out.println("Saved guide recipes checks passed.");
 }
}
