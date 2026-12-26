package dev.arrow.apk

import dev.arrow.apk.AgentScreenPolicy as P
import dev.arrow.apk.AgentMapsRoute as M

/** Controlled exact endpoint/preview evidence; no installed Maps, location, route
 * service or actual Android launch is exercised by these host fixtures. */
fun main(){
    var cases=0
    fun expect(ok:Boolean,why:String=""){check(ok){"Maps route assertion ${cases+1}: $why"};cases++}
    val pkg=M.pkg
    val origin="Central Park";val destination="Museum of Art"
    val full=P.Box(0,0,400,800)
    val ctx=P.WindowContext(rotation=0,screenWidth=400,screenHeight=800)
    data class N(val meta:M.Meta,val text:String?=null,val children:List<N> =emptyList())
    fun n(id:String,box:P.Box=full,text:String?=null,children:List<N> =emptyList(),
          edit:Boolean=false,click:Boolean=false,owner:String=pkg,win:Int=4,klass:String="android.widget.TextView",
          covered:Boolean=false,forbidden:Boolean=false,visible:Boolean=true,enabled:Boolean=true)=
        N(M.Meta(owner,win,if(id.isBlank())"" else "$owner:id/$id",klass,box,visible,enabled,edit,click,forbidden,covered),text,children)
    fun root(vararg nodes:N,win:Int=4)=n("",children=nodes.toList(),win=win,klass="android.widget.FrameLayout")
    var reads=mutableListOf<String>()
    val tree=object:M.Tree<N>{
        override fun meta(n:N)=n.meta
        override fun count(n:N)=n.children.size
        override fun child(n:N,i:Int)=n.children.getOrNull(i)
        override fun text(n:N):CharSequence?{reads.add(n.meta.resource.substringAfterLast('/'));return n.text}
    }
    fun read(r:N,from:String?=null,to:String=destination,win:Int=4,c:P.WindowContext=ctx,live:()->Boolean={true}):M.Key?{
        reads.clear();return M.read(r,tree,win,full,c,to,from,live)
    }
    expect(M.requested("Show directions"))
    expect(M.interpret("Show directions")==M.Request(null,null))
    expect(M.interpret("Directions from Central Park")==M.Request(origin,null))
    expect(M.interpret("Show directions from Central Park to Museum of Art")==M.Request(origin,destination))
    expect(M.interpret("Central Park se rasta dikhao")==M.Request(origin,null))
    expect(M.interpret("दिल्ली से रास्ता दिखाओ")==M.Request("दिल्ली",null))
    for(text in listOf("Directions from here","Directions from my location","Directions from my,location",
        "Directions from current position","Directions from current  location","Directions from Central Park to home",
        "Directions from Central Park then start navigation","Directions from Central Park to Museum of Art and share","Directions from 12,34",
        "Directions from my office","Directions from current location to Museum of Art"))
        expect(M.interpret(text)==null,text)
    expect(!M.requested("Find an artist on Spotify")&&!M.requested("Read my screen"))
    val route=M.Route.create(origin,destination)
    expect(route!=null)
    val url=checkNotNull(DeviceAppMatch.routeUrl("Museum & Park","India Gate"))
    val uri=java.net.URI(url)
    expect(uri.host=="www.google.com" && uri.path=="/maps/dir/" && uri.rawQuery.startsWith("api=1&origin=") &&
        uri.rawQuery.contains("&destination=") && !uri.rawQuery.contains("dir_action") && !uri.rawQuery.contains("navigate"))
    expect("Museum" !in route.toString())
    expect(M.Route.create(origin,origin)==null)
    expect(M.Route.create("मेरी लोकेशन",destination)==null)
    val lease=M.PlaceLease(destination,100)
    expect(!lease.active(99) && lease.active(100) && lease.active(30_099) && !lease.active(30_100))
    expect(lease.claim(origin,null,200)?.destination==destination)
    expect(!lease.active(201) && lease.claim(origin,null,201)==null)
    val replaced=M.PlaceLease(destination,100)
    expect(replaced.claim(origin,"Another museum",200)==null && replaced.claim(origin,null,210)==null)
    val unsafe=M.PlaceLease("my location",100)
    expect(!unsafe.active(200) && unsafe.claim(origin,null,200)==null)

    val title=n("place_title",P.Box(10,30,300,70),destination)
    val mark=n("place_sheet",P.Box(0,20,400,700),children=listOf(title))
    // Personal-looking unrelated text is never even requested from the fixture.
    val other=n("other_information",P.Box(0,80,200,120),"do not read this unrelated text")
    val place=root(mark,other)
    val placeKey=read(place)
    expect(placeKey!=null && reads==listOf("place_title"))
    expect(read(place,to="Other Museum")==null && reads==listOf("place_title"))
    for(bad in listOf(root(mark,other.copy(meta=other.meta.copy(forbidden=true))),
        root(mark.copy(children=listOf(title.copy(meta=title.meta.copy(covered=true))))),
        root(mark.copy(children=listOf(title.copy(meta=title.meta.copy(box=P.Box(450,800,480,850)))))),
        root(mark,title),root(title),root(mark,n("dest",edit=true)),
        root(mark,n("modal",klass="android.app.AlertDialog")),root(mark,n("bad",owner="other.app")),
        root(mark,n("bad",win=5)),root(mark,n("route_preview")))){
        expect(read(bad)==null && reads.isEmpty(),"source preflight withheld all text")
    }
    expect(read(place,c=ctx.copy(keyboard=full))==null && reads.isEmpty())
    expect(read(place,c=ctx.copy(multiWindow=true))==null && reads.isEmpty())

    val a=n("directions_origin",P.Box(8,20,350,60),origin,edit=true)
    val b=n("directions_destination",P.Box(8,70,350,110),destination,edit=true)
    val duration=n("route_duration",P.Box(8,150,160,190),"NEVER READ TIME OR DISTANCE")
    val preview=n("route_preview",P.Box(0,130,400,720),children=listOf(duration,other),covered=true)
    val start=n("start_navigation",P.Box(8,730,150,785),text="NEVER PRESS START",click=true)
    val position=n("my_location",P.Box(355,400,395,440),"NEVER READ LOCATION",click=true)
    val screen=root(a,b,preview,start,position)
    val key=checkNotNull(read(screen,origin))
    expect(reads==listOf("directions_origin","directions_destination"))
    expect(key.parts.size==4 && key.parts.none{it.id in setOf("start_navigation","my_location")})
    for(bad in listOf(root(a,b,preview,start,n("end_navigation")),
        root(a,b,preview,start,n("unexpected",edit=true)),root(a,b,preview,start,n("loading",klass="android.widget.ProgressBar")),
        root(a,b,b,preview,start),
        root(a,b,preview.copy(children=listOf(other)),start),root(a,b,preview,start,n("secret",forbidden=true)),
        root(a,b,preview,start,n("dialog",klass="android.app.AlertDialog")),
        root(a.copy(meta=a.meta.copy(covered=true)),b,preview,start),
        root(a,b.copy(meta=b.meta.copy(enabled=false)),preview,start),
        root(a,b.copy(meta=b.meta.copy(box=a.meta.box)),preview,start),
        root(a,b,preview.copy(children=listOf(duration.copy(meta=duration.meta.copy(covered=true)))),start))){
        expect(read(bad,origin)==null && reads.isEmpty(),"preview preflight withheld text")
    }
    expect(read(root(a.copy(text="Your location"),b,preview,start),origin)==null&&reads==listOf("directions_origin"))
    expect(read(root(a,b.copy(text="Different place"),preview,start),origin)==null&&reads.size==2)
    expect(read(screen,origin,to="Different museum")==null&&reads.size==2)
    var live=true
    val revoked=object:M.Tree<N> by tree {
        override fun text(n:N):CharSequence?{reads.add(n.meta.resource);live=false;return origin}
    }
    reads.clear();expect(M.read(screen,revoked,4,full,ctx,destination,origin){live}==null&&reads.size==1)
    fun obs(at:Long,k:M.Key=key)=M.Observation(k,at)
    val proof=M.Proof(100,ctx)
    expect(!proof.sample(obs(200),200))
    expect(!proof.sample(obs(300),300))
    expect(proof.sample(obs(500),500))
    expect(!proof.sample(obs(900),900))
    val otherWindow=M.Proof(100,ctx)
    expect(!otherWindow.sample(obs(200),200))
    expect(!otherWindow.sample(obs(500,key.copy(window=5)),500))
    expect(!otherWindow.active(550))
    val lost=M.Proof(100,ctx)
    expect(!lost.sample(obs(200),200));expect(!lost.sample(null,500));expect(!lost.sample(obs(800),800))
    val rotated=M.Proof(100,ctx)
    expect(!rotated.sample(obs(200,key.copy(context=ctx.copy(rotation=1))),200))
    expect(!rotated.active(500))
    val delayed=M.Proof(100,ctx)
    expect(!delayed.sample(null,200))
    expect(!delayed.sample(obs(600),600))
    expect(delayed.sample(obs(900),900))
    val repeated=M.Proof(100,ctx)
    expect(!repeated.sample(obs(200),200))
    expect(!repeated.sample(obs(200),600))
    expect(!repeated.active(700))
    expect(!M.Proof(100,ctx).sample(obs(5000),5000))
    println("Maps explicit reviewed-route grammar, metadata-only endpoint proof and stable preview: $cases host assertions")
}
