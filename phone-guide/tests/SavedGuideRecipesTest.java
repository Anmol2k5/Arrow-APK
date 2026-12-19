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
   Files.write(record,new byte[]{1,2});
   try{first.load();throw new AssertionError("Malformed state was accepted");}
   catch(IOException expected){}
   first.clear();
   assert first.load().isEmpty()&&!Files.exists(record);
  }finally{Files.deleteIfExists(record);Files.delete(home);}
  System.out.println("Saved guide recipes checks passed.");
 }
}
