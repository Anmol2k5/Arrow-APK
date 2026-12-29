package dev.arrow.apk

/** One reviewed voice turn. The model can only nominate a public destination for
 * Phone Agent's own review. No screen, app identity or device action is available here. */
internal class BuddyVoiceChoice : AgentBrain.Device {
    private val labels = DeviceBrain.goals + controls
    @Volatile private var cancelled = false
    private var owner: String? = null
    private var choice: String? = null

    override fun observe(session: String, goal: String): AgentBrain.Frame? {
        if (cancelled || owner != null || !eligible(goal)) return null
        owner = session
        return AgentBrain.Frame("voice", "Current app", "voice", labels.map {
            AgentBrain.Option(it, AgentBrain.Tool.OPEN, it)
        })
    }

    override fun execute(request: AgentBrain.Request): AgentBrain.Receipt {
        val valid = !cancelled && request.session == owner && request.observation == "voice" &&
            choice == null && request.key in labels
        if (valid) choice = request.key
        return AgentBrain.Receipt(request, if (valid) AgentBrain.Outcome.CONFIRMATION_REQUIRED
            else AgentBrain.Outcome.BLOCKED)
    }

    fun proposed(result: AgentBrain.Result): String? =
        choice?.takeIf { !cancelled && result == AgentBrain.Result.REVIEW }

    override fun goalMet(goal: String, latest: AgentBrain.Receipt, observation: String) = false
    override fun cancel(session: String) { cancelled = true }

    companion object {
        // Public navigation labels only. No personal content or app observations in prompts.
        val controls = listOf("Home","Playlists","History","Explore","Favorites","Saved",
            "Collections","Filters","Categories","Photos","Recent","Menu","More options",
            "See all","Show more","Discover","Browse","Books","Results","All results")
        @JvmStatic fun eligible(goal: String) = goal.isNotBlank() && AgentScreenPolicy.permittedLabel(goal)
    }
}
