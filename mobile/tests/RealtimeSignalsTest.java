package dev.arrow.apk;

import java.io.IOException;

/** No network request. The binding rejection occurs before getOutputStream/connect. */
public class RealtimeSignalsTest {
 public static void main(String[] args) throws Exception {
  String key="ek_"+"a".repeat(20),offer="v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\nm=application 9 UDP/DTLS/SCTP webrtc-datachannel\r\n";
  assert RealtimeSignals.clientSecret(key);assert !RealtimeSignals.clientSecret("sk-"+"b".repeat(20));
  assert !RealtimeSignals.clientSecret("ek_"+("a".repeat(501)));
  assert !RealtimeSignals.clientSecret(key+"\n");
  assert RealtimeSignals.audioOffer(offer);
  for(String invalid:new String[]{offer+"m=video 9 RTP 123\r\n",offer+"m=audio 9 RTP 100\r\n",offer+"\rbroken",
    offer+"x".repeat(65537),offer+"\u0000","v=01\nm=audio 9\n","v=0\nm=message 9\n"})assert !RealtimeSignals.audioOffer(invalid);
  boolean[] bound={false};
  try {RealtimeSignals.exchange(key,offer,c->{assert c.getURL().toString().equals("https://api.openai.com/v1/realtime/calls");bound[0]=true;return false;});throw new AssertionError();}
  catch(IOException expected){assert bound[0];}
  System.out.println("RealtimeSignals: fixed HTTPS endpoint, client-secret boundary, audio-only SDP, canceled-before-connect passed.");
 }
}
