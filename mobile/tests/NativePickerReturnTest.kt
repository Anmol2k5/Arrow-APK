package dev.arrow.apk

/** Real one-use chooser return logic. No Android dialog, real installed app or OS intent. */
fun main(){
    var checks=0
    fun expect(b:Boolean){check(b);checks++}
    fun gate()=NativePickerReturn<String>(100,7)
    fun value(p:NativePickerReturn.Poll<String>)=(p as? NativePickerReturn.Poll.Done)?.value
    val a=gate()
    expect(value(a.poll(101,7,true,true))==null) // no dismissal/selection
    expect(!a.select("late",102,7))
    val ok=gate()
    expect(ok.select("synthetic-app-one",110,7))
    expect(!ok.select("duplicate-selection",111,7))
    expect(ok.dismiss(112,7))
    expect(!ok.select("new",113,7))
    expect(ok.poll(114,7,true,false)==NativePickerReturn.Poll.Waiting)
    expect(value(ok.poll(115,7,true,true))=="synthetic-app-one")
    expect(value(ok.poll(116,7,true,true))==null)
    for((now,epoch) in listOf(99L to 7L,30100L to 7L,101L to 8L)){
        val b=gate();expect(!b.select("expired or revoked",now,epoch))
        expect(!b.dismiss(now,epoch));expect(value(b.poll(102,epoch,true,true))==null)
    }
    fun returning():NativePickerReturn<String> = gate().also {
        expect(it.select("chosen",200,7));expect(it.dismiss(201,7))
    }
    for((now,epoch,sameOwner) in listOf(Triple(1201L,7L,true),Triple(200L,7L,true),
        Triple(202L,8L,true),Triple(202L,7L,false))){
        val b=returning();expect(value(b.poll(now,epoch,sameOwner,true))==null)
        expect(value(b.poll(202,7,true,true))==null) // can't revive by focus/clock rollback
    }
    val aborted=returning();expect(aborted.poll(203,7,true,false)==NativePickerReturn.Poll.Waiting)
    aborted.cancel()
    expect(value(aborted.poll(204,7,true,true))==null)
    val old=returning();old.cancel()
    val replacement=NativePickerReturn<String>(205,8)
    expect(replacement.select("second",206,8));expect(replacement.dismiss(207,8))
    expect(value(old.poll(208,8,true,true))==null)
    expect(value(replacement.poll(208,8,true,true))=="second")
    val duplicateDismiss=returning();expect(!duplicateDismiss.dismiss(210,7))
    expect(value(duplicateDismiss.poll(211,7,true,true))==null)
    val edge=returning();expect(value(edge.poll(1200,7,true,true))=="chosen")
    expect(NativePickerReturn.focusReturn(100,2099,2000,true,true)==NativePickerReturn.Focus.READY)
    expect(NativePickerReturn.focusReturn(100,2100,2000,true,true)==NativePickerReturn.Focus.CANCEL)
    expect(NativePickerReturn.focusReturn(100,2099,2000,true,false)==NativePickerReturn.Focus.WAIT)
    expect(NativePickerReturn.focusReturn(100,1099,2000,false,true)==NativePickerReturn.Focus.CANCEL)
    expect(NativePickerReturn.focusReturn(100,99,2000,true,true)==NativePickerReturn.Focus.CANCEL)
    println("PASS $checks native application chooser selection, cancellation/Stop, replacement, expiry and exact one-use focus return assertions")
}
