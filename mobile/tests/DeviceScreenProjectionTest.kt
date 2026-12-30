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
    val spoken=checkNotNull(VoiceAppSearch.parse("Open Atlas then type Blue Lake in Search box"))
    val proposed=checkNotNull(spoken.request("owner",a,true))
    expect(proposed.type==DeviceActionType.TYPE_TEXT && proposed.arguments["text"]=="Blue Lake" &&
        proposed.targetElementId==a.elements.last().id && proposed.expected?.textEquals=="Blue Lake")
    val opener=checkNotNull(mapper.snapshot(page(button)))
    expect(spoken.request("owner",opener,true)?.type==DeviceActionType.TAP)
    expect(spoken.request("owner",opener,false)==null)
    expect(spoken.request("owner",a.copy(multiWindow=true),true)==null)
    expect(spoken.request("owner",a.copy(protected=true),true)==null)
    expect(spoken.request("owner",a.copy(elements=a.elements+listOf(a.elements.last().copy(id="second"))),true)==null)
    expect(spoken.request("owner",a.copy(elements=listOf(a.elements.last().copy(role="other_field"))),true)==null)
    expect(spoken.request("owner",a.copy(elements=listOf(a.elements.last().copy(sensitive=true))),true)==null)
    expect(spoken.request("owner",a.copy(elements=listOf(a.elements.last().copy(actions=emptySet()))),true)==null)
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
    // Unfamiliar app with public semantics; role proof is derived rather than
    // supplied by raw ID suffix, text saying "tab", or fixed coordinates.
    val host=P.Node("r","android.widget.FrameLayout","",box)
    val widget=P.Node("r/1","android.widget.TabWidget","",P.Box(20,50,925,160))
    val first=P.Node("r/1/0","android.widget.Button","",P.Box(30,60,220,135),
        listOf("History"),tap=true,selected=true)
    val second=P.Node("r/1/1","android.widget.ImageButton","",P.Box(260,58,450,136),
        listOf("Overview"),tap=true)
    fun members(vararg elements:P.Node,ctx:P.WindowContext=P.WindowContext())=
        checkNotNull(mapper.snapshot(page(host,*elements,ctx=ctx))).elements.filter{it.publicTabMember}.map{it.label}.toSet()
    expect(members(widget,first,second)==setOf("History","Overview"))
    expect(members(second,first,widget)==setOf("History","Overview"))
    // RTL visual order does not change group identity.
    expect(members(widget,first.copy(box=second.box),second.copy(box=first.box))==setOf("History","Overview"))
    expect(members(widget,first,second.copy(selected=true)).isEmpty())
    expect(members(widget,first.copy(selected=false),second).isEmpty())
    expect(members(widget,first,second.copy(labels=listOf("History"))).isEmpty())
    expect(members(widget,first,second.copy(labels=listOf("Offsite user title"))).isEmpty())
    expect(members(widget,first,second.copy(foreignResource=true)).isEmpty())
    expect(members(widget,first,second.copy(path="r/1/77/0")).isEmpty())
    expect(members(widget,first,second,first.copy(path="r/1/0/0",tap=true)).isEmpty())
    expect(members(widget,first.copy(clippedAtWindow=true),second).isEmpty())
    expect(members(widget,first,second.copy(box=first.box)).isEmpty())
    expect(members(widget,first,second,host.copy(path="r/5",box=first.box)).isEmpty())
    expect(members(widget.copy(role="org.unfamiliar.TabWidget"),first,second).isEmpty())
    expect(members(widget,first,second,ctx=P.WindowContext(keyboard=box)).isEmpty())
    expect(members(widget,first,second,host.copy(path="r/8",unsafe=true)).isEmpty())
    val tabBefore=checkNotNull(mapper.snapshot(page(host,widget,first,second)))
    val tabAfter=checkNotNull(mapper.snapshot(page(host,widget,first.copy(selected=false),second.copy(selected=true),time=20L),
        receipt=tabBefore.id))
    expect(!mapper.matches(tabBefore,tabAfter,20L) && tabAfter.elements.single{it.label=="Overview"}.publicTabMember)
    // One semantic owner, one public destination even when only its inert
    // Android TextView has a label. Repeated words elsewhere remain ambiguous.
    val island=button.copy(path="r/0",labels=emptyList(),id="",description=null)
    val caption=P.Node("r/0/0","android.widget.TextView","",island.box,listOf("History"))
    fun project(vararg ns:P.Node)=checkNotNull(mapper.snapshot(page(host,*ns)))
    val merged=project(island,caption)
    expect(merged.elements.count{it.label=="History"}==1 && merged.elements.single{it.label=="History"}.clickable)
    expect(merged.elements.single{it.role=="text"}.let{it.label.isEmpty() && it.actions.isEmpty()})
    expect(project(island,caption,caption.copy(path="r/5",box=P.Box(5,900,110,925))).elements.count{it.label=="History"}==2)
    expect(project(island,caption.copy(box=P.Box(10,10,60,58))).elements.none{it.clickable && it.label=="History"})
    expect(project(island,caption.copy(foreignResource=true)).elements.none{it.clickable && it.label=="History"})
    expect(project(island,caption.copy(clippedAtWindow=true)).elements.none{it.clickable && it.label=="History"})
    expect(project(island,caption.copy(selected=true)).elements.none{it.clickable && it.label=="History"})
    expect(project(island,caption.copy(path="r/0/9/0")).elements.none{it.clickable && it.label=="History"})
    expect(project(island,caption,caption.copy(path="r/0/1")).elements.none{it.clickable && it.label=="History"})
    expect(project(island,caption,host.copy(path="r/3",box=island.box)).elements.none{it.clickable && it.label=="History"})
    val safeWrap=host.copy(path="r/0/2",box=island.box)
    expect(project(island,safeWrap,caption.copy(path="r/0/2/1")).elements.single{it.label=="History"}.clickable)
    expect(project(island,safeWrap.copy(role="app.UnknownWrap"),caption.copy(path="r/0/2/1")).elements.none{it.clickable && it.label=="History"})
    expect(project(island,caption.copy(labels=listOf("Unreviewed user title"))).elements.none{it.label.isNotEmpty()})
    val foldedTab=first.copy(labels=emptyList())
    val tc=caption.copy(path=first.path+"/0",box=first.box)
    expect(project(widget,foldedTab,tc,second).elements.single{it.label=="History"}.publicTabMember)
    // AndroidX Compose semantics: the active virtual Tab is selected but no longer clickable.
    // Exercise actual planner binding and verifier using separate independently projected reads.
    val strip=widget.copy(role="android.view.View",stripItemCount=2,collection=P.CollectionAxis.HORIZONTAL)
    val sa=first.copy(role="android.view.View",labels=listOf("Books"),tap=false,tabSemantic=true,
        row=0,column=0,itemSelected=true)
    val sb=second.copy(role="android.view.View",tabSemantic=true,row=0,column=1,itemSelected=false)
    fun sem(vararg ns:P.Node,at:Long=15L)=checkNotNull(mapper.snapshot(page(host,*ns,time=at)))
    val pre=sem(strip,sa,sb);val owner="fixture-session"
    val selected=pre.elements.single{it.label=="Books"}
    val next=pre.elements.single{it.label=="Overview"}
    expect(selected.publicTabMember && selected.selected && selected.role=="button" && !selected.clickable && selected.actions.isEmpty())
    expect(next.publicTabMember && next.clickable && next.actions==setOf("TAP"))
    val binding=checkNotNull(VoiceChoiceCohort.Binding.create(owner,pre.packageName,pre))
    expect(binding.relative("next",pre)=="Overview")
    expect(VoiceChoiceCohort.Binding.create(owner,pre.packageName,sem(strip,sa.copy(box=sb.box),sb.copy(box=sa.box)))?.relative("first",sem(strip,sa.copy(box=sb.box),sb.copy(box=sa.box)))=="Overview")
    val req=DeviceActionRequest(sessionId=owner,actionId="a",observationId=pre.id,targetPackage=pre.packageName,
        type=DeviceActionType.TAP,targetElementId=next.id,expected=DeviceExpected(selectedElement=next.label))
    val old=sa.copy(tap=true,selected=false,itemSelected=false); val active=sb.copy(tap=false,selected=true,itemSelected=true)
    val post=sem(strip,old,active,at=28)
    fun proved(result:DeviceObservation)=DeviceActionVerifier.verify(req,pre,result,true,18L,30L){false}.verified
    expect(proved(post))
    val library=sb.copy(labels=listOf("Library"))
    val libraryPage=sem(strip,sa,library)
    val pkg=pre.packageName
    val win=pre.windowId
    expect(LaunchTab.target(libraryPage,pkg,win,"library")?.selected==false)
    expect(LaunchTab.target(libraryPage,pkg,win+1,"library")==null)
    expect(LaunchTab.target(libraryPage,"dev.other",win,"library")==null)
    expect(LaunchTab.target(libraryPage.copy(keyboardVisible=true),pkg,win,"library")==null)
    expect(LaunchTab.target(sem(library),pkg,win,"library")==null)
    expect(LaunchTab.target(libraryPage,pkg,win,"videos")==null)
    val selectedLibrary=active.copy(labels=listOf("Library"))
    val receipt=sem(strip,old,selectedLibrary,at=380L)
    val confirmed=sem(strip,old,selectedLibrary,at=740L)
    // Spoken final tab -> fresh reviewed node -> one input lease -> two independent observations.
    val desired=checkNotNull(InstalledSequence.finalTab(arrayOf("launch Reader","select the Library tab")))
    val launchTarget=checkNotNull(LaunchTab.target(libraryPage,pkg,win,desired))
    var clock=10L
    val launchPolicy=DeviceActionPolicy{clock}
    expect(launchPolicy.startFromNativeUser(owner,pkg))
    clock=16L
    val action=req.copy(actionId="tab-1",observationId=libraryPage.id,targetElementId=launchTarget.id,
        expected=DeviceExpected(selectedElement=launchTarget.label))
    val ticket=checkNotNull(launchPolicy.stage(action,libraryPage).ticket)
    clock=32L
    val freshLibrary=sem(strip,sa,library,at=31L)
    expect(launchPolicy.approveFromNativeUser(ticket,action,freshLibrary))
    val lease=checkNotNull(launchPolicy.consume(ticket,action,freshLibrary))
    expect(launchPolicy.isCurrent(lease))
    launchPolicy.finish(lease)
    expect(launchPolicy.consume(ticket,action,freshLibrary)==null)
    val proof=DeviceActionVerifier.Poll(action,libraryPage,true,clock,{false})
    expect(proof.sample(receipt,381L)==null)
    val result=checkNotNull(proof.sample(confirmed,741L))
    expect(result.verified && "selection_changed" in result.evidence && "confirmed_on_second_sample" in result.evidence)
    expect(LaunchTab.alreadySelected(receipt,confirmed,pkg,win,"library"))
    expect(!LaunchTab.alreadySelected(receipt,receipt,pkg,win,"library"))
    expect(!LaunchTab.alreadySelected(receipt,confirmed.copy(fingerprint="moved"),pkg,win,"library"))
    expect(!LaunchTab.alreadySelected(libraryPage,confirmed,pkg,win,"library"))
    fun none(vararg ns:P.Node)=sem(*ns).elements.none{it.publicTabMember}
    expect(none(strip,sa,sb.copy(tabSemantic=false)))
    expect(none(strip.copy(stripItemCount=3),sa,sb))
    expect(none(strip,sa,sb.copy(column=0)))
    expect(none(strip,sa,sb.copy(row=1)))
    expect(none(strip,sa,sb.copy(itemSelected=true)))
    expect(none(strip,sa,sb.copy(checked=false)))
    expect(none(strip,sa,sb.copy(labels=listOf("Private user caption"))))
    expect(none(strip,sa,sb.copy(labels=listOf("Approve transfer"))))
    expect(none(strip,sa,sb.copy(labels=listOf("Books"))))
    expect(none(strip,sa,sb,host.copy(path="r/1/1/0",box=sb.box)))
    expect(none(strip,sa,sb.copy(tap=false)))
    expect(none(strip,sa,sb.copy(box=sa.box)))
    expect(none(strip.copy(role="evil.TabStrip"),sa,sb))
    expect(none(strip.copy(collection=P.CollectionAxis.VERTICAL),sa,sb))
    expect(!proved(sem(strip,old,active.copy(tabSemantic=false),at=28)))
    expect(!proved(sem(strip,old,active.copy(box=active.box.copy(left=active.box.left+1)),at=28)))
    expect(!mapper.matches(pre,checkNotNull(mapper.snapshot(page(host,strip,sa,sb.copy(itemSelected=true),time=20),receipt=pre.id)),20))
    expect(P.reportedTab("Tab") && P.reportedTab("टैब") && !P.reportedTab("tab: allow") && !P.reportedTab("Tab\u200d"))
    expect(P.stripSize(1,2)==2 && P.stripSize(9,1)==9 && P.stripSize(2,2)==null && P.stripSize(-1,1)==null)
    // Non-merged Compose: prove both the clickable owner before selection and the passive
    // owner after selection. Never advertise the child or the already selected tab as actions.
    val emptyA=sa.copy(labels=emptyList()); val emptyB=library.copy(labels=emptyList())
    val booksText=tc.copy(path=emptyA.path+"/0",box=emptyA.box,labels=listOf("Books"))
    val libraryText=tc.copy(path=emptyB.path+"/0",box=emptyB.box,labels=listOf("Library"))
    val splitPre=sem(strip,emptyA,booksText,emptyB,libraryText)
    val splitTarget=checkNotNull(LaunchTab.target(splitPre,pkg,win,"library"))
    expect(splitTarget.clickable && splitTarget.actions==setOf("TAP"))
    expect(splitPre.elements.single{it.label=="Books"}.let{it.selected && !it.clickable && it.actions.isEmpty()})
    expect(splitPre.elements.count{it.publicTabMember}==2 && splitPre.elements.count{it.label=="Library"}==1)
    val invalidGroup=sem(strip.copy(stripItemCount=3),emptyA,booksText,emptyB,libraryText)
    expect(invalidGroup.elements.none{it.publicTabMember} && invalidGroup.elements.any{it.label=="Books" && !it.clickable})
    expect(sem(strip,sa,library,libraryText).elements.none{it.publicTabMember})
    expect(!mapper.matches(splitPre,checkNotNull(mapper.snapshot(page(host,strip,emptyA,
        booksText,emptyB.copy(indirectAction=true),libraryText,time=25),receipt=splitPre.id)),25))
    expect(!mapper.matches(splitPre,checkNotNull(mapper.snapshot(page(host,strip,emptyA,
        booksText,emptyB.copy(appOwnedId=!emptyB.appOwnedId),libraryText,time=25),receipt=splitPre.id)),25))
    val splitAction=action.copy(observationId=splitPre.id,targetElementId=splitTarget.id)
    fun splitPost(at:Long)=sem(strip,emptyA.copy(tap=true,selected=false,itemSelected=false),booksText,
        emptyB.copy(tap=false,selected=true,itemSelected=true),libraryText,at=at)
    val splitPoll=DeviceActionVerifier.Poll(splitAction,splitPre,true,32L,{false})
    expect(splitPoll.sample(splitPost(380L),381L)==null)
    expect(splitPoll.sample(splitPost(740L),741L)?.verified==true)
    expect(none(strip,emptyA,booksText.copy(tap=true),emptyB,libraryText))
    expect(none(strip,emptyA,booksText.copy(foreignResource=true),emptyB,libraryText))
    expect(none(strip,emptyA,booksText.copy(box=emptyB.box),emptyB,libraryText))
    expect(none(strip,emptyA,booksText,emptyB,libraryText,libraryText.copy(path=emptyB.path+"/1")))
    expect(none(strip,emptyA,booksText.copy(labels=listOf("Unpublished project")),emptyB,libraryText))
    expect(none(strip,sa,booksText,emptyB,libraryText))
    expect(!mapper.matches(splitPre,checkNotNull(mapper.snapshot(page(host,strip,emptyA,booksText,emptyB,
        libraryText.copy(box=libraryText.box.copy(left=libraryText.box.left+1)),time=25),receipt=splitPre.id)),25))
    // Exact words supplied independently of the screen, within one local reviewed session.
    val asked=checkNotNull(LocalTabWords.reviewed("World Atlas",owner,pre.packageName,pre.windowId,1,2,11))
    val atlas=sb.copy(labels=listOf("world atlas"))
    val maps=sa.copy(labels=listOf("Continents"))
    fun named(vararg ns:P.Node,at:Long=16L,receipt:String="n-authored")=
        mapper.snapshotAuthoredTab(page(host,*ns,time=at),emptyMap(),true,receipt,asked)
    val ownerTab=second.copy(labels=emptyList())
    val donor=caption.copy(path=second.path+"/0",box=second.box,labels=listOf("World Atlas"))
    val wrapped=checkNotNull(named(widget,first,ownerTab,donor))
    expect(wrapped.elements.single{it.actions.isNotEmpty()}.let{it.publicTabMember && it.label==asked.label})
    expect(wrapped.localTabShape==named(widget,first.copy(selected=false),ownerTab.copy(selected=true),donor)?.localTabShape)
    expect(named(widget,first,ownerTab,donor.copy(foreignResource=true))==null)
    expect(named(widget,first,ownerTab,donor.copy(tap=true))==null)
    expect(named(widget,first,ownerTab,donor,donor.copy(path="r/9"))==null)
    expect(named(widget,first,ownerTab,donor.copy(box=first.box))==null)
    val namedBefore=checkNotNull(named(strip,emptyA,booksText.copy(labels=listOf("Continents")),emptyB,donor))
    val namedAfter=checkNotNull(named(strip,emptyA.copy(tap=true,selected=false,itemSelected=false),
        booksText.copy(labels=listOf("Continents")),emptyB.copy(tap=false,selected=true,itemSelected=true),donor,at=39L))
    expect(namedBefore.localTabShape==namedAfter.localTabShape)
    expect(namedAfter.elements.single{it.publicTabMember}.let{it.label==asked.label && it.selected && it.actions.isEmpty()})
    expect(namedBefore.elements.none{it.label=="Continents"} && namedAfter.elements.none{it.label=="Continents"})
    expect(named(strip,emptyA,booksText.copy(labels=listOf("Continents")),emptyB,donor.copy(clippedAtWindow=true))==null)
    // Virtual controls on an unseen Compose strip. The click owner, the passive
    // wrapper, and the actual visible text are separate accessibility nodes.
    val bareA=sa.copy(labels=emptyList(),id="")
    val bareB=sb.copy(labels=emptyList(),id="")
    fun chain(n:P.Node,words:String):List<P.Node> {
        val holder=P.Node(n.path+"/0","android.view.View","",n.box)
        val textNode=P.Node(holder.path+"/0","android.view.View","",n.box.copy(left=n.box.left+2),
            listOf(words),visibleText=words)
        return listOf(holder,textNode)
    }
    val ac=chain(bareA,"Books")
    val bc=chain(bareB,"Library")
    fun split(a:P.Node=bareA,b:P.Node=bareB,kids:List<P.Node> =ac+bc,at:Long=15L)=
        sem(strip,a,b,*kids.toTypedArray(),at=at)
    val composed=split()
    val passive=composed.elements.single { it.label=="Books" }
    val actionable=composed.elements.single { it.label=="Library" }
    expect(passive.selected && passive.publicTabMember && passive.actions.isEmpty())
    expect(actionable.publicTabMember && actionable.actions==setOf("TAP") && actionable.clickable)
    val composeTarget=checkNotNull(LaunchTab.target(composed,pkg,win,"library"))
    expect(composeTarget.id==actionable.id)
    val nextA=bareA.copy(selected=false,itemSelected=false,tap=true)
    val nextB=bareB.copy(selected=true,itemSelected=true,tap=false)
    expect(LaunchTab.alreadySelected(split(nextA,nextB,at=380),split(nextA,nextB,at=740),pkg,win,"library"))
    val authoredKids=chain(bareB,"World Atlas")
    val unseen=checkNotNull(named(strip,bareA,bareB,*(ac+authoredKids).toTypedArray()))
    expect(unseen.elements.single{it.actions.isNotEmpty()}.label=="World Atlas")
    expect(unseen.localTabShape==named(strip,nextA,nextB,*(ac+authoredKids).toTypedArray())?.localTabShape)
    // Content-description-only, cross-owner, custom-action, look-alike class,
    // competing or clipped virtual children cannot nominate an action.
    val leaf=bc.last()
    for(bad in listOf(leaf.copy(visibleText=null,description="Library"),leaf.copy(indirectAction=true),
        leaf.copy(foreignResource=true),leaf.copy(role="com.untrusted.View"),leaf.copy(clippedAtWindow=true),
        leaf.copy(visibleText="Other"),leaf.copy(box=bareA.box),leaf.copy(tap=true))){
        val observation=split(kids=ac+bc.first()+bad)
        expect(observation.elements.none{it.publicTabMember})
        expect(LaunchTab.target(observation,pkg,win,"library")==null)
    }
    expect(split(kids=ac+bc+leaf.copy(path=bareB.path+"/1")).elements.none{it.publicTabMember})
    expect(split(kids=ac+bc.first().copy(indirectAction=true)+leaf).elements.none{it.publicTabMember})
    val askedBefore=checkNotNull(named(strip,maps,atlas))
    val askedAfter=checkNotNull(named(strip,maps.copy(tap=true,selected=false,itemSelected=false),
        atlas.copy(tap=false,selected=true,itemSelected=true),at=39L,receipt="n-authored-fresh"))
    expect(LaunchTab.target(askedBefore,pkg,win,asked.label)?.selected==false)
    expect(LaunchTab.target(askedAfter,pkg,win,asked.label)?.selected==true)
    expect(LaunchTab.target(askedBefore,pkg,win,"other")==null)
    expect(LaunchTab.target(askedBefore.copy(localTabShape=null),pkg,win,asked.label)==null)
    expect(askedBefore.localTabShape?.length==64 && askedBefore.localTabShape==askedAfter.localTabShape)
    expect(askedBefore.elements.single{it.actions.isNotEmpty()}.let{it.publicTabMember && it.label==asked.label &&
        it.actions==setOf("TAP") && it.clickable && !it.selected})
    expect(askedAfter.elements.single{it.publicTabMember}.let{it.selected && !it.clickable && it.label==asked.label})
    expect(askedAfter.elements.all{it.actions.isEmpty()})
    expect(askedBefore.elements.filter{!it.publicTabMember}.all{it.label.isEmpty() && it.description.isEmpty() && it.hint.isEmpty()})
    expect("Continents" !in askedBefore.toString() && askedBefore.localTabWords===asked)
    val ordinary=sem(strip,maps,atlas)
    expect(ordinary.localTabWords==null && ordinary.localTabShape==null &&
        ordinary.elements.none{it.publicTabMember || it.label.equals(asked.label,true) || it.actions.isNotEmpty()})
    expect(named(strip,maps,atlas,at=30_011L)==null && named(strip,maps,atlas,at=10)==null)
    expect(named(strip,maps,atlas.copy(labels=listOf("World Atlas Extra")))==null)
    expect(named(strip,maps,atlas,host.copy(path="r/7",labels=listOf("World Atlas")))==null)
    expect(named(strip,maps,atlas.copy(labels=listOf("world atlas","Other word")))==null)
    expect(named(strip,maps.copy(labels=listOf("Delete")),atlas)==null)
    expect(named(strip,maps,atlas.copy(row=1))==null)
    expect(named(strip,maps,atlas,host.copy(path="r/8",edit=true))==null)
    expect(named(strip,maps,atlas,host.copy(path="r/8",foreignResource=true))==null)
    expect(named(strip,maps.copy(labels=listOf("New places")),atlas)?.localTabShape?.let{it!=askedBefore.localTabShape}==true)
    expect(named(strip,maps.copy(box=maps.box.copy(right=maps.box.right-1)),atlas)?.localTabShape?.let{it!=askedBefore.localTabShape}==true)
    expect(named(strip,maps,atlas,host.copy(path="r/8",unsafe=true))==null)
    expect(named(strip,maps,atlas.copy(labels=listOf("world atlas​")))==null)
    // A separate content-free, local Guide response for WebViews. It has no element
    // IDs/capabilities, and the action/vision projection still rejects the entire page.
    val wpkg="org.arrow.fixture"
    fun gate(k:String="android.webkit.WebView",rid:String="",ownerPkg:String=wpkg,win:Int=4,typ:Int=0,
        privateNode:Boolean=false,edit:Boolean=false,check:Boolean=false)=
        AgentSafeTraversal.webOutlineGate(wpkg,4,ownerPkg,win,k,rid,typ,privateNode,edit,check,AgentVideoTitleReader::knownResourceOwner)
    expect(AgentSafeTraversal.hostedWebClass("android.webkit.WebView") &&
        AgentSafeTraversal.hostedWebClass("com.example.AdvancedWebView") &&
        !AgentSafeTraversal.hostedWebClass("android.widget.TextView"))
    expect(gate()==AgentSafeTraversal.Gate.ALLOW && gate(rid="$wpkg:id/webview")==AgentSafeTraversal.Gate.ALLOW)
    expect(listOf(gate(k="android.widget.EditText"),gate(rid="alien.app:id/label"),gate(win=9),
        gate(privateNode=true),gate(ownerPkg="other.app"),gate(edit=true),gate(check=true),gate(typ=1),
        gate(rid="$wpkg:id/verification_code"),gate(k="android.app.Dialog"),gate(k="evil.webview"))
        .all{it==AgentSafeTraversal.Gate.PRIVATE})
    val wc=P.WebOutlineCollector()
    wc.add("r/0","android.widget.Button",true,false,false) // outside web boundary
    wc.add("r/1","android.webkit.WebView",false,false,false)
    wc.add("r/1/0","android.webkit.WebView",false,false,true) // nested Chromium virtual root
    wc.add("r/1/0/0","android.widget.Button",true,false,false)
    wc.add("r/1/0/1","android.widget.TextView",false,true,false)
    val outline=checkNotNull(wc.finish()); expect(outline==P.WebOutline(1,1,1))
    fun outlinePage(at:Long,w:P.WebOutline=outline)=P.Page(wpkg,4,box,emptyList(),at,
        P.WindowContext(rotation=0,screenWidth=960,screenHeight=1600),w)
    val wp=outlinePage(18L)
    expect(wp.nodes.isEmpty() && wp.targets.isEmpty() && mapper.snapshot(wp)==null)
    val oq=checkNotNull(AgentBuddyScreen.parse("describe this screen"))
    val oa=checkNotNull(AgentBuddyScreen.answer(wp,oq))
    expect(oa.box==null && "1 headings, 1 buttons, 1 scroll regions" in oa.text && "text was not read" in oa.text)
    expect(AgentBuddyScreen.answer(wp,checkNotNull(AgentBuddyScreen.parse("where is the Search button")))==null)
    expect(AgentBuddyScreen.fallback(wp,oq)==null)
    val publication=AgentGuidePublication(wpkg,4,wp.context,15L)
    expect(publication.observe(wp,oa,18L).state==AgentGuidePublication.State.WITHHOLD)
    val repeated=outlinePage(380L)
    expect(publication.observe(repeated,AgentBuddyScreen.answer(repeated,oq),380L).state==AgentGuidePublication.State.PUBLISH)
    val changedWeb=outlinePage(760L,P.WebOutline(2,1,1))
    expect(changedWeb.changeSince(repeated)==P.Change.CONTENT &&
        publication.observe(changedWeb,AgentBuddyScreen.answer(changedWeb,oq),760L).state==AgentGuidePublication.State.WITHHOLD)
    wc.add("r/2","android.webkit.WebView",false,false,false)
    expect(wc.finish()==null && P.WebOutlineCollector().finish()==null)
    println("DeviceScreenProjection: $checks behavioral checks passed")
}
