package dev.arrow.apk

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo as Info
import android.view.accessibility.AccessibilityWindowInfo
import dev.arrow.apk.AgentScreenPolicy as Policy

/** Nodes live only within one synchronous scan. Never expose them to the bridge. */
internal object AgentScreen {
    private fun Rect.box() = Policy.Box(left,top,right,bottom)
    fun focused(service: AccessibilityService,pkg:String):Info? {
        if(Build.VERSION.SDK_INT<33)return null
        val root=service.getRootInActiveWindow(0) ?: return null
        val window=root.window ?: return null
        return root.takeIf { root.packageName?.toString()==pkg && window.isActive && window.isFocused &&
            window.displayId==Display.DEFAULT_DISPLAY && window.type==AccessibilityWindowInfo.TYPE_APPLICATION }
    }

    /** Window geometry only. Never ask another window for its title, package or root. */
    fun windowContext(service:AccessibilityService,pkg:String):Policy.WindowContext? {
        if(Build.VERSION.SDK_INT<33)return null
        val selected=focused(service,pkg)?.window ?: return null
        val windows=service.windows.takeIf { it.size in 1..40 }
            ?.filter { it.displayId==Display.DEFAULT_DISPLAY } ?: return null
        if(windows.none{it.id==selected.id && it.type==AccessibilityWindowInfo.TYPE_APPLICATION})return null
        val applications=windows.filter {it.type==AccessibilityWindowInfo.TYPE_APPLICATION}
        val keyboards=windows.filter { it.type==AccessibilityWindowInfo.TYPE_INPUT_METHOD &&
            it.layer>selected.layer }.map { w->Rect().also(w::getBoundsInScreen) }.filterNot(Rect::isEmpty)
        // Treat multiple keyboard panels as one conservative bounding region.
        val keyboard=keyboards.reduceOrNull { a,b->a.apply{union(b)} }?.box()
        val display=service.getSystemService(android.hardware.display.DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY) ?: return null
        val rotation=display.rotation.takeIf { it in 0..3 } ?: return null
        // Match boundsInScreen: physical pixels in the current rotation, not dp.
        @Suppress("DEPRECATION")
        val pixels=android.graphics.Point().also(display::getRealSize)
        if(pixels.x<=0 || pixels.y<=0)return null
        return Policy.WindowContext(applications.any{it.id!=selected.id},keyboard,rotation,pixels.x,pixels.y)
    }

