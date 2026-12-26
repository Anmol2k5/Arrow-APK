// Adapted from Freedive cb670de, MIT, copyright (c) 2026 Larry Wang.
// License bundled in assets/licenses/Freedive-MIT.txt.
package dev.arrow.apk

private val fields = Regex(
    "edit_?text|text_?input|autocompletetext|text_?field|webview|numberpicker|password|passcode|passphrase|" +
        "credential|pin_?(entry|input|field|code|view)|otp|security_?code|card_?number|cvv|cvc|secret|token|" +
        "user_?name|e_?mail|phone_?number|message_?body|verifi(cation|er)_?code|one_?time|credit_?card|address|" +
        "recovery|security_?answer|seed_?phrase|backup_?code|private_?key",
    RegexOption.IGNORE_CASE
)

// Inspect field metadata before reading any text from this subtree.
internal fun isGuideField(className: String?, id: String?, inputType: Int): Boolean =
    inputType != 0 || fields.containsMatchIn(className.orEmpty()) ||
        fields.containsMatchIn(id.orEmpty()) || id.equals("pin", true)

private val shape = Regex("""[\p{L}][\p{L}\p{M}\p{N}\p{Pd} ’'&_]{0,79}""")
private val blocked = Regex(
    """\p{N}{4}|\b(password|passcode|pin|token|secret|credential|code|card number|""" +
        """ignore|open|launch|tap|delete|send|buy|pay|cancel|confirm|stop|speak|find|labels)\b""" +
        """|密码|口令|验证码|银行卡|身份证|密钥|忽略|打开|点击|删除|发送|支付|购买|取消|确认|停止|说话|查找""",
    RegexOption.IGNORE_CASE
)

internal fun guideLabel(value: CharSequence?): String? {
    if (value == null || value.length !in 1..80) return null
    return value.toString().trim().takeIf { shape.matches(it) && !blocked.containsMatchIn(it) }
}

internal enum class InkShape { CIRCLE, POINT, UNDERLINE }

internal sealed interface GuideAnnotation {
    val label: String?
}

internal data class GuideMark(val shape: InkShape, override val label: String? = null) : GuideAnnotation

private val punctuation = Regex("[.!?。！？]$")
private val polite = Regex(
    """^(?:(?:please|can you|could you) +(?=circle |point |underline |draw )|请 *(?=圈出|指向|给|画))""",
    RegexOption.IGNORE_CASE
)
private val targetedMarks = listOf(
    InkShape.CIRCLE to Regex("""(?:circle +|圈出 *)(.+)""", RegexOption.IGNORE_CASE),
    InkShape.POINT to Regex("""(?:point +to +|指向 *)(.+)""", RegexOption.IGNORE_CASE),
    InkShape.UNDERLINE to Regex("""underline +(.+)""", RegexOption.IGNORE_CASE),
    InkShape.UNDERLINE to Regex("""给 *(.+?) *画下划线""")
)

internal fun parseMark(text: String, markLabel: (String) -> String?): GuideMark? {
    if (text.length !in 1..120 || text.any { it.isISOControl() }) return null
    val request = text.trim(' ').replaceFirst(punctuation, "").trimEnd(' ').replaceFirst(polite, "")
    for ((shape, form) in targetedMarks) {
        val match = form.matchEntire(request) ?: continue
        val label = markLabel(match.groupValues[1]) ?: return null
        return GuideMark(shape, label)
    }
    return null
}

/** Android input-type bit values, kept platform-independent for deterministic tests.
 * Only ordinary text/no type/filter fields can be examined as public search. Metadata
 * refusal precedes even reading accessibility hint/description/text. */
internal object WindowInput {
    fun privateVariation(type:Int):Boolean {
        if(type==0)return false
        val cls=type and 0x0f
        val variation=type and 0x0ff0
        return cls!=1 || variation !in setOf(0,0x00b0) // TYPE_CLASS_TEXT: NORMAL or FILTER
    }
    private val sensitiveId=Regex(
        "password|passcode|passphrase|credential|otp|(?:^|_)pin(?:_|$)|phone_?number|mobile_?number|"+
        "e_?mail|user_?name|message_?body|security_?answer|postal_?address|recovery_?phrase|account_?number|"+
        "verifi(?:cation|er)_?code|card_?number|credit_?card|cvv|cvc|first_?name|last_?name",
        RegexOption.IGNORE_CASE)
    private val camel=Regex("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])")
    private val additional=Regex("(?:^|_)(?:pin|totp|passphrase|cardholder|payment|one_time_code|two_factor|debit_card|passport|ssn|cc_csc|cc_number)(?:_|$)")
    fun privateIdentifier(raw:String):Boolean {
        if(sensitiveId.containsMatchIn(raw))return true
        return raw.length>120 || additional.containsMatchIn(raw.replace(camel,"_").lowercase(java.util.Locale.ROOT))
    }
}
