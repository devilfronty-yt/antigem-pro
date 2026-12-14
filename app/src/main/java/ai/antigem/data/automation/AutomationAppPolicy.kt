package ai.antigem.data.automation

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Per-app allowlist policy for Android Automation.
 *
 * When enabled, AI agents can only list, launch, read, screenshot, tap, type, or
 * shell-control packages that the user explicitly selected. All other apps are blocked.
 */
object AutomationAppPolicy {
    private const val PREFS_NAME = "antigem_pro_app_policy"
    private const val KEY_ENABLED = "allowlist_enabled"
    private const val KEY_PACKAGES = "allowed_packages"

    data class PolicyState(
        val enabled: Boolean = false,
        val allowedPackages: Set<String> = emptySet()
    )

    private val _state = MutableStateFlow(PolicyState())
    val state: StateFlow<PolicyState> = _state.asStateFlow()

    @Volatile
    private var initialized = false

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val p = prefs(context)
            _state.value = PolicyState(
                enabled = p.getBoolean(KEY_ENABLED, false),
                allowedPackages = p.getStringSet(KEY_PACKAGES, emptySet())?.toSet().orEmpty()
            )
            initialized = true
        }
    }

    fun isAllowlistEnabled(context: Context): Boolean {
        init(context)
        return _state.value.enabled
    }

    fun setAllowlistEnabled(context: Context, enabled: Boolean) {
        init(context)
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
        _state.value = _state.value.copy(enabled = enabled)
    }

    fun getAllowedPackages(context: Context): Set<String> {
        init(context)
        return _state.value.allowedPackages
    }

    fun setAllowedPackages(context: Context, packages: Set<String>) {
        init(context)
        val clean = packages.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        prefs(context).edit().putStringSet(KEY_PACKAGES, clean).apply()
        _state.value = _state.value.copy(allowedPackages = clean)
    }

    fun setPackageAllowed(context: Context, pkg: String, allowed: Boolean) {
        val current = getAllowedPackages(context).toMutableSet()
        if (allowed) current.add(pkg) else current.remove(pkg)
        setAllowedPackages(context, current)
    }

    fun isPackageAllowed(context: Context, pkg: String?): Boolean {
        if (!isAllowlistEnabled(context)) return true
        if (pkg.isNullOrBlank()) return false
        if (pkg == context.packageName) return true
        return pkg in getAllowedPackages(context)
    }

    fun blockedMessage(pkg: String?): String {
        val target = pkg?.takeIf { it.isNotBlank() } ?: "unknown"
        return "Blocked by Selected-App Policy: '$target' is not in your allowed apps list. " +
            "Ask the user to select this app in AntiGem Pro → Settings → Android Automation → Selected Apps."
    }

    /**
     * Checks whether a shell command targets a non-allowed package when allowlist mode is active.
     * Blocks `am start`, `am force-stop`, `pm uninstall`, `pm clear`, `monkey -p` for non-allowed packages.
     */
    fun checkShellCommand(context: Context, command: String): String? {
        if (!isAllowlistEnabled(context)) return null
        val allowed = getAllowedPackages(context) + context.packageName
        val pkgRegex = Regex("""(?:am\s+start[^\n]*?-n\s+|am\s+force-stop\s+|pm\s+(?:uninstall|clear|disable|enable)\s+|monkey\s+-p\s+)([A-Za-z0-9_.]+)""")
        for (match in pkgRegex.findAll(command)) {
            val raw = match.groupValues[1]
            val pkg = raw.substringBefore('/')
            if (pkg !in allowed) {
                return blockedMessage(pkg)
            }
        }
        return null
    }
}