    /** Narrow signed-YouTube receipt, not a general semantic read lease. Only
     * read text on known query headers, as a bounded equality comparison. For
     * result rows we need package-owned resource ID, geometry and clickability,
     * not result titles, contents, descriptions, account data or screenshots.
     * Unsupported layouts produce no receipt rather than guessing. */
    fun buddySearchResult(service:AccessibilityService,query:String,window:Int,
                          permitted:()->Boolean):Boolean {
        val pkg=AgentBuddyProof.packageName
        if(!permitted() || !Policy.permittedQuery(query) || Build.VERSION.SDK_INT<33)return false
        val started=SystemClock.elapsedRealtime()
        val geometry=windowContext(service,pkg) ?: return false
        if(geometry.multiWindow || geometry.keyboardVisible)return false
        val root=focused(service,pkg)?.takeIf { it.windowId==window } ?: return false
        val frame=Rect().also { root.window?.getBoundsInScreen(it) }
        if(frame.isEmpty)return false
        val receipt=AgentBuddyProof.Receipt()
        // Signed/known IDs alone do not grant permission to read a public header
        // until the *whole* bounded window has passed metadata-only preflight.
        // In particular, a late foreign/private field or Android dialog invalidates
        // the earlier header without ever asking Android for its text.
        fun gate(n:Info)=AgentSafeTraversal.searchReceiptGate(pkg,window,n.packageName?.toString(),n.windowId,
            n.viewIdResourceName.orEmpty(),n.className?.toString().orEmpty(),n.isPassword ||
                (Build.VERSION.SDK_INT>=34 && n.isAccessibilityDataSensitive),n.inputType,n.isEditable,
            AgentVideoTitleReader::knownResourceOwner,AgentBuddyProof::header)
        val clean=AgentSafeTraversal.scan(root,{SystemClock.elapsedRealtime()-started<=450},::gate,
            {it.childCount},{n,i->n.getChild(i,0)},{},{n,_->
            val full=n.viewIdResourceName.orEmpty()
            val id=if(full.startsWith("$pkg:id/"))full.substringAfter('/') else ""
            if(n.isVisibleToUser && n.isEnabled && (AgentBuddyProof.header(id) || AgentBuddyProof.searchRow(id))){
                val box=Rect().also(n::getBoundsInScreen)
                if(box.intersect(frame) && box.width()>1 && box.height()>1){
                    if(AgentBuddyProof.header(id)){
                        if(!permitted())return@scan false
                        val value=if(n.isShowingHintText)null else n.text
                        receipt.header(box.bottom,value!=null && value.length==query.length &&
                            value.toString().equals(query,ignoreCase=true))
                    }else if(n.isClickable && !n.isEditable &&
                        n.actionList.any { it.id==Info.ACTION_CLICK })receipt.row(box.top)
                }
            }
            true
        })
        if(!clean || !receipt.complete() || !permitted())return false
        val fresh=focused(service,pkg)?.takeIf { it.windowId==window } ?: return false
        val endFrame=Rect().also { fresh.window?.getBoundsInScreen(it) }
        return endFrame==frame && windowContext(service,pkg)==geometry && SystemClock.elapsedRealtime()-started<=450
    }

    /**
     * Explicit local "describe this screen" only, after ordinary Guide preflight abstained.
     * Inspect bounds and standard accessibility metadata, never text, descriptions, hints,
     * URLs, pixels, DOM, extras or input values. This returns no nodes/element IDs; passing it
     * to device projection or vision cannot grant a capability. One scoped window only.
     */
    fun webOutline(service:AccessibilityService,pkg:String,window:Int,current:()->Boolean):Policy.Page? {
        if(Build.VERSION.SDK_INT<33 || !Policy.allowedPackage(pkg) || !current())return null
        val started=SystemClock.elapsedRealtime()
        fun valid()=SystemClock.elapsedRealtime()-started in 0L..450L && current()
        val geometry=windowContext(service,pkg)?.takeUnless{it.multiWindow || it.keyboardVisible} ?: return null
        val root=focused(service,pkg)?.takeIf{it.windowId==window} ?: return null
        val frame=Rect().also{root.window?.getBoundsInScreen(it)}
        if(frame.isEmpty)return null
        val summary=Policy.WebOutlineCollector()
        val ok=AgentSafeTraversal.scan(root,::valid,{n->
            val klass=n.className?.toString().orEmpty()
            val id=n.viewIdResourceName.orEmpty()
            AgentSafeTraversal.webOutlineGate(pkg,window,n.packageName?.toString(),n.windowId,klass,id,n.inputType,
                n.isPassword || (Build.VERSION.SDK_INT>=34 && n.isAccessibilityDataSensitive),n.isEditable,n.isCheckable,AgentVideoTitleReader::knownResourceOwner)
        },{it.childCount},{n,i->n.getChild(i,0)},{},{n,path->
            if(n.isVisibleToUser && n.isEnabled){
                val b=Rect().also(n::getBoundsInScreen)
                if(!b.isEmpty && frame.contains(b)){
                    val a=n.actionList
                    summary.add(path,n.className?.toString().orEmpty(),n.isClickable && a.any{it.id==Info.ACTION_CLICK},
                        n.isHeading,n.isScrollable && a.any{it.id==Info.ACTION_SCROLL_FORWARD || it.id==Info.ACTION_SCROLL_BACKWARD})
                }
            }
            true
        })
        val outline=summary.finish() ?: return null
        if(!ok || !valid())return null
        val fresh=focused(service,pkg)?.takeIf{it.windowId==window} ?: return null
        if(Rect().also{fresh.window?.getBoundsInScreen(it)}!=frame || windowContext(service,pkg)!=geometry || !valid())return null
        return Policy.Page(pkg,window,frame.box(),emptyList(),SystemClock.elapsedRealtime(),geometry,outline)
    }

