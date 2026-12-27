package dev.arrow.apk

import android.app.Activity
import android.app.AlertDialog
import android.content.*
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.view.*
import android.widget.*
import dev.arrow.phone.DocumentReader
import kotlin.concurrent.thread

class AgentScanActivity:Activity(){
    private val main=Handler(Looper.getMainLooper())
    private val epoch=ArrowIslandSessions.stopEpoch()
    private val stop=Runnable{main.post{cancelWork(); finish()}}
    private var camera:Uri?=null
    private var picking=0
    @Volatile private var generation=0
    private var worker:Thread?=null
    private var request:PlanningHttp?=null
    private var voice:AgentTutorVoice?=null
    private lateinit var panel:LinearLayout
    private lateinit var status:TextView
    private lateinit var script:CheckBox
    private fun dp(size:Int)=(resources.displayMetrics.density*size).toInt()
    private fun label(value:String,size:Int=16)=TextView(this).apply{
        text=value
        textSize=size.toFloat()
        setTextColor(Color.rgb(32,32,54))
        setPadding(0,dp(10),0,dp(10))
        panel.addView(this)
    }
    private fun button(value:String,action:()->Unit)=Button(this).apply{
        text=value
        isAllCaps=false
        setOnClickListener{if(current(generation))action()}
        panel.addView(this,LinearLayout.LayoutParams(-1,-2))
    }
    private fun options(values:List<String>)=Spinner(this).apply{
        adapter=ArrayAdapter(this@AgentScanActivity,android.R.layout.simple_spinner_dropdown_item,values)
        panel.addView(this,LinearLayout.LayoutParams(-1,dp(52)))
    }
    private fun current(id:Int)=id==generation && epoch==ArrowIslandSessions.stopEpoch()
    private fun cancelWork(){
        generation++
        worker?.interrupt()
        worker=null
        request?.cancel()
        request=null
        voice?.close()
        voice=null
        AgentMediaProvider.discard(this,camera)
        camera=null
    }
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        if(state!=null || Build.VERSION.SDK_INT<28){finish();return}
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        ArrowIslandSessions.addStopListener(stop)
        panel=LinearLayout(this).apply{
            orientation=LinearLayout.VERTICAL
            setPadding(dp(20),dp(32),dp(20),dp(40))
            importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            if(Build.VERSION.SDK_INT>=29)importantForContentCapture=View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
        }
        setContentView(ScrollView(this).apply{
            setBackgroundColor(Color.rgb(247,247,255))
            addView(panel)
        })
        home()
    }
    private fun reset(){
        panel.removeAllViews()
        label("Scan & Explain",26)
    }
    private fun home(message:String="Read a photo or PDF on this phone. Review the text before sharing."){
        cancelWork()
        reset()
        status=label(message)
        script=CheckBox(this).apply{
            text="Hindi / Devanagari document"
            setTextColor(Color.BLACK)
            panel.addView(this)
        }
        button("Take a photo"){pick(true)}
        button("Choose image or PDF"){pick(false)}
        label("Up to 10 MB, 8 pages and 8,000 characters.",14)
        button("Close"){finish()}
    }
    private fun pick(photo:Boolean){
        if(picking!=0)return
        try{
            if(photo && checkSelfPermission(android.Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED &&
                packageManager.getPackageInfo(packageName,PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().contains(android.Manifest.permission.CAMERA)){
                requestPermissions(arrayOf(android.Manifest.permission.CAMERA),9)
                return
            }
            val intent=if(photo){
                camera=AgentMediaProvider.create(this,null)
                Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT,camera)
                    .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    .apply{clipData=ClipData.newRawUri("Scan",camera)}
            }else Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES,arrayOf("application/pdf","image/*"))
            picking=if(photo)1 else 2
            startActivityForResult(intent,picking)
        }catch(_:Exception){picking=0;home("Could not open the camera or file picker.")}
    }
    override fun onRequestPermissionsResult(code:Int,permissions:Array<out String>,results:IntArray){
        super.onRequestPermissionsResult(code,permissions,results)
        if(code==9 && current(generation)){
            if(results.firstOrNull()==PackageManager.PERMISSION_GRANTED)pick(true)
            else status.text="Camera permission denied. Choose a file instead."
        }
    }
    override fun onActivityResult(code:Int,result:Int,data:Intent?){
        super.onActivityResult(code,result,data)
        if(code!=picking || picking==0 || !current(generation))return
        picking=0
        val uri=if(code==1)camera else data?.data
        if(result!=RESULT_OK || uri==null){home();return}
        if(code==2 && (uri.scheme!="content" || uri.authority?.substringAfterLast('@')?.startsWith(packageName)!=false)){
            home("Choose a document from another file provider.")
            return
        }
        val hindi=script.isChecked
        val id=++generation
        reset()
        label("Reading on this phone…")
        button("Stop"){home()}
        worker=thread(name="Arrow local document"){
            val text=try{DocumentReader.read(applicationContext,uri,hindi){current(id)}}catch(_:Exception){null}
            main.post{
                if(current(id)){
                    cancelWork()
                    if(text==null)home("No readable text. Check file limits, script and OCR availability, or try a clearer photo.")
                    else review(text)
                }
            }
        }
    }
    private fun review(text:String,langHint:String=AgentDocument.suggestedLanguage(text),modeHint:String=AgentDocument.focuses.first()){
        reset()
        label("Check the text and remove private details. OCR can misread numbers.")
        val editor=EditText(this).apply{
            isSaveEnabled=false
            inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions=android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            setTextColor(Color.BLACK)
            setText(text)
            gravity=Gravity.TOP
            panel.addView(this,LinearLayout.LayoutParams(-1,dp(190)))
        }
        val language=options(AgentDocument.languages).apply{setSelection(AgentDocument.languages.indexOf(langHint))}
        val focus=options(AgentDocument.focuses).apply{setSelection(AgentDocument.focuses.indexOf(modeHint))}
        status=label("",14)
        button("Explain"){
            val selected=PhonePlanning.selection()
            val content=editor.text.toString().trim()
            if(content.length !in 1..AgentDocument.LIMIT){status.text="Review 1–8,000 characters.";return@button}
            if(selected==null){status.text="Connect ChatGPT or enable API navigation in Arrow first.";return@button}
            val lang=language.selectedItem.toString()
            val mode=focus.selectedItem.toString()
            val dialog=AlertDialog.Builder(this).setTitle("Send text to ${selected.recipient}?")
                .setMessage("${content.length} characters · ${selected.model}\n$mode · $lang\nOnly the reviewed text and explanation instructions will be sent. Charges may apply.")
                .setNegativeButton("Cancel",null).setPositiveButton("Send once"){_,_->
                    if(current(generation) && selected===PhonePlanning.selection() && editor.text.toString().trim()==content)
                        explain(selected,content,lang,mode)
                    else status.text="Review expired. Try again."
                }.create()
            dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            dialog.show()
        }
        button("Discard"){home()}
    }
    private fun explain(selected:PhonePlanning.NavigationSelection,text:String,language:String,focus:String){
        val id=++generation
        reset()
        label("Explaining…")
        button("Stop"){home()}
        val call=object:PlanningHttp(){
            override fun requestCurrent()=super.requestCurrent() && current(id) && PhonePlanning.selection()===selected
        }
        request=call
        worker=thread(name="Arrow document explanation"){
            val answer=try{PhonePlanning.explainDocument(selected,call,text,language,focus)}catch(_:Exception){null}
            main.post{
                if(!current(id))return@post
                cancelWork()
                if(answer==null || PhonePlanning.selection()!==selected){
                    review(text,language,focus)
                    status.text="Explanation unavailable. Check your connection or provider."
                }else{
                    reset()
                    label(answer.summary,19)
                    val hindi=language=="Hindi"
                    answer.amount?.let{label(if(hindi)"राशि" else "Amount",14);label(it,19)}
                    answer.due?.let{label(if(hindi)"अंतिम तारीख" else "Due date",14);label(it,19)}
                    answer.points.forEach{label("• $it")}
                    answer.next?.let{label(if(hindi)"अगला कदम" else "Suggested next step",14);label(it)}
                    status=label("AI can make mistakes. Check the original before acting.",14)
                    button("Read aloud"){
                        voice?.close()
                        val lease=generation
                        voice=AgentTutorVoice(main).also{it.speak(this,answer.spoken,if(language=="Hindi")"hi" else "en",
                            {current(lease)},{status.text="Offline voice unavailable."})}
                    }
                    button("Stop reading"){voice?.close()}
                    button("Review text"){cancelWork();review(text,language,focus)}
                    button("New scan"){home()}
                    button("Close"){finish()}
                }
            }
        }
    }
    override fun onStop(){
        if(picking==0){cancelWork();finish()}
        super.onStop()
    }
    override fun onDestroy(){
        ArrowIslandSessions.removeStopListener(stop)
        cancelWork()
        super.onDestroy()
    }
}
