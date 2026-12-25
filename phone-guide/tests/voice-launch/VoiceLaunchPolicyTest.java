package dev.arrow.apk;

public final class VoiceLaunchPolicyTest {
  public static void main(String[] args) {
    WakeConversation.RecentApp hint=new WakeConversation.RecentApp();
    WakeCommand youtube=WakeCommand.resolve("Open YouTube",null,false);
    hint.dispatched(youtube,100);
    WakeCommand follow=hint.takeSearch("Search Ronnie Gaming",5000);
    assert follow.target==WakeCommand.Target.YOUTUBE && follow.query.equals("Ronnie Gaming");
    assert hint.takeSearch("search again",5100)==null;
    hint.dispatched(follow,100);
    assert hint.takeSearch("ab Ronnie Gaming search karo",60099).query.equals("Ronnie Gaming");
    for(String bad:new String[]{"repeat search","last search","now Hindi films","Search Spotify for jazz",
            "open the channel","Stop","search OTP 123456","search cats and send it","search me@example.com"}){
        hint.dispatched(youtube,100);
        assert hint.takeSearch(bad,200)==null : bad;
    }
    for(long invalid:new long[]{99,60100}){
        hint.dispatched(youtube,100);
        assert hint.takeSearch("search cricket",invalid)==null;
    }
    hint.dispatched(WakeCommand.resolve("Open Maps",null,false),100);
    assert hint.takeSearch("search Delhi",200).target==WakeCommand.Target.MAPS;
    hint.dispatched(youtube,100);
    hint.dispatched(WakeCommand.resolve("Open Camera",null,false),200);
    assert hint.takeSearch("search cricket",300)==null;
    hint.dispatched(youtube,100);
    hint.clear();
    assert hint.takeSearch("search cricket",300)==null;

    WakeConversation chat=new WakeConversation();
    chat.start(10);
    assert chat.advance(chat.resolve("Open YouTube",false),20);
    assert chat.advance(chat.resolve("Search for cricket highlights",false),30);
    WakeCommand hindi=chat.resolve("Ab Hindi wale",false);
    assert hindi.query.equals("cricket highlights Hindi");
    assert chat.answer("last search").equals("You asked for cricket highlights");
    assert chat.advance(hindi,40);
    WakeCommand dated=chat.resolve("अब कल वाले",false);
    assert dated.query.equals("cricket highlights Hindi yesterday");
    assert chat.advance(dated,50);
    assert chat.resolve("previous search",false).query.equals(hindi.query);
    WakeCommand english=chat.resolve("in English",false);
    assert english.query.equals("cricket highlights yesterday English");
    assert chat.advance(english,60);
    assert !chat.advance(null,70);
    assert !chat.active(80) && chat.resolve("repeat search",false)==null;
    chat.start(0);
    assert !chat.active(WakeConversation.WINDOW_MS);
    assert !chat.advance(null,WakeConversation.WINDOW_MS);
    chat.start(10);
    assert chat.advance(chat.resolve("YouTube search cats",false),20);
    assert chat.resolve("Ab OTP 12345",false)==null;
    assert chat.advance(chat.resolve("Open Maps",false),30);
    assert chat.resolve("Ab Hindi wale",false)==null;
    assert !chat.advance(chat.resolve("Open Camera",false),40);
    for(String stop:new String[]{"Stop","Hey Arrow, stop listening.","bas karo","बंद करो","रुको","ye kaam rok do","ये काम रोक दो।","ruk jao","Hey Arrow, stop this workflow."})
      assert WakeConversation.stop(stop);
    assert !WakeConversation.stop("search YouTube for stop motion");
    chat.start(10);
    for(String hold:new String[]{"Please pause the microphone.","mic pause karo","माइक पॉज़ करो","सुनना रोक दो"})
      assert WakeConversation.pauseInput(hold)&&!WakeConversation.stop(hold)&&chat.resolve(hold,false)==null;
    for(String other:new String[]{"don't pause listening","search YouTube for pause listening","pause music","resume listening","ये काम रोक दो और खोलो"})
      assert !WakeConversation.pauseInput(other)&&!WakeConversation.stop(other);
    chat.clear();
    assert !chat.active(11) && !chat.following();
    assert WakeCommand.needsTopic("Open YouTube and search");
    assert !WakeCommand.needsTopic("YouTube search cats");
    assert "".equals(WakeCommand.parse("open YouTube"));
    assert "lofi beats".equals(WakeCommand.parse("Open YouTube and search for lofi beats."));
    assert "songs".equals(WakeCommand.parse("YouTube pe songs search karo"));
    assert "गाने".equals(WakeCommand.parse("यूट्यूब पर गाने सर्च करो"));
    for(String unsafe:new String[]{"open YouTube and search","search YouTube for","open WhatsApp","YouTube search OTP 12345","youtube search https://example.com","search YouTube for password"})assert WakeCommand.parse(unsafe)==null:unsafe;
    assert WakeCommand.resolve("Hey Arrow, open YouTube",null,false).target==WakeCommand.Target.YOUTUBE;
    assert WakeCommand.resolve("Ab Hindi lo-fi",WakeCommand.Target.YOUTUBE,false).query.equals("Hindi lo-fi");
    assert WakeCommand.resolve("अब गाने सर्च करो",WakeCommand.Target.YOUTUBE,false).query.equals("गाने");
    assert WakeCommand.resolve("Ab Hindi lo-fi",null,false)==null;
    assert WakeCommand.resolve("ab cancel",WakeCommand.Target.YOUTUBE,false)==null;
    assert WakeCommand.resolve("now password",WakeCommand.Target.YOUTUBE,false)==null;
    assert WakeCommand.resolve("Open camera",null,false).target==WakeCommand.Target.CAMERA;
    assert WakeCommand.resolve("WhatsApp kholo",null,false).target==WakeCommand.Target.WHATSAPP;
    assert WakeCommand.resolve("कैमरा खोलो",null,false).target==WakeCommand.Target.CAMERA;
    assert WakeCommand.resolve("Open Bluetooth settings",null,false).target==WakeCommand.Target.BLUETOOTH;
    assert WakeCommand.resolve("search for Arijit Singh",WakeCommand.Target.YOUTUBE,false).query.equals("Arijit Singh");
    assert WakeCommand.resolve("Search for songs",WakeCommand.Target.SETTINGS,false)==null;
    assert WakeCommand.resolve("open settings and delete",null,false)==null;
    assert WakeCommand.resolve("send whatsapp message",null,false)==null;
    assert WakeCommand.resolve("cancel",WakeCommand.Target.YOUTUBE,true)==null;
    assert WakeCommand.resolve("Open camera",WakeCommand.Target.YOUTUBE,true).target==WakeCommand.Target.YOUTUBE;
    for(WakeCommand.Target t:WakeCommand.Target.values())for(String alias:t.names)
      assert WakeCommand.resolve("Open "+alias,null,false).target==t;
    assert WakeCommand.resolve("Search YouTube for music",WakeCommand.Target.YOUTUBE,false).query.equals("music");
    assert WakeCommand.resolve("YouTube kholo aur music search karo",null,false).query.equals("music");
    assert WakeCommand.resolve("गाने सर्च करो",WakeCommand.Target.YOUTUBE,false).query.equals("गाने");
    Object front=new Object(), rotated=new Object();
    VoiceLaunchPolicy.Tickets<String> t=new VoiceLaunchPolicy.Tickets<>();
    String id=t.issue("camera",front,100);
    assert t.take("wrong",front,101)==null && t.matches(id);
    assert "camera".equals(t.take(id,front,101));
    assert t.take(id,front,102)==null;
    id=t.issue("calc",front,1);assert t.take(id,rotated,2)==null && !t.matches(id);
    id=t.issue("calc",front,0);assert t.take(id,front,15000)==null;
    id=t.issue("settings",front,100);assert t.take(id,front,99)==null;
    id=t.issue("camera",front,100);String newer=t.issue("video-camera",front,100);
    assert t.take(id,front,100)==null && "video-camera".equals(t.take(newer,front,15099));
    id=t.issue("camera",front,0);t.clear();assert t.take(id,front,0)==null;
    VoiceLaunchPolicy.Selection<String> s=new VoiceLaunchPolicy.Selection<>();
    id=s.set("selected");assert id.matches("picked:[0-9a-f-]{36}");
    assert s.get("arbitrary.package")==null && "selected".equals(s.get(id));
    String info=id.replace("picked:","app-info:");assert "selected".equals(s.get(info));
    assert s.get("app-info:wrong")==null;
    String replacement=s.set("second");assert s.get(id)==null && s.get(info)==null;
    s.clear();assert s.get(replacement)==null;
    assert VoiceLaunchPolicy.appFilter("Google Maps");
    assert VoiceLaunchPolicy.appFilter("मैप्स");
    for(String name:new String[]{""," x","org.example","https://example.com","bad\nname","x".repeat(49)})
      assert !VoiceLaunchPolicy.appFilter(name);
    for(String safe:new String[]{"camera","video-camera","youtube","calculator","settings","wifi-settings","bluetooth-settings","display-settings","battery-settings"})assert VoiceLaunchPolicy.fixed(safe);
    for(String other:new String[]{"open","com.any.app","shell","capture","android.intent.action.SEND","sms:"})assert !VoiceLaunchPolicy.fixed(other);
    assert VoiceLaunchPolicy.cleanLabel(" A\n\u202E\tB ").equals("A B");
    assert VoiceLaunchPolicy.cleanLabel(null).isEmpty();
    assert VoiceLaunchPolicy.cleanLabel("x".repeat(70)).length()==64;
    assert VoiceLaunchPolicy.cleanLabel("Camera📷").equals("Camera📷");
    String term="गाना &x=1#?+😊";
    java.net.URI uri=java.net.URI.create(VoiceLaunchPolicy.youtubeURL(term));
    assert "https".equals(uri.getScheme()) && "www.youtube.com".equals(uri.getHost());
    assert uri.getFragment()==null && "/results".equals(uri.getPath()) && uri.getRawQuery().startsWith("search_query=") && !uri.getRawQuery().contains("&");
    assert java.net.URLDecoder.decode(uri.getRawQuery().substring("search_query=".length()),java.nio.charset.StandardCharsets.UTF_8).equals(term);
    java.net.URI chrome=java.net.URI.create(VoiceLaunchPolicy.chromeURL(term));
    assert "https://www.google.com/search".equals(chrome.getScheme()+"://"+chrome.getAuthority()+chrome.getPath());
    assert chrome.getRawQuery().startsWith("q=")&&!chrome.getRawQuery().contains("&")&&chrome.getFragment()==null;
    assert java.net.URLDecoder.decode(chrome.getRawQuery().substring(2),java.nio.charset.StandardCharsets.UTF_8).equals(term);
    assert !VoiceLaunchPolicy.fixed("chrome-search");
    assert VoiceLaunchPolicy.youtubeURL("x".repeat(100)).endsWith("x".repeat(100));
    for(String s1:new String[]{"",null," x","x ","\u00a0x","a\nb","a\u202Eb","b\u2029c","x".repeat(101),"alone\ud800","\udc00alone"}) {
      try {VoiceLaunchPolicy.chromeURL(s1);throw new AssertionError("bad Chrome query");}catch(IllegalArgumentException expected){}
      try {VoiceLaunchPolicy.youtubeURL(s1);throw new AssertionError("query should fail closed");}catch(IllegalArgumentException expected){}
    }
    assert !VoiceLaunchPolicy.fixed("youtube-search");
    assert VoiceLaunchPolicy.youtubeSigner("3d7a1223019aa39d9ea0e3436ab7c0896bfb4fb679f4de5fe7c23f326c8f994a");
    assert !VoiceLaunchPolicy.youtubeSigner(null) && !VoiceLaunchPolicy.youtubeSigner("0".repeat(64));
    VoiceLaunchPolicy.Selection<String> share=new VoiceLaunchPolicy.Selection<>(VoiceLaunchPolicy.SHARE);
    String r=share.set("recipient");
    assert r.startsWith("share:") && share.get(r.replace("share:","picked:"))==null;
    assert share.get(r.replace("share:","app-info:"))==null && "recipient".equals(share.get(r));
    assert VoiceLaunchPolicy.isShareText("नोट & links = typed only 🚀");
    assert VoiceLaunchPolicy.isShareText("x".repeat(480));
    for(String value:new String[]{null,"","    ","a\nb"," a","x".repeat(481),"a\u202eb","a\udc00b"})
      assert !VoiceLaunchPolicy.isShareText(value);
    assert ArrowShortcutOverlayPolicy.remaining(100,100).equals("10:00");
    assert ArrowShortcutOverlayPolicy.remaining(100,1100).equals("9:59");
    assert ArrowShortcutOverlayPolicy.remaining(100,600099).equals("0:01");
    assert ArrowShortcutOverlayPolicy.remaining(100,600100).equals("0:00");
    assert ArrowShortcutOverlayPolicy.valid(10,20,true,true,false);
    assert ArrowShortcutOverlayPolicy.mayShow(10,20,true,true,false,false);
    assert !ArrowShortcutOverlayPolicy.mayShow(10,20,true,true,false,true);
    assert !ArrowShortcutOverlayPolicy.valid(10,20,false,true,false);
    assert !ArrowShortcutOverlayPolicy.valid(10,20,true,false,false);
    assert !ArrowShortcutOverlayPolicy.valid(10,20,true,true,true);
    assert !ArrowShortcutOverlayPolicy.valid(10,9,true,true,false);
    assert ArrowShortcutOverlayPolicy.valid(10,9+ArrowShortcutOverlayPolicy.MAX_MS,true,true,false);
    assert !ArrowShortcutOverlayPolicy.valid(10,10+ArrowShortcutOverlayPolicy.MAX_MS,true,true,false);
    var route = new ArrowShortcutOverlayPolicy.DestinationHandoff();
    route.offer("Draw",100,8);
    long old=route.pending(101,8); assert old>=0;
    // New selection owns the bridge; the old deferred Activity focus waiter
    // cannot consume or discard it.
    route.offer("Explain",110,8);
    long fresh=route.pending(111,8);assert old!=fresh;
    assert route.take(old,112,8,true)==null;route.discard(old);
    assert "Explain".equals(route.take(fresh,113,8,true));
    assert route.take(fresh,114,8,true)==null;
    route.offer("Ask",200,8);long stopped=route.pending(201,8);
    assert route.take(stopped,202,9,true)==null; // native epoch before JS Stop notification
    route.offer("Control",300,9);long unfocused=route.pending(301,9);
    assert route.take(unfocused,302,9,false)==null;
    route.offer("Draw",400,9);long expired=route.pending(401,9);
    assert route.take(expired,10400,9,true)==null;
    route.offer("Draw",500,9);assert route.pending(499,9)<0;
    route.offer("arbitrary",600,9);assert route.pending(601,9)<0;
    route.offer("Ask",700,9);long cleared=route.pending(701,9);route.clear();
    assert route.take(cleared,702,9,true)==null;
    System.out.println("PASS one-use overlay destination, focus, Stop epoch, stale/replacement/expiry");
    System.out.println("Native voice-launch policy: PASS (tickets, stale approval, expiry, owner, replacement, Unicode, closed commands, fixed-origin search and signer checks).");
  }
}
