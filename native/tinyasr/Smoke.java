package dev.arrow.apk;
import java.nio.file.*;
import java.nio.*;
import java.util.Arrays;
import org.json.JSONArray;
public class Smoke {
    public static void main(String[] args)throws Exception{
        Path root=Path.of(args[0]);
        String vad=root.resolve("silero_vad.onnx").toString();
        byte[] raw=Files.readAllBytes(Path.of(args[1]));
        short[] audio=new short[raw.length/2];
        ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(audio);
        int result=TinySpeech.identify(Files.readAllBytes(root.resolve("tinylid.bin")),Files.readAllBytes(Path.of(vad)),audio,audio.length);
        System.out.println("language "+result);
        for(boolean hi:new boolean[]{false,true}){
            if(!TinySpeech.begin(root.resolve(hi?"hi-mr-ur.tzf":"en-ru-uk.tzf").toString(),vad,hi))throw new AssertionError();
            try{
                TinySpeech s=new TinySpeech();
                for(int i=0;i<audio.length;i+=800){
                    s.feed(hi?new short[800]:Arrays.copyOfRange(audio,i,i+800));
                    if(s.ended)break;
                }
                System.out.println("speech="+s.heard+" ended="+s.ended);
                if(s.ended==hi||s.heard==hi)throw new AssertionError();
                s.feed(null);
                System.out.println(s.transcript());
                if(hi?!s.transcript().isEmpty():!s.transcript().equalsIgnoreCase("open camera"))throw new AssertionError();
            }finally{TinySpeech.releaseNative();}
        }
        TinySpeech draft=new TinySpeech();
        draft.accept(new JSONArray("[{type:'partial',open:[{}],tail:[]}]"));
        if(!draft.transcript().isEmpty())throw new AssertionError();
        draft.accept(new JSONArray("[{type:'commit',words:[{text:'कैमरा'},{text:'खोलो।'}]}]"));
        if(!draft.transcript().equals("कैमरा खोलो")||result!=1)throw new AssertionError();
    }
}
