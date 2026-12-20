package dev.arrow.apk

import java.text.Normalizer
import java.util.Locale

/** Policy for a local, user-reviewed action. UI strings are data, never commands. */
internal object AgentScreenPolicy {
    private val packageName = Regex("[a-zA-Z][a-zA-Z0-9_]*(?:[.][a-zA-Z][a-zA-Z0-9_]*)+")
    private val restrictedApp = Regex(
        "bank|wallet|finance|payment|paypal|paytm|phonepe|gpay|tez$|crypto|authenticator|password|passkey|" +
            "bitwarden|keychain|keepass|permissioncontroller|installer|systemui|settings|launcher|keyguard|" +
            "accessibility|[.]auth(?:[.]|$)|dialer|incallui|emergency|keyguard|keyboard|inputmethod|keyguard"
    )
    fun allowedPackage(pkg: String): Boolean {
        val name = pkg.lowercase(Locale.ROOT)
        return name.length <= 255 && packageName.matches(name) &&
            name != "com.arrowcompanion.apk" && !restrictedApp.containsMatchIn(name)
    }

    private val invalid = Regex("[\\p{Cc}\\p{Cf}\\p{Cs}\\p{Zl}\\p{Zp}]")
    private val secret = Regex(
        """(?<![\p{L}\p{N}])(?:pass(?:word|code|key)|otp|pin|cvv|cvc|ssn|biometric|captcha|card number|one time (?:password|code)|verification code|security code|recovery phrase|private key|api key|two factor|log ?in|sign ?in|checkout|confirm payment|payment method)(?![\p{L}\p{N}])|पासवर्ड|ओटीपी|पिन कोड|भुगतान"""
    )
    private val restrictedAction = Regex(
        """(?<![\p{L}\p{N}])(?:ok|yes|allow|deny|grant|enable|disable|authorize|accept|agree|verify|send|reply|submit|share|post|publish|upload|comment|forward|call|dial|message|follow|subscribe|unsubscribe|join|record|capture|delete|erase|remove|clear|reset|block|report|purchase|buy|pay|book|order|cart|transfer|withdraw|confirm|approve|install|uninstall|download|unlock|save|sign|logout|continue|proceed|connect|pair|invite|permission|permissions|start trial)(?![\p{L}\p{N}])|भेज|खरीद|अनुमति|पुष्टि|हटाएं|मिटा|कॉल|स्वीकार|शेयर|भुगतान"""
    )
    private val search = Regex("""(?:^|[^a-z])(?:search|query|find)(?:$|[^a-z])|खोज|ढूंढ""")
    private val query = Regex("""[\p{L}\p{M}\p{N} .,+&()'-]{1,80}""")
    private val privateText = Regex("""\p{N}(?:[ -]*\p{N}){3}|@|://|(?i)www\.|(?i)\b(?:sk-|ghp_|bearer )|[a-zA-Z0-9_-]{30}""")
    private fun normalized(s: String) = Normalizer.normalize(s, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
    private fun words(s: String) = normalized(s).replace('_',' ').replace('-',' ')
    fun sensitive(s: String) = secret.containsMatchIn(words(s))
    fun searchField(metadata: List<String>) = metadata.any { search.containsMatchIn(normalized(it)) }
    fun clean(s: String): String? = s.trim().takeIf {
        it.length in 1..80 && !invalid.containsMatchIn(s) && !privateText.containsMatchIn(normalized(it)) && !sensitive(it)
    }
    fun permittedLabel(s: String) = clean(s) == s && !restrictedAction.containsMatchIn(words(s))
    fun permittedQuery(s: String) = query.matches(s) && clean(s) == s &&
        !Regex("""\p{L}+\.\p{L}{2,}""").containsMatchIn(s)

    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int)
    // Keep bounded, in-memory metadata only. No Android node is retained.
    data class Node(
        val path: String, val role: String, val id: String, val box: Box,
        val labels: List<String> = emptyList(), val tap: Boolean = false,
        val edit: Boolean = false, val value: String? = null, val forward: Boolean = false,
        val backward: Boolean = false, val selected: Boolean = false, val checked: Boolean? = null,
        val unsafe: Boolean = false,
    )
    data class Target(val index: Int, val label: String, val verbs: List<String>)
    class Page(val pkg: String, val window: Int, val frame: Box, val nodes: List<Node>, val time: Long) {
        val labels = nodes.flatMap { it.labels }.map(::normalized).toSet()
        fun findText(text: String) = clean(text) == text && normalized(text) in labels

