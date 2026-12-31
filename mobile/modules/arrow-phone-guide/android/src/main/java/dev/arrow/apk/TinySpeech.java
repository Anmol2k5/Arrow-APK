package dev.arrow.apk;

import java.nio.charset.StandardCharsets;
import org.json.*;

// All calls are serialized by TinyTurn, including on cancellation.
final class TinySpeech {
    static { System.loadLibrary("arrow_asr"); }
    static native boolean begin(String model,String vad,boolean hindi);
    static native byte[] decode(short[] pcm);
    static native void releaseNative();
    static native int identify(byte[] lid,byte[] vad,short[] pcm,int count);

    private final StringBuilder committed=new StringBuilder();
    boolean heard,ended;
    void feed(short[] pcm) throws JSONException {
        byte[] events=decode(pcm);
        if(events==null)throw new IllegalStateException();
        accept(new JSONArray(new String(events,StandardCharsets.UTF_8)));
    }
    void accept(JSONArray events) throws JSONException {
        boolean committedNow=false,open=false;
        for(int i=0;i<events.length();i++){
            JSONObject event=events.getJSONObject(i);
            switch(event.getString("type")){
                case "commit", "replace" -> {
                    if("replace".equals(event.getString("type")))committed.setLength(0);
                    JSONArray words=event.getJSONArray("words");
                    for(int j=0;j<words.length();j++){
                        JSONObject word=words.getJSONObject(j);
                        if(committed.length()>0&&!word.optBoolean("join"))committed.append(' ');
                        committed.append(word.getString("text"));
                    }
                    committedNow=words.length()>0;
                    heard|=committedNow;
                }
                case "partial" -> {
                    open=event.getJSONArray("open").length()+event.getJSONArray("tail").length()>0;
                    heard|=open;
                }
                case "eou" -> ended=event.getDouble("p")>0.5;
            }
        }
        if(committedNow&&!open)ended=true;
    }
    String transcript(){
        return committed.toString().trim().replaceFirst("[.!?।]+$","").trim();
    }
}
