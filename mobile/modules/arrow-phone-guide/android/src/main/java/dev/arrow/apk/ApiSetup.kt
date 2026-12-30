package dev.arrow.apk

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.*
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

/** One opt-in encrypted profile. The destination and key are sealed together.
 * The React bridge can request this dialog but cannot read or submit a key. */
internal object ApiSetup {
    private const val alias="dev.arrow.navigation.api.v1"
    private fun file(c:Context)=File(c.noBackupFilesDir,"phone-api-v1.bin")
    private fun store()=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
    private fun key(create:Boolean):SecretKey {
        (store().getKey(alias,null) as? SecretKey)?.let{return it}
        check(create)
        return KeyGenerator.getInstance("AES","AndroidKeyStore").apply{
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    private fun save(c:Context,profile:JSONObject){
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key(true))
        check(cipher.iv.size==12)
        val bytes=cipher.iv+cipher.doFinal(profile.toString().toByteArray())
        val tmp=File.createTempFile("api",".tmp",c.noBackupFilesDir)
        try{tmp.writeBytes(bytes);check(tmp.renameTo(file(c)))}finally{tmp.delete()}
    }
    private fun load(c:Context):AgentApi {
        val f=file(c)
        require(f.length() in 29..4096)
        val b=f.readBytes()
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(false),GCMParameterSpec(128,b.copyOfRange(0,12)))
        val data=JSONObject(String(cipher.doFinal(b,12,b.size-12),Charsets.UTF_8))
        return AgentApi(data.getString("provider"),data.getString("model"),data.getString("key"),data.getString("origin"),data.optString("recovery",""),data.optInt("requestLimit",24))
    }
    fun show(a:Activity,finished:()->Unit):AlertDialog {
        check(a.hasWindowFocus() && !a.isFinishing && !a.isDestroyed)
        val epoch=ArrowIslandSessions.stopEpoch()
        val panel=LinearLayout(a).apply{
            orientation=LinearLayout.VERTICAL
            val pad=(18*resources.displayMetrics.density).toInt()
            setPadding(pad,0,pad,pad)
            if(Build.VERSION.SDK_INT>=26)importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        val scroll=ScrollView(a).apply{addView(panel)}
        val dialog=AlertDialog.Builder(a).setTitle("Phone planning").setView(scroll)
            .setNegativeButton("Close",null).create()
        fun current()=dialog.isShowing && dialog.window?.decorView?.hasWindowFocus()==true &&
            !a.isFinishing && !a.isDestroyed && epoch==ArrowIslandSessions.stopEpoch()
        fun note(value:String)=TextView(a).apply{text=value;panel.addView(this)}
        fun field(title:String)=EditText(a).apply{
            hint=title;isSingleLine=true;isSaveEnabled=false
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            panel.addView(this)
        }
        val status=note("")
        fun button(label:String,action:()->Unit)=Button(a).apply{
            text=label;isAllCaps=false;filterTouchesWhenObscured=true
            setOnClickListener{if(current())runCatching(action).onFailure{
                status.text="Could not apply. Check the fields, device storage and current navigation provider."
                scroll.fullScroll(View.FOCUS_UP)
            }}
            panel.addView(this)
        }
        var probe:AgentBrain.Model?=null
        var audio:PlanningHttp?=null
        fun closeProbe(){probe?.cancel();probe=null;audio?.cancel();audio=null}
        fun render(){
            panel.removeAllViews()
            panel.addView(status)
            val active=PhonePlanning.apiSelection()
            val saved=if(file(a).exists())runCatching{load(a)}.getOrNull() else null
            status.text=when {
                active!=null -> "Active for phone navigation · ${active.recipient} / ${active.reviewModels}\n${PhonePlanning.apiUsage(active)?.summary().orEmpty()}"
                PhonePlanning.selection()!=null -> "Turn off ChatGPT navigation before enabling an API key."
                else -> "No API key active. Each AI goal requires your review. Provider charges may apply."
            }
            if(active!=null){
                note("Optional test sends a sample Photos choice to ${active.recipient}. One request may be billed.")
                button("Send test request"){
                    if(probe!=null)return@button
                    val model=checkNotNull(PhonePlanning.apiProbe(active))
                    probe=model
                    status.text="Testing ${active.recipient}…"
                    kotlin.concurrent.thread(name="Arrow provider check",isDaemon=true){
                        val result=try{
                            check(epoch==ArrowIslandSessions.stopEpoch())
                            val text=model.choose("""{"goal":"Open Photos","choices":[{"choice":1,"label":"Photos"}]}""")
                            if(AgentBrain.parse(text,1)==1)"Provider returned the expected choice."
                            else "Connected, but this model did not return the expected choice."
                        }catch(e:AgentBrain.ProviderException){
                            if(e.issue==AgentBrain.ProviderIssue.SIGN_IN)"Check the API key." else e.issue.explanation
                        }catch(_:Exception){"Test interrupted."}
                        a.runOnUiThread{
                            if(probe===model){
                                closeProbe()
                                if(current() && PhonePlanning.apiSelection()===active)status.text=result+"\n"+PhonePlanning.apiUsage(active)?.summary().orEmpty()
                            }
                        }
                    }
                }
                if(active.recipient=="Sarvam"){
                    val speech=PhonePlanning.speechUsage(active)
                    note((speech?.summary() ?: "Speech unavailable")+" · separate from text reasoning. A voice turn costs one attempt; the hint set needs six available. Provider charges may apply.")

                    note("Say “Sarvam voice” to Buddy for one navigation command. Tap to record, then approve before sending.")
                    if(PhonePlanning.guideCue(active,AgentRuntime.Cue.TAP)!=null){
                        button("Use offline guide voice"){PhonePlanning.forgetCues();render()}
                    }else{
                        note("Optional Bulbul voice for Show Me. Six billable requests send only fixed English, Hindi and Hinglish tap and scroll hints. Audio stays in memory until you disable it or restart.")
                        if((speech?.available ?: 0)>=AgentRuntime.Cue.values().size)button("Generate six Sarvam voice hints"){
                            if(audio!=null || probe!=null)return@button
                            val call=PlanningHttp()
                            audio=call
                            status.text="Preparing voice hints…"
                            kotlin.concurrent.thread(isDaemon=true,name="Arrow guide audio"){
                                val ok=runCatching{PhonePlanning.prepareCues(active,call,epoch)}.isSuccess
                                a.runOnUiThread{
                                    if(audio===call){
                                        audio=null
                                        if(current() && PhonePlanning.apiSelection()===active){
                                            render()
                                            status.text=if(ok)"Sarvam guide voice ready" else "Voice unavailable · offline hints remain active"
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                button("Turn off API navigation"){closeProbe();PhonePlanning.disableApi();render()}
            }
            if(file(a).exists()){
                if(saved!=null && active==null && PhonePlanning.selection()==null)
                    button("Use saved ${saved.recipient} / ${saved.model}${saved.recovery?.let{" + ${it.model}"}.orEmpty()}"){PhonePlanning.activate(saved);dialog.dismiss()}
                button("Forget saved key and disable"){
                    closeProbe();PhonePlanning.disableApi()
                    store().deleteEntry(alias)
                    check(file(a).delete())
                    render()
                }
            }
            if(PhonePlanning.selection()!=null)return
            note("Choose a provider. Use a key created for that provider only.")
            for(vendor in AgentApi.endpoints.keys+AgentApi.CUSTOM)button(vendor){
                panel.removeAllViews()
                panel.addView(status)
                status.text=AgentApi.endpoints[vendor] ?: "Use a trusted HTTPS origin with its own dedicated key. Arrow appends /v1/chat/completions."
                val origin=if(vendor==AgentApi.CUSTOM)field("https://your-server.example") else null
                val model=field("Model ID")
                if(vendor=="Sarvam")model.setText("sarvam-105b")
                val recovery=field("Optional stronger model ID")
                note("After a failed step or a return to an earlier screen, one planning request can use this model on the same provider. It may cost more.")
                val limit=field("Request attempts per activation (1–60)").apply{inputType=InputType.TYPE_CLASS_NUMBER;setText("24")}
                note("Planning, connection tests and reviewed document explanations share this limit. Failed attempts count. Sarvam speech has a separate limit of 18 attempts per activation. Token counts are not a price estimate. Disable and enable again to renew.")
                val secret=field("API key").apply{
                    inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                }
                val remember=CheckBox(a).apply{text="Save encrypted on this device";panel.addView(this)}
                note("Only reviewed planning and document explanations use this key; separately approved speech uses it only on Sarvam. Enabling it sends nothing. Realtime voice is separate.")
                button("Enable $vendor for navigation"){
                    check(PhonePlanning.selection()==null)
                    val host=origin?.text?.toString()?.trim().orEmpty()
                    val name=model.text.toString().trim()
                    val token=secret.text.toString().trim()
                    val api=AgentApi(vendor,name,token,host,recovery.text.toString().trim(),limit.text.toString().toInt())
                    if(remember.isChecked)save(a,JSONObject().put("provider",vendor).put("model",name)
                        .put("recovery",api.recovery?.model.orEmpty()).put("origin",host).put("key",token).put("requestLimit",api.requestLimit))
                    secret.text.clear()
                    PhonePlanning.activate(api)
                    dialog.dismiss()
                }
                button("Back"){secret.text.clear();render()}
                scroll.post{scroll.scrollTo(0,0)}
            }
        }
        render()
        dialog.setOnDismissListener{closeProbe();panel.removeAllViews();finished()}
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
        return dialog
    }
}
