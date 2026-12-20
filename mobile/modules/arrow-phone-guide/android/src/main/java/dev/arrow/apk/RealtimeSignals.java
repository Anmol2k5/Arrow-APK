package dev.arrow.apk;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;

/** No owner-configured destinations or redirects; never log SDP (network metadata) or credentials. */
final class RealtimeSignals {
    static final int LIMIT=65536;
    static boolean clientSecret(String value) { return value!=null && value.matches("ek_[a-zA-Z0-9_-]{8,500}"); }
    static boolean audioOffer(String s) {
        if(s==null||s.length()>LIMIT)return false;
        String n=s.replace("\r\n","\n");
        if(!n.startsWith("v=0\n") || n.indexOf('\r')>=0 || n.indexOf('\u0000')>=0)return false;
        int audio=0,data=0;
        for(String line:n.split("\n")) {
            if(line.startsWith("m=audio "))audio++;
            else if(line.startsWith("m=application "))data++;
            else if(line.startsWith("m="))return false;
        }
        return audio==1 && data<=1;
    }
    interface Handoff { boolean bind(HttpsURLConnection c); }
    static String exchange(String secret, String offer, Handoff owner) throws IOException {
        if(!clientSecret(secret)||!audioOffer(offer)) throw new IOException();
        HttpsURLConnection c=(HttpsURLConnection)new URL("https://api.openai.com/v1/realtime/calls").openConnection();
        try{
            if(!owner.bind(c))throw new IOException();
            c.setInstanceFollowRedirects(false);c.setUseCaches(false);
            c.setConnectTimeout(12000);c.setReadTimeout(15000);c.setRequestMethod("POST");
            c.setRequestProperty("Authorization","Bearer "+secret);c.setRequestProperty("Content-Type","application/sdp");
            c.setDoOutput(true);byte[] b=offer.getBytes(StandardCharsets.UTF_8);
            if(b.length>LIMIT)throw new IOException();c.setFixedLengthStreamingMode(b.length);
            try(OutputStream out=c.getOutputStream()){out.write(b);}
            if(c.getResponseCode()!=200 && c.getResponseCode()!=201)throw new IOException();
            String type=c.getContentType();
            if(type==null||!type.split(";")[0].trim().equalsIgnoreCase("application/sdp"))throw new IOException();
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] buf=new byte[4096];int n;while((n=in.read(buf))!=-1){if(out.size()+n>LIMIT)throw new IOException();out.write(buf,0,n);}
                String answer=out.toString("UTF-8");if(!audioOffer(answer))throw new IOException();return answer;
            }
        }finally{c.disconnect();}
    }
}
