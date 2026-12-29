package dev.arrow.apk
import dev.arrow.apk.AgentScreenPolicy as P

/** Native consent, exact field ownership and independent postcondition. No Android user data. */
fun main(){
    var cases=0
    fun expect(v:Boolean,why:String=""){check(v){"Owned search assertion ${cases+1}: $why"};cases++}
    genericTyping()
    val pkg="com.spotify.music"
    val frame=P.Box(0,0,400,800)
    val n=P.Node("r/0","android.widget.EditText","search_input",P.Box(0,20,300,90),listOf("Search"),edit=true,value="Mumbai")
    fun page(nodes:List<P.Node> = listOf(n),name:String=pkg,context:P.WindowContext=P.WindowContext())=
        P.Page(name,4,frame,nodes,1000,context)
    fun from(p:P.Page=page(),words:String="Mumbai",issued:Long=1050)=DeviceOwnedSearch.verified("s",p,words,5,issued)
    fun receipt()=checkNotNull(from())
    fun obs(id:String="n-a",t:Long=1080)=checkNotNull(DeviceScreenProjection.snapshot(
        P.Page(pkg,4,frame,listOf(n.copy(value="")),t),mapOf(0 to DeviceScreenProjection.Extra(ownedSetText=true)),true,id))
    val o=obs();val field=o.elements.single()
    expect(o.elements.single().actions.containsAll(setOf("CLEAR_TEXT","REPLACE_TEXT")))
    expect(!o.toString().contains("Mumbai"))

    val loadingNode=P.Node("r/1","android.widget.ProgressBar","progress",P.Box(0,100,400,130),announcesLoading=true)
    val loadingPage=page(listOf(n,loadingNode))
    expect(loadingPage.loading,"fixture must expose loading")
    expect(from(loadingPage)==null,"loading cannot create a new owned-search receipt")
    val loading=checkNotNull(DeviceScreenProjection.snapshot(loadingPage,mapOf(0 to DeviceScreenProjection.Extra(ownedSetText=true)),true,"loading"))
    expect(loading.elements.none { it.actions.any { cap->cap in setOf("TYPE_TEXT","CLEAR_TEXT","REPLACE_TEXT") } },"loading suppresses all edit affordances")
    expect(receipt().proposal("s",5,loading,"Pune",1100)==null,"old receipt cannot edit loading screen")

    expect(DeviceOwnedSearch.correction("Actually I meant Navi Mumbai")=="Navi Mumbai")
    expect(DeviceOwnedSearch.correction("Mera search badalkar Pune")=="Pune")
    expect(DeviceOwnedSearch.correction("Clear my last search")=="")
    expect(DeviceOwnedSearch.correction("Change my search to Pune then send it")==null)
    expect(DeviceOwnedSearch.correction("clear the form")==null)
    for (bad in listOf(page(listOf(n.copy(value="Private"))),page(listOf(n,n)),page(name="com.example.spoof"),
        page(listOf(n.copy(id="login_name"))),page(listOf(n.copy(unsafe=true))),page(listOf(n.copy(enabled=false))),
        page(listOf(n.copy(path="r/a/0"),n.copy(path="r/a",unsafe=true,edit=false))),page(context=P.WindowContext(multiWindow=true))))
        expect(from(bad)==null)
    expect(from(issued=1600)==null)
    expect(from(words="") == null)
    for(bad in listOf(o.copy(protected=true),o.copy(multiWindow=true),o.copy(windowId=20),o.copy(rotation=2),
        o.copy(bounds=o.bounds.copy(right=410)),o.copy(createdAtMs=500),o.copy(packageName="com.example.spoof"),
        o.copy(elements=listOf(field,field.copy(id="n-a:1"))),o.copy(elements=listOf(field.copy(role="other_field"))),
        o.copy(elements=listOf(field.copy(sensitive=true))),o.copy(elements=listOf(field.copy(bounds=field.bounds.copy(top=30)))))){
        expect(receipt().proposal("s",5,bad,"Pune",1100)==null)
    }
    expect(receipt().proposal("other",5,o,"Pune",1100)==null)
    expect(receipt().proposal("s",6,o,"Pune",1100)==null)
    expect(receipt().proposal("s",5,o,"Mumbai",1100)==null)
    expect(receipt().proposal("s",5,o,"Pune",31100)==null)
    val grant=receipt();val req=checkNotNull(grant.proposal("s",5,o,"Navi Mumbai",1100))
    expect(req.type==DeviceActionType.REPLACE_TEXT && req.expected==DeviceExpected(textEquals="Navi Mumbai"))
    expect(grant.proposal("s",5,o,"Pune",1100)==null)
    expect(!grant.matches(req.copy(arguments=mapOf("previous" to "Mumbai","text" to "Delhi"),expected=DeviceExpected(textEquals="Delhi")),5,4,1100))
    expect(!grant.matches(req.copy(targetElementId="n-a:2"),5,4,1100))
    expect(!grant.matches(req,6,4,1100) && !grant.matches(req,5,5,1100))
    val clear=receipt();val del=checkNotNull(clear.proposal("s",5,o,"",1100))
    expect(del.type==DeviceActionType.CLEAR_TEXT && DeviceOwnedSearch.validArguments(del))
    clear.clear();expect(!clear.matches(del,5,4,1100))
    var clock=900L;val policy=DeviceActionPolicy{clock};expect(policy.startFromNativeUser("s",pkg));clock=1100
    expect(policy.stage(req,o).ticket==null) // no authorizing receipt
    expect(policy.stage(req,o,grant,6).ticket==null)
    val cancelled=checkNotNull(policy.stage(req,o,grant,5).ticket)
    expect(!policy.abandon("other",req.actionId) && !policy.abandon("s","other"))
    expect(policy.abandon("s",req.actionId) && !policy.abandon("s",req.actionId))
    expect(!policy.approveFromNativeUser(cancelled,req,obs("n-x",1100)))
    val ticket=checkNotNull(policy.stage(req,o,grant,5).ticket)
    val b=obs("n-b",1120);clock=1130;expect(policy.approveFromNativeUser(ticket,req,b))
    val lease=checkNotNull(policy.consume(ticket,req,b));expect(policy.isCurrent(lease))
    expect(grant.claim(req,5,4,clock) && !grant.claim(req,5,4,clock))
    var called=0
    fun run(owned:Boolean)=DeviceActionExecutor.checked(req,o,{clock},{policy.isCurrent(lease)},owned){_,go->
        val native=DeviceActionExecutor.NativeOperation{called++;true}
        val once=go(native);expect(!go(native));once
    }
    expect(run(false).status==DeviceStatus.UNSUPPORTED && called==0)
    val sent=run(true);expect(sent.executed && !sent.verified && called==1)
    policy.finish(lease);expect(!policy.isCurrent(lease))
    var observed="Mumbai"
    val poll=DeviceActionVerifier.Poll(req,o,true,1130,{false}){_,_,words-> words==observed}
    expect(poll.sample(obs("n-c",1180),1180)==null)
    observed="Navi Mumbai";expect(poll.sample(obs("n-d",1250),1250)==null)
    val proof=checkNotNull(poll.sample(obs("n-e",1650),1650))
    expect(proof.executed && proof.verified && proof.evidence.contains("approved_field_value_matches") &&
        !proof.toString().contains("Mumbai")) // input is verified, not result rows or delivery
    expect(called==1)

    // IME Enter is separate from correcting query text. No generic forms or global Enter.
    val ime=P.WindowContext(keyboard=P.Box(0,500,400,800),rotation=0,screenWidth=400,screenHeight=800)
    val ownedNode=n.copy(appOwnedId=true)
    fun submitReceipt()=checkNotNull(from(page(listOf(ownedNode))))
    fun submitPage(ctx:P.WindowContext=ime,nodes:List<P.Node> = listOf(ownedNode.copy(value="")),now:Long=1080)=
        P.Page(pkg,4,frame,nodes,now,ctx)
    val extras=mapOf(0 to DeviceScreenProjection.Extra(focused=true,imeEnter=true,ownedSetText=true))
    fun submittedObservation(id:String="n-submit",p:P.Page=submitPage(),metadata:Map<Int,DeviceScreenProjection.Extra> =extras)=
        checkNotNull(DeviceScreenProjection.snapshot(p,metadata,true,id))
    val before= submittedObservation()
    val reader="org.example.reader"
    fun readerReceipt(node:P.Node=ownedNode)=DeviceOwnedSearch.verified("s",page(listOf(node),reader),"Mumbai",5,1050,submitOnly=true)
    val readerPage=P.Page(reader,4,frame,listOf(ownedNode),1080,ime)
    val readerFrame=submittedObservation(p=readerPage)
    val actions=readerFrame.elements.single().actions
    expect("SUBMIT_SEARCH" in actions && "CLEAR_TEXT" !in actions && "REPLACE_TEXT" !in actions)
    expect(readerReceipt(n)==null && readerReceipt(ownedNode.copy(id="query"))==null)
    expect(readerReceipt(ownedNode.copy(value="Delhi"))==null)
    val readerGrant=checkNotNull(readerReceipt())
    expect(readerGrant.proposal("s",5,readerFrame,"Delhi",1100)==null)
    expect(readerGrant.submitProposal("s",6,readerFrame,1100)==null)
    expect(readerGrant.submitProposal("s",5,before,1100)==null)
    val enter=checkNotNull(readerGrant.submitProposal("s",5,readerFrame,1100))
    var readerTime=900L
    val readerPolicy=DeviceActionPolicy{readerTime}
    expect(readerPolicy.startFromNativeUser("s",reader))
    readerTime=1100
    expect(readerPolicy.stage(enter,readerFrame).ticket==null)
    val readerTicket=checkNotNull(readerPolicy.stage(enter,readerFrame,readerGrant,5).ticket)
    val nextReader=submittedObservation("n-reader-next",P.Page(reader,4,frame,listOf(ownedNode),1110,ime))
    readerTime=1120
    expect(readerPolicy.approveFromNativeUser(readerTicket,enter,nextReader))
    val readerLease=checkNotNull(readerPolicy.consume(readerTicket,enter,nextReader))
    expect(readerGrant.claim(enter,5,4,1120) && !readerGrant.claim(enter,5,4,1121))
    var count=0
    val readerResult=DeviceActionExecutor.checked(enter,readerFrame,{readerTime},{readerPolicy.isCurrent(readerLease)},true){_,go->
        go(DeviceActionExecutor.NativeOperation{count++;true})
    }
    expect(readerResult.executed && !readerResult.verified && count==1)
    readerPolicy.finish(readerLease)
    val nativeField=before.elements.single()
    expect("SUBMIT_SEARCH" in nativeField.actions)
    expect(receipt().submitProposal("s",5,before,1100)==null,"original typed field must be app-owned to submit")
    expect(submittedObservation(p=submitPage(nodes=listOf(ownedNode.copy(appOwnedId=false))))
        .elements.single().actions.none{it=="SUBMIT_SEARCH"})
    expect(DeviceOwnedSearch.submitRequested("Submit search"))
    expect(DeviceOwnedSearch.submitRequested("Submit my search") && DeviceOwnedSearch.submitRequested("मेरी खोज सबमिट करो"))
    for(bad in listOf("send this message","press enter on the form","submit my search and buy it","submit password"))
        expect(!DeviceOwnedSearch.submitRequested(bad))
    val badPages=listOf(
        submittedObservation(p=submitPage(ctx=ime.copy(keyboard=null))),
        submittedObservation(metadata=mapOf(0 to DeviceScreenProjection.Extra(ownedSetText=true,imeEnter=true))),
        submittedObservation(metadata=mapOf(0 to DeviceScreenProjection.Extra(ownedSetText=true,focused=true))),
        submittedObservation(p=submitPage(nodes=listOf(ownedNode,loadingNode))),
        submittedObservation(p=submitPage(nodes=listOf(ownedNode,ownedNode.copy(path="r/1")))),
        before.copy(packageName="com.whatsapp"),
        before.copy(protected=true),before.copy(rotation=1),before.copy(windowId=5))
    for(bad in badPages)expect(submitReceipt().submitProposal("s",5,bad,1100)==null,"submit scope rejects $bad")
    val sub=submitReceipt();val send=checkNotNull(sub.submitProposal("s",5,before,1100))
    expect(send.type==DeviceActionType.SUBMIT_SEARCH && DeviceOwnedSearch.validArguments(send))
    expect(send.arguments.keys==setOf("previous") && send.expected==DeviceExpected(screenChanged=true,keyboardVisible=false))
    expect(!sub.matches(send.copy(arguments=mapOf("previous" to "Other")),5,4,1100))
    expect(!sub.matches(send.copy(expected=DeviceExpected()),5,4,1100))
    expect(sub.submitProposal("s",5,before,1100)==null && sub.proposal("s",5,before,"Pune",1100)==null)
    clock=900;val submitPolicy=DeviceActionPolicy{clock};expect(submitPolicy.startFromNativeUser("s",pkg));clock=1100
    expect(submitPolicy.stage(send,before).ticket==null,"native owned receipt required")
    expect(submitPolicy.stage(send,before,sub,6).ticket==null)
    val approvedBefore=submittedObservation("n-check",submitPage(now=1110))
    val token=checkNotNull(submitPolicy.stage(send,before,sub,5).ticket)
    clock=1120;expect(submitPolicy.approveFromNativeUser(token,send,approvedBefore))
    val one=checkNotNull(submitPolicy.consume(token,send,approvedBefore))
    expect(sub.claim(send,5,4,clock) && !sub.claim(send,5,4,clock))
    var entries=0
    fun dispatch(owned:Boolean=true,live:Boolean=true,b:DeviceObservation=before)=
        DeviceActionExecutor.checked(send,b,{clock},{live&&submitPolicy.isCurrent(one)},owned){_,go->
            val action=DeviceActionExecutor.NativeOperation{entries++;true}
            val first=go(action);expect(!go(action));first
        }
    expect(dispatch(owned=false).status==DeviceStatus.UNSUPPORTED && entries==0)
    expect(dispatch(live=false).status==DeviceStatus.CANCELLED && entries==0)
    expect(dispatch(b=before.copy(keyboardVisible=false)).status==DeviceStatus.UNSUPPORTED && entries==0)
    expect(dispatch(b=before.copy(elements=listOf(nativeField.copy(focused=false)))).status==DeviceStatus.UNSUPPORTED && entries==0)
    expect(dispatch().let{it.executed&&!it.verified} && entries==1)
    submitPolicy.finish(one);expect(!submitPolicy.isCurrent(one))
    expect(submitPolicy.stage(send,before,sub,5).ticket==null)

    // Two actual production local predicates, then two independent DTO observations.
    val results=P.Node("r/1","androidx.recyclerview.widget.RecyclerView","search_results",P.Box(0,100,400,700),
        listOf("Search results"),collection=P.CollectionAxis.VERTICAL,appOwnedId=true)
    val row=P.Node("r/1/0","android.widget.LinearLayout","result_item",P.Box(0,120,400,300),row=0,column=0)
    val title=P.Node("r/1/0/0","android.widget.TextView","title",P.Box(20,130,320,200),
        listOf("Mumbai museum"),visibleText="Mumbai museum")
    fun resultPage(at:Long=1210,parts:List<P.Node> =listOf(ownedNode,results,row,title),ctx:P.WindowContext=ime.copy(keyboard=null))=
        P.Page(pkg,4,frame,parts,at,ctx)
    val unknown=P.Page("org.example.reader",4,frame,listOf(ownedNode,results,row,title),1210,ime.copy(keyboard=null))
    expect(!AgentSearchResultCheck.matchesOne(unknown,"Mumbai"))
    expect(AgentSearchResultCheck.handoffRow(unknown,"Mumbai")==row.box)
    expect(AgentSearchResultCheck.handoffRow(unknown,"Delhi")==null)
    expect(AgentSearchResultCheck.matchesOne(resultPage(),"Mumbai"))
    for(bad in listOf(resultPage(parts=listOf(ownedNode,results,row,title.copy(visibleText="Mumbaiya"))),
        resultPage(parts=listOf(ownedNode,results,row.copy(unsafe=true),title)),
        resultPage(parts=listOf(ownedNode,results,row,title,loadingNode)),
        resultPage(parts=listOf(ownedNode,results.copy(id="suggestions"),row,title)),resultPage(ctx=ime),
        resultPage(parts=listOf(ownedNode,results,row,title.copy(path="r/3")))))
        expect(!AgentSearchResultCheck.matchesOne(bad,"Mumbai"))
    expect(!AgentSearchResultCheck.matchesOne(resultPage(),"Delhi"))
    fun after(id:String,at:Long,parts:List<P.Node> =listOf(ownedNode,results,row,title))=
        submittedObservation(id,resultPage(at,parts.map{if(it.edit)it.copy(value="") else it}))
    var proofCalls=0
    fun resultPredicate(o:DeviceObservation,words:String):Boolean {
        proofCalls++
        return AgentSearchResultCheck.matchesOne(resultPage(o.createdAtMs),words)
    }
    val firstAfter=after("n-result1",1300)
    fun verifySubmission(q:DeviceActionRequest=send,b:DeviceObservation=before,a:DeviceObservation=firstAfter,
                         match:((DeviceObservation,String)->Boolean)?=::resultPredicate,stop:()->Boolean={false})=
        DeviceActionVerifier.verify(q,b,a,true,1120,1300,null,match,stop)
    val oneRead=verifySubmission()
    expect(oneRead.verified && "approved_query_and_visible_indexed_result" in oneRead.evidence)
    expect(verifySubmission(match=null).status==DeviceStatus.EXECUTED_UNVERIFIED)
    expect(verifySubmission(match={_,_->false}).status==DeviceStatus.EXECUTED_UNVERIFIED)
    expect(verifySubmission(q=send.copy(expected=DeviceExpected(elementLabel="Results"))).status==DeviceStatus.EXECUTED_UNVERIFIED)
    expect(verifySubmission(a=firstAfter.copy(windowId=7)).status==DeviceStatus.EXECUTED_UNVERIFIED)
    expect(verifySubmission(a=firstAfter.copy(rotation=1)).status==DeviceStatus.EXECUTED_UNVERIFIED)
    expect(verifySubmission(a=firstAfter.copy(keyboardVisible=true)).status==DeviceStatus.EXECUTED_UNVERIFIED)
    expect(verifySubmission(a=firstAfter.copy(elements=listOf(firstAfter.elements.last()))).status==DeviceStatus.EXECUTED_UNVERIFIED)
    val resized=before.copy(bounds=before.bounds.copy(bottom=500))
    expect(verifySubmission(b=resized).verified,"same app window can expand when IME hides")
    expect(!verifySubmission(b=resized.copy(bounds=resized.bounds.copy(left=1))).verified)
    val submitPoll=DeviceActionVerifier.Poll(send,before,true,1120,{false},matchesResults=::resultPredicate)
    expect(submitPoll.sample(firstAfter,1300)==null)
    val submitted=checkNotNull(submitPoll.sample(after("n-result2",1660),1660))
    expect(submitted.verified && submitted.executed && "confirmed_on_second_sample" in submitted.evidence &&
        "Mumbai" !in submitted.toString() && entries==1)
    var cancelledSubmit=false
    val interrupted=DeviceActionVerifier.Poll(send,before,true,1120,{cancelledSubmit},matchesResults=::resultPredicate)
    expect(interrupted.sample(firstAfter,1300)==null)
    cancelledSubmit=true;expect(interrupted.sample(after("n-result3",1660),1660)?.status==DeviceStatus.CANCELLED)
    expect(proofCalls>=4 && entries==1)
    // Public Android SDK constants; no emulator claim.
    expect(DeviceScreenObservation.singleLineSearchInput(android.text.InputType.TYPE_CLASS_TEXT))
    expect(!DeviceScreenObservation.singleLineSearchInput(android.text.InputType.TYPE_NULL))
    expect(!DeviceScreenObservation.singleLineSearchInput(android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE))
    expect(!DeviceScreenObservation.singleLineSearchInput(android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_IME_MULTI_LINE))
    expect(!DeviceScreenObservation.singleLineSearchInput(android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD))
    println("Owned search correction and separately reviewed submission: $cases native assertions passed")
}

