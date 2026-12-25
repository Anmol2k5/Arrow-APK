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
    val uri=java.net.URI(checkNotNull(DeviceAppMatch.routeUrl("Museum & Park","India Gate")))
    check(uri.scheme=="https" && uri.host=="www.google.com" && uri.path=="/maps/dir/" && uri.fragment==null)
    check(uri.rawQuery=="api=1&origin=Museum+%26+Park&destination=India+Gate")
    check(DeviceAppMatch.routeUrl("दिल्ली","आगरा")!=null)
    for(origin in listOf("home","my location","current location","my house","meri location","where I am","India Gate","India Gate&dir_action=navigate","https://example.com","12.3,45.6"))
        check(DeviceAppMatch.routeUrl(origin,"India Gate")==null)
    println("PASS DeviceAppTools real matcher: duplicate labels, exact/package matches, multilingual matching, Unicode, target disambiguation and restricted dial forms")
}
