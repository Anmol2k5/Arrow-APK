package dev.arrow.apk

import dev.arrow.apk.AgentPointerMotion as Motion
import dev.arrow.apk.BluetoothObservationPolicy.Pixels

fun main(){
    val box=Pixels(40,90,260,410)
    val scope=Motion.Scope(0,0,5)
    val last=Motion.Last(scope,Motion.Point(300f,600f),1L)
    fun move(verb:String,animate:Boolean=true,at:Long=50L,where:Motion.Scope=scope)=
        checkNotNull(Motion.create(box,360,720,2f,verb,animate,where,at,last))
    for(verb in listOf("tap","type","forward","backward","left","right")){
        val path=move(verb)
        check(path.position(0)==last.point && path.position(path.durationMs)==path.destination)
        for(i in 0L..path.durationMs step 10L){
            val p=path.position(i)
            check(p.x in 0f..360f && p.y in 0f..720f)
        }
        check(move(verb,false).durationMs==0L)
        check(move(verb,at=9000L).origin!=last.point)
        check(move(verb,where=scope.copy(window=6)).origin!=last.point)
    }
    check(move("forward").destination.y<move("forward").arrival.y)
    check(move("left").destination.x<move("left").arrival.x)
    check(Motion.create(box,120,720,1f,"tap",true,scope,0,null)==null)
    println("Pointer geometry, direction, expiry, reduced motion and scope passed.")
}
