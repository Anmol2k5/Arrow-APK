package dev.arrow.apk;
public final class BuddyMultilingualTest {
  static void query(String words, WakeCommand.Target previous, WakeCommand.Target expected,String q) {
    WakeCommand c=WakeCommand.resolve(words,previous,false);
    if(c==null||c.target!=expected||!q.equals(c.query))throw new AssertionError(words+" -> "+(c==null?"null":c.preview()));
  }
  static void deny(String w, WakeCommand.Target previous){
    if(WakeCommand.resolve(w,previous,false)!=null)throw new AssertionError("should not dispatch: "+w);
  }
  public static void main(String[] args){
    WakeCommand.Target yt=WakeCommand.Target.YOUTUBE, chrome=WakeCommand.Target.CHROME,
      maps=WakeCommand.Target.MAPS, spotify=WakeCommand.Target.SPOTIFY;
    query("Hey Arrow, YouTube kholo aur cricket highlights search karo!",null,yt,"cricket highlights");
    query("यूट्यूब खोलो और अरिजीत सिंह सर्च करो",null,yt,"अरिजीत सिंह");
    query("Open Chrome and search for Delhi weather",null,chrome,"Delhi weather");
    query("Search for electric cars in Chrome",yt,chrome,"electric cars");
    query("क्रोम में दिल्ली का मौसम सर्च करो",null,chrome,"दिल्ली का मौसम");
    query("Maps par cafes dhundo",null,maps,"cafes");
    query("मैप्स खोलो और कैफे खोजो",null,maps,"कैफे");
    query("Open Maps and search for nearby cafes.",yt,maps,"nearby cafes");
    query("Find Arijit Singh on Spotify",null,spotify,"Arijit Singh");
    query("Spotify par Arijit Singh search karo",yt,spotify,"Arijit Singh");
    query("Ab best Android phones search karo",chrome,chrome,"best Android phones");
    query("now search for pizza",maps,maps,"pizza");
    for(String w:new String[]{"now send my address","ab open second result","now unlock device",
      "now share my photo","Open Maps and search for PIN 1234","Search Maps for 1 2 3 4",
      "Open Chrome and search for news and send my password","Open Maps and search for https://bad.com",
      "Open Spotify and search for song and then pay", "open Chrome\n","Search for पासवर्ड",
      "Arrow stop","एरो रुको","अब रुको","search for x\u202ey","Open Maps and search"})deny(w,yt);
    WakeConversation c=new WakeConversation();c.start(0);
    c.advance(WakeCommand.resolve("Open Chrome and search for weather",null,false),1);
    query("search for physics",chrome,chrome,"physics");
    if(c.resolve("In Hindi",false).target!=chrome)throw new AssertionError("cross-target qualifier");
    c.advance(WakeCommand.resolve("Open Maps and search for cafes",null,false),2);
    if(c.resolve("previous search",false)!=null)throw new AssertionError("leaked earlier app query");
    System.out.println("Buddy multilingual and private search: PASS");
  }
}
