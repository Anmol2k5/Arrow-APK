package dev.arrow.apk

/** Entirely local, user-authored steps. No coordinates, implicit selection or provider input. */
internal data class AgentStep(val verb: String, val label: String, val text: String) {
  init {
    require(listOf(label,text).all { s ->
      s.length <= 80 && s == s.trim() && s.none {
        it.isISOControl() || it.category == CharCategory.FORMAT ||
          it.category == CharCategory.LINE_SEPARATOR || it.category == CharCategory.PARAGRAPH_SEPARATOR
      }
    })
    require(when(verb) {
      "tap" -> label.isNotEmpty() && text.isEmpty()
      "type" -> label.isNotEmpty() && text.isNotEmpty() &&
        !Regex("""(?i)password|passcode|verify code|otp|secret|bearer |sk-|https?://|@|\d{4,}""").containsMatchIn(text)
      "forward","backward" -> label.isEmpty() && text.isEmpty()
      else -> false
    })
  }
  fun matches(name:String, verbs:List<String>) =
    verb in verbs && (label.isEmpty() || label.equals(name,ignoreCase=true))
}

internal class AgentPlan(val steps:List<AgentStep>) {
  init { require(steps.size<=6) }
  var index=0
    private set
  val current get() = steps.getOrNull(index)
  val done get() = steps.isNotEmpty() && index==steps.size
  private var revision=0L
  private var reviewAt:Long?=null
  private var verifying=false
  fun review(now:Long):Long {
    check(!done && !verifying)
    reviewAt=now
    return ++revision
  }
  fun cancelReview(){reviewAt=null}
  fun consume(id:Long, now:Long):Boolean {
    val at=reviewAt ?: return false
    if(id!=revision)return false
    reviewAt=null
    if(now<at || now-at>=12000)return false
    verifying=true
    return true
  }
  fun observe(verified:Boolean) {
    check(verifying)
    verifying=false
    if(verified && current!=null)index++
  }
}
