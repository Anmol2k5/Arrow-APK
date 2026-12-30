package dev.arrow.apk;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Local storage encoding only. Keys are supplied by the Android Keystore owner. */
final class LearnedRouteEnvelope {
    static final int MAX_PLAIN=512, MAX_WIRE=1+12+MAX_PLAIN+16;
    private static byte[] context(String pkg) {
        return ("Arrow local navigation routes/v2:"+pkg).getBytes(StandardCharsets.UTF_8);
    }
    static byte[] seal(SecretKey key,String pkg,byte[] plain) throws GeneralSecurityException {
        if(plain.length==0||plain.length>MAX_PLAIN)throw new IllegalArgumentException("Invalid route size");
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE,key);
        byte[] iv=c.getIV();
        if(iv.length!=12)throw new GeneralSecurityException("Unsupported route cipher");
        c.updateAAD(context(pkg));
        byte[] body=c.doFinal(plain), wire=new byte[1+iv.length+body.length];
        wire[0]=2;System.arraycopy(iv,0,wire,1,iv.length);System.arraycopy(body,0,wire,13,body.length);
        return wire;
    }
    static byte[] open(SecretKey key,String pkg,byte[] wire) throws GeneralSecurityException {
        if(wire.length<30||wire.length>MAX_WIRE||wire[0]!=2)throw new GeneralSecurityException("Invalid route storage");
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,Arrays.copyOfRange(wire,1,13)));
        c.updateAAD(context(pkg));return c.doFinal(wire,13,wire.length-13);
    }
}