    fun scan(service:AccessibilityService,pkg:String,strictResourceOwner:Boolean=false)=
        scan({focused(service,pkg)},pkg,{windowContext(service,pkg)},strictResourceOwner=strictResourceOwner)
    fun scan(source:()->Info?,pkg:String,context:()->Policy.WindowContext?={Policy.WindowContext()},
             guideActive:(()->Boolean)?=null, strictResourceOwner:Boolean=false, noFields:Boolean=false, action:((Policy.Page,List<Info>)->Unit)?=null):Policy.Page? {
        if(!Policy.allowedPackage(pkg))return null
        val started=SystemClock.elapsedRealtime()
        val windowContext=context()?.takeUnless { it.multiWindow } ?: return null
        val root=source() ?: return null
        if(root.packageName?.toString()!=pkg)return null
        val frame=Rect()
        root.window?.getBoundsInScreen(frame)
        if(frame.isEmpty)return null
        val nodes=mutableListOf<Policy.Node>()
        val refs=mutableListOf<Info>()
        fun valid()=SystemClock.elapsedRealtime()-started<=450 && (guideActive?.invoke()!=false)
        fun gate(n:Info):AgentSafeTraversal.Gate {
            val id=n.viewIdResourceName.orEmpty()
            if(n.windowId!=root.windowId || n.packageName?.toString()!=pkg || n.isPassword ||
                (Build.VERSION.SDK_INT>=34 && n.isAccessibilityDataSensitive) ||
                WindowInput.privateVariation(n.inputType) || WindowInput.privateIdentifier(id.substringAfterLast('/')) || Policy.sensitive(id) ||
                strictResourceOwner && !AgentVideoTitleReader.knownResourceOwner(id,pkg))
                return AgentSafeTraversal.Gate.PRIVATE
            val klass=n.className?.toString().orEmpty()
            if(noFields && (n.isEditable || n.isCheckable || isGuideField(klass,id.substringAfterLast('/'),n.inputType)))return AgentSafeTraversal.Gate.PRIVATE
            if(AgentSafeTraversal.hostedWebClass(klass))return AgentSafeTraversal.Gate.PRIVATE
            val rect=Rect().also(n::getBoundsInScreen)
            if(n.isVisibleToUser && Policy.opaqueSurface(klass,id) && rect.intersect(frame))
                return AgentSafeTraversal.Gate.OPAQUE_DIALOG
            // The scope cannot read forms, web surfaces or fields with a private
            // semantic ID even when a misleading description calls them "Search".
            if(guideActive!=null && !n.isEditable && isGuideField(klass,id.substringAfterLast('/'),n.inputType))
                return AgentSafeTraversal.Gate.PRIVATE
            return AgentSafeTraversal.Gate.ALLOW
        }
        fun project(n:Info,path:String):Boolean {
            val rect=Rect().also(n::getBoundsInScreen)
            val klass=n.className?.toString().orEmpty()
            val fullId=n.viewIdResourceName.orEmpty()
            val rawId=fullId.substringAfterLast('/')
            // Do not truncate a private/oversized description into a seemingly safe label.
            if(guideActive!=null){
                if(!guideActive())return false
                // A search input can be located by metadata, never by its contents.
                if(isGuideField(n.className?.toString(),rawId,n.inputType) &&
                    !(n.isEditable && Policy.searchField(listOf(rawId,n.hintText?.toString().orEmpty()))))return false
            }
            val sourceHints=listOfNotNull(n.hintText,n.contentDescription)
            val oversized=rawId.length>80 || sourceHints.any{it.length>80}
            val safeId=Policy.resourceId(rawId).orEmpty()
            // An Android/foreign resource name can describe ordinary structure but
            // cannot impersonate an app-owned error, filter or action identifier.
            val id=if(guideActive!=null && !fullId.startsWith("$pkg:id/"))"" else safeId
            val hints=sourceHints.filter{it.length<=80}.map(CharSequence::toString)
            val meta=hints+rawId
            if(meta.any(Policy::sensitive))return false
            val edit=n.isEditable
            if(edit && !Policy.searchField(meta))return false
            val clippedAtWindow=rect.left<frame.left || rect.top<frame.top || rect.right>frame.right || rect.bottom>frame.bottom
            if(n.isVisibleToUser && rect.intersect(frame)){
                val sourceText=if(guideActive!=null && edit)null else n.text
                val longText=sourceText!=null && sourceText.length>80
                val text=sourceText?.takeUnless{longText}?.toString().orEmpty()
                if(Policy.sensitive(text))return false
                val raw=if(edit)listOf("Search") else (hints+text).filter { it.isNotBlank() }
                val labels=raw.mapNotNull(Policy::clean)
                val guideOnly=if(guideActive!=null && !edit && !oversized && !longText &&
                    n.isEnabled && n.isClickable && rect.width()>1 && rect.height()>1)
                    AgentBuddyScreen.readOnlyName(raw,id) else null
                val actionList=n.actionList
                val click=actionList.filter{it.id==Info.ACTION_CLICK}
                val conflictingEffect=click.size>1 || click.any{!Policy.compatibleClickEffect(it.label,labels)}
                val actions=actionList.map{it.id}
                val usable=n.isEnabled && rect.width()>1 && rect.height()>1
                val value=if(edit && !longText && Info.ACTION_SET_TEXT in actions) {
                    if(n.isShowingHintText || text.isEmpty())"" else text.takeIf(Policy::permittedQuery)
                } else null
                val item=n.collectionItemInfo
                val info=n.collectionInfo
                val collection=info?.let { Policy.axis(it.rowCount,it.columnCount) } ?: Policy.CollectionAxis.NONE
                // Read only after full metadata preflight. AndroidX exposes its localized
                // semantic role via this standard compat key; do not retain or publish it.
                val tab=item!=null && (klass=="android.app.ActionBar\$Tab" ||
                    (klass=="android.view.View" || klass=="android.widget.TextView" || klass=="android.widget.Button") &&
                    Policy.reportedTab(n.extras.getCharSequence("AccessibilityNodeInfo.roleDescription")))
                nodes.add(Policy.Node(path,Policy.className(n.className?.toString().orEmpty()),id,rect.box(),labels,
                    tap=usable && n.isClickable && Info.ACTION_CLICK in actions, edit=edit,value=value,
                    forward=usable && Info.ACTION_SCROLL_FORWARD in actions,
                    backward=usable && Info.ACTION_SCROLL_BACKWARD in actions,
                    selected=n.isSelected,checked=if(n.isCheckable)n.isChecked else null,
                    unsafe=conflictingEffect || oversized || longText || !usable || raw.size!=labels.size || raw.any { !Policy.permittedLabel(it.trim()) } ||
                        (rawId.isNotBlank() && safeId.isEmpty()),
                    enabled=n.isEnabled,heading=n.isHeading,collection=collection,
                    row=item?.rowIndex?.takeIf{it in 0..9999 && item.rowSpan==1},
                    column=item?.columnIndex?.takeIf{it in 0..9999 && item.columnSpan==1},
                    visibleText=text.trim().takeIf { !edit && Policy.permittedLabel(it) },
                    description=n.contentDescription?.takeIf{it.length<=80}?.toString()?.trim()
                        ?.takeIf{!edit && Policy.permittedLabel(it)},guideOnlyName=guideOnly,
                    tabSemantic=tab,stripItemCount=info?.let { Policy.stripSize(it.rowCount,it.columnCount) },
                    itemSelected=item?.isSelected,
                    expands=Info.ACTION_EXPAND in actions,collapses=Info.ACTION_COLLAPSE in actions,
                    appOwnedId=id.isNotEmpty() && fullId.startsWith("$pkg:id/"),
                    clippedAtWindow=clippedAtWindow,
                    indirectAction=n.isLongClickable || n.isContextClickable ||
                        n.actionList.any { a -> a.id==Info.ACTION_LONG_CLICK ||
                            a.id==Info.AccessibilityAction.ACTION_CONTEXT_CLICK.id ||
                            (a.id ushr 24)==0x7f },
                    foreignResource=fullId.contains(':') && !fullId.startsWith("$pkg:id/") && !fullId.startsWith("android:id/"),
                    announcesLoading=klass=="android.widget.ProgressBar" &&
                        (Policy.loadingAnnouncement(n.stateDescription) || raw.any(Policy::loadingAnnouncement))))
                refs.add(n)
            }
            return true
        }
        val editorAdmission:((Info)->Boolean)?=if(guideActive==null)null else { n->
            !n.isEditable || AgentSafeTraversal.publicEditor(n.viewIdResourceName.orEmpty().substringAfterLast('/'),n.hintText)
        }
        if(!AgentSafeTraversal.scanWithAdmission(root,::valid,::gate,{it.childCount},{n,i->n.getChild(i,0)},{n->
            val rect=Rect().also(n::getBoundsInScreen)
            if(rect.intersect(frame)){
                nodes.add(Policy.Node("r","android.app.Dialog","",rect.box()));refs.add(n)
            }
        },editorAdmission,::project))return null
        val end=source() ?: return null
        val endFrame=Rect()
        end.window?.getBoundsInScreen(endFrame)
        if(end.windowId!=root.windowId || end.packageName?.toString()!=pkg || endFrame!=frame ||
            context()!=windowContext || !valid()) return null
        val page=Policy.Page(pkg,root.windowId,frame.box(),nodes,SystemClock.elapsedRealtime(),windowContext)
        action?.invoke(page,refs)
        return page
    }

