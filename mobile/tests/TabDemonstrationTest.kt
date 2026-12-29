package dev.arrow.apk

private const val pkg="com.spotify.music"
private fun observed(time:Long,selected:String):DeviceObservation {
    val id="obs-$time"; val window=3; val screen=DeviceBounds(0,0,480,880)
    val nodes=listOf("Music","Library","Albums").mapIndexed { i,label ->
        DeviceElement("$id:$i",pkg,window,"button",DeviceBounds(i*120,800,i*120+110,860),
            label=label, resourceId="$pkg:id/tab$i", clickable=true,actions=setOf("TAP"),selected=selected==label)
    }
    return DeviceObservation(id,pkg,window,screen,time,"fp-$time",nodes)
}
fun main(){
    val owner="task01";val permit="optedIn v4";val epoch=6L
    fun frame(n:Long,word:String)=TabDemonstration.read(observed(n,word),pkg)!!
    fun fresh()=TabDemonstration.start(owner,permit,epoch,1_001,frame(1_000,"Music"))!!
    fun record(d:TabDemonstration,n:Long,word:String)=
        d.record(frame(n,word),frame(n+250,word),owner,permit,epoch,n+252)
    val d=fresh()
    check(record(d,1_800,"Music")==TabDemonstration.Result.NO_CHANGE)
    check(record(d,3_100,"Albums")==TabDemonstration.Result.RECORDED)
    check(record(d,4_100,"Library")==TabDemonstration.Result.RECORDED)
    check(d.recorded==listOf("Albums","Library") && d.consume(owner,permit,epoch,4_400)=="AL")
    check(d.consume(owner,permit,epoch,4_402)==null && d.recorded.isEmpty())
    val f=frame(1_800,"Albums")
    fun rejected(a:TabDemonstration.Frame?,b:TabDemonstration.Frame?,now:Long=2_051){
        val t=fresh();check(t.record(a,b,owner,permit,epoch,now)==TabDemonstration.Result.AMBIGUOUS)
        check(t.consume(owner,permit,epoch,now)==null)
    }
    rejected(f,f);rejected(f,frame(2_050,"Library"));rejected(null,f);rejected(f,frame(2_050,"Albums"),8_100)
    val o=observed(2_050,"Albums")
    rejected(f,TabDemonstration.read(o.copy(rotation=1),pkg))
    val shifted=o.elements.map{it.copy(bounds=it.bounds.copy(left=it.bounds.left+1))}
    rejected(f,TabDemonstration.read(o.copy(elements=shifted),pkg))
    check(TabDemonstration.start(owner,permit,epoch,700,frame(1000,"Music"))==null)
    for(bad in listOf(o.copy(protected=true),o.copy(multiWindow=true),o.copy(keyboardVisible=true),o.copy(packageName="com.android.settings"),
        o.copy(elements=o.elements+o.elements[0].copy(label="Albums")),o.copy(elements=o.elements+o.elements[0].copy(sensitive=true)),
        o.copy(elements=o.elements+o.elements[0].copy(editable=true)),o.copy(elements=o.elements+o.elements[0].copy(role="dialog")),
        o.copy(elements=o.elements.map{it.copy(selected=false)}),o.copy(elements=o.elements.map{it.copy(selected=true)}),
        o.copy(elements=o.elements.map{it.copy(source="vision")}),o.copy(elements=o.elements.map{it.copy(id="old:1")}),
        o.copy(elements=o.elements.map{it.copy(bounds=o.bounds)})))check(TabDemonstration.read(bad,pkg)==null)
    for(i in 0..4){
        val t=fresh();check(record(t,1_800,"Albums")==TabDemonstration.Result.RECORDED)
        check(record(t,3_100,"Library")==TabDemonstration.Result.RECORDED)
        if(i==4)t.cancel()
        check(t.consume(if(i==0)"other" else owner,if(i==1)"new grant" else permit,
            if(i==2)epoch+1 else epoch,if(i==3)91_001 else 3_400)==null)
        check(t.recorded.isEmpty())
    }
    fun strip(n:Long,word:String,widths:List<Int>,mutate:(List<DeviceElement>)->List<DeviceElement> = {it}):TabDemonstration.Frame? {
        val o=observed(n,word);var x=0
        val nodes=o.elements.mapIndexed{i,e->
            val start=x;x+=widths[i]
            e.copy(publicTabMember=true,bounds=DeviceBounds(start,800,x,860))}
        return TabDemonstration.read(o.copy(elements=mutate(nodes)),pkg)
    }
    val normal=listOf(160,100,100);val expanded=listOf(105,100,155)
    fun demo()=TabDemonstration.start(owner,permit,epoch,1001,strip(1000,"Music",normal))!!
    val reflow=demo()
    check(reflow.record(strip(1800,"Albums",expanded),strip(2050,"Albums",expanded),owner,permit,epoch,2051)==TabDemonstration.Result.RECORDED)
    check(reflow.record(strip(2200,"Library",listOf(100,160,100)),strip(2450,"Library",listOf(100,160,100)),owner,permit,epoch,2451)==TabDemonstration.Result.RECORDED)
    check(reflow.consume(owner,permit,epoch,2460)=="AL") // Only canonical tokens persisted.
    for(mutate in listOf<(List<DeviceElement>)->List<DeviceElement>>(
        {it.map{e->e.copy(publicTabMember=false)}},
        {it.map{e->e.copy(resourceId="new-tabs")}},
        {it.map{e->e.copy(bounds=e.bounds.copy(top=500,bottom=560))}},
        {it.mapIndexed{i,e->e.copy(bounds=it[2-i].bounds)}},
        {it+it[0].copy(label="Unknown")}
    )){
        val t=demo();check(t.record(strip(1800,"Albums",expanded,mutate),strip(2050,"Albums",expanded,mutate),owner,permit,epoch,2051)==TabDemonstration.Result.AMBIGUOUS)
    }
    val animation=demo()
    check(animation.record(strip(1800,"Albums",expanded),strip(2050,"Albums",normal),owner,permit,epoch,2051)==TabDemonstration.Result.AMBIGUOUS)
    val single=fresh();record(single,1_800,"Albums")
    check(single.consume(owner,permit,epoch,2_051)==null)
    println("TabDemonstration: reviewed two-observation capture, single-use save, stable tab identities, scope, private surfaces, replay and expiry passed")
}
