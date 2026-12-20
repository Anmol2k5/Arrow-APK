package dev.arrow.apk;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import java.io.*;import java.security.*;import java.util.*;
import javax.crypto.*;import javax.crypto.spec.GCMParameterSpec;

final class WakeModelStore {
  private static final String ALIAS="arrow_enrolled_wake_v1";
  static AtomicFile file(Context c){return new AtomicFile(new File(c.getNoBackupFilesDir(),"wake-enrollment.bin"));}
  static boolean exists(Context c){return file(c).getBaseFile().isFile();}
  private static SecretKey key(boolean create)throws GeneralSecurityException,IOException{
    KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
    if(ks.containsAlias(ALIAS))return (SecretKey)ks.getKey(ALIAS,null);
    if(!create)throw new KeyStoreException("No enrollment");
    KeyGenerator gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
    gen.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
      .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
    return gen.generateKey();
  }
  static synchronized void save(Context c,WakeAcoustic.Model m)throws IOException,GeneralSecurityException{
    byte[] raw=m.serialize();try{
      Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key(true));byte[] iv=cipher.getIV();
      if(iv.length!=12)throw new IOException("Unsupported cipher");byte[] enc=cipher.doFinal(raw);
      AtomicFile f=file(c);FileOutputStream o=f.startWrite();try{o.write(iv);o.write(enc);f.finishWrite(o);}catch(IOException e){f.failWrite(o);throw e;}
    }finally{Arrays.fill(raw,(byte)0);}
  }
  static synchronized WakeAcoustic.Model load(Context c)throws IOException,GeneralSecurityException{
    AtomicFile f=file(c);if(f.getBaseFile().length()>14200)throw new IOException("Invalid model");byte[] arr=f.readFully();if(arr.length<29||arr.length>14200)throw new IOException("Invalid model");
    Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,arr,0,12));byte[] raw=cipher.doFinal(arr,12,arr.length-12);
    try{return WakeAcoustic.Model.read(raw);}finally{Arrays.fill(raw,(byte)0);}
  }
  static synchronized void clear(Context c)throws Exception{file(c).delete();KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);if(ks.containsAlias(ALIAS))ks.deleteEntry(ALIAS);}
  static int sensitivity(Context c){return c.getSharedPreferences("wake-local",0).getInt("sensitivity",1);}
}
