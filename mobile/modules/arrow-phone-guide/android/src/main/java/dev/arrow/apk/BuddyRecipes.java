package dev.arrow.apk;

import java.io.*;
import java.util.*;
import java.util.regex.*;

/** A saved command is a closed semantic destination, never an Intent, coordinate or permission.
 * A revocation or rename takes effect on the next voice lookup. Replays still go through native
 * destination resolution, current authorization, the visible cancel window, and fresh verification. */
final class BuddyRecipes {
    static final int MAX=8, BYTES=8192;
    private static final Pattern NAMED=Pattern.compile("[\\p{L}\\p{M}][\\p{L}\\p{M} ]{0,29}");
    private static final List<String> BAD=Arrays.asList("arrow","buddy","stop","cancel","password","otp","pin","रुको","एरो");
    static String name(String raw){
        if(raw==null||raw.length()>40)return null;
        String n=raw.trim().toLowerCase(Locale.ROOT).replaceAll(" +"," ");
        return NAMED.matcher(n).matches()&&Collections.disjoint(BAD,Arrays.asList(n.split(" ")))?n:null;
    }
    static String invocation(String utterance){
        String v=WakeCommand.normalize(utterance).toLowerCase(Locale.ROOT);
        for(String prefix:new String[]{"run shortcut ","shortcut chalao ","शॉर्टकट चलाओ "})
            if(v.startsWith(prefix))return name(v.substring(prefix.length()));
        return null;
    }
    // Only exact package launches (not implicit Settings pages, photos or camera), or a verified YouTube search.
    static WakeCommand command(String target,String q){
        WakeCommand.Target t;
        try{t=WakeCommand.Target.valueOf(target);}catch(RuntimeException invalid){return null;}
        if(t.pkg==null||q==null)return null;
        if(!q.isEmpty())return t==WakeCommand.Target.YOUTUBE?WakeCommand.search(t,q):null;
        return WakeCommand.resolve("Open "+t.names[0],null,false);
    }
    static final class Entry {
        final String name;final WakeCommand value;final long verifiedAt;final boolean enabled;
        Entry(String name,WakeCommand cmd,long verifiedAt,boolean enabled){
            if(!Objects.equals(name,BuddyRecipes.name(name))||name==null||cmd==null||verifiedAt<=0||
               command(cmd.target.name(),cmd.query)==null)throw new IllegalArgumentException("Invalid shortcut.");
            this.name=name;this.value=cmd;this.verifiedAt=verifiedAt;this.enabled=enabled;
        }
    }
    private final Map<String,Entry> entries;
    BuddyRecipes(){entries=Collections.emptyMap();}
    private BuddyRecipes(Map<String,Entry> map){entries=Collections.unmodifiableMap(map);}
    Collection<Entry> rows(){return entries.values();}
    Entry find(String name){return entries.get(name);}
    WakeCommand spoken(String raw){
        String alias=invocation(raw);
        Entry e=alias==null?null:find(alias);
        return e!=null&&e.enabled?command(e.value.target.name(),e.value.query):null;
    }
    BuddyRecipes add(Entry entry){
        if(entries.size()>=MAX||entries.containsKey(entry.name))throw new IllegalArgumentException("Choose an unused name (eight shortcuts maximum).");
        Map<String,Entry> copy=new LinkedHashMap<>(entries);copy.put(entry.name,entry);
        return new BuddyRecipes(copy);
    }
    BuddyRecipes replace(Entry old,Entry next){
        if(find(old.name)!=old)throw new IllegalStateException("Shortcut changed. Reopen the list.");
        Map<String,Entry> copy=new LinkedHashMap<>(entries);copy.remove(old.name);
        if(next!=null&&copy.put(next.name,next)!=null)throw new IllegalArgumentException("Choose an unused name.");
        return new BuddyRecipes(copy);
    }
    byte[] encode()throws IOException{
        ByteArrayOutputStream buf=new ByteArrayOutputStream();DataOutputStream out=new DataOutputStream(buf);
        out.writeInt(0x41525231);out.writeByte(entries.size());
        for(Entry e:entries.values()){
            out.writeUTF(e.name);out.writeUTF(e.value.target.name());out.writeUTF(e.value.query);
            out.writeLong(e.verifiedAt);out.writeBoolean(e.enabled);
        }
        out.flush();if(buf.size()>BYTES)throw new IOException();return buf.toByteArray();
    }
    static BuddyRecipes decode(byte[] b)throws IOException{
        if(b==null||b.length>BYTES)throw new IOException();
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(b));
        if(in.readInt()!=0x41525231)throw new IOException();
        int count=in.readUnsignedByte();if(count>MAX)throw new IOException();
        BuddyRecipes result=new BuddyRecipes();
        try{
            for(int i=0;i<count;i++){
                String name=in.readUTF();WakeCommand c=command(in.readUTF(),in.readUTF());
                long when=in.readLong();int enabled=in.readUnsignedByte();if(enabled>1)throw new IOException();
                result=result.add(new Entry(name,c,when,enabled!=0));
            }
        }catch(IllegalArgumentException e){throw new IOException("Invalid shortcuts.");}
        if(in.read()!=-1)throw new IOException();return result;
    }
    static final class Replays {
        // Weak identity keys: a cancelled/dropped command cannot retain its recipe or query.
        private final Map<WakeCommand,Entry> pending=new WeakHashMap<>();
        WakeCommand select(BuddyRecipes collection,String utterance){
            if(collection==null)return null;
            WakeCommand c=collection.spoken(utterance);
            if(c!=null)pending.put(c,collection.find(invocation(utterance)));
            return c;
        }
        boolean current(BuddyRecipes collection,WakeCommand command){
            Entry bound=pending.get(command);
            return bound==null || collection!=null&&collection.find(bound.name)==bound&&bound.enabled;
        }
    }
    static final class Learning {
        private long started=-1;private Entry pending;
        void arm(long now){clear();if(now>=0)started=now;}
        void clear(){started=-1;pending=null;}
        private boolean live(long now){
            if(started<0||now<started||now-started>=120_000){clear();return false;}
            return true;
        }
        boolean armed(long now){return live(now)&&pending==null;}
        void verified(WakeCommand c,long now,long wall){
            if(c==null||!armed(now)||wall<=0||command(c.target.name(),c.query)==null)return;
            if(!c.query.isEmpty()&&!WakeConversation.retainableQuery(c.query)){
                clear();return; // Do not let a private search or its successor become a learned shortcut.
            }
            pending=new Entry("pending",c,wall,false);started=now;
        }
        Entry pending(long now){return live(now)?pending:null;}
    }
}
