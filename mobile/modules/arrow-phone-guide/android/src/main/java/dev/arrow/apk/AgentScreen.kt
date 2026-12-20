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

    fun scan(service:AccessibilityService,pkg:String)=scan({focused(service,pkg)},pkg)
    fun scan(source:()->Info?,pkg:String,action:((Policy.Page,List<Info>)->Unit)?=null):Policy.Page? {
        if(!Policy.allowedPackage(pkg))return null
        val started=SystemClock.elapsedRealtime()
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
            val id=n.viewIdResourceName.orEmpty().substringAfterLast('/').take(100)
            val hints=listOfNotNull(n.hintText,n.contentDescription).map { it.take(128).toString() }
            val meta=hints+id
            if(meta.any(Policy::sensitive))return false
            val edit=n.isEditable
            if(edit && !Policy.searchField(meta))return false
            if(n.isVisibleToUser && rect.intersect(frame)){
                val text=n.text?.take(128)?.toString().orEmpty()
                if(Policy.sensitive(text))return false
                val raw=if(edit)listOf("Search") else (hints+text).filter { it.isNotBlank() }
                val labels=raw.mapNotNull(Policy::clean)
                val actions=n.actionList.map{it.id}
                val usable=n.isEnabled && rect.width()>1 && rect.height()>1
                val value=if(edit && Info.ACTION_SET_TEXT in actions) {
                    if(n.isShowingHintText || text.isEmpty())"" else Policy.clean(text)
                } else null
                nodes.add(Policy.Node(path,n.className.toString(),id,rect.box(),labels,
                    tap=usable && n.isClickable && Info.ACTION_CLICK in actions, edit=edit,value=value,
                    forward=usable && Info.ACTION_SCROLL_FORWARD in actions,
                    backward=usable && Info.ACTION_SCROLL_BACKWARD in actions,
                    selected=n.isSelected,checked=if(n.isCheckable)n.isChecked else null,
                    unsafe=!usable || raw.size!=labels.size || raw.any { !Policy.permittedLabel(it.trim()) } ||
                        (id.isNotBlank() && !Policy.permittedLabel(id))))
                refs.add(n)
            }
            if(n.childCount>220)return false
            for(i in 0 until n.childCount){
                val child=n.getChild(i,0) ?: return false
                if(!visit(child,"$path/$i",depth+1))return false
            }
            return true
        }
        if(!visit(root,"r",0) || source()?.windowId!=root.windowId)return null
        val page=Policy.Page(pkg,root.windowId,frame.box(),nodes,SystemClock.elapsedRealtime())
        action?.invoke(page,refs)
        return page
    }

    fun perform(source:()->Info?,before:Policy.Page,index:Int,step:AgentStep,stillValid:()->Boolean):Boolean {
        var accepted=false
        scan(source,before.pkg){fresh,refs->
            if(Policy.authorized(before,fresh,index,step.verb,step.text) && stillValid()){
                val target=fresh.targets[index]
                if(!step.matches(target.label,target.verbs))return@scan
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