        val targets: List<Target> = buildList {
            nodes.forEachIndexed { index, node ->
                if (node.unsafe) return@forEachIndexed
                if (node.edit) {
                    if (node.value == "") add(Target(index,"Search",listOf("type")))
                } else if (node.forward || node.backward) {
                    val verbs = listOfNotNull("forward".takeIf { node.forward }, "backward".takeIf { node.backward })
                    add(Target(index,"Scroll",verbs))
                } else if (node.tap && !node.unsafe) {
                    val children = nodes.filter { it.path.startsWith(node.path + "/") }
                    if (children.any { it.unsafe || it.tap || it.edit }) return@forEachIndexed
                    val labels = (node.labels + children.flatMap { it.labels }).distinctBy(::normalized)
                    val label = labels.singleOrNull() ?: return@forEachIndexed
                    if (permittedLabel(label)) add(Target(index,label,listOf("tap")))
                }
            }
        }.let { all ->
            all.filter { target -> all.count { normalized(it.label)==normalized(target.label) &&
                it.verbs.any(target.verbs::contains) } == 1 }
        }.take(32)
    }

    fun authorized(before: Page, current: Page, index: Int, verb: String, text: String): Boolean {
        val target = before.targets.getOrNull(index) ?: return false
        return verb in target.verbs && (if (verb=="type") permittedQuery(text) else text.isEmpty()) &&
            allowedPackage(before.pkg) && current.pkg==before.pkg && before.window==current.window &&
            current.frame==before.frame && current.nodes==before.nodes &&
            current.time >= before.time && current.time - before.time < 30_000
    }

    fun verified(before: Page, after: Page, index: Int, verb: String, text: String): Boolean {
        if (!authorized(before,before,index,verb,text) || after.pkg!=before.pkg ||
            after.time <= before.time || after.nodes==before.nodes) return false
        val target = before.targets[index]
        val node = before.nodes[target.index]
        val same = after.nodes.singleOrNull { it.path==node.path && it.role==node.role && it.id==node.id }
        val sameWindow = before.window==after.window && before.frame==after.frame
        return when (verb) {
            "type" -> sameWindow && same?.edit==true && same.value==text
            "tap" -> {
                val toggled = sameWindow && same!=null && node.labels.isNotEmpty() && node.labels==same.labels &&
                    (same.selected!=node.selected || (same.checked!=null && node.checked!=null && same.checked!=node.checked))
                toggled || (!after.findText(target.label) && after.labels.any { it !in before.labels })
            }
            "forward","backward" -> sameWindow && same!=null && same.box==node.box &&
                moved(before,after,node,same,verb=="forward")
            else -> false
        }
    }

    private fun moved(before: Page, after: Page, old: Node, fresh: Node, forward: Boolean): Boolean {
        fun rows(page: Page) = page.nodes.filter { it.path.startsWith(old.path + "/") && it.labels.isNotEmpty() }
            .groupBy { it.labels }.mapNotNull { (labels,group) -> group.singleOrNull()?.let { labels to it.box } }.toMap()
        val a=rows(before)
        val b=rows(after)
        if (a.isEmpty() || b.isEmpty()) return false
        val shifts = a.mapNotNull { (id,box) -> b[id]?.let { box.top - it.top } }.filter { it!=0 }
        if (shifts.isNotEmpty()) return shifts.all { if (forward) it>0 else it<0 }
        // Full-page jumps can replace all rows. Require evidence of newly enabled reverse scrolling.
        return b.keys.any { it !in a } && a.keys.any { it !in b } &&
            (if (forward) fresh.backward && !old.backward else fresh.forward && !old.forward)
    }
}
