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
        return Policy.WindowContext(applications.any{it.id!=selected.id},keyboard)
    }

    fun scan(service:AccessibilityService,pkg:String)=scan({focused(service,pkg)},pkg,{windowContext(service,pkg)})
    fun scan(source:()->Info?,pkg:String,context:()->Policy.WindowContext?={Policy.WindowContext()},
             guideActive:(()->Boolean)?=null, action:((Policy.Page,List<Info>)->Unit)?=null):Policy.Page? {
        if(!Policy.allowedPackage(pkg))return null
        val started=SystemClock.elapsedRealtime()
        val windowContext=context() ?: return null
        val root=source() ?: return null
        if(root.packageName?.toString()!=pkg)return null
        val frame=Rect()
        root.window?.getBoundsInScreen(frame)
        if(frame.isEmpty)return null
        val nodes=mutableListOf<Policy.Node>()
        val refs=mutableListOf<Info>()
        var seen=0
        fun visit(n:Info,path:String,depth:Int):Boolean {
            if(++seen>220 || depth>22 || SystemClock.elapsedRealtime()-started>450)return false
            if(n.windowId!=root.windowId || n.packageName?.toString()!=pkg || n.isPassword ||
                (Build.VERSION.SDK_INT>=34 && n.isAccessibilityDataSensitive))return false
            val rect=Rect().also(n::getBoundsInScreen)
            val rawId=n.viewIdResourceName.orEmpty().substringAfterLast('/')
            // Do not truncate a private/oversized description into a seemingly safe label.
            if(guideActive!=null){
                if(!guideActive())return false
                // A search input can be located by metadata, never by its contents.
                if(isGuideField(n.className?.toString(),rawId,n.inputType) &&
                    !(n.isEditable && Policy.searchField(listOf(rawId,n.hintText?.toString().orEmpty()))))return false
            }
            val sourceHints=listOfNotNull(n.hintText,n.contentDescription)
            val oversized=rawId.length>80 || sourceHints.any{it.length>80}
            val id=Policy.resourceId(rawId).orEmpty()
            val hints=sourceHints.filter{it.length<=80}.map(CharSequence::toString)
            val meta=hints+rawId
            if(meta.any(Policy::sensitive))return false
            val edit=n.isEditable
            if(edit && !Policy.searchField(meta))return false
            if(n.isVisibleToUser && rect.intersect(frame)){
                val sourceText=if(guideActive!=null && edit)null else n.text
                val longText=sourceText!=null && sourceText.length>80
                val text=sourceText?.takeUnless{longText}?.toString().orEmpty()
                if(Policy.sensitive(text))return false
                val raw=if(edit)listOf("Search") else (hints+text).filter { it.isNotBlank() }
                val labels=raw.mapNotNull(Policy::clean)
                val actions=n.actionList.map{it.id}
                val usable=n.isEnabled && rect.width()>1 && rect.height()>1
                val value=if(edit && !longText && Info.ACTION_SET_TEXT in actions) {
                    if(n.isShowingHintText || text.isEmpty())"" else text.takeIf(Policy::permittedQuery)
                } else null
                val item=n.collectionItemInfo
                val collection=n.collectionInfo?.let { Policy.axis(it.rowCount,it.columnCount) } ?: Policy.CollectionAxis.NONE
                nodes.add(Policy.Node(path,Policy.className(n.className?.toString().orEmpty()),id,rect.box(),labels,
                    tap=usable && n.isClickable && Info.ACTION_CLICK in actions, edit=edit,value=value,
                    forward=usable && Info.ACTION_SCROLL_FORWARD in actions,
                    backward=usable && Info.ACTION_SCROLL_BACKWARD in actions,
                    selected=n.isSelected,checked=if(n.isCheckable)n.isChecked else null,
                    unsafe=oversized || longText || !usable || raw.size!=labels.size || raw.any { !Policy.permittedLabel(it.trim()) } ||
                        (rawId.isNotBlank() && id.isEmpty()),
                    enabled=n.isEnabled,heading=n.isHeading,collection=collection,
                    row=item?.rowIndex?.takeIf{it in 0..9999 && item.rowSpan==1},
                    column=item?.columnIndex?.takeIf{it in 0..9999 && item.columnSpan==1},
                    visibleText=text.trim().takeIf { !edit && Policy.permittedLabel(it) },
                    description=n.contentDescription?.takeIf{it.length<=80}?.toString()?.trim()
                        ?.takeIf{!edit && Policy.permittedLabel(it)}))
                refs.add(n)
            }
            if(n.childCount>220)return false
            for(i in 0 until n.childCount){
                val child=n.getChild(i,0) ?: return false
                if(!visit(child,"$path/$i",depth+1))return false
            }
            return true
        }
        if(!visit(root,"r",0))return null
        val end=source() ?: return null
        val endFrame=Rect()
        end.window?.getBoundsInScreen(endFrame)
        if(end.windowId!=root.windowId || end.packageName?.toString()!=pkg || endFrame!=frame ||
            context()!=windowContext || SystemClock.elapsedRealtime()-started>450) return null
        val page=Policy.Page(pkg,root.windowId,frame.box(),nodes,SystemClock.elapsedRealtime(),windowContext)
        action?.invoke(page,refs)
        return page
    }

    fun perform(source:()->Info?,before:Policy.Page,index:Int,step:AgentStep,
                context:()->Policy.WindowContext?={Policy.WindowContext()},stillValid:()->Boolean):Boolean {
        var accepted=false
        scan(source,before.pkg,context){fresh,refs->
            if(Policy.authorized(before,fresh,index,step.verb,step.text) &&
                fresh.resolveLabel(step.verb,step.label)==index && stillValid()){
                val target=fresh.targets[index]
                val node=refs[target.index]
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
