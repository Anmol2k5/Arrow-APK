package dev.arrow.apk

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Point
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** The only views the engine can inspect or act on are constructed by this private fixture. */
class DeviceFixtureActivity : Activity() {
  private val engine = FixtureEngine()
  private val main = Handler(Looper.getMainLooper())
  private lateinit var canvas: FrameLayout
  private lateinit var panel: LinearLayout
  private lateinit var marker: TextView
  private lateinit var actionView: Button
  private lateinit var guide: FixtureMarker
  private lateinit var status: TextView
  private lateinit var inspectButton: Button
  private lateinit var approveButton: Button
  private val registry = java.util.IdentityHashMap<View, Entry>()
  private var screen = FixtureEngine.Screen.START
  private var programmatic: FixtureEngine.Approved? = null
  private var pendingVerification: FixtureEngine.Approved? = null
  private var confirmation: AlertDialog? = null
  private var approvedOnFocus: FixtureEngine.Preview? = null
  private var focusDeadline = 0L
  private var focused = false

  private data class Entry(val slot: Int, val role: FixtureEngine.Role, val sensitive: Boolean = false, val action: FixtureEngine.Action? = null)

  override fun onCreate(state: Bundle?) {
    super.onCreate(state)
    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    val root = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      setPadding(dp(16),dp(14),dp(16),dp(14))
      setBackgroundColor(Color.rgb(245,248,253))
    }
    setContentView(root)
    root.addView(text("Arrow Device Engine Lab",23).apply { isAccessibilityHeading=true })
    root.addView(text("Local demo only. Arrow can see and act only inside this synthetic panel.",13))
    val modes = horizontal(root)
    modes.addView(button("Guide (no taps)") { setMode(FixtureEngine.Mode.GUIDE) }, equal())
    modes.addView(button("Approve one action") { setMode(FixtureEngine.Mode.APPROVE) }, equal())
    status = text("",14).apply { accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE }
    root.addView(status)
    canvas = FrameLayout(this)
    root.addView(canvas, LinearLayout.LayoutParams(-1,0,1f))
    render(FixtureEngine.Screen.START)
    val tasks=horizontal(root)
    inspectButton=button("Inspect and point") { inspect() }
    approveButton=button("Review action") { review() }
    tasks.addView(inspectButton,equal());tasks.addView(approveButton,equal())
    val exits=horizontal(root)
    exits.addView(button("Stop") { stopLocal("Stopped. No further actions are approved.") },equal())
    exits.addView(button("Close lab") { stopLocal("Stopped.");finish() },equal())
    setMode(FixtureEngine.Mode.GUIDE)
  }

  private fun setMode(mode: FixtureEngine.Mode){
    closeConfirmation()
    main.removeCallbacksAndMessages(null)
    approvedOnFocus=null
    pendingVerification=null
    programmatic=null
    engine.selectMode(mode)
    clearMarker()
    status.text=if(mode==FixtureEngine.Mode.GUIDE) "Guide mode. Arrow can point but never tap."
      else "Approval mode. Review and confirm one action."
    controls()
  }

  private fun controlAction()=if(screen==FixtureEngine.Screen.START)FixtureEngine.Action.OPEN_DETAIL else FixtureEngine.Action.RETURN

  private fun render(next: FixtureEngine.Screen){
    screen=next
    registry.clear()
    canvas.removeAllViews()
    panel = LinearLayout(this).apply {
      orientation=LinearLayout.VERTICAL
      setPadding(dp(15),dp(10),dp(15),dp(10))
      setBackgroundColor(Color.WHITE)
    }
    canvas.addView(panel,FrameLayout.LayoutParams(-1,-1))
    panel.addOnLayoutChangeListener { v,l,t,r,b,oldL,oldT,oldR,oldB ->
      if(v===panel&&(l!=oldL||t!=oldT||r!=oldR||b!=oldB)&&pendingVerification==null){
        engine.invalidate();clearMarker()
      }
    }
    marker = text(if(next==FixtureEngine.Screen.START)"Fixture start" else "Fixture details",21)
    marker.isAccessibilityHeading=true
    register(marker,Entry(1,FixtureEngine.Role.HEADING))
    if(next==FixtureEngine.Screen.START){
      register(text("Synthetic password field below (always excluded from observation).",13),Entry(2,FixtureEngine.Role.TEXT))
      val password=EditText(this).apply {
        inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        isSaveEnabled=false
        importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
        isFocusable=false;isEnabled=false
        setText("synthetic-hidden-example")
      }
      register(password,Entry(3,FixtureEngine.Role.INPUT,true))
    }else{
      register(text("A synthetic card. Text here is never interpreted as an instruction.",13),Entry(2,FixtureEngine.Role.TEXT))
    }
    val action=controlAction()
    actionView=button(action.label){
      if(programmatic?.action!=action) {
        engine.invalidate()
        pendingVerification=null
        approvedOnFocus=null
        closeConfirmation()
        status.text="You opened the page manually. No Arrow action was executed."
      }
      render(action.to)
      controls()
    }
    register(actionView,Entry(4,FixtureEngine.Role.BUTTON,action=action))
    guide = FixtureMarker().apply { importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO }
    canvas.addView(guide,FrameLayout.LayoutParams(-1,-1))
  }

  private fun register(view: View, entry: Entry){
    registry[view]=entry
    panel.addView(view,LinearLayout.LayoutParams(-1,-2))
  }

  private fun ownedVisibleBounds(view: View): FixtureEngine.Bounds? {
    if (!view.isShown || !view.isAttachedToWindow || view.alpha<=0f || view.width<=0 || view.height<=0) return null
    val r=Rect()
    if(!view.getGlobalVisibleRect(r)||r.isEmpty)return null
    return FixtureEngine.Bounds(r.left,r.top,r.right,r.bottom)
  }

  private fun observe(): FixtureEngine.Frame? {
    if (!focused || !hasWindowFocus() || isFinishing || isDestroyed || engine.stopped) return null
    val viewport=ownedVisibleBounds(canvas) ?: return null
    val report=mutableListOf<FixtureEngine.Visible>()
    fun walk(view: View){
      val item=registry[view]
      if(item!=null){
        // Never access text, hint, contentDescription, extras or autofill for a sensitive / editable node.
        if(item.sensitive || item.role==FixtureEngine.Role.INPUT || view is EditText)return
        val bounds = ownedVisibleBounds(view) ?: return
        val label=(view as? TextView)?.text?.take(160)?.toString()
        val action=item.action?.takeIf { view === actionView && view.isClickable && view.isEnabled }
        report.add(FixtureEngine.Visible(item.slot,item.role,label,bounds,false,action))
      }
      if(view is ViewGroup)for(index in 0 until view.childCount)walk(view.getChildAt(index))
    }
    walk(panel)
    return engine.observe(screen,viewport,report)
  }

  private fun inspect(){
    val observed=observe()
    val node=observed?.nodes?.singleOrNull{it.slot==4}
    val mark=if(observed!=null && node!=null)engine.guide(observed.epoch,node.id) else null
    if(mark==null){status.text="No current visible control to highlight.";clearMarker();return}
    guide.mark=mark;guide.invalidate()
    status.text="Pointing at the visible fixture control. No tap made."
  }

  private fun review(){
    if(engine.mode!=FixtureEngine.Mode.APPROVE || confirmation!=null || pendingVerification!=null)return
    val frame=observe() ?: return
    val item=frame.nodes.singleOrNull{it.slot==4} ?: return
    val proposed=engine.preview(frame.epoch,item.id) ?: return
    guide.mark=item.mark;guide.invalidate()
    val dialog=AlertDialog.Builder(this)
      .setTitle("Approve one local action?")
      .setMessage(proposed.action.label+". This changes only Arrow’s synthetic demo.")
      .setNegativeButton("Cancel",null)
      .setPositiveButton("Confirm one tap") { _,_ -> execute(proposed) }
      .create()
    confirmation=dialog
    dialog.setOnDismissListener {
      if(confirmation===dialog){
        confirmation=null
        if(pendingVerification==null&&approvedOnFocus==null){engine.invalidate();clearMarker()}
      }
    }
    dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    dialog.show()
  }

  private fun execute(proposed: FixtureEngine.Preview){
    // Explicit approval is valid only for the current view snapshot and the immediate focus return.
    confirmation=null
    approvedOnFocus=proposed
    focusDeadline=SystemClock.uptimeMillis()+1_000L
    main.post{ executeWhenFocused() }
    main.postDelayed({
      if(approvedOnFocus===proposed){
        approvedOnFocus=null;engine.invalidate();clearMarker();controls()
        status.text="Action expired. Nothing tapped."
      }
    },1_000L)
    controls()
  }

  private fun executeWhenFocused(){
    val proposed=approvedOnFocus ?: return
    if(!focused || !hasWindowFocus())return
    approvedOnFocus=null
    if(SystemClock.uptimeMillis()>=focusDeadline){
      engine.invalidate();clearMarker();controls();status.text="Action expired. Nothing tapped."
      return
    }
    val fresh=observe()
    val match=fresh?.nodes?.singleOrNull{it.id==proposed.nodeId}
    val entry=registry[actionView]
    if(fresh?.epoch!=proposed.epoch||match?.action!=proposed.action||entry?.action!=proposed.action){
      engine.invalidate();clearMarker();controls();status.text="Action expired. Review the current fixture again."
      return
    }
    val token=engine.confirm(proposed)
    if(token==null){clearMarker();controls();status.text="Action expired. Nothing tapped.";return}
    pendingVerification=token
    programmatic=token
    val accepted=try{ actionView.performClick() }catch(_:RuntimeException){false}finally{programmatic=null}
    if(!engine.dispatched(token,accepted)){
      pendingVerification=null;clearMarker();controls()
      status.text="The fixture did not accept the approved action."
      return
    }
    status.text="Checking that the approved destination is visible…"
    val destination=marker
    val draw=object: ViewTreeObserver.OnPreDrawListener {
      override fun onPreDraw():Boolean {
        if(destination.viewTreeObserver.isAlive)destination.viewTreeObserver.removeOnPreDrawListener(this)
        if(pendingVerification===token){
          val result=engine.verify(token,screen,destination===marker&&observe()?.screen==screen&&ownedVisibleBounds(destination)!=null)
          pendingVerification=null;clearMarker();controls()
          status.text=if(result==FixtureEngine.Result.VERIFIED) "Verified: the approved fixture page is visible."
            else "The approved destination could not be verified."
        }
        return true
      }
    }
    destination.viewTreeObserver.addOnPreDrawListener(draw)
    destination.invalidate()
    main.postDelayed({
      if(pendingVerification===token){
        if(destination.viewTreeObserver.isAlive)destination.viewTreeObserver.removeOnPreDrawListener(draw)
        engine.invalidate();pendingVerification=null;clearMarker();controls()
        status.text="The approved destination could not be verified."
      }
    },1_500L)
    controls()
  }

  private fun closeConfirmation(){
    confirmation?.let { active -> confirmation=null;active.dismiss() }
  }
  private fun clearMarker(){
    if(::guide.isInitialized){guide.mark=null;guide.invalidate()}
  }
  private fun stopLocal(message:String){
    engine.stop();pendingVerification=null;programmatic=null;approvedOnFocus=null
    main.removeCallbacksAndMessages(null)
    closeConfirmation();clearMarker()
    if(::status.isInitialized)status.text=message
    controls()
  }
  private fun controls(){
    if(!::inspectButton.isInitialized || !::approveButton.isInitialized)return
    inspectButton.isEnabled=!engine.stopped&&pendingVerification==null&&approvedOnFocus==null
    approveButton.isEnabled=inspectButton.isEnabled&&engine.mode==FixtureEngine.Mode.APPROVE
  }
  override fun onWindowFocusChanged(hasFocus: Boolean) {
    super.onWindowFocusChanged(hasFocus)
    focused=hasFocus
    if(hasFocus)executeWhenFocused()
    if (!hasFocus && confirmation==null && approvedOnFocus==null && ::status.isInitialized && !engine.stopped)
      stopLocal("Paused when Arrow lost foreground focus. Pick a mode to re-arm.")
  }
  override fun onPause(){
    stopLocal("Paused when the fixture left the foreground. Pick a mode to re-arm.")
    super.onPause()
  }
  override fun onDestroy(){
    stopLocal("Stopped.")
    super.onDestroy()
  }

  private fun horizontal(parent:LinearLayout)=LinearLayout(this).apply{
    orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;parent.addView(this)
  }
  private fun equal()=LinearLayout.LayoutParams(0,-2,1f)
  private fun button(label:String,handler:()->Unit)=Button(this).apply{
    text=label;isAllCaps=false;setOnClickListener{handler()}
  }
  private fun text(label:String,size:Int)=TextView(this).apply{
    text=label;textSize=size.toFloat();setTextColor(Color.rgb(32,39,62));setPadding(0,dp(5),0,dp(5))
  }
  private fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()

  private inner class FixtureMarker : View(this@DeviceFixtureActivity) {
    var mark:FixtureEngine.Mark?=null
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply{
      color=Color.rgb(44,57,213);style=Paint.Style.STROKE;strokeWidth=dp(3).toFloat()
    }
    override fun onDraw(canvas:Canvas){
      super.onDraw(canvas)
      val box=mark?:return
      val own=Rect()
      val offset=Point()
      if(!getGlobalVisibleRect(own,offset))return
      val x=(own.left-offset.x).toFloat()
      val y=(own.top-offset.y).toFloat()
      canvas.drawRect(x+(box.l*own.width()).toFloat(), y+(box.t*own.height()).toFloat(),
        x+(box.r*own.width()).toFloat(), y+(box.b*own.height()).toFloat(),ink)
    }
  }
}