private fun genericTyping(){
    val pkg="org.example.atlas"
    val goal=checkNotNull(VoiceAppSearch.parse("Open Atlas and type Red Pandas in the Search box"))
    var now=100L
    val policy=DeviceActionPolicy{now}
    check(policy.startFromNativeUser("local",pkg))
    fun read(at:Long)=checkNotNull(DeviceScreenProjection.snapshot(P.Page(pkg,4,P.Box(0,0,400,800),
        listOf(P.Node("r/0","android.widget.EditText","search_input",P.Box(10,30,350,110),
            listOf("Search"),edit=true,value="",appOwnedId=true)),at),detailed=true))
    val first=read(110)
    now=120
    val req=checkNotNull(goal.request("local",first,true))
    val ticket=checkNotNull(policy.stage(req,first).ticket)
    val fresh=read(150)
    now=160
    check(policy.approveFromNativeUser(ticket,req,fresh))
    val lease=checkNotNull(policy.consume(ticket,req,fresh))
    var inputs=0
    val receipt=DeviceActionExecutor.checked(req,first,{now},{policy.isCurrent(lease)},false){_,send->
        val native=DeviceActionExecutor.NativeOperation{inputs++;true}
        val sent=send(native)
        check(!send(native))
        sent
    }
    policy.finish(lease)
    check(receipt.executed && !receipt.verified && inputs==1 && policy.consume(ticket,req,fresh)==null)
    fun poll(value:String,stop:Boolean=false)=DeviceActionVerifier.Poll(req,first,true,now,{stop},
        matchesText={frame,id,text->frame.elements.single().id==id && text==value})
    val verified=poll("Red Pandas")
    check(verified.sample(read(220),225)==null)
    val result=checkNotNull(verified.sample(read(540),545))
    check(result.verified && "approved_field_value_matches" in result.evidence && "confirmed_on_second_sample" in result.evidence)
    val wrong=poll("Red Panda")
    check(wrong.sample(read(220),225)?.verified!=true && wrong.sample(read(540),545)?.verified!=true)
    check(poll("Red Pandas",true).sample(read(540),545)?.status==DeviceStatus.CANCELLED)
    println("Unmapped app typing: single dispatch, exact text, stable proof, wrong value and Stop passed")
}
