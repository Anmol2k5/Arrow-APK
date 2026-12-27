package dev.arrow.apk;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

/** Functional interoperability only, using an ephemeral JVM test key, not a device credential. */
public final class LearnedRouteEnvelopeTest {
    interface Checked { void run() throws Exception; }
    static void rejected(Checked call)throws Exception {
        try {call.run();throw new AssertionError("invalid envelope accepted");}
        catch(GeneralSecurityException | IllegalArgumentException expected){}
    }
    public static void main(String[] args)throws Exception {
        KeyGenerator generator=KeyGenerator.getInstance("AES");generator.init(256);
        SecretKey key=generator.generateKey(), other=generator.generateKey();
        String pkg="fixture.public.alpha";
        byte[] record="1:10:10:900:tabs\nVL:100:सुबह पढ़ाई".getBytes(StandardCharsets.UTF_8);
        byte[] sealed=LearnedRouteEnvelope.seal(key,pkg,record);
        assert Arrays.equals(record,LearnedRouteEnvelope.open(key,pkg,sealed));
        assert !Arrays.equals(sealed,LearnedRouteEnvelope.seal(key,pkg,record));
        rejected(()->LearnedRouteEnvelope.open(other,pkg,sealed));
        rejected(()->LearnedRouteEnvelope.open(key,"fixture.public.beta",sealed));
        for(int pos:new int[]{0,4,15,sealed.length-1}){
            byte[] changed=sealed.clone();changed[pos]^=1;rejected(()->LearnedRouteEnvelope.open(key,pkg,changed));
        }
        rejected(()->LearnedRouteEnvelope.open(key,pkg,Arrays.copyOf(sealed,28)));
        rejected(()->LearnedRouteEnvelope.seal(key,pkg,new byte[0]));
        rejected(()->LearnedRouteEnvelope.seal(key,pkg,new byte[513]));
        assert LearnedRouteEnvelope.open(key,pkg,LearnedRouteEnvelope.seal(key,pkg,new byte[512])).length==512;
        System.out.println("PASS LearnedRouteEnvelope production codec: round-trip, expiry-record encoding, package binding, damage and bounded input (host only)");
    }
}
