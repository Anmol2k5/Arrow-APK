package dev.arrow.apk

/** Transient public-destination itinerary. Does not possess device actions or carry screen text.
 * A leg is issued only once, and only independent proof in its original scope advances it. */
internal class NavigationJourney private constructor(private val destinations:List<String>,private val scope:Scope,
    val deadline:Long,val source:Source?,val structuralScope:VoiceChoiceCohort.Binding?) {
    data class Scope(val session:String,val pkg:String,val window:Int,val epoch:Long)
    data class Source(val name:String,val shape:String,val stamp:String)
    enum class Status { READY, RUNNING, COMPLETE, STOPPED }
    var status=Status.READY;private set
    val total get()=destinations.size
    var completed=0;private set
    val progress get()="Workflow: $completed/$total destinations verified"
    // Not an action ID or a grant. Reference identity discards replacement, duplicate and late receipts.
    class Leg internal constructor(val index:Int,val label:String)
    private var issued:Leg?=null
    fun valid(current:Scope?,now:Long)=status in setOf(Status.READY,Status.RUNNING) &&
        current==scope && now in (deadline-90_000L) until deadline
    fun issue(current:Scope?,now:Long):Leg?{
        if(!valid(current,now)){stop();return null}
        if(issued!=null || completed>=total)return null
        return Leg(completed,destinations[completed]).also { issued=it;status=Status.RUNNING }
    }
    fun verified(leg:Leg,actualDestination:String,proofWindow:Int,current:Scope?,now:Long):Boolean {
        if(issued!==leg || !valid(current,now) || actualDestination!=leg.label || proofWindow!=scope.window){
            stop();return false
        }
        completed++;issued=null;status=if(completed==total)Status.COMPLETE else Status.READY
        return true
    }
    fun stop(){issued=null;if(status!=Status.COMPLETE)status=Status.STOPPED}
    /** A correction edits only an unstarted, visible, unexpired proposal. Neither approval nor
     * a saved workflow is inherited. Stale buttons and an earlier voice callback cannot start it. */
    class Review(val goals:List<String>,val source:Source?,private val scope:Scope,
        private val page:Int,private val shown:Long) {
        private var spent=false
        init {require(permitted(goals))}
        fun live(current:Scope?,generation:Int,now:Long)=!spent && generation==page && scope==current &&
            now-shown in 0L until 12_000L
        fun claim(current:Scope?,generation:Int,now:Long):Boolean {
            val ok=live(current,generation,now);spent=true;return ok
        }
        fun replace(index:Int,label:String,current:Scope?,generation:Int,now:Long):List<String>?{
            if(!live(current,generation,now) || index !in goals.indices || goals[index]==label)return null
            val updated=goals.toMutableList().apply { this[index]=label }
            if(!permitted(updated))return null
            spent=true;return updated.toList()
        }
    }
    data class Correction(val ordinal:Int,val label:String)
    companion object {
        private fun words(phrase:String):String? {
            if(phrase.length !in 1..160 || phrase.any { it.isISOControl() || it.category==CharCategory.FORMAT ||
                    it.category==CharCategory.LINE_SEPARATOR || it.category==CharCategory.PARAGRAPH_SEPARATOR })return null
            return phrase.lowercase(java.util.Locale.ROOT).trim().trimEnd('.','?','!','।').trim().replace(Regex(" +")," ")
        }
        fun correction(phrase:String):Correction? {
            val w=words(phrase) ?: return null
            val english=Regex("""(?:no,? |actually,? )?(?:(?:change|replace) (?:the )?(first|second|third|fourth|fifth|sixth|last)(?: step| tab)? (?:to|with) (.+)|(?:the )?(first|second|third|fourth|fifth|sixth|last)(?: step| tab)? should be (.+))""").matchEntire(w)
            val indian=Regex("""(?:nahi,? |nahin,? |नहीं,? )?(pehla|pahla|doosra|dusra|teesra|chautha|aakhri|पहला|दूसरा|तीसरा|चौथा|आखिरी)(?: tab| step| टैब| कदम)? (.+?) (?:karo|करो|hona chahiye|होना चाहिए)""").matchEntire(w)
            val pair=when {
                english!=null -> if(english.groupValues[1].isNotEmpty())english.groupValues[1] to english.groupValues[2]
                    else english.groupValues[3] to english.groupValues[4]
                indian!=null -> indian.groupValues[1] to indian.groupValues[2]
                else -> return null
            }
            val index=when(pair.first){
                "first","pehla","pahla","पहला" -> 0
                "second","doosra","dusra","दूसरा" -> 1
                "third","teesra","तीसरा" -> 2
                "fourth","chautha","चौथा" -> 3
                "fifth" -> 4
                "sixth" -> 5
                else -> -1 // explicit "last", not an inferred index
            }
            return DevicePublicNavigation.goal(pair.second)?.takeUnless { it=="Search" }?.let {Correction(index,it)}
        }
        /** Unresolved explicit user-named tab sequence. It yields *words*, never
         * executable labels. A single fresh native group must resolve every word. */
        fun observedTabOrder(phrase:String):List<String>? {
            val input=words(phrase) ?: return null
            val parts=input.split(Regex("""(?:,? (?:and then|then|phir|fir|फिर|और फिर) )"""))
            if(parts.size !in 2..4)return null
            var novel=false
            val refs=parts.map{p->
                val position=DeviceBrain.relativeTab(p)
                val tab=DeviceBrain.observedTabWords(p)
                if(position!=null){novel=true;"$position tab"}
                else if(tab!=null){novel=true;tab}
                else DeviceBrain.spoken(p)?.lowercase(java.util.Locale.ROOT) ?: return null
            }
            return refs.takeIf{novel && "search" !in it}
        }
        fun spoken(phrase:String):List<String>? {
            val parts=words(phrase)?.split(Regex("""(?:,? (?:and then|then|phir|fir|फिर|और फिर) )""")) ?: return null
            if(parts.size !in 2..4)return null
            val goals=parts.mapIndexed { i,p -> DeviceBrain.spoken(p) ?: if(i>0)DevicePublicNavigation.goal(p)
                ?: return null else return null }
            return goals.takeIf(::permitted)
        }
        // A voice transcript can only resolve to a locally named route from the existing closed nickname grammar.
        fun requestedName(phrase:String):String? {
            val s=words(phrase) ?: return null
            val name=when {
                s.startsWith("run ") -> s.removePrefix("run ").removeSuffix(" workflow")
                s.endsWith(" workflow chalao") -> s.removeSuffix(" workflow chalao")
                s.endsWith(" वर्कफ़्लो चलाओ") -> s.removeSuffix(" वर्कफ़्लो चलाओ")
                s.endsWith(" वर्कफ्लो चलाओ") -> s.removeSuffix(" वर्कफ्लो चलाओ")
                else -> return null
            }
            fun canonical(value:String)=value.split(' ').joinToString(" "){ it.replaceFirstChar(Char::uppercaseChar) }
                .takeIf(VerifiedRoute::validName) ?: VerifiedRoute.spokenName(value)
            canonical(name)?.let{return it}
            // Only strip an ownership prefix when the full phrase isn't itself a
            // confirmed two-word nickname (e.g. "my study" / "मेरा शोध").
            val owner=listOf("my ","mera ","meri ","मेरा ","मेरी ").singleOrNull{name.startsWith(it)} ?:return null
            return canonical(name.removePrefix(owner))
        }
        fun permitted(goals:List<String>,structural:VoiceChoiceCohort.Binding?=null)=goals.size in 2..6 &&
            goals.all { it in DeviceBrain.goals || structural?.structuralName(it)==true } &&
            goals.zipWithNext().none { it.first==it.second } && goals.none {it=="Search"}
        fun start(goals:List<String>,scope:Scope,now:Long,source:Source?=null,
            structural:VoiceChoiceCohort.Binding?=null):NavigationJourney? {
            if(structural!=null && (source!=null || !structural.sameWindow(scope.session,scope.pkg,scope.window)))return null
            if(!permitted(goals,structural) || scope.session.isBlank() || !AgentScreenPolicy.allowedPackage(scope.pkg) ||
                scope.window<0 || scope.epoch<0 || now<0 || now>Long.MAX_VALUE-90_000L)return null
            if(source!=null && (!VerifiedRoute.validName(source.name) || source.stamp.isBlank() ||
                VerifiedRoute.tabOrder(source.shape)!=goals))return null
            return NavigationJourney(goals.toList(),scope,now+90_000L,source,structural)
        }
    }
}
