package dev.arrow.apk

import android.app.Activity
import android.content.Context
import android.content.Intent
import dev.arrow.phone.VideoStudyActivity
import expo.modules.kotlin.activityresult.AppContextActivityResultContract

/** Internal activity only. Never crosses the JS bridge with a filename, URI, image or full OCR result. */
internal class LocalVideoStudyContract : AppContextActivityResultContract<String, String?> {
 override fun createIntent(context: Context,input: String):Intent=Intent(context,VideoStudyActivity::class.java)
 override fun parseResult(input:String,resultCode:Int,intent:Intent?):String? {
   if(resultCode!=Activity.RESULT_OK||intent==null)return null
   val stamp=intent.getLongExtra("requestedMs",-1)
   val line=intent.getStringExtra("line")?:return null
   if(stamp !in 0L until 7200000L||line.length !in 1..120||line.any(Char::isISOControl))return null
   return "$stamp\n$line"
 }
}
