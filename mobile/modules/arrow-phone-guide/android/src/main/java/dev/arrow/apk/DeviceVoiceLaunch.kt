package dev.arrow.apk

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import java.util.concurrent.atomic.AtomicBoolean

/** One local, explicit launcher request. It never grants access to the destination's UI. */
internal object DeviceVoiceLaunch {
    private val prefix = Regex("(?i)^(?:open|launch|start|ओपन) (.+)$")
    private val suffix = Regex("(?i)^(.+) (?:kholo|khol do|kholna|open karo|खोलो|खोल दो|ओपन करो)$")
    private val name = Regex("""[\p{L}\p{M}\p{N} -]{1,60}""")
    private val operation = Regex("(?i)(?:^|[ -])(?:and|then|search|find|play|tap|click|channel|open|launch|start|aur|phir|और|फिर|खोजो)(?:[ -]|$)")

    @JvmStatic fun query(phrase: String): String? {
        val match = prefix.matchEntire(phrase) ?: suffix.matchEntire(phrase) ?: return null
        return match.groupValues[1].takeIf {
            name.matches(it) && it.any(Char::isLetter) && !operation.containsMatchIn(it) &&
                AgentScreenPolicy.permittedLabel(it)
        }
    }

    fun matches(apps: List<DeviceInstalledApp>, query: String): List<DeviceInstalledApp> {
        fun exact(label: String): List<DeviceInstalledApp> {
            val key = DeviceAppMatch.key(label).replace(" ", "")
            if (key.isEmpty()) return emptyList()
            return apps.filter { DeviceAppMatch.key(it.label).replace(" ", "") == key }
                .distinctBy { it.component }
        }
        // Keep literal titles (including duplicates) ahead of spoken "app" qualifiers.
        val literal = exact(query)
        if (literal.isNotEmpty()) return literal
        val short = query.replaceFirst(Regex("(?i) (?:app|ऐप)$"), "")
        return if (short == query) emptyList() else exact(short)
    }

    data class Target(val app: DeviceInstalledApp, val updated: Long, val uid: Int)
    class Review(val target: Target) {
        private val used = AtomicBoolean()
        fun consume(current: Target?): Intent? {
            if (!used.compareAndSet(false, true) || current != target) return null
            val component = ComponentName.unflattenFromString(target.app.component) ?: return null
            if (component.packageName != target.app.packageName) return null
            return Intent.makeMainActivity(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    // Run on a worker both before review and again after a deliberate tap.
    @JvmStatic fun resolve(context: Context, spoken: String): Target? = runCatching {
        val label = query(spoken) ?: return null
        val apps = visibleLaunchers(context) { it != context.packageName }
        val app = matches(apps, label).singleOrNull() ?: return null
        if (!DeviceActionPolicy.allowedPackage(app.packageName) ||
            !AgentScreenPolicy.permittedLabel(app.label)) return null
        val info = context.packageManager.getPackageInfo(app.packageName, 0)
        Target(app, info.lastUpdateTime, info.applicationInfo?.uid ?: return null)
    }.getOrNull()
}
