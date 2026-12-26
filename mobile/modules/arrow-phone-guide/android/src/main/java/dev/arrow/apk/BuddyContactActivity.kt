package dev.arrow.apk

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputFilter
import android.view.WindowManager
import android.widget.*

/** Private foreground bridge for a just-reviewed Buddy speech turn. The launch Intent carries
 * only an unguessable one-use correlation ID, never a contact hint, draft or phone number. Process death, Stop and expiry discard it. */
class BuddyContactActivity:Activity(){
    companion object{
        private val main by lazy{Handler(Looper.getMainLooper())}
        private val ticket=ContactVoiceTicket()
        private val clear:Runnable=Runnable{ticket.clear();ArrowIslandSessions.removeStopListener(stop)}
        private val stop:Runnable by lazy{Runnable{main.removeCallbacks(clear);clear.run()}}
        private fun unlocked(c:Context)=c.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked==false
        @JvmStatic @JvmName("open")
        internal fun open(c:Context,goal:DeviceAppMatch.ContactGoal):Boolean{
            if(Looper.myLooper()!=Looper.getMainLooper() || !WakeService.buddyActive() || !unlocked(c))return false
            // No receiver, cross-process IPC or exported entry point.
            val nonce=java.util.UUID.randomUUID().toString()
            if(!ticket.offer(goal,ArrowIslandSessions.stopEpoch(),SystemClock.elapsedRealtime(),nonce))return false
            main.removeCallbacks(clear)
            ArrowIslandSessions.addStopListener(stop);main.postDelayed(clear,8000)
            return try{
                c.startActivity(Intent(c,BuddyContactActivity::class.java).putExtra("review_id",nonce).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
                true
            }catch(_:RuntimeException){stop.run();false}
        }
        private fun consume(nonce:String?,epoch:Long):DeviceAppMatch.ContactGoal?{
            val goal=ticket.take(nonce,epoch,SystemClock.elapsedRealtime()) ?: return null
            stop.run()
            return goal
        }
    }
    private var epoch= -1L
    private var until=0L
    private var body:EditText?=null
    private var form:LinearLayout?=null
    private var busy=false
    private var ended=false
    private val erase=Runnable{end()}
    private fun current()=!ended && !isFinishing && !isDestroyed && unlocked(this) &&
        WakeService.buddyActive() && ArrowIslandSessions.stopEpoch()==epoch && SystemClock.elapsedRealtime()<until

    override fun onCreate(saved:Bundle?){
        super.onCreate(saved)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val currentEpoch=ArrowIslandSessions.stopEpoch()
        if(saved!=null || !unlocked(this) || !WakeService.buddyActive()){finish();return}
        val goal=consume(intent?.getStringExtra("review_id"),currentEpoch) ?: run{finish();return}
        epoch=currentEpoch;until=SystemClock.elapsedRealtime()+90_000
        ArrowIslandSessions.addStopListener(erase);main.postDelayed(erase,90_000)
        val mode=when(goal.mode){"dial"->"Dialer";"sms"->"SMS";"whatsapp"->"WhatsApp";else->{end();return}}
        val layout=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(32,32,32,32);isSaveEnabled=false}
        form=layout
        fun info(text:String)=layout.addView(TextView(this).apply{this.text=text;textSize=18f;isSaveEnabled=false})
        info("$mode · private review")
        info("You said: "+goal.hint+". Choose the intended number in Android’s picker. Arrow does not look up this name.")
        if(goal.mode!="dial"){
            info("Review or edit your draft:")
            body=EditText(this).apply{
                isSaveEnabled=false
                importantForAutofill=android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
                filters=arrayOf(InputFilter.LengthFilter(160))
                inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                imeOptions=android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                setText(goal.body)
            }
            layout.addView(body)
        }
        info("Nothing is sent or called by Arrow.")
        layout.addView(Button(this).apply{
            text="Review a phone contact";filterTouchesWhenObscured=true
            setOnClickListener{
                if(!current()||busy||!hasWindowFocus())return@setOnClickListener
                val text=body?.text?.toString().orEmpty()
                if(goal.mode!="dial" && !DeviceAppMatch.draft(text)){body?.error="Enter a non-sensitive draft";return@setOnClickListener}
                busy=true;isEnabled=false
                DeviceIntentReview.reviewContact(this@BuddyContactActivity,goal.mode,text,goal.hint){status->
                    if(!ended && !isDestroyed){
                        // Fixed local status only. Never claim recipient delivery or call progress.
                        val label=when(status){DeviceStatus.EXECUTED_UNVERIFIED.name->"Android accepted the handoff. Check the recipient in the other app."
                            DeviceStatus.CANCELLED.name->"Review cancelled";else->"No verified handoff was available."}
                        Toast.makeText(this@BuddyContactActivity,label,Toast.LENGTH_SHORT).show()
                    }
                    end()
                }
            }
        })
        layout.addView(Button(this).apply{text="Discard";filterTouchesWhenObscured=true;setOnClickListener{end()}})
        setContentView(ScrollView(this).apply{isSaveEnabled=false;addView(layout)})
    }
    @Deprecated("Platform callback for the one user-selected phone row")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        if(current())DeviceIntentReview.onActivityResult(this,requestCode,resultCode,data) else end()
    }
    override fun onStop(){super.onStop();if(!ended && !DeviceIntentReview.pickingFor(this))end()}
    override fun onSaveInstanceState(outState:Bundle){super.onSaveInstanceState(outState);outState.clear()}
    private fun end(){
        if(ended)return
        ended=true;main.removeCallbacks(erase);ArrowIslandSessions.removeStopListener(erase)
        DeviceIntentReview.cancelFor(this)
        body?.setText("");body=null;form?.removeAllViews();form=null
        if(!isFinishing&&!isDestroyed)finish()
    }
    override fun onDestroy(){end();super.onDestroy()}
}
