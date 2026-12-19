package dev.arrow.phone;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.EnumSet;

/** Saves only allowlisted recipe flags: no evidence, progress, names or user text. */
final class SavedGuideRecipes {
 private static final Object LOCK=new Object();
 private static final int KNOWN_FLAGS=0b1111;
 private final Path path;
 SavedGuideRecipes(Path path){this.path=path;}

 EnumSet<GuideProgress.Recipe> load() throws IOException{
  synchronized(LOCK){
   int bits=read();
   EnumSet<GuideProgress.Recipe> result=EnumSet.noneOf(GuideProgress.Recipe.class);
   for(GuideProgress.Recipe item:GuideProgress.Recipe.values())if((bits&flag(item))!=0)result.add(item);
   return result;
  }
 }
 void set(GuideProgress.Recipe recipe,boolean save) throws IOException{
  synchronized(LOCK){
   int old=read(),bit=flag(recipe),next=save?old|bit:old&~bit;
   if(next==old)return;
   if(next==0){clear();return;}
   Path tmp=Files.createTempFile(path.getParent(),"guide-recipes-",".tmp");
   try{
    Files.write(tmp,new byte[]{(byte)next});
    Files.move(tmp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
   }finally{Files.deleteIfExists(tmp);}
  }
 }
 void clear() throws IOException{
  synchronized(LOCK){Files.deleteIfExists(path);}
 }
 private int read() throws IOException{
  try(InputStream input=Files.newInputStream(path)){
   int value=input.read();
   if(value<1||(value&~KNOWN_FLAGS)!=0||input.read()!=-1)throw new IOException("Invalid saved recipe flags");
   return value;
  }catch(NoSuchFileException missing){return 0;}
 }
 private static int flag(GuideProgress.Recipe recipe){
  switch(recipe){
   case BLUETOOTH:return 1;
   case BATTERY:return 2;
   case DISPLAY:return 4;
   case CLOCK_TIMER:return 8;
   default:throw new IllegalArgumentException("Recipe unavailable.");
  }
 }
}
