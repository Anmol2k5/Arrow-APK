package dev.arrow.apk

/** Executable host tests for the actual discovery matcher and dial-string admission logic.
 * These do not assert an Android intent was delivered. See native instrumentation companion. */
fun main(){
    val browser=DeviceInstalledApp("dev.example.www","Browser","dev.example.www/dev.example.www.Main")
    val worker=DeviceInstalledApp("dev.example.work","Browser","dev.example.work/dev.example.work.Work")
    val hindi=DeviceInstalledApp("dev.example.hi","फोटो गैलरी","dev.example.hi/dev.example.hi.Gallery")
    val tagged=DeviceInstalledApp("dev.example.calls","Office  Dial","dev.example.calls/dev.example.calls.Main")
    check(InstalledSequence.accepts(arrayOf("open Atlas","गैलरी खोलो","launch Maps")))
    for(parts in listOf(arrayOf("open Atlas"), arrayOf("open Atlas","search maps"),
        arrayOf("open Atlas","open Photos then call"),arrayOf("open Atlas","open Maps","open Clock","open Notes")))
        check(!InstalledSequence.accepts(parts))
    val a=DeviceVoiceLaunch.Target(browser,123,10)
    val b=DeviceVoiceLaunch.Target(hindi,456,11)
    fun route()=checkNotNull(InstalledSequence.prepare(listOf(a,b)))
    check(InstalledSequence.prepare(listOf(a,null))==null && InstalledSequence.prepare(listOf(a,a))==null)
    check(route().claim(1,b)==null && route().claim(0,a.copy(updated=130))==null)
    val blocked=route()
    check(blocked.claim(0,a)!=null && !blocked.verified(0,a,7,9) && blocked.claim(1,b)==null)
    val repeated=route()
    check(repeated.claim(0,a)!=null && repeated.claim(0,a)==null && !repeated.verified(0,a,7,7))
    val changed=route()
    check(changed.claim(0,a)!=null && !changed.verified(0,a.copy(uid=12),7,7))
    val flow=route()
    check(flow.claim(0,a)!=null && flow.verified(0,a,7,7))
    check(flow.claim(1,b)!=null && flow.verified(1,b,9,9) && flow.claim(1,b)==null)
    val apps=listOf(worker,hindi,browser,browser,tagged)
    check(DeviceAppMatch.candidates(apps,"browser").size==2) // ambiguity survives, not first match
    check(DeviceAppMatch.candidates(apps,"ＢＲＯＷＳＥＲ").size==2)
    check(DeviceAppMatch.candidates(apps,"गैलरी")==listOf(hindi))
    check(DeviceAppMatch.candidates(apps,"office-dial")==listOf(tagged))
    check(DeviceAppMatch.candidates(apps,"dev.example.work")==listOf(worker))
    check(DeviceAppMatch.candidates(apps,"").size==4)
    check(DeviceAppMatch.candidates(apps,"Not Installed").isEmpty())
    check(DeviceAppMatch.candidates(apps,"   ").isEmpty())
    check(DeviceAppMatch.candidates(apps,"Browser\u202E").isEmpty())
    check(DeviceVoiceLaunch.query("Open Reddit") == "Reddit")
    check(DeviceVoiceLaunch.query("Notion kholo") == "Notion")
    check(DeviceVoiceLaunch.query("फोटो गैलरी खोल दो") == "फोटो गैलरी")
    for (phrase in listOf("Reddit", "open", "open com.example", "launch https://example.com",
        "open Reddit and search cats", "open Reddit then pay", "open channel", "open Reddit\u202E",
        "open 123", "open Gmail send email", "open OTP", "open Gmail\n")) {
        check(DeviceVoiceLaunch.query(phrase) == null) { phrase }
    }
    check(DeviceVoiceLaunch.query("Notion app open karo") == "Notion app")
    check(DeviceVoiceLaunch.query("फोटो गैलरी ऐप ओपन करो") == "फोटो गैलरी ऐप")
    check(DeviceVoiceLaunch.matches(apps, "फोटो गैलरी ऐप") == listOf(hindi))
    check(DeviceVoiceLaunch.matches(apps, "Browser app").size == 2)
    // Unknown-app launch + optional Guide only. No wildcard compound instruction or private action.
    for(phrase in listOf("open Field Atlas and show me its controls","launch Field Atlas and guide me",
        "Field Atlas kholo aur guide karo","फील्ड ऐप खोलो और इसके कंट्रोल दिखाओ")){
        val base=checkNotNull(DeviceVoiceLaunch.guideLaunch(phrase));check(DeviceVoiceLaunch.query(base)!=null)
    }
    for(phrase in listOf("open Field Atlas and send a message","open LastPass and show me its controls and unlock it",
        "open Calendar and pay and guide me","open Atlas\n and guide me","open Atlas and tap the first result"))
        check(DeviceVoiceLaunch.guideLaunch(phrase)==null)
    val custom=DeviceVoiceLaunch.Target(worker,300,7000)
    val geo=AgentScreenPolicy.WindowContext(rotation=0,screenWidth=420,screenHeight=840)
    val lease=checkNotNull(DeviceVoiceLaunch.GuideScope.open(custom,4,geo,9,1000))
    check(lease.matches(1001,custom,4,geo,9))
    check(!lease.matches(1001,custom,4,geo,10) && !lease.matches(1001,custom,6,geo,9))
    check(!lease.matches(1001,custom,4,geo.copy(rotation=2),9) && !lease.matches(1001,custom,4,geo.copy(multiWindow=true),9))
    check(!lease.matches(1001,custom.copy(updated=301),4,geo,9) && !lease.matches(1001,custom.copy(uid=8),4,geo,9))
    check(!lease.matches(1001,null,4,geo,9) && !lease.matches(23000,custom,4,geo,9))
    check(DeviceVoiceLaunch.GuideScope.open(custom,4,geo.copy(keyboard=AgentScreenPolicy.Box(0,450,420,840)),9,1000)==null)
    val frame=AgentScreenPolicy.Box(0,0,420,840)
    val library=AgentScreenPolicy.Node("r/1","android.widget.Button","library",AgentScreenPolicy.Box(20,20,200,60),listOf("Library"),tap=true)
    val secret=library.copy(path="r/2",id="",labels=listOf("Unpublished work"),box=AgentScreenPolicy.Box(20,80,200,120))
    fun guide(vararg node:AgentScreenPolicy.Node)=DeviceVoiceLaunch.guideChoices(AgentScreenPolicy.Page(worker.packageName,4,frame,node.toList(),1000,geo))
    check(guide(library,secret)==listOf("Library"))
    for (local in listOf("Library","लाइब्रेरी")) {
        val p=AgentScreenPolicy.Page(worker.packageName,4,frame,listOf(library.copy(labels=listOf(local)),secret),1000,geo)
        val q=checkNotNull(DeviceVoiceLaunch.guideQuestion(p,"Library"))
        check(AgentBuddyScreen.answer(p,q)?.box==library.box)
    }
    check(guide(library,library.copy(path="r/3")).isEmpty() && guide(secret).isEmpty())
    check(guide(library,secret.copy(role="android.webkit.WebView")).isEmpty())
    val literalApp=worker.copy(label="Browser App")
    check(DeviceVoiceLaunch.matches(apps+literalApp, "Browser app")==listOf(literalApp))
    check(DeviceVoiceLaunch.matches(apps, "Browser").size == 2)
    check(DeviceVoiceLaunch.matches(apps, "Gallery").isEmpty())
    check(DeviceVoiceLaunch.matches(apps, "गैलरी").isEmpty())
    check(DeviceVoiceLaunch.matches(apps, "फोटो गैलरी") == listOf(hindi))
    check(DeviceVoiceLaunch.matches(apps, "officeDial") == listOf(tagged))
    check(DeviceVoiceLaunch.matches(apps, browser.packageName).isEmpty())
    // Real OS app title and individual launcher activity title may differ. Exact, local and
    // ambiguous across components: an apparent title collision is not permission to pick one.
    val atlas=DeviceInstalledApp("dev.example.atlas","Main workspace","dev.example.atlas/.Main")
    val editor=DeviceInstalledApp("dev.example.editor","Field Atlas","dev.example.editor/.Home")
    val aliases=listOf(DeviceLauncherNames(atlas,"Field Atlas"),DeviceLauncherNames(atlas,"Field Atlas"))
    check(DeviceVoiceLaunch.namedMatches(aliases,"Field Atlas")==listOf(atlas))
    check(DeviceVoiceLaunch.namedMatches(aliases,"the Field Atlas app")==listOf(atlas))
    check(DeviceVoiceLaunch.namedMatches(aliases,"Main workspace")==listOf(atlas))
    check(DeviceVoiceLaunch.namedMatches(aliases,"Field").isEmpty())
    check(DeviceVoiceLaunch.namedMatches(aliases+DeviceLauncherNames(editor,"Other Tools"),"Field Atlas").size==2)
    check(DeviceVoiceLaunch.namedMatches(aliases+DeviceLauncherNames(atlas.copy(component="dev.example.atlas/.Second"),"Field Atlas"),"Field Atlas").size==2)
    val article=DeviceLauncherNames(editor.copy(label="The Field Atlas"),"Other Tools")
    check(DeviceVoiceLaunch.namedMatches(aliases+article,"the Field Atlas app")==listOf(article.app))
    check(DeviceVoiceLaunch.namedMatches(aliases,atlas.packageName).isEmpty())
    check(DeviceVoiceLaunch.namedMatches(aliases,"Field\u202e Atlas").isEmpty())
    check(!DeviceActionPolicy.allowedPackage("com.venmo"))
    check(!DeviceActionPolicy.allowedPackage("dev.bank.app"))
    val original = DeviceVoiceLaunch.Target(browser, 1L, 12)
    for (changed in listOf(null, original.copy(updated=2L), original.copy(uid=13), original.copy(app=worker))) {
        val review = DeviceVoiceLaunch.Review(original)
        check(review.consume(changed) == null)
        check(review.consume(original) == null)
    }
    check(DeviceAppMatch.draft("मैं थोड़ी देर से आऊँगा"))
    for (s in listOf("my OTP is abc","123456","sk-secret012345", "line\ncontrol")) check(!DeviceAppMatch.draft(s))
    check(DeviceAppMatch.number("+91 (98765) 43210")=="+919876543210")
    check(DeviceAppMatch.number("(202) 555-0100")=="2025550100")
    for (s in listOf("112","911","*123#", "+91;5551234567","123,5555555","555:5555","01234567890123456","123\u202E4567"," tel:1234567"))
        check(DeviceAppMatch.number(s)==null) { "unsafe number accepted" }
    val wa=java.net.URI(checkNotNull(DeviceAppMatch.whatsAppDraftLink("+12025550100","मैं late & ok?")))
    check(wa.scheme=="https" && wa.host=="wa.me" && wa.path=="/12025550100" && wa.fragment==null)
    check(wa.rawQuery.startsWith("text=") && !wa.rawQuery.contains('&') &&
        java.net.URLDecoder.decode(wa.rawQuery.substringAfter("text="),"UTF-8")=="मैं late & ok?")
    for(n in listOf("2025550100","+01234567890","++12025550100","+1202;5550100","+12025550100?x=y","911"))
        check(DeviceAppMatch.whatsAppDraftLink(n,"Hello")==null)
    for(t in listOf("my OTP is 1234","\u202edescribe","sk-private012345",""))check(DeviceAppMatch.whatsAppDraftLink("+12025550100",t)==null)
    val uri=java.net.URI(checkNotNull(DeviceAppMatch.routeUrl("Museum & Park","India Gate")))
    check(uri.scheme=="https" && uri.host=="www.google.com" && uri.path=="/maps/dir/" && uri.fragment==null)
    check(uri.rawQuery=="api=1&origin=Museum+%26+Park&destination=India+Gate")
    check(DeviceAppMatch.routeUrl("दिल्ली","आगरा")!=null)
    for(origin in listOf("home","my location","current location","my house","meri location","where I am","India Gate","India Gate&dir_action=navigate","https://example.com","12.3,45.6"))
        check(DeviceAppMatch.routeUrl(origin,"India Gate")==null)
    val goal=checkNotNull(DeviceAppMatch.contactGoal("WhatsApp mein Rahul ko message draft karo ki main late hoon"))
    check(goal.mode=="whatsapp" && goal.hint=="Rahul" && goal.body=="main late hoon")
    check(DeviceAppMatch.contactGoal("राहुल को एसएमएस ड्राफ्ट करो कि मैं बाद में आऊंगा")?.mode=="sms")
    check(DeviceAppMatch.contactGoal("open the dialer for Test Contact")?.mode=="dial")
    check(DeviceAppMatch.contactGoal("draft a WhatsApp message to Test Contact saying On my way")?.body=="On my way")
    for(invalid in listOf("send WhatsApp message to Rahul","call Rahul","draft an SMS to Ema or Sam saying Hi",
            "draft a WhatsApp message to Sam saying OTP is 1234","draft a WhatsApp message to Sam saying 1234 5678",
            "draft a WhatsApp message to 12345 saying Hello","open the dialer for Test then call",
            "draft an SMS to Sam saying Hi\nthere"))check(DeviceAppMatch.contactGoal(invalid)==null)
    check(DeviceAppMatch.contactPhrase("draft an SMS to Sam saying OTP is 1234")) // refuse without normal planning
    val receipt=ContactVoiceTicket()
    check(receipt.offer(goal,2,100,"one"))
    check(!receipt.offer(goal,2,150,"two"))
    check(receipt.take("wrong",2,200)==null && receipt.take("one",2,210)==goal && receipt.take("one",2,220)==null)
    check(receipt.offer(goal,2,300,"expired") && receipt.take("expired",2,8300)==null)
    check(receipt.offer(goal,2,9000,"stopped") && receipt.take("stopped",3,9100)==null)
    check(receipt.offer(goal,3,9300,"gone"));receipt.clear();check(receipt.take("gone",3,9400)==null)
    println("Private contact voice goals and foreground one-use tickets: disambiguation, expiry, Stop and sensitive refusal passed.")
    println("PASS DeviceAppTools real matcher: duplicate labels, exact/package matches, multilingual matching, Unicode, target disambiguation and restricted dial forms")
}
