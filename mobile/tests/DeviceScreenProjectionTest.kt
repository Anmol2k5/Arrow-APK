package dev.arrow.apk

import dev.arrow.apk.AgentScreenPolicy as P

/** Android-free production projection tests; no Android installation or third-party compatibility claim. */
fun main(){
    val box=P.Box(0,0,960,1600)
    val list=P.Node("r","androidx.recyclerview.widget.RecyclerView","results",box,forward=true)
    val button=P.Node("r/0","android.widget.Button","search_button",P.Box(50,50,130,100),
        tap=true,description="Search",labels=listOf("Search"))
    val private=P.Node("r/1","org.patient.Notes","participant_name",P.Box(50,150,150,200),
        labels=listOf("A private surname"),description="A private surname",tap=true)
    val field=P.Node("r/2","android.widget.EditText","search_field",P.Box(50,250,150,300),labels=listOf("Search"),
        edit=true,value="")
    fun page(vararg nodes:P.Node,time:Long=15L,ctx:P.WindowContext=P.WindowContext(false,null,0,960,1600),
             pkg:String="org.arrow.fixture",window:Int=4)=P.Page(pkg,window,box,nodes.toList(),time,ctx)
    val p=page(list,button,private,field); val mapper=DeviceScreenProjection
    val extra=mapOf(1 to DeviceScreenProjection.Extra(focused=true,longClickable=true,longAction=true),
        3 to DeviceScreenProjection.Extra(focused=true,imeEnter=true,hint="Secret client name"))
    var checks=0
    fun expect(x:Boolean){check(x);checks++}
    val a=checkNotNull(mapper.snapshot(p,extra,true));val b=checkNotNull(mapper.snapshot(p,extra,true))
    expect(a.id!=b.id && a.elements.none{x->b.elements.any{it.id==x.id}})
    expect(a.fingerprint==b.fingerprint)
    expect(a.elements.size==4 && a.widthPx==960 && a.heightPx==1600)
    expect(a.elements.first().childIds==a.elements.drop(1).map{it.id})
    expect(a.elements.drop(1).all{it.parentId==a.elements.first().id})
    expect(a.elements[1].role=="button" && a.elements[1].label=="Search" && a.elements[1].focused)
    expect(a.elements[1].actions==setOf("TAP") && a.elements[1].longClickable && a.elements.first().actions==setOf("SCROLL_FORWARD"))
    expect(a.elements[2].actions.isEmpty() && a.elements[2].className=="" && a.elements[2].resourceId=="")
    expect(a.elements[2].label=="" && a.elements[2].description=="")
    expect(a.elements[3].role=="search_field" && a.elements[3].hint=="" &&
        a.elements[3].actions==setOf("TYPE_TEXT"))
    expect(listOf("surname","participant_name","Secret client","org.patient").none{a.toString().contains(it)})
    expect(mapper.elementIdForIndex(a,1)==a.elements[1].id && mapper.indexForId(a,a.elements[1].id)==1)
    expect(mapper.indexForId(a,b.elements[1].id)==null && mapper.indexForId(a,"${a.id}:01")==null)
    expect(mapper.indexForId(a,"${a.id}:-1")==null && mapper.indexForId(a,"${a.id}:222")==null)
    val fresh=checkNotNull(mapper.snapshot(page(list,button,private,field,time=18),extra,true,a.id))
    expect(mapper.matches(a,fresh,18) && !mapper.matches(a,fresh,14) && !mapper.matches(a,fresh,800) && !mapper.matches(a,fresh,12_020))
    expect(mapper.matches(a,fresh.copy(createdAtMs=9_000),9_035))
    val changed=checkNotNull(mapper.snapshot(page(list,button.copy(box=button.box.copy(top=51)),private,field,time=18),extra,true,a.id))
    expect(!mapper.matches(a,changed,18))
    // Even if clipping produces the same public bounds, a native card from the
    // prior fully reported layout is not a fresh observation.
    val clipped=checkNotNull(mapper.snapshot(page(list,button.copy(clippedAtWindow=true),private,field,time=18),extra,true,a.id))
    expect(!mapper.matches(a,clipped,18) && clipped.elements==a.elements)

    val hiddenChange=checkNotNull(mapper.snapshot(page(list,button,private.copy(labels=listOf("Another surname")),field,time=18),extra,true,a.id))
    expect(hiddenChange.elements==a.elements && !mapper.matches(a,hiddenChange,18))
    expect(!mapper.matches(a,a.copy(windowId=5),16) && !mapper.matches(a,a.copy(packageName="org.other.app"),16))
    expect(!mapper.matches(a,checkNotNull(mapper.snapshot(p,emptyMap(),true,a.id)),16))
    val duplicate=checkNotNull(mapper.snapshot(page(list,button,button.copy(path="r/1"))))
    expect(duplicate.elements.none { "TAP" in it.actions })
    val obscured=checkNotNull(mapper.snapshot(page(button,ctx=P.WindowContext(false,button.box))))
    expect(obscured.keyboardVisible && obscured.elements.none{"TAP" in it.actions})
    expect(mapper.snapshot(page(button,ctx=P.WindowContext(true)))==null)
    expect(mapper.snapshot(page(button,pkg="com.vendor.bank"))==null)
    expect(mapper.snapshot(page(button.copy(role="android.webkit.WebView")))==null &&
        mapper.snapshot(page(button.copy(role="android.app.AlertDialog")))==null)
    expect(mapper.snapshot(page(button.copy(role="android.widget.EditText",id="email_field")))==null)
    val unsafe=checkNotNull(mapper.snapshot(page(list.copy(unsafe=true),button)))
    expect(unsafe.elements.isEmpty())
    val exposed=checkNotNull(mapper.snapshot(page(field.copy(value="Private input value"))))
    expect(!exposed.toString().contains("Private input value"))
    val liveRedactedPage=page(field)
    val proofPage=checkNotNull(mapper.comparisonForTextReceipt(liveRedactedPage,0,exposed.elements.single()))
    val aligned=checkNotNull(mapper.snapshot(proofPage,receipt=exposed.id))
    expect(mapper.matches(exposed,aligned,16))
    expect(mapper.comparisonForTextReceipt(page(button),0,exposed.elements.single())==null)
    expect(mapper.comparisonForTextReceipt(page(field,field.copy(path="r/3")),0,exposed.elements.single())==null)
    val otherValue=checkNotNull(mapper.snapshot(page(field.copy(value="Another unknown input"))))
    expect(exposed.fingerprint==otherValue.fingerprint)
    val withheldA=checkNotNull(mapper.snapshot(page(private.copy(unsafe=true))))
    val withheldB=checkNotNull(mapper.snapshot(page(private.copy(unsafe=true,labels=listOf("do not fingerprint")))))
    expect(withheldA.fingerprint==withheldB.fingerprint)
    val wrap=P.Node("r","android.widget.Button","browse",box,tap=true)
    val text=P.Node("r/0","android.widget.TextView","title",button.box,labels=listOf("Browse books"))
    expect(checkNotNull(mapper.snapshot(page(wrap,text))).elements[0].let{it.label=="Browse books" && "TAP" in it.actions})
    expect(mapper.snapshot(page(*(0..220).map{button.copy(path="r/$it")}.toTypedArray()))==null)
    expect(mapper.snapshot(page(button,window=-1))==null)
    val play=checkNotNull(mapper.snapshot(page(button.copy(labels=listOf("Play"),description="Play"))))
    expect(play.elements.single().actions==setOf("TAP","PLAY_MEDIA"))
    val progress=checkNotNull(mapper.snapshot(page(list.copy(role="android.widget.ProgressBar",id="playback_status",forward=false)),
        mapOf(0 to DeviceScreenProjection.Extra(state="Loading")),true))
    expect(progress.elements.single().let{it.role=="progress" && it.description=="Loading" && it.resourceId=="playback_status"})
    println("DeviceScreenProjection: $checks behavioral checks passed")
}
