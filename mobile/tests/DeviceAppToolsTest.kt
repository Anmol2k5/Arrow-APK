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
    check(DeviceAppMatch.draft("मैं थोड़ी देर से आऊँगा"))
    for (s in listOf("my OTP is abc","123456","sk-secret012345", "line\ncontrol")) check(!DeviceAppMatch.draft(s))
    check(DeviceAppMatch.number("+91 (98765) 43210")=="+919876543210")
    check(DeviceAppMatch.number("(202) 555-0100")=="2025550100")
    for (s in listOf("112","911","*123#", "+91;5551234567","123,5555555","555:5555","01234567890123456","123\u202E4567"," tel:1234567"))
        check(DeviceAppMatch.number(s)==null) { "unsafe number accepted" }
    println("PASS DeviceAppTools real matcher: duplicate labels, exact/package matches, multilingual matching, Unicode, target disambiguation and restricted dial forms")
}
