package dev.arrow.apk

/** Executable host tests for the actual discovery matcher and dial-string admission logic.
 * These do not assert an Android intent was delivered. See native instrumentation companion. */
fun main(){
    val browser=DeviceInstalledApp("dev.example.www","Browser","dev.example.www/dev.example.www.Main")
    val worker=DeviceInstalledApp("dev.example.work","Browser","dev.example.work/dev.example.work.Work")
    val hindi=DeviceInstalledApp("dev.example.hi","फोटो गैलरी","dev.example.hi/dev.example.hi.Gallery")
    val tagged=DeviceInstalledApp("dev.example.calls","Office  Dial","dev.example.calls/dev.example.calls.Main")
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
    val literalApp=worker.copy(label="Browser App")
    check(DeviceVoiceLaunch.matches(apps+literalApp, "Browser app")==listOf(literalApp))
    check(DeviceVoiceLaunch.matches(apps, "Browser").size == 2)
    check(DeviceVoiceLaunch.matches(apps, "Gallery").isEmpty())
    check(DeviceVoiceLaunch.matches(apps, "गैलरी").isEmpty())
    check(DeviceVoiceLaunch.matches(apps, "फोटो गैलरी") == listOf(hindi))
    check(DeviceVoiceLaunch.matches(apps, "officeDial") == listOf(tagged))
    check(DeviceVoiceLaunch.matches(apps, browser.packageName).isEmpty())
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