    /** Android's virtual IDs may be recycled by lists. A successful refresh() by
     * itself isn't identity proof. Compare stable metadata, bounds, actual native
     * affordances, parent and descendant-label witnesses before final authorization.
     * No pixels, inferred coordinates, or retained node handles are action inputs. */
    @Suppress("DEPRECATION")
    private fun rebind(page:Policy.Page,refs:List<Info>,owner:Int,verb:String):Info? {
        val witnesses=page.dispatchWitnesses(owner,verb) ?: return null
        val started=SystemClock.elapsedRealtime()
        fun live()=SystemClock.elapsedRealtime()-started in 0..220
        val pairs=ArrayList<Pair<Int,Info>>(witnesses.size)
        for(i in witnesses){
            if(!live())return null
            val old=refs.getOrNull(i) ?: return null
            val n=Info.obtain(old)
            if(!n.refresh() || n!=old || !n.isVisibleToUser || n.windowId!=page.window ||
                n.packageName?.toString()!=page.pkg || n.isPassword ||
                (Build.VERSION.SDK_INT>=34 && n.isAccessibilityDataSensitive) ||
                WindowInput.privateVariation(n.inputType))return null
            val full=n.viewIdResourceName.orEmpty()
            val klass=n.className?.toString().orEmpty()
            if(WindowInput.privateIdentifier(full.substringAfterLast('/')) || Policy.sensitive(full) ||
                AgentSafeTraversal.hostedWebClass(klass) || Policy.opaqueSurface(klass,full) ||
                full!=old.viewIdResourceName.orEmpty() || klass!=old.className?.toString().orEmpty() ||
                n.inputType!=old.inputType || n.isEnabled!=old.isEnabled || n.isEditable!=old.isEditable ||
                n.isClickable!=old.isClickable || n.isCheckable!=old.isCheckable ||
                n.isChecked!=old.isChecked || n.isSelected!=old.isSelected || n.isHeading!=old.isHeading ||
                n.isScrollable!=old.isScrollable || n.isLongClickable!=old.isLongClickable ||
                n.isContextClickable!=old.isContextClickable || n.childCount!=old.childCount ||
                n.actionList.map{it.id}!=old.actionList.map{it.id} ||
                Rect().also(n::getBoundsInScreen)!=Rect().also(old::getBoundsInScreen))return null
            if(n.isEditable && (i!=owner || verb!="type" ||
                !AgentSafeTraversal.publicEditor(full.substringAfterLast('/'),n.hintText)))return null
            pairs+=i to n
        }
        // Metadata preflight above must succeed for every witness before examining
        // any of the already-authorized public captions. Never copy an editor value:
        // only an independently verified empty search box can receive this edit.
        fun same(a:CharSequence?,b:CharSequence?):Boolean =
            (a?.length ?: 0)<=80 && (b?.length ?: 0)<=80 &&
                a?.toString().orEmpty()==b?.toString().orEmpty()
        for((i,n) in pairs){
            if(!live())return null
            val old=refs[i]
            val effects=n.actionList.filter{it.id==Info.ACTION_CLICK}
            val prior=old.actionList.filter{it.id==Info.ACTION_CLICK}
            if(effects.size>1 || prior.size!=effects.size ||
                effects.indices.any{!same(effects[it].label,prior[it].label)} ||
                !same(n.hintText,old.hintText) || !same(n.contentDescription,old.contentDescription) ||
                (if(n.isEditable) !(n.isShowingHintText || n.text.isNullOrEmpty()) else !same(n.text,old.text)))
                return null
            val parentPath=page.nodes[i].path.substringBeforeLast('/',"")
            val expected=pairs.firstOrNull{page.nodes[it.first].path==parentPath}
            if(expected!=null && n.getParent(0)!=expected.second)return null
        }
        return pairs.singleOrNull{it.first==owner}?.second?.takeIf{live()}
    }

    fun perform(source:()->Info?,before:Policy.Page,index:Int,step:AgentStep,
                context:()->Policy.WindowContext?={Policy.WindowContext()},strictResourceOwner:Boolean=false,stillValid:()->Boolean):Boolean {
        var accepted=false
        scan(source,before.pkg,context,strictResourceOwner=strictResourceOwner){raw,refs->
            val fresh=before.iconCaption?.let{ Policy.navigationIcon(raw,it) } ?: raw
            if(Policy.authorized(before,fresh,index,step.verb,step.text) &&
                fresh.resolveLabel(step.verb,step.label)==index){
                val target=fresh.targets[index]
                val node=try{rebind(raw,refs,target.index,step.verb)}catch(_:SecurityException){null}
                    catch(_:IllegalStateException){null} ?: return@scan
                val root=source() ?: return@scan
                if(root.packageName?.toString()!=raw.pkg || root.windowId!=raw.window ||
                    Rect().also{root.window?.getBoundsInScreen(it)}.box()!=raw.frame ||
                    context()!=raw.context || SystemClock.elapsedRealtime()-raw.time !in 0..350 || !stillValid())return@scan
                accepted=when(step.verb){
                    "tap" -> node.performAction(Info.ACTION_CLICK)
                    "forward" -> node.performAction(Info.ACTION_SCROLL_FORWARD)
                    "backward" -> node.performAction(Info.ACTION_SCROLL_BACKWARD)
                    "type" -> node.performAction(Info.ACTION_SET_TEXT,Bundle().apply {
                        putCharSequence(Info.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,step.text)
                    })
                    else -> false
                }
            }
        }
        return accepted
    }
}
